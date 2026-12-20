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
 * Push-to-talk over USB, with no library:
 * - DigiRig: its Silicon Labs CP2102 serial chip, on the RTS line (as Direwolf keys a DigiRig),
 *   with two CP210x vendor requests.
 * - AIOC (All-In-One Cable): its USB serial port, DTR on and RTS off (the AIOC's PTT rule),
 *   with the standard CDC-ACM SET_CONTROL_LINE_STATE request.
 */
final class UsbPtt {
    static final String ACTION_PERMISSION = "com.bubsgarage.pocketpacket.USB_PERMISSION";
    private static final int VID_SILABS = 0x10C4;
    private static final int VID_AIOC = 0x1209, PID_AIOC = 0x7388;     // pid.codes, skuep AIOC

    // CDC-ACM (AIOC): class request to the communication interface
    private static final int CDC_REQTYPE = 0x21;
    private static final int SET_CONTROL_LINE_STATE = 0x22;
    private static final int CDC_DTR = 0x01;

    // CP210x vendor requests (host to interface)
    private static final int REQTYPE = 0x41;
    private static final int IFC_ENABLE = 0x00;
    private static final int SET_MHS = 0x07;
    private static final int DTR_MASK = 0x0100, RTS_MASK = 0x0200, RTS_ON = 0x0002;

    private UsbDeviceConnection conn;
    private UsbInterface intf;
    private boolean aioc;
    private boolean keyed;

    static boolean isAioc(UsbDevice d) {
        return d != null && d.getVendorId() == VID_AIOC && d.getProductId() == PID_AIOC;
    }

    /** The DigiRig's serial chip or an AIOC, or null if neither is plugged in. */
    static UsbDevice find(Context c) {
        UsbManager um = (UsbManager) c.getSystemService(Context.USB_SERVICE);
        if (um == null) return null;
        UsbDevice found = null;
        for (UsbDevice d : um.getDeviceList().values()) {
            if (d.getVendorId() == VID_SILABS) return d;
            if (isAioc(d)) found = d;
        }
        return found;
    }

    /** "DigiRig", "AIOC" or "" (nothing plugged in). */
    static String kind(Context c) {
        UsbDevice d = find(c);
        return d == null ? "" : isAioc(d) ? "AIOC" : "DigiRig";
    }

    /** The AIOC's CDC communication interface (class 2, subclass 2). */
    private static UsbInterface cdcInterface(UsbDevice d) {
        for (int i = 0; i < d.getInterfaceCount(); i++) {
            UsbInterface in = d.getInterface(i);
            if (in.getInterfaceClass() == 2 && in.getInterfaceSubclass() == 2) return in;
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
        if (d == null || um == null) return "USB PTT (DigiRig or AIOC) not found. Is the USB cable plugged in?";
        boolean isA = isAioc(d);
        String name = isA ? "AIOC" : "DigiRig";
        if (!um.hasPermission(d)) return "PocketPacket needs USB access to the " + name + " for PTT";
        UsbInterface in = isA ? cdcInterface(d) : d.getInterface(0);
        if (in == null) return "The AIOC's serial port wasn't found (update its firmware?)";
        UsbDeviceConnection cn = um.openDevice(d);
        if (cn == null) return "Couldn't open the " + name + "'s serial port";
        if (!cn.claimInterface(in, true)) {
            cn.close();
            return "The " + name + "'s serial port is in use by another app";
        }
        conn = cn;
        intf = in;
        aioc = isA;
        if (!aioc) conn.controlTransfer(REQTYPE, IFC_ENABLE, 0x0001, intf.getId(), null, 0, 1000);
        set(false);
        return null;
    }

    synchronized boolean isOpen() {
        return conn != null;
    }

    /** Key (true) or unkey (false) the radio. DigiRig: RTS, DTR held off. AIOC: DTR, RTS held off. */
    synchronized boolean set(boolean on) {
        if (conn == null) return false;
        int r;
        if (aioc) {
            r = conn.controlTransfer(CDC_REQTYPE, SET_CONTROL_LINE_STATE, on ? CDC_DTR : 0, intf.getId(), null, 0, 500);
        } else {
            int value = DTR_MASK | RTS_MASK | (on ? RTS_ON : 0);
            r = conn.controlTransfer(REQTYPE, SET_MHS, value, intf.getId(), null, 0, 500);
        }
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
        aioc = false;
        keyed = false;
    }
}
