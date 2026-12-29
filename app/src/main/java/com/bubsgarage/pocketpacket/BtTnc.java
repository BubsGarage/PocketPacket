package com.bubsgarage.pocketpacket;

import android.annotation.SuppressLint;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothGatt;
import android.bluetooth.BluetoothGattCallback;
import android.bluetooth.BluetoothGattCharacteristic;
import android.bluetooth.BluetoothGattDescriptor;
import android.bluetooth.BluetoothGattService;
import android.bluetooth.BluetoothManager;
import android.bluetooth.BluetoothProfile;
import android.bluetooth.BluetoothSocket;
import android.bluetooth.le.BluetoothLeScanner;
import android.bluetooth.le.ScanCallback;
import android.bluetooth.le.ScanResult;
import android.bluetooth.le.ScanSettings;
import android.content.Context;
import android.os.Build;
import android.os.SystemClock;
import android.util.Log;

import com.bubsgarage.pocketpacket.core.Kiss;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayDeque;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/**
 * A KISS TNC over Bluetooth, the way most radios and TNCs offer it:
 *
 *  - Classic Bluetooth serial port (SPP/RFCOMM): Kenwood TH-D74/D75 in KISS mode, Mobilinkd TNC2/TNC3,
 *    many stand-alone TNCs.
 *  - BLE with the KISS service (Mobilinkd TNC4 and others that follow it).
 *  - BLE "Nordic UART" serial: common on ESP32 / DIY TNCs.
 *  - Any other BLE device with one write and one notify characteristic in a service (tried last).
 *
 * The phone sends and receives KISS; the TNC does the modem, PTT and channel access.
 */
@SuppressLint("MissingPermission")   // callers check BLUETOOTH_CONNECT first
abstract class BtTnc {
    private static final String TAG = "PocketPacket";

    static final UUID SPP = UUID.fromString("00001101-0000-1000-8000-00805F9B34FB");
    // KISS over BLE (Mobilinkd TNC4 and compatible)
    static final UUID KISS_SERVICE = UUID.fromString("00000001-ba2a-46c9-ae49-01b0961f68bb");
    static final UUID KISS_TX = UUID.fromString("00000002-ba2a-46c9-ae49-01b0961f68bb");  // phone writes
    static final UUID KISS_RX = UUID.fromString("00000003-ba2a-46c9-ae49-01b0961f68bb");  // TNC notifies
    // Nordic UART Service
    static final UUID NUS_SERVICE = UUID.fromString("6E400001-B5A3-F393-E0A9-E50E24DCCA9E");
    static final UUID NUS_RX = UUID.fromString("6E400002-B5A3-F393-E0A9-E50E24DCCA9E");    // phone writes
    static final UUID NUS_TX = UUID.fromString("6E400003-B5A3-F393-E0A9-E50E24DCCA9E");    // device notifies
    // The UV-Pro's control service (documented by benlink). On BLE it's on the same connection as KISS.
    static final UUID CONTROL = UUID.fromString("00001100-d102-11e1-9b23-00025b00a5a5");
    static final UUID CONTROL_TX = UUID.fromString("00001101-d102-11e1-9b23-00025b00a5a5");    // phone writes
    static final UUID CONTROL_RX = UUID.fromString("00001102-d102-11e1-9b23-00025b00a5a5");    // radio answers
    static final UUID CCCD = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb");

    interface Listener {
        void onFrame(byte[] ax25);
        void onClosed(String why);
    }

    protected final Listener listener;
    protected final Kiss.Decoder decoder;
    protected volatile boolean open;
    protected String kind = "";

    protected BtTnc(Listener l) {
        listener = l;
        decoder = new Kiss.Decoder((port, ax25) -> {
            if (port == 0) listener.onFrame(ax25);
        });
    }

    abstract void write(byte[] kissBytes);

    abstract void close();

    /** The radio or TNC at the other end. */
    abstract BluetoothDevice device();

