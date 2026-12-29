package com.bubsgarage.pocketpacket.core;

import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.TreeMap;

/**
 * Packet nodes, BBSes and mailboxes, for Saved stations > Find nodes near me. Plain Java (no Android) so it can
 * be tested on a PC: see tools/NodeTest.java.
 *
 * The data comes from the Nationwide Amateur Radio Packet Directory, compiled by Prof. Chris Lance WW2BSA.
 * tools/MakeNodes.java makes the cut-down copy the app carries. Only call signs, aliases,
 * frequencies, grid squares and dates are kept: no names, addresses, emails or phone numbers.
 *
 * The file is text: "# date SECONDS" (when the directory was last updated), "# made SECONDS" (when this copy was
 * made), then one line for each station on each frequency:
 * CALL|FREQUENCY_HZ|GRID|ENTRY_DATE_YYYYMM|KIND|ALIAS=what,ALIAS=what
 */
public final class NodeList {
    /** The copy in PocketPacket's own repository, refreshed with tools/MakeNodes.java. */
    public static final String URL =
            "https://raw.githubusercontent.com/BubsGarage/PocketPacket/main/app/src/main/assets/nodes.txt";
    private static final int MAX_DOWNLOAD = 2 << 20;
    /** Far fewer than this means the file isn't what we think it is. */
    public static final int MIN_SANE = 100;

    /** One station on one frequency. */
    public static final class Node {
        public final String call;
        public final long hz;
        public final String grid;
        public final int asOf;               // 202107, or 0 if the directory doesn't say
        public final String kind;            // "BPQ node"
        public final List<String[]> names;   // {alias, what it is}: {"OAKND", "KA-Node"}
        public final double lat, lon;        // the middle of the grid square

        public Node(String call, long hz, String grid, int asOf, String kind, List<String[]> names) {
            if (!call.matches(TermSession.CALL_RX)) throw new IllegalArgumentException("call " + call);
            if (GatewayList.bandOf(hz) < 0) throw new IllegalArgumentException("frequency " + hz);
            double[] p = GatewayList.gridCenter(grid);
            if (p == null) throw new IllegalArgumentException("grid " + grid);
            this.call = call;
            this.hz = hz;
            this.grid = grid;
            this.asOf = asOf;
            this.kind = kind;
            this.names = Collections.unmodifiableList(new ArrayList<>(names));
            lat = p[0];
            lon = p[1];
        }

        public String mhz() {
            return GatewayList.mhz(hz);
        }

        public String band() {
            return GatewayList.bandName(hz);
        }

        /** "Jul 2021", or "" if the directory gives no date. */
        public String asOfText() {
            int m = asOf % 100;
            if (asOf < 190001 || m < 1 || m > 12) return "";
            return "JanFebMarAprMayJunJulAugSepOctNovDec".substring(m * 3 - 3, m * 3) + " " + asOf / 100;
        }
    }

    /** A node as seen from somewhere. */
    public static final class Near {
        public final Node node;
        public final double miles;
        public final int bearing;

        Near(Node n, double miles, int bearing) {
            node = n;
            this.miles = miles;
            this.bearing = bearing;
        }
    }

    public final long dateSec, madeSec;
    public final List<Node> nodes;

    public NodeList(long dateSec, long madeSec, List<Node> n) {
        this.dateSec = dateSec;
        this.madeSec = madeSec;
        nodes = Collections.unmodifiableList(new ArrayList<>(n));
    }

    // ================================================================ reading and saving

    public static NodeList parse(String text) throws IOException {
        long date = 0, made = 0;
        List<Node> out = new ArrayList<>();
        for (String l : text.split("\n")) {
            l = l.trim();
            if (l.isEmpty()) continue;
            try {
                if (l.startsWith("#")) {
                    if (l.startsWith("# date ")) date = Long.parseLong(l.substring(7).trim());
                    if (l.startsWith("# made ")) made = Long.parseLong(l.substring(7).trim());
                    continue;
                }
                String[] p = l.split("\\|", -1);
                if (p.length < 6) continue;
                List<String[]> names = new ArrayList<>();
                for (String n : p[5].split(",")) {
                    int eq = n.indexOf('=');
                    String name = eq < 0 ? n : n.substring(0, eq);
                    if (name.matches(TermSession.CALL_RX)) names.add(new String[]{name, eq < 0 ? "" : n.substring(eq + 1)});
                }
                out.add(new Node(p[0], Long.parseLong(p[1]), p[2], Integer.parseInt(p[3]), p[4], names));
            } catch (IllegalArgumentException e) {
                // one bad line doesn't lose the rest
            }
        }
        if (date <= 0 || made <= 0 || out.size() < MIN_SANE) throw new IOException("the list is damaged or incomplete");
        return new NodeList(date, made, out);
    }

