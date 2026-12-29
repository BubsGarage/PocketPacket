package com.bubsgarage.pocketpacket;

import android.annotation.SuppressLint;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothGatt;
import android.bluetooth.BluetoothGattCallback;
import android.bluetooth.BluetoothGattCharacteristic;
import android.bluetooth.BluetoothGattDescriptor;
import android.bluetooth.BluetoothGattService;
import android.bluetooth.BluetoothProfile;
import android.bluetooth.le.BluetoothLeScanner;
import android.bluetooth.le.ScanCallback;
import android.bluetooth.le.ScanResult;
import android.bluetooth.le.ScanSettings;
import android.content.Context;
import android.os.Build;
import android.util.Log;

import com.bubsgarage.pocketpacket.core.RadioTuner;

import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

/**
 * The UV-Pro's command link (BLE): read and set the frequency. One question at a time.
 * Either on the BLE connection that also carries KISS (the constructor with a host), or on one of its own, while the
 * KISS link steps aside. Only RadioTune opens it, after RadioHandoff has got the radio. Blocking: never on the main thread.
 *
 * Adapted from PocketRepeater's RadioLink.java (Bub's Garage, MIT), cut down to what tuning needs. The service
 * and message layout are documented by benlink (Kyle Husmann, Apache-2.0); none of its code is used.
 */
@SuppressLint("MissingPermission")      // the KISS link is already up, so the permission is there
final class RadioControl implements RadioTuner.Port {
    private static final String TAG = "PocketPacket";
    private static final UUID SERVICE = UUID.fromString("00001100-d102-11e1-9b23-00025b00a5a5");
    private static final UUID WRITE = UUID.fromString("00001101-d102-11e1-9b23-00025b00a5a5");
    private static final UUID INDICATE = UUID.fromString("00001102-d102-11e1-9b23-00025b00a5a5");
    private static final int WRITE_SETTINGS = 11, SET_REGION = 60;

    private final LinkedBlockingQueue<byte[]> inbox;
    private final BtTnc.Ble host;                      // null: a connection of our own
    private final boolean fresh;
    private volatile int onTries;                      // times we tried to turn the answers on
    private final CountDownLatch opened = new CountDownLatch(1);
    private volatile BluetoothGatt gatt;
    private volatile BluetoothGattCharacteristic out;
    private volatile CountDownLatch written;
    private volatile boolean ready;
    private volatile String failure;
    private volatile String stage = "connecting";      // how far it got, for the message
    private volatile long sizeAsked;                   // when the packet size was asked for
    private volatile boolean asked;                    // services asked for

    /** fresh: don't trust the services Android remembers for this radio. */
    RadioControl(boolean fresh) {
        this.fresh = fresh;
        host = null;
        inbox = new LinkedBlockingQueue<>();
    }

    /** Uses the control service on the connection KISS is on. */
    RadioControl(BtTnc.Ble host) {
        fresh = false;
        this.host = host;
        inbox = host.ctlIn;
    }

    /**
     * Looks for the radio in a BLE scan: by its address, or by name when it shows another address for BLE. Null when
     * it isn't there, or when there's more than one UV-Pro around and no telling which is ours.
     */
    static BluetoothDevice find(BluetoothAdapter a, String address, long ms) throws InterruptedException {
        final BluetoothLeScanner sc = a.getBluetoothLeScanner();
        if (sc == null) return null;
        final BluetoothDevice[] exact = {null};
        final java.util.Map<String, BluetoothDevice> named = new java.util.concurrent.ConcurrentHashMap<>();
        final CountDownLatch got = new CountDownLatch(1);
        ScanCallback cb = new ScanCallback() {
            @Override
            public void onScanResult(int type, ScanResult r) {
                BluetoothDevice d = r.getDevice();
                String n = r.getScanRecord() == null ? null : r.getScanRecord().getDeviceName();
                if (d.getAddress().equalsIgnoreCase(address)) {
                    exact[0] = d;
                    got.countDown();
                } else if (RadioTune.isUvPro(n)) {
                    named.put(d.getAddress(), d);
                }
            }
        };
        try {
            sc.startScan(null, new ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build(), cb);
        } catch (SecurityException | IllegalStateException e) {
            RadioTune.log("scan: " + e.getMessage());
            return null;                                       // not allowed to scan: the caller tries the address as it is
        }
        try {
            long end = System.currentTimeMillis() + ms, early = System.currentTimeMillis() + 2000;
            while (System.currentTimeMillis() < end) {
                if (got.await(200, TimeUnit.MILLISECONDS)) return exact[0];
                if (System.currentTimeMillis() > early && !named.isEmpty()) break;
            }
        } finally {
            try {
                sc.stopScan(cb);
            } catch (Exception ignored) {
            }
        }
        RadioTune.log("scan: not at its address; " + named.size() + " UV-Pro by name");
        return named.size() == 1 ? named.values().iterator().next() : null;
    }