    // ---- giving up on a connection that's still being made (it can take 20 s)
    private static final java.util.concurrent.atomic.AtomicInteger cancels = new java.util.concurrent.atomic.AtomicInteger();
    private static volatile BtTnc connecting;

    static void cancelConnect() {
        cancels.incrementAndGet();
        BtTnc t = connecting;
        if (t != null) t.abortConnect();
    }

    void abortConnect() {
        close();
    }

    boolean isOpen() {
        return open;
    }

    /** "classic serial", "BLE KISS", "BLE Nordic UART"... for the status line. */
    String kind() {
        return kind;
    }

    static BluetoothAdapter adapter(Context c) {
        BluetoothManager bm = (BluetoothManager) c.getSystemService(Context.BLUETOOTH_SERVICE);
        return bm == null ? null : bm.getAdapter();
    }

    /** Result of open(): a connected TNC, or the reason it didn't connect. */
    static final class Result {
        final BtTnc tnc;
        final String error;

        Result(BtTnc t, String e) {
            tnc = t;
            error = e;
        }
    }

    // The device object from the last BLE scan. It knows its own address type (public or random), which a
    // device made from the address text alone doesn't.
    private static volatile BluetoothDevice seen;
    private static volatile long seenAt;

    static void remember(BluetoothDevice d) {
        seen = d;
        seenAt = SystemClock.elapsedRealtime();
    }

    /** What open() is doing, for the status line. */
    interface Progress {
        void step(String what);
    }

    /**
     * Connect to the device (blocking). le: it was picked from the BLE scan, so only BLE is tried, and it is looked
     * for by name as well as by address: some radios change their Bluetooth address every few minutes.
     */
    static Result open(Context c, String address, String name, boolean le, Listener l, Progress p) {
        try {
            return open(c, address, name, le, l, p, cancels.get());
        } finally {
            connecting = null;
        }
    }

    private static Result open(Context c, String address, String name, boolean le, Listener l, Progress p, int mark) {
        BluetoothAdapter a = adapter(c);
        if (a == null) return new Result(null, "This phone has no Bluetooth");
        if (!a.isEnabled()) return new Result(null, "Bluetooth is off - turn it on and try again");
        BluetoothDevice d;
        try {
            d = a.getRemoteDevice(address);
        } catch (IllegalArgumentException e) {
            return new Result(null, "Bluetooth TNC address is wrong - pick the device again (RADIO 9)");
        }
        int type;
        try {
            type = d.getType();
        } catch (SecurityException e) {
            return new Result(null, "PocketPacket needs Bluetooth permission");
        }
        if (le) return openLe(c, a, d, address, name, l, p, mark);
        String err1 = null, err2 = null;
        if (type == BluetoothDevice.DEVICE_TYPE_LE) {
            Ble b = new Ble(c, d, l);
            connecting = b;
            err1 = b.connect();
            if (err1 == null) return new Result(b, null);
            return new Result(null, err1);
        }
        Classic s = new Classic(a, d, l);
        connecting = s;
        err1 = s.connect();
        if (err1 == null) return new Result(s, null);
        if (cancels.get() != mark) return new Result(null, "stopped");
        if (type != BluetoothDevice.DEVICE_TYPE_CLASSIC) {          // dual-mode or unknown: try BLE too
            Ble b = new Ble(c, d, l);
            connecting = b;
            err2 = b.connect();
            if (err2 == null) return new Result(b, null);
            if (cancels.get() != mark) return new Result(null, "stopped");
        }
        return new Result(null, err1 + (err2 != null ? " / BLE: " + err2 : ""));
    }

