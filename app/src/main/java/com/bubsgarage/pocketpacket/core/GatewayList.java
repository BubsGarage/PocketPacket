package com.bubsgarage.pocketpacket.core;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.nio.charset.StandardCharsets;
import java.text.ParseException;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TimeZone;
import java.util.zip.GZIPInputStream;

/**
 * The Winlink gateways PocketPacket can call, for WINLINK 7 > Find gateways near me. Plain Java (no Android)
 * so it can be tested on a PC: see tools/GatewayTest.java.
 *
 * The code here is PocketPacket's own. The data is the Winlink gateway status list that the Pat project
 * publishes in its repository (https://github.com/la5nta/pat, MIT License, see docs/pat-LICENSE.txt); the
 * gateways themselves report it to the Winlink system. The app carries a cut-down copy, made by
 * tools/MakeGateways.java, and can download Pat's newest copy. No code was taken from Pat.
 *
 * The cut-down file is text: "# date SECONDS" (when the list was made), then one line for each channel:
 * CALL|FREQUENCY_HZ|GRID|LAST_REPORT_SECONDS|HOURS
 */
public final class GatewayList {
    /** Pat's published copy, refreshed when a Pat release is being prepared. */
    public static final String URL =
            "https://raw.githubusercontent.com/la5nta/pat/master/internal/cmsapi/gateway_status.json.gz";
    private static final int MAX_DOWNLOAD = 4 << 20, MAX_UNPACKED = 24 << 20;
    /** Far fewer than this means the file isn't what we think it is. */
    private static final int MIN_SANE = 200;

    /** FM packet bands, in MHz. Keeps out HF packet and mistyped frequencies. */
    private static final int[][] BANDS = {{50, 54}, {144, 148}, {219, 225}, {420, 450}};
    private static final String[] BAND_NAMES = {"6 m", "2 m", "1.25 m", "70 cm"};

    /** One gateway on one frequency. */
    public static final class Gateway {
        public final String call;
        public final long hz;
        public final String grid;
        public final long lastSec;       // last report to Winlink, seconds since 1970
        public final String hours;       // "00-23", as the gateway's operator entered it
        public final double lat, lon;    // the middle of the grid square

        Gateway(String call, long hz, String grid, long lastSec, String hours) {
            this.call = call;
            this.hz = hz;
            this.grid = grid;
            this.lastSec = lastSec;
            this.hours = hours;
            double[] p = gridCenter(grid);
            if (p == null) throw new IllegalArgumentException("grid " + grid);
            lat = p[0];
            lon = p[1];
        }

        public String mhz() {
            return GatewayList.mhz(hz);
        }

        public String band() {
            int b = bandOf(hz);
            return b < 0 ? "" : BAND_NAMES[b];
        }

        public boolean allDay() {
            return hours.isEmpty() || hours.equals("00-23");
        }
    }

    /** A gateway as seen from somewhere. */
    public static final class Near {
        public final Gateway gw;
        public final double miles;
        public final int bearing;

        Near(Gateway g, double miles, int bearing) {
            gw = g;
            this.miles = miles;
            this.bearing = bearing;
        }
    }

    public final long dateSec;
    public final List<Gateway> gateways;

    private GatewayList(long dateSec, List<Gateway> g) {
        this.dateSec = dateSec;
        gateways = Collections.unmodifiableList(g);
    }

    // ================================================================ what PocketPacket can connect to

    private static int bandOf(long hz) {
        for (int i = 0; i < BANDS.length; i++) {
            if (hz >= BANDS[i][0] * 1_000_000L && hz <= BANDS[i][1] * 1_000_000L) return i;
        }
        return -1;
    }

    /** PocketPacket's modem is 1200 baud AFSK over FM, and it logs in as a public user. */
    static boolean usable(String modes, String service, String baud, long hz, String call, String grid) {
        return modes.trim().equalsIgnoreCase("Packet 1200")
                && service.trim().equalsIgnoreCase("PUBLIC")
                && !baud.trim().equals("300")                    // HF packet entered as "Packet 1200"
                && bandOf(hz) >= 0
                && call.matches(TermSession.CALL_RX)
                && gridCenter(grid) != null;
    }

    // ================================================================ reading the lists

