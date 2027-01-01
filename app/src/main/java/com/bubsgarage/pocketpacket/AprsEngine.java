package com.bubsgarage.pocketpacket;

import android.Manifest;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;

import com.bubsgarage.pocketpacket.core.Aprs;
import com.bubsgarage.pocketpacket.core.AprsLink;
import com.bubsgarage.pocketpacket.core.AprsMessenger;
import com.bubsgarage.pocketpacket.core.AprsStations;
import com.bubsgarage.pocketpacket.core.Ax25Frame;
import com.bubsgarage.pocketpacket.core.SmartBeacon;

import java.util.Locale;

/**
 * APRS mode: decodes what the monitor hears into stations and messages, sends position
 * beacons from the phone's GPS (or a fixed spot), and passes every position on to other apps
 * (APRS2TAK) the way APRSdroid does.
 */
public final class AprsEngine {
    /** Broadcast actions, same extras as APRSdroid's POSITION / SERVICE_STARTED. */
    public static final String ACTION_POSITION = "com.bubsgarage.pocketpacket.POSITION";
    public static final String ACTION_STARTED = "com.bubsgarage.pocketpacket.SERVICE_STARTED";
    public static final String ACTION_STOPPED = "com.bubsgarage.pocketpacket.SERVICE_STOPPED";
    public static final String EXTRA_CHAT = "aprsChat";

    private static final String MSG_CHANNEL = "aprs_msg";

    interface Radio {
        /** Send an APRS UI frame; returns an error or null. */
        String sendUi(String from, String[] path, String info);
        boolean running();
        void changed();
        void notice(String text, boolean bad);
    }

    // settings (set from the activity)
    volatile boolean enabled;
    volatile String call = "";
    volatile String[] path = {"WIDE1-1", "WIDE2-1"};
    volatile char symTable = '/', symCode = '[';
    volatile String comment = "";
    volatile String rate = "smart";       // "off", "smart", or minutes
    volatile double fixedLat = Double.NaN, fixedLon = Double.NaN;
    volatile boolean tak = true;
    /** The mode was switched from the widget and the radio may still be on the other frequency: send nothing on our own. */
    volatile boolean hold;

    final AprsStations stations = new AprsStations();
    final AprsMessenger messenger;
    /** Winlink email through WLNK-1. */
    final AprsLink winlink;
    private int savedId;
    private final SmartBeacon smart = new SmartBeacon();
    private final Radio radio;
    private final Handler main = new Handler(Looper.getMainLooper());
    private Context ctx;

    private volatile Location gps;
    private volatile long gpsAt;           // elapsedRealtime of the last fix
    private LocationManager lm;
    private boolean gpsOn;
    private volatile long lastBeaconAt;    // elapsedRealtime, 0 = never
    private volatile int lastBeaconCourse = -1;
    private volatile String lastBeaconText = "";
    private volatile int beacons;
    private volatile int heard;

    AprsEngine(Radio radio) {
        this.radio = radio;
        messenger = new AprsMessenger(new AprsMessenger.Io() {
            @Override
            public void send(String info) {
                String err = radio.sendUi(call, path, info);
                if (err != null) radio.notice("APRS message not sent: " + err, true);
            }

            @Override
            public long now() {
                return SystemClock.elapsedRealtime();
            }

            @Override
            public void changed() {
                radio.changed();
            }
        });
        winlink = new AprsLink(messenger, new AprsLink.Io() {
            @Override
            public long now() {
                return SystemClock.elapsedRealtime();
            }

            @Override
            public void sent(String mid) {
                if (ctx != null) WinlinkEngine.get(ctx).mailbox.sent(mid);
                radio.notice("Winlink confirmed your email", false);
            }

            @Override
            public void changed() {
                saveNextId();
                radio.changed();
            }
        });
    }

    /** The next message number, kept for the next time the app starts (the mail sends its packets without the screen). */
    private void saveNextId() {
        int id = messenger.nextId();
        if (ctx == null || id == savedId) return;
        savedId = id;
        ctx.getSharedPreferences(MainActivity.PREFS, Context.MODE_PRIVATE).edit().putInt(MainActivity.KEY_AMSGID, id).apply();
    }

    void setCall(String c) {
        call = c == null ? "" : c.trim().toUpperCase(Locale.US);
        messenger.setMyCall(call);
    }

    // ================================================================ receive

    /** Every frame the monitor hears (not our own). */
    void onFrame(Ax25Frame f) {
        if (!enabled || f == null) return;
        Aprs.Report r = Aprs.parse(f);
        if (r == null) return;
        heard++;
        boolean own = r.source.equalsIgnoreCase(call) && r.type != Aprs.Type.OBJECT && r.type != Aprs.Type.ITEM;
        if (!own) stations.update(r, System.currentTimeMillis());
        if (messenger.onReport(r)) {
            // Winlink's side of a mail exchange goes on its own screen, not in a notification for each line
            if (winlink.busy() && r.source.equalsIgnoreCase(AprsLink.GATEWAY)) messenger.markRead(AprsLink.GATEWAY);
            else notifyMessage(r);
        }
        if (r.hasPos && !own) broadcast(r);
        radio.changed();
    }

