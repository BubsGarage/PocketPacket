package com.bubsgarage.pocketpacket.core;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * NET/ROM (AX.25 PID 0xCF), the routing protocol of BPQ, JNOS, TheNet and other node software,
 * decoded into something readable for the monitor.
 *
 * NODES broadcast (UI frame to "NODES"): 0xFF, the sender's 6-byte alias, then 21-byte entries:
 * destination call (7, AX.25 form), destination alias (6), best neighbour (7), quality (1).
 *
 * Node-to-node traffic (I frames): network header = origin (7), destination (7), time to live (1);
 * transport header = circuit index, circuit id, tx seq, rx seq, opcode (5); then data.
 */
public final class NetRom {
    public static final int PID = 0xCF;

    /** One route in a NODES broadcast. */
    public static final class Route {
        public final String call, alias, neighbour;
        public final int quality;

        Route(String call, String alias, String neighbour, int quality) {
            this.call = call;
            this.alias = alias;
            this.neighbour = neighbour;
            this.quality = quality;
        }
    }

    private NetRom() {}

    /** A 7-byte AX.25 address field ("N0CALL-9"), or null if it isn't one. */
    static String call(byte[] b, int p) {
        if (p + 7 > b.length) return null;
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < 6; i++) {
            int c = (b[p + i] & 0xFF) >> 1;
            if (c == ' ') continue;
            if (!((c >= 'A' && c <= 'Z') || (c >= '0' && c <= '9'))) return null;
            sb.append((char) c);
        }
        if (sb.length() == 0) return null;
        int ssid = ((b[p + 6] & 0xFF) >> 1) & 0x0F;
        if (ssid != 0) sb.append('-').append(ssid);
        return sb.toString();
    }

    static String alias(byte[] b, int p) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < 6 && p + i < b.length; i++) {
            int c = b[p + i] & 0xFF;
            if (c < 0x20 || c > 0x7E) break;
            sb.append((char) c);
        }
        return sb.toString().trim();
    }

    /** Is this a NODES broadcast? */
    public static boolean isNodes(byte[] info) {
        return info.length >= 7 && (info[0] & 0xFF) == 0xFF;
    }

    public static String nodesAlias(byte[] info) {
        return alias(info, 1);
    }

    /** The routes in a NODES broadcast (empty if it isn't one). */
    public static List<Route> routes(byte[] info) {
        List<Route> out = new ArrayList<>();
        if (!isNodes(info)) return out;
        for (int p = 7; p + 21 <= info.length; p += 21) {
            String c = call(info, p);
            String n = call(info, p + 13);
            if (c == null || n == null) break;
            out.add(new Route(c, alias(info, p + 7), n, info[p + 20] & 0xFF));
        }
        return out;
    }

    /** Monitor text for a NET/ROM frame. */
    public static String describe(Ax25Frame f) {
        byte[] info = f.info;
        if (isNodes(info)) {
            List<Route> rs = routes(info);
            StringBuilder sb = new StringBuilder("NET/ROM NODES from ").append(nodesAlias(info))
                    .append(" (").append(f.source).append("): ").append(rs.size())
                    .append(rs.size() == 1 ? " route" : " routes");
            for (Route r : rs) {
                sb.append('\n').append(String.format(Locale.US, "  %-6s %-9s", r.alias.isEmpty() ? "-" : r.alias, r.call));
                if (!r.neighbour.equals(f.source) && !r.neighbour.equals(r.call)) sb.append(" via ").append(r.neighbour);
                sb.append("  q").append(r.quality);
            }
            return sb.toString();
        }
        String from = call(info, 0), to = call(info, 7);
        if (from == null || to == null || info.length < 20) {
            return "NET/ROM, " + info.length + " bytes";
        }
        int op = info[19] & 0x0F;
        String what;
        switch (op) {
            case 1: what = "connect request"; break;
            case 2: what = (info[19] & 0x80) != 0 ? "connect refused (busy)" : "connect ack"; break;
            case 3: what = "disconnect request"; break;
            case 4: what = "disconnect ack"; break;
            case 5: what = "data"; break;
            case 6: what = "data ack"; break;
            case 7: what = "reset"; break;
            default: what = "opcode " + op; break;
        }
        StringBuilder sb = new StringBuilder("NET/ROM ").append(from).append(" > ").append(to).append(": ").append(what);
        if (op == 5 && info.length > 20) {
            byte[] data = java.util.Arrays.copyOfRange(info, 20, info.length);
            sb.append('\n').append(Ax25Frame.printable(data));
        }
        return sb.toString();
    }
}
