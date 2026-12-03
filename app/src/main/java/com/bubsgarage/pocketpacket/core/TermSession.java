package com.bubsgarage.pocketpacket.core;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The terminal scrollback, ported from Go Bag Command's Packet Terminal (Session):
 * finished lines plus the line still coming in (a prompt like "de MYBBS>" has no
 * line end). Kinds: RX received, TX typed by you, SYS "***" messages, ERR problems,
 * MON channel monitor lines.
 */
public final class TermSession {
    public enum Kind { RX, TX, SYS, ERR, MON }

    public static final class Line {
        public final String text;
        public final Kind kind;

        Line(String text, Kind kind) {
            this.text = text;
            this.kind = kind;
        }
    }

    private static final int MAX_LINES = 5000;
    private static final Pattern ANSI = Pattern.compile("\u001b\\[[0-9;?]*[A-Za-z]");

    /** Gets every finished line, for the session log. */
    public interface LineSink {
        void line(String text, Kind kind);
    }

    private volatile LineSink sink;

    public void setSink(LineSink s) {
        sink = s;
    }

    private void emit(String text, Kind kind) {
        LineSink s = sink;
        if (s != null) s.line(text, kind);
    }

    private final List<Line> lines = new ArrayList<>();
    private String partial = "";
    private int version;

    /** Changes every time something is added, so a screen knows when to redraw. */
    public synchronized int version() {
        return version;
    }

    public synchronized String partial() {
        return partial;
    }

    public synchronized void add(String text, Kind kind) {
        if (kind == Kind.TX && !partial.isEmpty()) {          // an answer to a prompt goes on the prompt's line
            text = rstrip(partial) + " " + text;
            partial = "";
        } else if (!partial.isEmpty()) {                     // a message goes below a half-finished line
            lines.add(new Line(clean(partial), Kind.RX));
            emit(clean(partial), Kind.RX);
            partial = "";
        }
        for (String l : text.split("\n", -1)) {
            lines.add(new Line(clean(l), kind));
            emit(clean(l), kind);
        }
        trim();
        version++;
    }

    /** Received bytes: CR, LF or CRLF end a line; the rest waits in the partial line. */
    public synchronized void addRx(String chunk) {
        chunk = chunk.replace("\r\n", "\r").replace("\n", "\r");
        String[] parts = (partial + chunk).split("\r", -1);
        partial = parts[parts.length - 1];
        for (int i = 0; i < parts.length - 1; i++) {
            lines.add(new Line(clean(parts[i]), Kind.RX));
            emit(clean(parts[i]), Kind.RX);
        }
        trim();
        version++;
    }

    public synchronized void clear() {
        lines.clear();
        partial = "";
        version++;
    }

    /** The last `max` lines plus the partial line, wrapped to the width (continuations indented). */
    public synchronized List<Line> view(int width, int max) {
        List<Line> src = new ArrayList<>(lines.subList(Math.max(0, lines.size() - max), lines.size()));
        if (!partial.isEmpty()) src.add(new Line(clean(partial), Kind.RX));
        List<Line> out = new ArrayList<>();
        width = Math.max(10, width);
        for (Line l : src) {
            String t = l.text;
            if (t.length() <= width) {
                out.add(l);
                continue;
            }
            int lead = t.length() - t.replaceAll("^ +", "").length();
            String first = spaces(Math.min(lead, width / 3));
            String ind = spaces(Math.min(lead + 2, width / 3));
            for (String piece : wrap(t.trim(), width, first, ind)) out.add(new Line(piece, l.kind));
        }
        return out;
    }