    // ================================================================ beacons

    /** Called about every 50 ms from the radio thread. */
    void tick() {
        if (!enabled || hold) return;
        messenger.tick();
        winlink.tick();
        if ("off".equals(rate) || call.isEmpty()) return;
        Location l = position();
        if (l == null) return;
        long now = SystemClock.elapsedRealtime();
        long since = lastBeaconAt == 0 ? Long.MAX_VALUE / 2000 : (now - lastBeaconAt) / 1000;
        boolean due;
        if ("smart".equals(rate) && !hasFixed()) {
            double mph = l.hasSpeed() ? l.getSpeed() * 2.23694 : 0;
            int course = l.hasBearing() ? Math.round(l.getBearing()) % 360 : -1;
            due = smart.due(since, mph, lastBeaconCourse, course);
        } else {
            int min = "smart".equals(rate) ? 30 : parseInt(rate, 10);
            due = since >= min * 60L;
        }
        if (due) {
            String err = beacon(false);
            if (err != null && !err.equals(lastAutoError)) radio.notice("Beacon not sent: " + err, true);
            lastAutoError = err;
        }
    }

    private volatile String lastAutoError;

    /** Send a position beacon now. Returns an error or null. */
    String beacon(boolean manual) {
        if (call.isEmpty()) return "Set the APRS call first (APRS 7)";
        if (!radio.running()) return "Start the monitor first";
        Location l = position();
        if (l == null) return hasFixed() ? "Fixed position isn't valid" : "No GPS fix yet. Go outside or set a fixed position";
        long now = SystemClock.elapsedRealtime();
        if (manual && lastBeaconAt != 0 && now - lastBeaconAt < 10_000) return "Just sent one. Wait a few seconds";
        boolean moving = !hasFixed() && l.hasSpeed() && l.getSpeed() > 1.0;
        int course = moving && l.hasBearing() ? Math.round(l.getBearing()) % 360 : -1;
        int kn = moving ? (int) Math.round(l.getSpeed() * 1.94384) : -1;
        int alt = !hasFixed() && l.hasAltitude() ? (int) Math.round(l.getAltitude() * 3.28084) : Integer.MIN_VALUE;
        String info = Aprs.positionInfo(l.getLatitude(), l.getLongitude(), symTable, symCode,
                course, kn, alt, comment);
        lastBeaconAt = now;                       // even on error, so a broken radio doesn't retry every 50 ms
        String err = radio.sendUi(call, path, info);
        if (err != null) return err;
        lastBeaconCourse = course;
        lastBeaconText = info;
        beacons++;
        // tell APRS2TAK where we are (it hides our own call but uses it for its test marker)
        Aprs.Report me = Aprs.parseTnc2(call + ">" + Aprs.TOCALL + (path.length > 0 ? "," + String.join(",", path) : "")
                + ":" + info);
        if (me != null) broadcast(me);
        radio.changed();
        return null;
    }

    private boolean hasFixed() {
        return !Double.isNaN(fixedLat) && !Double.isNaN(fixedLon);
    }

    /** Fixed spot if set, else the latest GPS fix if it's under 2 minutes old. */
    Location position() {
        if (hasFixed()) {
            Location l = new Location("fixed");
            l.setLatitude(fixedLat);
            l.setLongitude(fixedLon);
            l.setTime(System.currentTimeMillis());
            return l;
        }
        Location g = gps;
        if (g == null || SystemClock.elapsedRealtime() - gpsAt > 120_000) return null;
        return g;
    }

    String gpsState() {
        if (hasFixed()) return "fixed";
        if (!gpsOn) return enabled ? "off" : "n/a";
        Location g = gps;
        if (g == null) return "searching";
        long age = (SystemClock.elapsedRealtime() - gpsAt) / 1000;
        if (age > 120) return "lost (" + age / 60 + " min)";
        return g.hasAccuracy() ? "±" + Math.round(g.getAccuracy() * 3.28084) + " ft" : "fix";
    }

    long lastBeaconAgo() {
        return lastBeaconAt == 0 ? -1 : (SystemClock.elapsedRealtime() - lastBeaconAt) / 1000;
    }

    String lastBeacon() {
        return lastBeaconText;
    }

    int beacons() {
        return beacons;
    }

    int heard() {
        return heard;
    }

    // ================================================================ GPS

    private final LocationListener gpsListener = new LocationListener() {
        @Override
        public void onLocationChanged(Location l) {
            // Several sources report (fused, GPS, network). A rough network fix doesn't replace a better one
            // that is still fresh (under 15 s old).
            Location g = gps;
            if (g != null && SystemClock.elapsedRealtime() - gpsAt < 15_000 && g.hasAccuracy()
                    && (!l.hasAccuracy() || l.getAccuracy() > g.getAccuracy())) return;
            gps = l;
            gpsAt = SystemClock.elapsedRealtime();
        }

        @Override
        public void onStatusChanged(String p, int s, Bundle b) {
        }

        @Override
        public void onProviderEnabled(String p) {
        }

        @Override
        public void onProviderDisabled(String p) {
        }
    };