    /** Pat's file (the Winlink status JSON), already unpacked. */
    public static GatewayList fromJson(String json) throws IOException {
        Object root;
        try {
            root = new UpdateCheck.Json(json).value();
        } catch (RuntimeException e) {
            throw new IOException("the list couldn't be read");
        }
        Object gs = root instanceof Map ? ((Map<?, ?>) root).get("Gateways") : null;
        if (!(gs instanceof List)) throw new IOException("the list couldn't be read");
        long newest = 0;
        List<Gateway> out = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (Object o : (List<?>) gs) {
            if (!(o instanceof Map)) continue;
            Map<?, ?> g = (Map<?, ?>) o;
            String call = str(g, "Callsign").trim().toUpperCase(Locale.US);
            long last = time(str(g, "LastStatus"));
            newest = Math.max(newest, last);                     // every gateway counts for the list's date
            Object chs = g.get("GatewayChannels");
            if (last <= 0 || !(chs instanceof List)) continue;
            for (Object co : (List<?>) chs) {
                if (!(co instanceof Map)) continue;
                Map<?, ?> c = (Map<?, ?>) co;
                long hz;
                try {
                    hz = Math.round(Double.parseDouble(str(c, "Frequency")));
                } catch (NumberFormatException e) {
                    continue;
                }
                String grid = str(c, "Gridsquare").trim().toUpperCase(Locale.US);
                if (!usable(str(c, "SupportedModes"), str(c, "ServiceCode"), str(c, "Baud"), hz, call, grid)) continue;
                if (!seen.add(call + "|" + hz)) continue;
                out.add(new Gateway(call, hz, grid, last, str(c, "OperatingHours").replace('|', ' ').trim()));
            }
        }
        if (out.size() < MIN_SANE) throw new IOException("the list looks incomplete (" + out.size() + " gateways)");
        return new GatewayList(newest, out);
    }

    /** Our own cut-down text. */
    public static GatewayList parse(String text) throws IOException {
        long date = 0;
        List<Gateway> out = new ArrayList<>();
        for (String l : text.split("\n")) {
            l = l.trim();
            if (l.isEmpty()) continue;
            try {
                if (l.startsWith("#")) {
                    if (l.startsWith("# date ")) date = Long.parseLong(l.substring(7).trim());
                    continue;
                }
                String[] p = l.split("\\|", -1);
                if (p.length < 5) continue;
                out.add(new Gateway(p[0], Long.parseLong(p[1]), p[2], Long.parseLong(p[3]), p[4]));
            } catch (IllegalArgumentException e) {
                // one bad line doesn't lose the rest
            }
        }
        if (date <= 0 || out.size() < MIN_SANE) throw new IOException("the saved list is damaged");
        return new GatewayList(date, out);
    }

    public String save() {
        StringBuilder sb = new StringBuilder();
        sb.append("# Winlink packet gateways, from the list published by Pat (github.com/la5nta/pat, MIT)\n");
        sb.append("# CALL|HZ|GRID|LAST REPORT|HOURS\n");
        sb.append("# date ").append(dateSec).append('\n');
        for (Gateway g : gateways) {
            sb.append(g.call).append('|').append(g.hz).append('|').append(g.grid).append('|')
                    .append(g.lastSec).append('|').append(g.hours).append('\n');
        }
        return sb.toString();
    }

    public static GatewayList fromGzip(byte[] gz) throws IOException {
        try (InputStream in = new GZIPInputStream(new ByteArrayInputStream(gz))) {
            return fromJson(new String(readAll(in, MAX_UNPACKED), StandardCharsets.UTF_8));
        }
    }

    /** Downloads the newest published list. Sends nothing about the user or where they are. */
    public static GatewayList download(String userAgent) throws IOException {
        HttpURLConnection c = (HttpURLConnection) java.net.URI.create(URL).toURL().openConnection();
        c.setConnectTimeout(10000);
        c.setReadTimeout(20000);
        c.setRequestProperty("User-Agent", userAgent);
        try {
            int code = c.getResponseCode();
            if (code != 200) throw new IOException("GitHub answered " + code);
            try (InputStream in = c.getInputStream()) {
                return fromGzip(readAll(in, MAX_DOWNLOAD));
            }
        } finally {
            c.disconnect();
        }
    }

    private static byte[] readAll(InputStream in, int max) throws IOException {
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        byte[] buf = new byte[16384];
        int n;
        while ((n = in.read(buf)) > 0) {
            b.write(buf, 0, n);
            if (b.size() > max) throw new IOException("the list is too big");
        }
        return b.toByteArray();
    }

    private static String str(Map<?, ?> m, String k) {
        Object o = m.get(k);
        return o instanceof String ? (String) o : "";
    }

    /** "Sun, 06 Dec 2026 15:30:00 UTC" to seconds, or 0. */
    private static long time(String s) {
        SimpleDateFormat f = new SimpleDateFormat("EEE, dd MMM yyyy HH:mm:ss zzz", Locale.US);
        f.setTimeZone(TimeZone.getTimeZone("UTC"));
        try {
            return f.parse(s).getTime() / 1000;
        } catch (ParseException e) {
            return 0;
        }
    }

    // ================================================================ finding

    /** Every gateway, nearest first. */
    public List<Near> near(double lat, double lon) {
        List<Near> out = new ArrayList<>();
        for (Gateway g : gateways) {
            out.add(new Near(g, Aprs.miles(lat, lon, g.lat, g.lon), Aprs.bearing(lat, lon, g.lat, g.lon)));
        }
        out.sort((a, b) -> {
            int c = Double.compare(a.miles, b.miles);
            if (c == 0) c = a.gw.call.compareTo(b.gw.call);
            return c != 0 ? c : Long.compare(a.gw.hz, b.gw.hz);
        });
        return out;
    }