    /** Word wrap like Python's textwrap: first line keeps its indent, continuations get `ind`. */
    static List<String> wrap(String t, int width, String first, String ind) {
        List<String> out = new ArrayList<>();
        StringBuilder line = new StringBuilder();
        for (String word : t.split(" +")) {
            if (word.isEmpty()) continue;
            while (true) {
                if (line.length() == 0) {
                    String pre = out.isEmpty() ? first : ind;
                    int room = width - pre.length();
                    if (word.length() <= room) {
                        line.append(pre).append(word);
                        break;
                    }
                    out.add(pre + word.substring(0, room));      // a word longer than the line: break it
                    word = word.substring(room);
                    continue;
                }
                if (line.length() + 1 + word.length() <= width) {
                    line.append(' ').append(word);
                    break;
                }
                out.add(line.toString());
                line.setLength(0);
            }
        }
        if (line.length() > 0) out.add(line.toString());
        if (out.isEmpty()) out.add("");
        return out;
    }

    private void trim() {
        if (lines.size() > MAX_LINES) lines.subList(0, lines.size() - MAX_LINES).clear();
    }

    /** Strip color / cursor codes some systems send, expand tabs, drop control characters. */
    public static String clean(String s) {
        s = ANSI.matcher(s).replaceAll("").replace("\t", "    ");
        StringBuilder sb = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c >= 0x20 && c != 0x7F && !(c >= 0x80 && c < 0xA0)) sb.append(c);
        }
        return sb.toString();
    }

    private static String rstrip(String s) {
        int e = s.length();
        while (e > 0 && s.charAt(e - 1) == ' ') e--;
        return s.substring(0, e);
    }

    private static String spaces(int n) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < n; i++) sb.append(' ');
        return sb.toString();
    }

    // ---------------------------------------------------------------- call signs

    public static final String CALL_RX = "[A-Z0-9]{1,6}(-\\d{1,2})?";

    /** A connect target: call, digipeaters, note. */
    public static final class Target {
        public final String call;
        public final String[] via;
        public final String note;

        Target(String call, String[] via, String note) {
            this.call = call;
            this.via = via;
            this.note = note;
        }

        public String describe() {
            return call + (via.length > 0 ? " via " + String.join(",", via) : "");
        }
    }

    /** "N0CALL-5 via MYNODE,K6ABC # Hilltop" -> Target, or null. Same rules as the desktop terminal. */
    public static Target parseTarget(String text) {
        String t = text.trim().toUpperCase(Locale.US);
        String note = "";
        int hash = t.indexOf('#');
        if (hash >= 0) {
            note = text.trim().substring(hash + 1).trim();
            t = t.substring(0, hash);
        }
        String[] p = t.trim().split("[\\s,]+");
        if (p.length == 0 || p[0].isEmpty() || !p[0].matches(CALL_RX)) return null;
        List<String> via = new ArrayList<>();
        for (int i = 1; i < p.length; i++) {
            if (p[i].equals("VIA") || p[i].equals("V")) continue;
            if (!p[i].matches(CALL_RX)) return null;
            via.add(p[i]);
        }
        if (via.size() > 7) return null;
        return new Target(p[0], via.toArray(new String[0]), note);
    }

    /**
     * What a typed line means while not connected: "c MYNODE", "connect MYNODE via X",
     * "/c MYNODE" or just "MYNODE". Returns null if it isn't a connect request.
     */
    public static Target connectRequest(String line) {
        Matcher m = Pattern.compile("^\\s*/?(?:c|conn|connect)\\s+(.+)$", Pattern.CASE_INSENSITIVE).matcher(line);
        if (m.matches()) return parseTarget(m.group(1));
        // Without "c": only a lone call sign, or one with an explicit "via", so a typed
        // sentence ("hello there friend") is never taken for a connect.
        String[] words = line.trim().split("\\s+");
        boolean via = line.toUpperCase(Locale.US).matches(".*\\s(VIA|V)\\s.*");
        if (words.length == 1 || via) return parseTarget(line);
        return null;
    }

    /** Saved stations: one per line, "CALL-SSID  via DIGI,DIGI  # note", blank lines and # comments skipped. */
    public static List<Target> parseStations(String text) {
        List<Target> out = new ArrayList<>();
        for (String l : text.split("\n")) {
            if (l.trim().isEmpty() || l.trim().startsWith("#")) continue;
            Target t = parseTarget(l);
            if (t != null) out.add(t);
        }
        return out;
    }
}