    static boolean locationPermitted(Context c) {
        return c.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
                || c.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED;
    }

    /** Start or stop GPS to match the settings. Main thread. */
    void updateGps(Context c, boolean monitorRunning) {
        if (c != null) ctx = c.getApplicationContext();
        boolean want = enabled && monitorRunning && !hasFixed() && !"off".equals(rate) && ctx != null
                && locationPermitted(ctx);
        if (want == gpsOn) return;
        if (lm == null && ctx != null) lm = (LocationManager) ctx.getSystemService(Context.LOCATION_SERVICE);
        if (lm == null) return;
        try {
            if (want) {
                // Each source on its own: with "approximate" location only, asking for GPS throws, and that
                // used to stop the network and fused sources from being asked at all ("No GPS fix" forever).
                // The fused source (Android 12+) is the one Google Maps uses: GPS, Wi-Fi and cell together.
                boolean any = false;
                String[] ps = Build.VERSION.SDK_INT >= 31
                        ? new String[]{LocationManager.FUSED_PROVIDER, LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER}
                        : new String[]{LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER};
                for (String p : ps) {
                    try {
                        if (!lm.getAllProviders().contains(p)) continue;
                        Location last = lm.getLastKnownLocation(p);
                        if (last != null && System.currentTimeMillis() - last.getTime() < 120_000
                                && (gps == null || last.getTime() > gps.getTime())) {
                            gps = last;
                            gpsAt = SystemClock.elapsedRealtime() - (System.currentTimeMillis() - last.getTime());
                        }
                        lm.requestLocationUpdates(p, 5000, 0, gpsListener, Looper.getMainLooper());
                        any = true;
                    } catch (SecurityException | IllegalArgumentException e) {
                        // this source isn't allowed or isn't there: the others still run
                    }
                }
                gpsOn = any;
            } else {
                lm.removeUpdates(gpsListener);
                gpsOn = false;
            }
        } catch (SecurityException e) {
            gpsOn = false;
        }
    }

    // ================================================================ other apps

    void announce(boolean started) {
        if (ctx == null || !tak) return;
        Intent i = new Intent(started ? ACTION_STARTED : ACTION_STOPPED);
        i.putExtra("callsign", call);
        ctx.sendBroadcast(i);
    }

    /** The same broadcast APRSdroid sends, so APRS2TAK (and others) can use PocketPacket as a source. */
    private void broadcast(Aprs.Report r) {
        Context c = ctx;
        if (c == null || !tak || !r.hasPos) return;
        Location l = new Location("aprs");
        l.setLatitude(r.lat);
        l.setLongitude(r.lon);
        l.setTime(System.currentTimeMillis());
        if (r.speed >= 0) l.setSpeed((float) (r.speed / 1.94384));
        if (r.course >= 0) l.setBearing(r.course);
        if (r.altitude != Integer.MIN_VALUE) l.setAltitude(r.altitude / 3.28084);
        Intent i = new Intent(ACTION_POSITION);
        i.putExtra("source", r.source);
        i.putExtra("callsign", r.name.isEmpty() ? r.source : r.name);
        i.putExtra("packet", r.tnc2);
        i.putExtra("location", l);
        c.sendBroadcast(i);
    }

    private void notifyMessage(Aprs.Report r) {
        Context c = ctx;
        radio.notice("APRS message from " + r.source + ": " + r.text, false);
        if (c == null) return;
        main.post(() -> {
            try {
                NotificationManager nm = c.getSystemService(NotificationManager.class);
                nm.createNotificationChannel(new NotificationChannel(MSG_CHANNEL, "APRS messages",
                        NotificationManager.IMPORTANCE_HIGH));
                PendingIntent open = PendingIntent.getActivity(c, r.source.hashCode(),
                        new Intent(c, MainActivity.class).putExtra(EXTRA_CHAT, r.source)
                                .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
                        PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
                Notification n = new Notification.Builder(c, MSG_CHANNEL)
                        .setSmallIcon(R.drawable.ic_stat_packet)
                        .setContentTitle("APRS from " + r.source)
                        .setContentText(r.text)
                        .setStyle(new Notification.BigTextStyle().bigText(r.text))
                        .setContentIntent(open)
                        .setAutoCancel(true)
                        .build();
                nm.notify(1000 + (r.source.hashCode() & 0xFFF), n);
            } catch (Exception ignored) {
                // notifications off: the in-app notice still shows
            }
        });
    }

    static int parseInt(String s, int def) {
        try {
            return Integer.parseInt(s.trim());
        } catch (Exception e) {
            return def;
        }
    }
}
