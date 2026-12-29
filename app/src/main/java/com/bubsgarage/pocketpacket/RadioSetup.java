package com.bubsgarage.pocketpacket;

import android.Manifest;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.location.Location;
import android.os.Build;
import android.telephony.TelephonyManager;

import com.bubsgarage.pocketpacket.core.AprsRegions;
import com.bubsgarage.pocketpacket.core.GatewayList;

import java.util.Locale;

/** Loads the saved settings into the radio engine. Used by the screens and by PocketCommander's buttons. */
final class RadioSetup {
    private RadioSetup() {
    }

    static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences(MainActivity.PREFS, Context.MODE_PRIVATE);
    }

    static boolean btLink(SharedPreferences p) {
        return "bt".equals(p.getString(MainActivity.KEY_LINK, "digirig"));
    }

    static boolean aprsMode(SharedPreferences p) {
        return "aprs".equals(p.getString(MainActivity.KEY_MODE, "packet"));
    }

    static String termCall(SharedPreferences p) {
        String t = p.getString(MainActivity.KEY_TERMCALL, "");
        if (!t.isEmpty()) return t;
        String c = p.getString(MainActivity.KEY_CALL, "");
        if (c.isEmpty()) return "";
        int dash = c.indexOf('-');
        return (dash > 0 ? c.substring(0, dash) : c) + "-7";
    }

    static String aprsCall(SharedPreferences p) {
        String c = p.getString(MainActivity.KEY_ACALL, "");
        return c.isEmpty() ? termCall(p) : c;
    }

    static void applyRadio(Context c) {
        SharedPreferences p = prefs(c);
        PacketMonitor m = PacketMonitor.get();
        m.configure(c, p.getInt(MainActivity.KEY_TXDELAY, 300), p.getInt(MainActivity.KEY_TXTAIL, 40),
                p.getInt(MainActivity.KEY_TXLEVEL, 50), !"vox".equals(p.getString(MainActivity.KEY_PTT, "rts")),
                p.getString(MainActivity.KEY_RXSRC, "raw"));
        m.configureLink(btLink(p), p.getString(MainActivity.KEY_BTADDR, ""), p.getString(MainActivity.KEY_BTNAME, ""),
                p.getBoolean(MainActivity.KEY_BTLE, false));
    }

    static final String KEY_HOLD = "widgetHold";

    /** Hold back automatic beacons until the radio is on the right frequency. Saved, so it outlives the app. */
    static void hold(Context c, boolean on) {
        PacketMonitor.get().aprs.hold = on;
        prefs(c).edit().putBoolean(KEY_HOLD, on).apply();
    }

    /** Main thread. */
    static void applyAprs(Context c) {
        SharedPreferences p = prefs(c);
        AprsEngine a = PacketMonitor.get().aprs;
        a.enabled = aprsMode(p);
        a.hold = p.getBoolean(KEY_HOLD, false);
        a.setCall(aprsCall(p));
        // the first time, start somewhere past the numbers older versions used every time (1, 2, 3 ...)
        int id = p.getInt(MainActivity.KEY_AMSGID, 0);
        a.messenger.startIdAt(id > 0 ? id : 100 + new java.util.Random().nextInt(900));
        String path = p.getString(MainActivity.KEY_APATH, MainActivity.DEFAULT_PATH).trim().toUpperCase(Locale.US);
        a.path = path.isEmpty() ? new String[0] : path.split("\\s*,\\s*");
        String sym = p.getString(MainActivity.KEY_ASYM, "/[");
        if (sym.length() != 2) sym = "/[";
        a.symTable = sym.charAt(0);
        a.symCode = sym.charAt(1);
        a.comment = p.getString(MainActivity.KEY_ACOMMENT, "PocketPacket");
        a.rate = p.getString(MainActivity.KEY_ARATE, "smart");
        double[] f = MainActivity.parseLatLon(p.getString(MainActivity.KEY_AFIXED, ""));
        a.fixedLat = f == null ? Double.NaN : f[0];
        a.fixedLon = f == null ? Double.NaN : f[1];
        a.tak = p.getBoolean(MainActivity.KEY_ATAK, true);
        a.updateGps(c, PacketMonitor.get().isRunning());
    }

    /** Why the radio can't start without opening the app, or null. */
    static String cantStart(Context c) {
        SharedPreferences p = prefs(c);
        if (btLink(p)) {
            if (p.getString(MainActivity.KEY_BTADDR, "").isEmpty()) return "Pick your radio in PocketPacket first";
            if (Build.VERSION.SDK_INT >= 31
                    && c.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED)
                return "Needs Bluetooth permission. Open PocketPacket";
        } else {
            if (c.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED)
                return "Needs audio permission. Open PocketPacket";
            // the app itself falls back to the phone's own mic; from a widget that would only confuse
            if (PacketMonitor.findUsbInput(c) == null) return "No DigiRig plugged in";
        }
        return null;
    }

    /** The APRS frequency here, in the same order the app uses: set by hand, network country, position, last country. */
    static String aprsMhz(Context c) {
        SharedPreferences p = prefs(c);
        long hz = p.getLong(MainActivity.KEY_AFREQ, 0);
        if (hz <= 0) {
            TelephonyManager tm = (TelephonyManager) c.getSystemService(Context.TELEPHONY_SERVICE);
            String cc = tm == null ? "" : tm.getNetworkCountryIso();
            if (AprsRegions.isCountry(cc)) hz = AprsRegions.forCountry(cc.trim().toUpperCase(Locale.US));
        }
        if (hz <= 0) {
            Location l = PacketMonitor.get().aprs.position();
            if (l != null) hz = AprsRegions.forPosition(l.getLatitude(), l.getLongitude());
        }
        if (hz <= 0) {
            String cc = p.getString(MainActivity.KEY_COUNTRY, "");
            if (cc.isEmpty()) cc = Locale.getDefault().getCountry();
            hz = AprsRegions.forCountry(AprsRegions.isCountry(cc) ? cc : "US");
        }
        return GatewayList.mhz(hz);
    }
}