    /** Null when connected, or why not. */
    String open(Context c, BluetoothDevice d, int seconds) throws InterruptedException {
        try {
            gatt = d.connectGatt(c.getApplicationContext(), false, cb, BluetoothDevice.TRANSPORT_LE);
        } catch (SecurityException e) {
            return "PocketPacket needs Bluetooth permission";
        }
        if (gatt == null) return "Bluetooth didn't start the connection";
        long end = System.currentTimeMillis() + seconds * 1000L;
        while (System.currentTimeMillis() < end && !opened.await(500, TimeUnit.MILLISECONDS)) {
            // Some phones never answer the packet size request: carry on without it. Not sooner than this: asking for
            // the services while the packet size is still being agreed on makes the next step fail (status 133).
            BluetoothGatt g = gatt;
            if (g != null && sizeAsked > 0 && System.currentTimeMillis() - sizeAsked > 5000) services(g);
        }
        if (!ready) {
            String why = failure != null ? failure : "the radio didn't answer in time (" + stage + ")";
            RadioTune.log("tuning link: " + why);
            close();
            return why;
        }
        return null;
    }

    void close() {
        if (host != null) return;                      // KISS is still using it
        ready = false;
        BluetoothGatt g = gatt;
        gatt = null;
        if (g == null) return;
        try {
            g.disconnect();
            g.close();
        } catch (Exception ignored) {
        }
    }

    private synchronized void services(BluetoothGatt g) {
        if (asked) return;
        asked = true;
        stage = "reading its services";
        if (fresh) BtTnc.forgetServices(g);
        g.discoverServices();
    }

    private void fail(String why) {
        if (failure == null) failure = why;
        opened.countDown();
    }

    // ================================================================ RadioTuner.Port

    @Override
    public boolean up() {
        return host != null ? host.controlUp() : ready;
    }

    @Override
    public void sleep(long ms) throws InterruptedException {
        Thread.sleep(ms);
    }

    @Override
    public byte[] ask(int command, byte[] body) throws InterruptedException {
        byte[] msg = RadioTuner.message(command, body);
        if (command == SET_REGION) {                  // never answered: RadioTuner watches the status instead
            RadioTune.log("> group " + body[0]);
            if (up()) send(msg);
            return null;
        }
        // some firmware never answers a settings write, and RadioTuner reads it back anyway
        int tries = command == WRITE_SETTINGS ? 1 : 2;
        for (int t = 0; t < tries && up(); t++) {
            inbox.clear();
            if (!send(msg)) continue;
            long end = System.currentTimeMillis() + (command == WRITE_SETTINGS ? 800 : 1500);
            while (true) {
                long left = end - System.currentTimeMillis();
                byte[] m = left <= 0 ? null : inbox.poll(left, TimeUnit.MILLISECONDS);
                if (m == null) break;
                if (RadioTuner.replyTo(m) == command) return java.util.Arrays.copyOfRange(m, 4, m.length);
            }
            RadioTune.log("no answer to command " + command + (t + 1 < tries ? ", asking again" : ""));
        }
        return null;
    }

    @SuppressWarnings("deprecation")
    private boolean send(byte[] msg) throws InterruptedException {
        if (host != null) return host.writeControl(msg);
        for (int tries = 0; tries < 20; tries++) {
            BluetoothGatt g = gatt;
            BluetoothGattCharacteristic ch = out;
            if (g == null || ch == null) return false;
            int type = (ch.getProperties() & BluetoothGattCharacteristic.PROPERTY_WRITE) != 0
                    ? BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT : BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE;
            CountDownLatch w = new CountDownLatch(1);
            written = w;
            boolean started;
            if (Build.VERSION.SDK_INT >= 33) {
                started = g.writeCharacteristic(ch, msg, type) == BluetoothGatt.GATT_SUCCESS;
            } else {
                ch.setWriteType(type);
                ch.setValue(msg);
                started = g.writeCharacteristic(ch);
            }
            if (started) {
                w.await(1500, TimeUnit.MILLISECONDS);
                return true;
            }
            Thread.sleep(50);        // Bluetooth is busy: try again
        }
        return false;
    }

    // ================================================================ Bluetooth

