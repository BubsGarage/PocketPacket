package com.bubsgarage.pocketpacket.core;

import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Works out which node or BBS you are talking to at the end of a chain
 * (phone -> MYNODE -> NODEB -> NODEC -> ...), from what the nodes print:
 *
 *   MYNODE:N0CALL-9} Connected to NODEB          BPQ: "ALIAS:CALL}" prefix + Connected to
 *   NODED:N0NODE-8} Connected to FARBBS:N0BBS-5
 *   ###CONNECTED TO WILD NODE NODEC-7(AA6DP) ...   KA-Node
 *   ###LINK MADE                                  KA-Node (name from the command you typed)
 *   Connected to N0BBS-1                         plain
 *
 * Text after a "ALIAS:CALL}" prefix tells us that node is the one talking.
 */
public final class NodeTracker {
    private static final Pattern PREFIX = Pattern.compile("^([A-Z0-9-]{1,9}):([A-Z0-9-]{1,9})\\}\\s*(.*)$");
    private static final Pattern CONNECTED_TO = Pattern.compile("^CONNECTED TO\\s+([A-Z0-9:-]+)");
    private static final Pattern RETURNED = Pattern.compile("RETURNED TO NODE\\s+([A-Z0-9:-]+)");
    private static final Pattern KA_CONNECTED = Pattern.compile("^#+\\s*CONNECTED TO\\s+(?:WILD NODE\\s+)?([A-Z0-9-]+)");
    private static final Pattern KA_LINK = Pattern.compile("^#+\\s*LINK MADE");
    private static final Pattern TYPED_CONNECT = Pattern.compile(
            "^\\s*(?:C|CONN|CONNECT)\\s+(?:\\d{1,2}\\s+)?([A-Z0-9-]{1,9})\\b.*$");

    private String current = "";
    private String pending = "";

    /** The link itself connected (or reconnected): we're talking to that station. */
    public synchronized void reset(String remote) {
        current = remote == null ? "" : remote.toUpperCase(Locale.US);
        pending = "";
    }

    public synchronized String current() {
        return current;
    }

    /** A line you typed and sent. "c 1 nodeb s" -> waiting for NODEB. */
    public synchronized void onTyped(String line) {
        Matcher m = TYPED_CONNECT.matcher(line.toUpperCase(Locale.US));
        if (m.matches()) pending = m.group(1);
    }

    /** A complete received line. */
    public synchronized void onLine(String raw) {
        String l = raw.trim().toUpperCase(Locale.US);
        if (l.isEmpty()) return;
        Matcher m = PREFIX.matcher(l);
        if (m.matches()) {
            String rest = m.group(3);
            Matcher c = CONNECTED_TO.matcher(rest);
            Matcher r = RETURNED.matcher(rest);
            if (c.find()) current = alias(c.group(1));
            else if (r.find()) current = alias(r.group(1));
            else current = m.group(1);
            return;
        }
        Matcher k = KA_CONNECTED.matcher(l);
        if (k.find()) {
            current = k.group(1);
            return;
        }
        if (KA_LINK.matcher(l).find()) {
            if (!pending.isEmpty()) current = pending;
            return;
        }
        Matcher c = CONNECTED_TO.matcher(l);
        if (c.find()) current = alias(c.group(1));
    }

    /** "FARBBS:N0BBS-5" -> "FARBBS". */
    private static String alias(String s) {
        int colon = s.indexOf(':');
        return colon > 0 ? s.substring(0, colon) : s;
    }
}