    /** A typed frequency in MHz ("145.05", "145.050 MHz") in Hz, or -1 if it isn't one a gateway here could use. */
    public static long parseMhz(String text) {
        String t = text.trim().toUpperCase(Locale.US);
        if (t.endsWith("MHZ")) t = t.substring(0, t.length() - 3).trim();
        if (!t.matches("\\d{2,3}(\\.\\d{1,6})?")) return -1;
        long hz = Math.round(Double.parseDouble(t) * 1_000_000);
        return bandOf(hz) < 0 ? -1 : hz;
    }

    /** Only the gateways on this frequency, in the same order. 0 = every frequency. */
    public static List<Near> onFrequency(List<Near> near, long hz) {
        if (hz <= 0) return near;
        List<Near> out = new ArrayList<>();
        for (Near n : near) if (Math.abs(n.gw.hz - hz) < 1000) out.add(n);     // within 1 kHz is the same channel
        return out;
    }

    /** The frequencies in use within so many miles, lowest first, each with how many gateways are on it. */
    public static java.util.TreeMap<Long, Integer> frequencies(List<Near> near, double miles) {
        java.util.TreeMap<Long, Integer> out = new java.util.TreeMap<>();
        for (Near n : near) if (n.miles <= miles) out.merge(n.gw.hz, 1, Integer::sum);
        return out;
    }

    public Gateway find(String call, long hz) {
        for (Gateway g : gateways) if (g.hz == hz && g.call.equalsIgnoreCase(call)) return g;
        return null;
    }

    /** The middle of a 4 or 6 character grid square as {lat, lon}, or null if it isn't one. */
    public static double[] gridCenter(String grid) {
        if (grid == null) return null;
        String g = grid.trim().toUpperCase(Locale.US);
        if (!g.matches("[A-R]{2}[0-9]{2}([A-X]{2})?")) return null;
        double lon = (g.charAt(0) - 'A') * 20 - 180 + (g.charAt(2) - '0') * 2;
        double lat = (g.charAt(1) - 'A') * 10 - 90 + (g.charAt(3) - '0');
        if (g.length() == 6) {
            lon += (g.charAt(4) - 'A' + 0.5) / 12;
            lat += (g.charAt(5) - 'A' + 0.5) / 24;
        } else {
            lon += 1;
            lat += 0.5;
        }
        return new double[]{lat, lon};
    }

    /** "145.050", or "145.0125" when three decimals aren't enough. */
    public static String mhz(long hz) {
        String s = String.format(Locale.US, "%.6f", hz / 1_000_000.0);
        int end = s.length();
        while (s.charAt(end - 1) == '0' && end - s.indexOf('.') > 4) end--;
        return s.substring(0, end);
    }

    /** "8.4 mi" close by, "112 mi" further out. */
    public static String distance(double miles) {
        return miles < 100 ? String.format(Locale.US, "%.1f mi", miles) : Math.round(miles) + " mi";
    }

    /** The line for the saved gateways: "N0CALL-10 # 145.050 MHz DM13JC". */
    public static String savedLine(Gateway g) {
        return g.call + " # " + g.mhz() + " MHz " + g.grid;
    }

    private static final java.util.regex.Pattern MHZ = java.util.regex.Pattern.compile("(?<![\\d.])\\d{2,3}\\.\\d{1,6}(?!\\d|\\.\\d)");

    /** The first VHF/UHF packet frequency in a note ("Hilltop 145.050 MHz"), in Hz, or 0. */
    public static long noteHz(String note) {
        java.util.regex.Matcher m = MHZ.matcher(note);
        while (m.find()) {
            long hz = parseMhz(m.group());
            if (hz > 0) return hz;
        }
        return 0;
    }

    /** The saved list with this frequency put in the note of the first line that is this station. */
    public static String withFrequency(String list, TermSession.Target t, long hz) {
        String[] lines = list.split("\n", -1);
        for (int i = 0; i < lines.length; i++) {
            if (lines[i].trim().isEmpty() || lines[i].trim().startsWith("#")) continue;
            TermSession.Target x = TermSession.parseTarget(lines[i]);
            if (x == null || !x.describe().equals(t.describe()) || !x.note.equals(t.note)) continue;
            int hash = lines[i].indexOf('#');
            String call = (hash < 0 ? lines[i] : lines[i].substring(0, hash)).trim();
            lines[i] = call + " # " + mhz(hz) + " MHz" + (x.note.isEmpty() ? "" : " " + x.note);
            break;
        }
        return String.join("\n", lines);
    }

    /** True if this gateway on this frequency is already in the saved gateways. */
    public static boolean isSaved(List<TermSession.Target> saved, Gateway g) {
        for (TermSession.Target t : saved) if (t.call.equalsIgnoreCase(g.call) && noteHz(t.note) == g.hz) return true;
        return false;
    }
}
