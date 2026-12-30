package com.bubsgarage.pocketpacket;

import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.location.Location;
import android.os.Bundle;
import android.os.SystemClock;

import com.bubsgarage.pocketpacket.core.Aprs;
import com.bubsgarage.pocketpacket.core.AprsStations;
import com.bubsgarage.pocketpacket.core.HeardList;
import com.bubsgarage.pocketpacket.core.WlMailbox;

import java.io.File;
import java.util.List;
import java.util.Locale;

/** What PocketPacket tells PocketCommander. */
final class CommanderHost implements CommanderLink.Host {
    static final String EXTRA_TERM = "openTerm";
    private static final int HEARD = 3;           // on the widget
    private static final int ALL = 100;           // for PocketCommander's log
    private static final long MAIL_EVERY = 30_000;

    /** Getting the radio from another app. */
    static volatile boolean starting;
    /** Why the last button press didn't work, or null. */
    static volatile String note;
    private static long mailAt = -MAIL_EVERY;
    private static int mail;

    @Override
    public void status(Context c, Bundle out) {
        SharedPreferences p = RadioSetup.prefs(c);
        PacketMonitor m = PacketMonitor.get();
        boolean aprs = RadioSetup.aprsMode(p), on = m.isRunning(), bt = RadioSetup.btLink(p);
        boolean linking = starting || on && m.status().startsWith("Connecting");
        out.putString("state", linking ? "starting" : on ? "on" : "off");
        out.putString("mode", aprs ? "aprs" : "packet");
        out.putBoolean("holding", PacketMonitor.HANDOFF.holding());
        out.putString("radio", bt ? p.getString(MainActivity.KEY_BTNAME, "") : "DigiRig");
        out.putString("busy", PacketMonitor.HANDOFF.busy());
        out.putBoolean("tune", p.getBoolean(RadioSetup.KEY_HOLD, false));
        out.putString("freq", aprs ? RadioSetup.aprsMhz(c) + " MHz" : "YOUR NODE'S FREQ");
        String n = note;
        if (n == null && on && !linking && !bt && m.silent()) n = "No audio. Open PocketPacket";
        out.putString("note", n);
        out.putInt("mail", mail(c));

        if (aprs) {
            List<AprsStations.Station> l = m.aprs.stations.all();
            out.putInt("heard", l.size());
            Location me = m.aprs.position();
            if (on && me != null) {
                // to about a quarter mile: enough for the nearest repeater, and not a change with every step
                out.putDouble("lat", Math.round(me.getLatitude() * 250) / 250.0);
                out.putDouble("lon", Math.round(me.getLongitude() * 250) / 250.0);
            }
            StringBuilder all = new StringBuilder();
            for (int i = 0; i < Math.min(ALL, l.size()); i++) {
                AprsStations.Station s = l.get(i);
                String where = "";
                if (me != null && s.hasPos) {
                    where = Math.round(Aprs.miles(me.getLatitude(), me.getLongitude(), s.lat, s.lon)) + " mi "
                            + Aprs.compass(Aprs.bearing(me.getLatitude(), me.getLongitude(), s.lat, s.lon));
                }
                all.append(s.name).append('\t').append(s.last).append('\t').append(where).append('\n');
            }
            out.putString("all", all.toString());
            for (int i = 0; i < Math.min(HEARD, l.size()); i++) {
                AprsStations.Station s = l.get(i);
                String where = "";
                if (me != null && s.hasPos) {
                    double mi = Aprs.miles(me.getLatitude(), me.getLongitude(), s.lat, s.lon);
                    where = (mi < 10 ? String.format(Locale.US, "%.1f", mi) : String.valueOf(Math.round(mi))) + " mi "
                            + Aprs.compass(Aprs.bearing(me.getLatitude(), me.getLongitude(), s.lat, s.lon));
                }
                heard(out, i, s.name, s.last, where);
            }
            long ago = m.aprs.lastBeaconAgo();
            // to the nearest 10 s, so it doesn't look like a change every time it's worked out
            out.putLong("beaconAt", ago < 0 ? 0 : (System.currentTimeMillis() - ago * 1000) / 10_000 * 10_000);
        } else {
            m.loadHeardOnce(c);
            List<HeardList.Station> l = m.heard.list(6 * 3600_000L, System.currentTimeMillis(), null);
            out.putInt("heard", l.size());
            StringBuilder all = new StringBuilder();
            for (int i = 0; i < Math.min(ALL, l.size()); i++) {
                all.append(l.get(i).call).append('\t').append(l.get(i).last).append('\t')
                        .append(l.get(i).what().replaceAll("[\\t\\n]", " ")).append('\n');
            }
            out.putString("all", all.toString());
            for (int i = 0; i < Math.min(HEARD, l.size()); i++) heard(out, i, l.get(i).call, l.get(i).last, l.get(i).what());
        }

        for (String cmd : new String[]{"on", "off"}) out.putParcelable(cmd, CommanderLink.button(c, MonitorService.class, cmd));
        for (String cmd : new String[]{"aprs", "packet", "beacon", "tuned"}) {
            out.putParcelable("cmd." + cmd, CommanderLink.button(c, MonitorService.class, cmd));
        }
        out.putParcelable("cmd.term", screen(c, 101, EXTRA_TERM));
        out.putParcelable("cmd.mail", screen(c, 102, WinlinkEngine.EXTRA_INBOX));
    }

    private static void heard(Bundle out, int i, String call, long at, String where) {
        out.putString("h" + i + ".call", call);
        out.putLong("h" + i + ".at", at);
        out.putString("h" + i + ".where", where);
    }

    /** Unread Winlink mail. Reading the mailbox means parsing every message, so not more than twice a minute. */
    private static synchronized int mail(Context c) {
        long now = SystemClock.elapsedRealtime();
        if (now - mailAt > MAIL_EVERY) {
            mailAt = now;
            mail = new WlMailbox(new File(c.getFilesDir(), "winlink")).unread();
        }
        return mail;
    }

    private static PendingIntent screen(Context c, int id, String extra) {
        Intent i = new Intent(c, MainActivity.class).putExtra(extra, true)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        return PendingIntent.getActivity(c, id, i, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
    }

    @Override
    public String release(Context c) {
        RadioHandoff.Holder h = PacketMonitor.HANDOFF;
        if (!h.holding()) return null;
        String busy = h.busy();
        if (busy != null) return "Busy: " + busy;
        h.release(c);
        long end = SystemClock.elapsedRealtime() + 6000;
        while (h.holding() && SystemClock.elapsedRealtime() < end) SystemClock.sleep(50);
        return h.holding() ? "Didn't let go. Open the app" : null;
    }

    @Override
    public boolean active() {
        return starting || PacketMonitor.get().isRunning();
    }
}