    private final BluetoothGattCallback cb = new BluetoothGattCallback() {
        @Override
        public void onConnectionStateChange(BluetoothGatt g, int status, int state) {
            if (state == BluetoothProfile.STATE_CONNECTED) {
                RadioTune.log("tuning link: connected");
                stage = "agreeing on packet size";
                sizeAsked = System.currentTimeMillis();
                if (!g.requestMtu(247)) services(g);
            } else if (state == BluetoothProfile.STATE_DISCONNECTED) {
                ready = false;
                fail("the tuning link closed while " + stage + " (status " + status + ")");
                try {
                    g.close();
                } catch (Exception ignored) {
                }
                if (g == gatt) gatt = null;
            }
        }

        @Override
        public void onMtuChanged(BluetoothGatt g, int mtu, int status) {
            services(g);
        }

        @Override
        @SuppressWarnings("deprecation")
        public void onServicesDiscovered(BluetoothGatt g, int status) {
            StringBuilder all = new StringBuilder("services (status " + status + "):");
            for (BluetoothGattService x : g.getServices()) all.append(' ').append(x.getUuid().toString(), 0, 8);
            RadioTune.log(all.toString());
            BluetoothGattService s = g.getService(SERVICE);
            BluetoothGattCharacteristic in = s == null ? null : s.getCharacteristic(INDICATE);
            out = s == null ? null : s.getCharacteristic(WRITE);
            if (in == null || out == null) {
                fail("this radio can't be tuned over Bluetooth");
                return;
            }
            turnOn(g, in);
        }

        @SuppressWarnings("deprecation")
        private void turnOn(BluetoothGatt g, BluetoothGattCharacteristic in) {
            stage = "turning on its answers";
            g.setCharacteristicNotification(in, true);
            BluetoothGattDescriptor d = in.getDescriptor(BtTnc.CCCD);
            if (d == null) {
                ready = true;
                opened.countDown();
                return;
            }
            byte[] v = (in.getProperties() & BluetoothGattCharacteristic.PROPERTY_INDICATE) != 0
                    ? BluetoothGattDescriptor.ENABLE_INDICATION_VALUE : BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE;
            boolean ok;
            if (Build.VERSION.SDK_INT >= 33) {
                ok = g.writeDescriptor(d, v) == BluetoothGatt.GATT_SUCCESS;
            } else {
                d.setValue(v);
                ok = g.writeDescriptor(d);
            }
            if (!ok) notOn(g, in, -1);
        }

        /** The radio said no: again after a moment, and in the end carry on without. */
        private void notOn(BluetoothGatt g, BluetoothGattCharacteristic in, int status) {
            int bond = BluetoothDevice.BOND_NONE;
            try {
                bond = g.getDevice().getBondState();
            } catch (SecurityException ignored) {
            }
            RadioTune.log("the radio's answers: status " + status + ", try " + (onTries + 1) + ", "
                    + (bond == BluetoothDevice.BOND_BONDED ? "paired" : bond == BluetoothDevice.BOND_BONDING ? "pairing" : "not paired"));
            if (++onTries >= 4) {
                // Some radios say no here and answer all the same. The first question shows which it is.
                ready = true;
                opened.countDown();
                return;
            }
            new Thread(() -> {
                try {
                    Thread.sleep(700);
                } catch (InterruptedException e) {
                    return;
                }
                if (gatt == g && failure == null) turnOn(g, in);
            }, "PocketPacket-ctl-retry").start();
        }

        @Override
        public void onDescriptorWrite(BluetoothGatt g, BluetoothGattDescriptor d, int status) {
            if (status == BluetoothGatt.GATT_SUCCESS) {
                ready = true;
                opened.countDown();
            } else {
                notOn(g, d.getCharacteristic(), status);
            }
        }

        @Override
        public void onCharacteristicWrite(BluetoothGatt g, BluetoothGattCharacteristic c, int status) {
            if (status != BluetoothGatt.GATT_SUCCESS) Log.w(TAG, "radio control write status " + status);
            CountDownLatch w = written;
            if (w != null) w.countDown();
        }

        @Override
        public void onCharacteristicChanged(BluetoothGatt g, BluetoothGattCharacteristic c, byte[] value) {
            if (INDICATE.equals(c.getUuid())) inbox.offer(value.clone());
        }

        @Override
        @SuppressWarnings("deprecation")
        public void onCharacteristicChanged(BluetoothGatt g, BluetoothGattCharacteristic c) {
            if (Build.VERSION.SDK_INT >= 33) return;        // the one above has it
            byte[] v = c.getValue();
            if (v != null && INDICATE.equals(c.getUuid())) inbox.offer(v.clone());
        }
    };
}
