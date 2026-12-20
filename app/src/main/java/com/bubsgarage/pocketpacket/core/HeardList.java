package com.bubsgarage.pocketpacket.core;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Stations heard on the channel, for the HEARD list (like a node's J / MH command).
 *
 * Every received frame counts for its source. A station is "direct" when we heard it without a
 * digipeater in between; otherwise we remember the digis it came through, so a connect can use the
 * same path. A digipeater we hear repeating someone else's frame was itself heard direct.
 * What a station is (node, BBS, RMS, digi) comes from NODES broadcasts and beacon text.
 * Plain Java so it can be tested off the phone, and saved as text between runs.
 */
public final class HeardList {

    /** How long entries are kept (and saved) at most. */
    public static final long KEEP_MS = 24L * 3600_000L;
    private static final int MAX = 300;

    public static final class Station {
        public final String call;
        public long first, last;
        public int count;
        public boolean direct;          // heard at least once with no digipeater in between
        public long lastDirect;         // when it was last heard direct (0 = never)
        public String via = "";         // digis it came through when not heard direct, e.g. "W6JBR-7"
        public String alias = "";       // NET/ROM alias from its NODES broadcasts
        public String kind = "";        // "node", "BBS", "RMS", "digi" or ""

        Station(String call) {
            this.call = call;
        }

        /** "SNMRCS node", "RMS", "digi", ... (empty when unknown). */
        public String what() {
            if (!alias.isEmpty()) return kind.equals("node") || kind.isEmpty() ? alias + " node" : alias + " " + kind;
            return kind;
        }

        /** The path to use for a connect: "" when heard direct recently, else "via X,Y". */
        public String pathForConnect() {
            return direct || via.isEmpty() ? "" : via;
        }
    }

    private final Map<String, Station> map = new HashMap<>();
    private int version;

    /** Records one received frame. */
    public synchronized void heard(Ax25Frame f, long now) {
        if (f == null || f.source == null || f.source.isEmpty()) return;
        // which digis repeated it (H bit set), in order
        List<String> rep = new ArrayList<>();
        for (int i = 0; i < f.digipeaters.size(); i++) {
            if (i < f.digiRepeated.size() && f.digiRepeated.get(i)) rep.add(f.digipeaters.get(i));
        }
        Station s = get(f.source, now);
        s.count++;
        s.last = now;
        if (rep.isEmpty()) {
            s.direct = true;
            s.lastDirect = now;
        } else {
            if (now - s.lastDirect > 3600_000L) s.direct = false;   // only digipeated lately
            s.via = String.join(",", rep);
            // the last digi that repeated it is the one we actually heard
            Station d = get(rep.get(rep.size() - 1), now);
            d.count++;
            d.last = now;
            d.direct = true;
            d.lastDirect = now;
            if (d.kind.isEmpty()) d.kind = "digi";
        }
        classify(s, f);
        trim(now);
        version++;
    }

    private Station get(String call, long now) {
        String c = call.toUpperCase(Locale.US);
        Station s = map.get(c);
        if (s == null) {
            s = new Station(c);
            s.first = now;
            s.last = now;
            map.put(c, s);
        }
        return s;
    }

    private static void classify(Station s, Ax25Frame f) {
        if (f.pid == NetRom.PID && f.info != null && NetRom.isNodes(f.info)) {
            String a = NetRom.nodesAlias(f.info).trim();
            if (!a.isEmpty()) s.alias = a;
            if (s.kind.isEmpty() || s.kind.equals("digi")) s.kind = "node";
            return;
        }
        if (f.kind != Ax25Frame.Kind.UI || f.info == null || Ax25Frame.isBinary(f.info)) return;
        String t = new String(f.info, java.nio.charset.StandardCharsets.ISO_8859_1).toUpperCase(Locale.US);
        if (t.contains("WINLINK") || t.matches("(?s).*\\bRMS\\b.*")) s.kind = "RMS";
        else if (t.matches("(?s).*\\bBBS\\b.*") && !s.kind.equals("RMS")) {
            if (!s.kind.equals("node")) s.kind = "BBS";
        }
    }

    private void trim(long now) {
        map.values().removeIf(s -> now - s.last > KEEP_MS);
        if (map.size() > MAX) {
            List<Station> all = new ArrayList<>(map.values());
            all.sort((a, b) -> Long.compare(a.last, b.last));
            for (int i = 0; i < all.size() - MAX; i++) map.remove(all.get(i).call);
        }
    }

    /** Stations heard within the window (0 = all kept), newest first, leaving out `hide` calls. */
    public synchronized List<Station> list(long windowMs, long now, Set<String> hide) {
        List<Station> out = new ArrayList<>();
        for (Station s : map.values()) {
            if (windowMs > 0 && now - s.last > windowMs) continue;
            if (hide != null && hide.contains(s.call)) continue;
            out.add(s);
        }
        out.sort((a, b) -> Long.compare(b.last, a.last));
        return out;
    }

    public synchronized Station find(String call) {
        return map.get(call.toUpperCase(Locale.US));
    }

    public synchronized void clear() {
        map.clear();
        version++;
    }

    public synchronized int version() {
        return version;
    }

    public synchronized int size() {
        return map.size();
    }

    // ---- saving between runs: one line per station, fields split by '|'

    public synchronized String save(long now) {
        trim(now);
        StringBuilder sb = new StringBuilder();
        List<Station> all = new ArrayList<>(map.values());
        Collections.sort(all, (a, b) -> a.call.compareTo(b.call));
        for (Station s : all) {
            sb.append(s.call).append('|').append(s.first).append('|').append(s.last).append('|')
                    .append(s.count).append('|').append(s.direct ? 1 : 0).append('|').append(s.lastDirect)
                    .append('|').append(clean(s.via)).append('|').append(clean(s.alias)).append('|')
                    .append(clean(s.kind)).append('\n');
        }
        return sb.toString();
    }

    public synchronized void load(String text, long now) {
        map.clear();
        if (text == null) return;
        for (String line : text.split("\n")) {
            String[] p = line.split("\\|", -1);
            if (p.length < 9 || p[0].isEmpty()) continue;
            try {
                Station s = new Station(p[0]);
                s.first = Long.parseLong(p[1]);
                s.last = Long.parseLong(p[2]);
                s.count = Integer.parseInt(p[3]);
                s.direct = p[4].equals("1");
                s.lastDirect = Long.parseLong(p[5]);
                s.via = p[6];
                s.alias = p[7];
                s.kind = p[8];
                if (now - s.last <= KEEP_MS) map.put(s.call, s);
            } catch (NumberFormatException ignored) {
                // skip a damaged line
            }
        }
        version++;
    }

    private static String clean(String s) {
        return s == null ? "" : s.replace('|', ' ').replace('\n', ' ');
    }

    /** "40s", "9m", "3h", "2d" */
    public static String age(long ms) {
        long s = Math.max(0, ms / 1000);
        if (s < 60) return s + "s";
        if (s < 3600) return (s / 60) + "m";
        if (s < 86400) return (s / 3600) + "h";
        return (s / 86400) + "d";
    }

    /** Parses "15m", "1h", "6h", "24h", "30", "all" into ms (0 = all), or -1 if it isn't a time. */
    public static long parseWindow(String s) {
        String t = s.trim().toLowerCase(Locale.US);
        if (t.equals("all") || t.equals("a")) return 0;
        try {
            if (t.endsWith("m")) return Long.parseLong(t.substring(0, t.length() - 1)) * 60_000L;
            if (t.endsWith("h")) return Long.parseLong(t.substring(0, t.length() - 1)) * 3600_000L;
            if (t.endsWith("d")) return Long.parseLong(t.substring(0, t.length() - 1)) * 86_400_000L;
            return Long.parseLong(t) * 60_000L;     // plain number = minutes
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    /** "15 min", "1 h", "All". */
    public static String windowLabel(long ms) {
        if (ms <= 0) return "All";
        if (ms % 3600_000L == 0) return (ms / 3600_000L) + " h";
        return (ms / 60_000L) + " min";
    }
}
