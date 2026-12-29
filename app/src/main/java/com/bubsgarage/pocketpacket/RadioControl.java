package com.bubsgarage.pocketpacket;

import android.annotation.SuppressLint;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothGatt;
import android.bluetooth.BluetoothGattCallback;
import android.bluetooth.BluetoothGattCharacteristic;
import android.bluetooth.BluetoothGattDescriptor;
import android.bluetooth.BluetoothGattService;
import android.bluetooth.BluetoothProfile;
import android.content.Context;
import android.os.Build;
import android.util.Log;

import com.bubsgarage.pocketpacket.core.RadioTuner;

import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

/**
 * The UV-Pro's command link (BLE), next to the KISS one: read and set the frequency. One question at a time.
 * Only RadioTune opens it, after RadioHandoff has got the radio. Blocking: never on the main thread.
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
    private static final int WRITE_SETTINGS = 11;

    private final LinkedBlockingQueue<byte[]> inbox = new LinkedBlockingQueue<>();
    private final CountDownLatch opened = new CountDownLatch(1);
    private volatile BluetoothGatt gatt;
    private volatile BluetoothGattCharacteristic out;
    private volatile CountDownLatch written;
    private volatile boolean ready;
    private volatile String failure = "the radio didn't answer in time";

    /** Null when connected, or why not. */
    String open(Context c, BluetoothDevice d) throws InterruptedException {
        try {
            gatt = d.connectGatt(c.getApplicationContext(), false, cb, BluetoothDevice.TRANSPORT_LE);
        } catch (SecurityException e) {
            return "PocketPacket needs Bluetooth permission";
        }
        if (gatt == null) return "Bluetooth didn't start the connection";
        opened.await(12, TimeUnit.SECONDS);
        if (!ready) {
            close();
            return failure;
        }
        return null;
    }

    void close() {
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

    private void fail(String why) {
        failure = why;
        opened.countDown();
    }

    // ================================================================ RadioTuner.Port

    @Override
    public boolean up() {
        return ready;
    }

    @Override
    public void sleep(long ms) throws InterruptedException {
        Thread.sleep(ms);
    }

    @Override
    public byte[] ask(int command, byte[] body) throws InterruptedException {
        byte[] msg = RadioTuner.message(command, body);
        // some firmware never answers a settings write, and RadioTuner reads it back anyway
        int tries = command == WRITE_SETTINGS ? 1 : 2;
        for (int t = 0; t < tries && ready; t++) {
            inbox.clear();
            if (!send(msg)) continue;
            long end = System.currentTimeMillis() + (command == WRITE_SETTINGS ? 800 : 1500);
            while (true) {
                long left = end - System.currentTimeMillis();
                byte[] m = left <= 0 ? null : inbox.poll(left, TimeUnit.MILLISECONDS);
                if (m == null) break;
                if (RadioTuner.replyTo(m) == command) return java.util.Arrays.copyOfRange(m, 4, m.length);
            }
        }
        return null;
    }

    @SuppressWarnings("deprecation")
    private boolean send(byte[] msg) throws InterruptedException {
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
                if (!g.requestMtu(247)) g.discoverServices();
            } else if (state == BluetoothProfile.STATE_DISCONNECTED) {
                ready = false;
                fail("the control link closed (status " + status + ")");
                try {
                    g.close();
                } catch (Exception ignored) {
                }
                if (g == gatt) gatt = null;
            }
        }

        @Override
        public void onMtuChanged(BluetoothGatt g, int mtu, int status) {
            g.discoverServices();
        }

        @Override
        @SuppressWarnings("deprecation")
        public void onServicesDiscovered(BluetoothGatt g, int status) {
            BluetoothGattService s = g.getService(SERVICE);
            BluetoothGattCharacteristic in = s == null ? null : s.getCharacteristic(INDICATE);
            out = s == null ? null : s.getCharacteristic(WRITE);
            if (in == null || out == null) {
                fail("this radio can't be tuned over Bluetooth");
                return;
            }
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
            if (!ok) fail("couldn't turn on the radio's answers");
        }

        @Override
        public void onDescriptorWrite(BluetoothGatt g, BluetoothGattDescriptor d, int status) {
            if (status == BluetoothGatt.GATT_SUCCESS) {
                ready = true;
                opened.countDown();
            } else {
                fail("couldn't turn on the radio's answers (status " + status + ")");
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