    /**
     * A UV-Pro over BLE, where one connection carries both KISS and the control service, so it can be tuned while
     * packet is running. Null when it can't be had that way; the caller then connects as usual.
     */
    static Result openBoth(Context c, String address, Listener l, Progress p) {
        BluetoothAdapter a = adapter(c);
        if (a == null || !a.isEnabled()) return null;
        int mark = cancels.get();
        try {
            for (int i = 0; i < 2; i++) {
                p.step("Looking for the radio ...");
                BluetoothDevice d = RadioControl.find(a, address, 6000);
                if (d == null) {
                    RadioTune.log("one link for both: the radio isn't in the scan");
                    return null;
                }
                if (cancels.get() != mark) return null;
                p.step("Connecting to the radio ...");
                Ble b = new Ble(c, d, l);
                b.wantControl = true;
                b.fresh = i > 0;
                connecting = b;
                String err = b.connect();
                if (cancels.get() != mark) {
                    b.close();
                    return null;
                }
                boolean kiss = err == null && !b.kind().startsWith("BLE serial"), there = b.controlUp();
                // turning its answers on can look fine and still not work, so ask it something (4 = radio info)
                boolean answers = kiss && there && new RadioControl(b).ask(4, new byte[]{3}) != null;
                RadioTune.log("one link for both: " + (answers ? "yes (" + b.kind() + ")" : err != null ? err
                        : !kiss ? "no KISS over BLE" : !there ? "no control service" : "the radio doesn't answer"));
                if (answers) return new Result(b, null);
                b.close();
                SystemClock.sleep(1500);
                if (err == null && !(kiss && there)) return null;   // connected, but it isn't there: no use trying again
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (SecurityException e) {
            RadioTune.log("one link for both: no Bluetooth permission");
        } finally {
            connecting = null;
        }
        return null;
    }

    /**
     * Android remembers a device's services, and the UV-Pro's change when KISS is turned on or off. This makes it
     * look again. Not a public call, so it may do nothing on some phones.
     */
    static void forgetServices(BluetoothGatt g) {
        try {
            Object ok = g.getClass().getMethod("refresh").invoke(g);
            RadioTune.log("services forgotten: " + ok);
            SystemClock.sleep(400);
        } catch (Exception e) {
            RadioTune.log("services can't be forgotten on this phone");
        }
    }

    private static Result openLe(Context c, BluetoothAdapter a, BluetoothDevice plain, String address, String name,
                                 Listener l, Progress p, int mark) {
        String err = null;
        for (int attempt = 0; attempt < 2; attempt++) {
            BluetoothDevice d = seen;
            if (attempt > 0 || d == null || !d.getAddress().equals(address)
                    || SystemClock.elapsedRealtime() - seenAt > 30_000) {
                p.step("Looking for " + name + " ...");
                try {
                    d = findLe(a, address, name, mark);
                } catch (SecurityException e) {
                    d = plain;                                      // not allowed to scan: the address as it is
                }
                if (cancels.get() != mark) return new Result(null, "stopped");
                if (d == null) {
                    String none = name + " isn't showing up. Is its KISS app open on the screen?";
                    return new Result(null, err == null ? none : err);
                }
            }
            p.step("Found " + name + ", connecting ...");
            Ble b = new Ble(c, d, l);
            connecting = b;
            if (cancels.get() != mark) return new Result(null, "stopped");
            String e = b.connect();
            if (e == null) return new Result(b, null);
            if (cancels.get() != mark) return new Result(null, "stopped");
            err = e;
            Log.w(TAG, "BLE try " + (attempt + 1) + ": " + e);
            SystemClock.sleep(800);
        }
        return new Result(null, err);
    }

    /** Scan up to 12 s for the address, or for the name when the address isn't heard. Null: neither was. */
    private static BluetoothDevice findLe(BluetoothAdapter a, final String address, final String name,
                                          int mark) {
        final BluetoothLeScanner sc = a.getBluetoothLeScanner();
        if (sc == null) return null;
        final BluetoothDevice[] hit = new BluetoothDevice[2];       // 0 by address, 1 by name
        final CountDownLatch got = new CountDownLatch(1);
        ScanCallback cb = new ScanCallback() {
            @Override
            public void onScanResult(int type, ScanResult r) {
                BluetoothDevice d = r.getDevice();
                String n = r.getScanRecord() == null ? null : r.getScanRecord().getDeviceName();
                if (d.getAddress().equals(address)) {
                    hit[0] = d;
                    got.countDown();
                } else if (n != null && !name.isEmpty() && n.equals(name)) {
                    hit[1] = d;
                }
            }
        };
        sc.startScan(null, new ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build(), cb);
        try {
            for (int i = 0; i < 48; i++) {                          // a name alone has to wait 2 s for the address
                if (got.await(250, TimeUnit.MILLISECONDS) || (i >= 8 && hit[1] != null)
                        || cancels.get() != mark) break;
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } finally {
            try {
                sc.stopScan(cb);
            } catch (Exception ignored) {
            }
        }
        BluetoothDevice d = hit[0] != null ? hit[0] : hit[1];
        if (d != null) remember(d);
        return d;
    }

    // ================================================================ classic Bluetooth (SPP)

    static final class Classic extends BtTnc {
        private final BluetoothAdapter adapter;
        private final BluetoothDevice dev;
        private volatile BluetoothSocket sock;
        private volatile boolean aborted;
        private OutputStream out;

        Classic(BluetoothAdapter a, BluetoothDevice d, Listener l) {
            super(l);
            adapter = a;
            dev = d;
            kind = "classic serial";
        }

        @Override
        BluetoothDevice device() {
            return dev;
        }

        String connect() {
            try {
                adapter.cancelDiscovery();
            } catch (SecurityException ignored) {
            }
            IOException last = null;
            for (int attempt = 0; attempt < 2 && !aborted; attempt++) {
                try {
                    sock = attempt == 0 ? dev.createRfcommSocketToServiceRecord(SPP)
                            : dev.createInsecureRfcommSocketToServiceRecord(SPP);
                    if (aborted) throw new IOException("stopped");
                    sock.connect();
                    out = sock.getOutputStream();
                    final InputStream in = sock.getInputStream();
                    open = true;
                    Thread t = new Thread(() -> readLoop(in), "PocketPacket-bt-read");
                    t.start();
                    return null;
                } catch (IOException e) {
                    last = e;
                    try {
                        if (sock != null) sock.close();
                    } catch (IOException ignored) {
                    }
                } catch (SecurityException e) {
                    return "PocketPacket needs Bluetooth permission";
                }
            }
            return "Classic Bluetooth didn't connect (" + (last == null ? "?" : last.getMessage())
                    + "). Is the TNC on, paired, and in KISS mode?";
        }

        @Override
        void abortConnect() {
            aborted = true;
            close();
        }

        private void readLoop(InputStream in) {
            byte[] buf = new byte[512];
            try {
                while (open) {
                    int n = in.read(buf);
                    if (n < 0) break;
                    decoder.feed(buf, 0, n);
                }
            } catch (IOException e) {
                Log.w(TAG, "bt read", e);
            }
            boolean was = open;
            open = false;
            if (was) listener.onClosed("Bluetooth TNC disconnected");
        }

        @Override
        synchronized void write(byte[] kissBytes) {
            if (!open || out == null) return;
            try {
                out.write(kissBytes);
                out.flush();
            } catch (IOException e) {
                Log.w(TAG, "bt write", e);
            }
        }

        @Override
        void close() {
            open = false;
            try {
                if (sock != null) sock.close();
            } catch (IOException ignored) {
            }
        }
    }

    // ================================================================ BLE

    static final class Ble extends BtTnc {
        private final Context ctx;
        private final BluetoothDevice dev;
        private BluetoothGatt gatt;
        private BluetoothGattCharacteristic txChar, rxChar;
        private int mtu = 23;
        private final CountDownLatch ready = new CountDownLatch(1);
        private volatile String failure;
        private volatile String stage = "connecting";     // how far it got, for the error text
        /** One write waiting its turn. */
        private static final class Op {
            final BluetoothGattCharacteristic ch;
            final byte[] data;
            final CountDownLatch done;           // null for packets: nobody waits for those

            Op(BluetoothGattCharacteristic ch, byte[] data, CountDownLatch done) {
                this.ch = ch;
                this.data = data;
                this.done = done;
            }
        }

        private final ArrayDeque<Op> queue = new ArrayDeque<>();
        private boolean writing;
        private Op current;

        // ---- the control service on the same connection (openBoth only)
        private boolean wantControl;
        private boolean fresh;               // don't trust the services Android remembers
        private BluetoothGattCharacteristic ctlTx, ctlRx;
        private volatile boolean ctlUp;
        private int ctlTries;
        final java.util.concurrent.LinkedBlockingQueue<byte[]> ctlIn = new java.util.concurrent.LinkedBlockingQueue<>();

        boolean controlUp() {
            return open && ctlUp;
        }

        /** Sends one control message and waits until it has gone out. */
        boolean writeControl(byte[] msg) throws InterruptedException {
            if (!controlUp()) return false;
            CountDownLatch done = new CountDownLatch(1);
            synchronized (this) {
                queue.addFirst(new Op(ctlTx, msg, done));    // ahead of packets that are waiting
                writeNext();
            }
            return done.await(3000, TimeUnit.MILLISECONDS) && open;
        }

        Ble(Context c, BluetoothDevice d, Listener l) {
            super(l);
            ctx = c.getApplicationContext();
            dev = d;
        }

        @Override
        BluetoothDevice device() {
            return dev;
        }

        String connect() {
            try {
                gatt = dev.connectGatt(ctx, false, cb, BluetoothDevice.TRANSPORT_LE);
            } catch (SecurityException e) {
                return "PocketPacket needs Bluetooth permission";
            }
            if (gatt == null) return "BLE connect failed";
            try {
                if (!ready.await(20, TimeUnit.SECONDS)) failure = "BLE TNC didn't answer within 20 s (while " + stage + ")";
            } catch (InterruptedException e) {
                failure = "interrupted";
            }
            if (failure != null) {
                close();
                return failure;
            }
            open = true;
            return null;
        }

        @Override
        void abortConnect() {
            fail("stopped");          // connect() wakes up and closes
        }

        private void fail(String why) {
            if (failure == null) failure = why;
            ready.countDown();
        }

        private final BluetoothGattCallback cb = new BluetoothGattCallback() {
            @Override
            public void onConnectionStateChange(BluetoothGatt g, int status, int newState) {
                if (newState == BluetoothProfile.STATE_CONNECTED) {
                    stage = "agreeing on packet size";
                    if (!g.requestMtu(247)) g.discoverServices();
                } else if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                    boolean was = open;
                    open = false;
                    fail("BLE disconnected while " + stage + " (status " + status + ")");
                    if (was) listener.onClosed("Bluetooth TNC disconnected");
                    g.close();
                }
            }

            @Override
            public void onMtuChanged(BluetoothGatt g, int m, int status) {
                if (status == BluetoothGatt.GATT_SUCCESS) mtu = m;
                stage = "reading its services";
                if (fresh) forgetServices(g);
                g.discoverServices();
            }

            @Override
            public void onServicesDiscovered(BluetoothGatt g, int status) {
                if (status != BluetoothGatt.GATT_SUCCESS) {
                    fail("BLE service discovery failed (" + status + ")");
                    return;
                }
                if (wantControl) {
                    StringBuilder all = new StringBuilder("services:");
                    for (BluetoothGattService s : g.getServices()) all.append(' ').append(s.getUuid().toString(), 0, 8);
                    RadioTune.log(all.toString());
                }
                if (!pick(g)) {
                    fail("This BLE device has no KISS / serial service PocketPacket knows");
                    return;
                }
                if (wantControl) {
                    BluetoothGattService s = g.getService(CONTROL);
                    if (s != null) {
                        ctlTx = s.getCharacteristic(CONTROL_TX);
                        ctlRx = s.getCharacteristic(CONTROL_RX);
                    }
                }
                stage = "turning on notifications";
                g.setCharacteristicNotification(rxChar, true);
                BluetoothGattDescriptor d = rxChar.getDescriptor(CCCD);
                if (d == null) {          // some devices notify without a CCCD
                    startControl(g);
                    return;
                }
                byte[] v = (rxChar.getProperties() & BluetoothGattCharacteristic.PROPERTY_NOTIFY) != 0
                        ? BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
                        : BluetoothGattDescriptor.ENABLE_INDICATION_VALUE;
                if (!turnOn(g, d, v)) fail("Couldn't turn on BLE notifications");
            }

            private boolean turnOn(BluetoothGatt g, BluetoothGattDescriptor d, byte[] v) {
                if (Build.VERSION.SDK_INT >= 33) return g.writeDescriptor(d, v) == BluetoothGatt.GATT_SUCCESS;
                d.setValue(v);
                return g.writeDescriptor(d);
            }

            /** KISS is on; now the control service's answers, if we're after those. Packet works either way. */
            private void startControl(BluetoothGatt g) {
                if (!wantControl || ctlTx == null || ctlRx == null) {
                    ready.countDown();
                    return;
                }
                stage = "turning on the radio's answers";
                g.setCharacteristicNotification(ctlRx, true);
                BluetoothGattDescriptor d = ctlRx.getDescriptor(CCCD);
                if (d == null) {
                    ctlUp = true;
                    ready.countDown();
                    return;
                }
                byte[] v = (ctlRx.getProperties() & BluetoothGattCharacteristic.PROPERTY_INDICATE) != 0
                        ? BluetoothGattDescriptor.ENABLE_INDICATION_VALUE
                        : BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE;
                if (!turnOn(g, d, v)) controlFailed(g, -1);
            }

            private void controlFailed(BluetoothGatt g, int status) {
                RadioTune.log("the radio's answers: status " + status + ", try " + (ctlTries + 1));
                if (++ctlTries >= 4) {
                    // Some radios say no here and answer all the same. RadioTuner's first question shows which it is.
                    ctlUp = true;
                    ready.countDown();
                    return;
                }
                new Thread(() -> {
                    SystemClock.sleep(700);
                    if (failure == null) startControl(g);
                }, "PocketPacket-ble-retry").start();
            }

            @Override
            public void onDescriptorWrite(BluetoothGatt g, BluetoothGattDescriptor d, int status) {
                if (ctlRx != null && d.getCharacteristic() != null && CONTROL_RX.equals(d.getCharacteristic().getUuid())) {
                    if (status == BluetoothGatt.GATT_SUCCESS) {
                        ctlUp = true;
                        ready.countDown();
                    } else {
                        controlFailed(g, status);
                    }
                } else if (status == BluetoothGatt.GATT_SUCCESS) {
                    startControl(g);
                } else {
                    fail("BLE notifications refused (" + status + ")");
                }
            }

            @Override
            public void onCharacteristicChanged(BluetoothGatt g, BluetoothGattCharacteristic c, byte[] value) {
                heard(c, value);                                // Android 13+
            }

            @Override
            @SuppressWarnings("deprecation")
            public void onCharacteristicChanged(BluetoothGatt g, BluetoothGattCharacteristic c) {
                if (Build.VERSION.SDK_INT >= 33) return;          // handled above
                byte[] v = c.getValue();
                if (v != null) heard(c, v);
            }

            private void heard(BluetoothGattCharacteristic c, byte[] v) {
                if (ctlRx != null && CONTROL_RX.equals(c.getUuid())) ctlIn.offer(v.clone());
                else decoder.feed(v, 0, v.length);
            }

            @Override
            public void onCharacteristicWrite(BluetoothGatt g, BluetoothGattCharacteristic c, int status) {
                synchronized (Ble.this) {
                    writing = false;
                    if (current != null && current.done != null) current.done.countDown();
                    current = null;
                    writeNext();
                }
            }
        };

        /** Find the TNC's write and notify characteristics. */
        private boolean pick(BluetoothGatt g) {
            BluetoothGattService s = g.getService(KISS_SERVICE);
            if (s != null && s.getCharacteristic(KISS_TX) != null && s.getCharacteristic(KISS_RX) != null) {
                txChar = s.getCharacteristic(KISS_TX);
                rxChar = s.getCharacteristic(KISS_RX);
                kind = "BLE KISS";
                return true;
            }
            s = g.getService(NUS_SERVICE);
            if (s != null && s.getCharacteristic(NUS_RX) != null && s.getCharacteristic(NUS_TX) != null) {
                txChar = s.getCharacteristic(NUS_RX);
                rxChar = s.getCharacteristic(NUS_TX);
                kind = "BLE Nordic UART";
                return true;
            }
            for (BluetoothGattService sv : g.getServices()) {
                String u = sv.getUuid().toString().toLowerCase();
                // skip the standard Bluetooth services (generic access, device info, battery...)
                if (u.startsWith("0000180") || u.startsWith("0000181")) continue;
                if (CONTROL.equals(sv.getUuid())) continue;       // the UV-Pro's commands, not a serial port
                BluetoothGattCharacteristic w = null, n = null;
                for (BluetoothGattCharacteristic ch : sv.getCharacteristics()) {
                    int p = ch.getProperties();
                    if (w == null && (p & (BluetoothGattCharacteristic.PROPERTY_WRITE
                            | BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE)) != 0) w = ch;
                    if (n == null && (p & (BluetoothGattCharacteristic.PROPERTY_NOTIFY
                            | BluetoothGattCharacteristic.PROPERTY_INDICATE)) != 0) n = ch;
                }
                if (w != null && n != null) {
                    txChar = w;
                    rxChar = n;
                    kind = "BLE serial (auto-detected)";
                    return true;
                }
            }
            return false;
        }

        @Override
        synchronized void write(byte[] kissBytes) {
            if (!open) return;
            int chunk = Math.max(20, mtu - 3);
            for (int i = 0; i < kissBytes.length; i += chunk) {
                byte[] part = new byte[Math.min(chunk, kissBytes.length - i)];
                System.arraycopy(kissBytes, i, part, 0, part.length);
                queue.add(new Op(txChar, part, null));
            }
            writeNext();
        }

        /** One GATT write at a time; the next one starts when the last is acknowledged. */
        @SuppressWarnings("deprecation")
        private void writeNext() {
            if (!open) {
                queue.clear();
                return;
            }
            if (writing || queue.isEmpty() || gatt == null) return;
            Op op = queue.poll();
            byte[] part = op.data;
            BluetoothGattCharacteristic to = op.ch;
            boolean answered = op.done != null && (to.getProperties() & BluetoothGattCharacteristic.PROPERTY_WRITE) != 0;
            int type = !answered && (to.getProperties() & BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE) != 0
                    ? BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE
                    : BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT;
            boolean ok;
            if (Build.VERSION.SDK_INT >= 33) {
                ok = gatt.writeCharacteristic(to, part, type) == BluetoothGatt.GATT_SUCCESS;
            } else {
                to.setWriteType(type);
                to.setValue(part);
                ok = gatt.writeCharacteristic(to);
            }
            writing = ok;
            if (ok) current = op;
            if (!ok) {
                queue.addFirst(op);           // GATT busy: try again shortly
                new Thread(() -> {
                    try {
                        Thread.sleep(20);
                    } catch (InterruptedException ignored) {
                    }
                    synchronized (Ble.this) {
                        writeNext();
                    }
                }).start();
            }
        }

        @Override
        void close() {
            open = false;
            if (gatt != null) {
                try {
                    gatt.disconnect();
                    gatt.close();
                } catch (Exception ignored) {
                }
            }
        }
    }
}