    public String save() {
        StringBuilder sb = new StringBuilder();
        sb.append("# Packet nodes from the Nationwide Amateur Radio Packet Directory by Chris Lance WW2BSA (www.ww2bsa.org)\n");
        sb.append("# Not covered by PocketPacket's MIT licence: ask WW2BSA before reusing it\n");
        sb.append("# CALL|HZ|GRID|ENTRY DATE|KIND|ALIASES\n");
        sb.append("# date ").append(dateSec).append('\n');
        sb.append("# made ").append(madeSec).append('\n');
        for (Node n : nodes) {
            sb.append(n.call).append('|').append(n.hz).append('|').append(n.grid).append('|').append(n.asOf)
                    .append('|').append(n.kind).append('|');
            for (int i = 0; i < n.names.size(); i++) {
                String[] a = n.names.get(i);
                sb.append(i > 0 ? "," : "").append(a[0]).append(a[1].isEmpty() ? "" : "=" + a[1]);
            }
            sb.append('\n');
        }
        return sb.toString();
    }

    /** Downloads the newest published list. Sends nothing about the user or where they are. */
    public static NodeList download(String userAgent) throws IOException {
        HttpURLConnection c = (HttpURLConnection) java.net.URI.create(URL).toURL().openConnection();
        c.setConnectTimeout(10000);
        c.setReadTimeout(20000);
        c.setRequestProperty("User-Agent", userAgent);
        try {
            int code = c.getResponseCode();
            if (code == 404) throw new IOException("no node list has been published yet");
            if (code != 200) throw new IOException("GitHub answered " + code);
            try (InputStream in = c.getInputStream()) {
                return parse(new String(GatewayList.readAll(in, MAX_DOWNLOAD), StandardCharsets.UTF_8));
            }
        } finally {
            c.disconnect();
        }
    }

    // ================================================================ finding

    /** Every node, nearest first. */
    public List<Near> near(double lat, double lon) {
        List<Near> out = new ArrayList<>();
        for (Node n : nodes) {
            out.add(new Near(n, Aprs.miles(lat, lon, n.lat, n.lon), Aprs.bearing(lat, lon, n.lat, n.lon)));
        }
        out.sort((a, b) -> {
            int c = Double.compare(a.miles, b.miles);
            if (c == 0) c = a.node.call.compareTo(b.node.call);
            return c != 0 ? c : Long.compare(a.node.hz, b.node.hz);
        });
        return out;
    }

    /** Only the nodes on this frequency, in the same order. 0 = every frequency. */
    public static List<Near> onFrequency(List<Near> near, long hz) {
        if (hz <= 0) return near;
        List<Near> out = new ArrayList<>();
        for (Near n : near) if (Math.abs(n.node.hz - hz) < 1000) out.add(n);
        return out;
    }

    /** The frequencies in use within so many miles, lowest first, each with how many nodes are on it. */
    public static TreeMap<Long, Integer> frequencies(List<Near> near, double miles) {
        TreeMap<Long, Integer> out = new TreeMap<>();
        for (Near n : near) if (n.miles <= miles) out.merge(n.node.hz, 1, Integer::sum);
        return out;
    }

    public Node find(String call, long hz, String grid) {
        for (Node n : nodes) if (n.hz == hz && n.call.equalsIgnoreCase(call) && n.grid.equalsIgnoreCase(grid)) return n;
        return null;
    }

    /** The line for the saved stations: "N0CALL-7 # 145.050 MHz DM13JC BPQ node". */
    public static String savedLine(Node n) {
        return String.format(Locale.US, "%s # %s MHz %s %s", n.call, n.mhz(), n.grid, n.kind);
    }

    /** True if this node on this frequency is already in the saved stations. */
    public static boolean isSaved(List<TermSession.Target> saved, Node n) {
        return GatewayList.isSaved(saved, n.call, n.hz);
    }
}
