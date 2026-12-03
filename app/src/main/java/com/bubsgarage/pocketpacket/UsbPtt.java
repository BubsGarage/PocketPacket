package com.bubsgarage.pocketpacket;

import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.hardware.usb.UsbDevice;
import android.hardware.usb.UsbDeviceConnection;
import android.hardware.usb.UsbInterface;
import android.hardware.usb.UsbManager;
import android.os.Build;

/**
 * Push-to-talk through the DigiRig's USB serial chip (Silicon Labs CP2102), on the
 * RTS line, the same way Direwolf keys a DigiRig on a computer. No library: two
 * CP210x vendor requests over Android's USB host API.
 */
final class UsbPtt {
    static final String ACTION_PERMISSION = "com.bubsgarage.pocketpacket.USB_PERMISSION";
    private static final int VID_SILABS = 0x10C4;

    // CP210x vendor requests (host to interface)
    private static final int REQTYPE = 0x41;
    private static final int IFC_ENABLE = 0x00;
    private static final int SET_MHS = 0x07;
    private static final int DTR_MASK = 0x0100, RTS_MASK = 0x0200, RTS_ON = 0x0002;

    private UsbDeviceConnection conn;
    private UsbInterface intf;
    private boolean keyed;

    /** The DigiRig's serial chip, or null if it isn't plugged in. */
    static UsbDevice find(Context c) {
        UsbManager um = (UsbManager) c.getSystemService(Context.USB_SERVICE);
        if (um == null) return null;
        for (UsbDevice d : um.getDeviceList().values()) {
            if (d.getVendorId() == VID_SILABS) return d;
        }
        return null;
    }

    static boolean hasPermission(Context c) {
        UsbDevice d = find(c);
        UsbManager um = (UsbManager) c.getSystemService(Context.USB_SERVICE);
        return d != null && um != null && um.hasPermission(d);
    }

    /** Ask Android for access to the DigiRig's serial chip (shows a dialog). */
    static void requestPermission(Context c) {
        UsbDevice d = find(c);
        UsbManager um = (UsbManager) c.getSystemService(Context.USB_SERVICE);
        if (d == null || um == null || um.hasPermission(d)) return;
        int flags = Build.VERSION.SDK_INT >= 31 ? PendingIntent.FLAG_MUTABLE : 0;
        Intent i = new Intent(ACTION_PERMISSION).setPackage(c.getPackageName());
        um.requestPermission(d, PendingIntent.getBroadcast(c, 0, i, flags));
    }

    /** Opens the serial chip with RTS (PTT) off. Returns an error message, or null when ready. */
    synchronized String open(Context c) {
        if (conn != null) return null;
        UsbDevice d = find(c);
        UsbManager um = (UsbManager) c.getSystemService(Context.USB_SERVICE);
        if (d == null || um == null) return "DigiRig serial (PTT) not found. Is the USB cable plugged in?";
        if (!um.hasPermission(d)) return "PocketPacket needs USB access to the DigiRig for PTT";
        UsbDeviceConnection cn = um.openDevice(d);
        if (cn == null) return "Couldn't open the DigiRig's serial port";
        UsbInterface in = d.getInterface(0);
        if (!cn.claimInterface(in, true)) {
            cn.close();
            return "The DigiRig's serial port is in use by another app";
        }
        conn = cn;
        intf = in;
        conn.controlTransfer(REQTYPE, IFC_ENABLE, 0x0001, intf.getId(), null, 0, 1000);
        set(false);
        return null;
    }

    synchronized boolean isOpen() {
        return conn != null;
    }

    /** Key (true) or unkey (false) the radio. DTR is held off. */
    synchronized boolean set(boolean on) {
        if (conn == null) return false;
        int value = DTR_MASK | RTS_MASK | (on ? RTS_ON : 0);
        int r = conn.controlTransfer(REQTYPE, SET_MHS, value, intf.getId(), null, 0, 500);
        keyed = on && r >= 0;
        return r >= 0;
    }

    synchronized boolean keyed() {
        return keyed;
    }

    synchronized void close() {
        if (conn == null) return;
        try {
            set(false);
            conn.releaseInterface(intf);
        } catch (Exception ignored) {
        }
        conn.close();
        conn = null;
        intf = null;
        keyed = false;
    }
}
