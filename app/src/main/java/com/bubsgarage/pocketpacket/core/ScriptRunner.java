package com.bubsgarage.pocketpacket.core;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Types a sequence of lines into a connected session, waiting for the right answer
 * before each next line. Used for saved routes ("c 1 nodeb s", wait for "Connected to",
 * "c nodec s", ...) and for sending a BBS message (S call, wait for "Subject", ...).
 */
public final class ScriptRunner {

    public interface Io {
        void sendLine(String line);
        long now();
        /** Progress for the terminal: "*** Route: 2/5  c nodec s". */
        void progress(String message, boolean error);
        void finished(boolean ok);
    }

    public static final class Step {
        public final String send;
        final Pattern ok;        // null = don't wait
        final Pattern fail;      // null = nothing counts as failure
        final long timeoutMs;
        final boolean softTimeout;   // on timeout carry on instead of stopping

        public Step(String send, Pattern ok, Pattern fail, long timeoutMs, boolean softTimeout) {
            this.send = send;
            this.ok = ok;
            this.fail = fail;
            this.timeoutMs = timeoutMs;
            this.softTimeout = softTimeout;
        }
    }

    // What nodes print when a hop works or doesn't (BPQ, KA-Node, JNOS, KPC, FBB).
    public static final Pattern HOP_OK = Pattern.compile(
            "(?i)((^|[^a-z])connected to\\s|link made|\\bconnected\\b\\s*$)");
    public static final Pattern HOP_FAIL = Pattern.compile(
            "(?i)(failure with|failed|busy from|\\bbusy\\b|no route|not known|unknown (node|call|station)"
                    + "|sorry|timed? ?out|retry ?count|retried out|link (lost|failure)|no answer|disconnected from)");

    private final Io io;
    private final List<Step> steps = new ArrayList<>();
    private final StringBuilder heard = new StringBuilder();
    private String name = "";
    private int idx = -1;
    private long since;
    private boolean active;
    // Lines are queued here while locked and sent after the lock is released, so the
    // runner never holds its lock while waiting on the radio link (no lock-order deadlock).
    private final List<String> outbox = new ArrayList<>();

    private void flush() {
        List<String> out;
        synchronized (this) {
            if (outbox.isEmpty()) return;
            out = new ArrayList<>(outbox);
            outbox.clear();
        }
        for (String l : out) io.sendLine(l);
    }

    public ScriptRunner(Io io) {
        this.io = io;
    }

    public synchronized boolean active() {
        return active;
    }

    public synchronized String name() {
        return name;
    }

    public void start(String name, List<Step> list) {
        synchronized (this) {
            this.name = name;
            steps.clear();
            steps.addAll(list);
            idx = -1;
            active = true;
            next();
        }
        flush();
    }

    /** Text received on the link (any chunk, complete lines or a prompt still being typed). */
    public void onRx(String text) {
        synchronized (this) {
            onRxLocked(text);
        }
        flush();
    }

    private void onRxLocked(String text) {
        if (!active || idx < 0) return;
        heard.append(text);
        if (heard.length() > 4000) heard.delete(0, heard.length() - 4000);
        Step s = steps.get(idx);
        if (s.ok == null) return;
        String h = heard.toString();
        if (s.fail != null && s.fail.matcher(h).find()) {
            stop("stopped at step " + (idx + 1) + " (" + s.send + "): the node reported a problem", true);
            return;
        }
        if (s.ok.matcher(h).find()) next();
    }

    public void tick() {
        synchronized (this) {
            tickLocked();
        }
        flush();
    }

    private void tickLocked() {
        if (!active || idx < 0) return;
        Step s = steps.get(idx);
        if (s.ok == null) return;
        if (io.now() - since > s.timeoutMs) {
            if (s.softTimeout) next();
            else stop("stopped at step " + (idx + 1) + " (" + s.send + "): no answer after "
                    + (s.timeoutMs / 1000) + " s", true);
        }
    }

    /** The link went down, or the user stopped it. */
    public synchronized void cancel(String why) {
        if (active) stop(why, true);
    }

    private void next() {
        idx++;
        heard.setLength(0);
        if (idx >= steps.size()) {
            active = false;
            io.progress("*** " + name + ": done", false);
            io.finished(true);
            return;
        }
        Step s = steps.get(idx);
        since = io.now();
        io.progress("*** " + name + ": " + (idx + 1) + "/" + steps.size() + "  " + s.send, false);
        outbox.add(s.send);
        if (s.ok == null) next();
    }

    private void stop(String why, boolean error) {
        active = false;
        io.progress("*** " + name + " " + why, error);
        io.finished(false);
    }

    // ---------------------------------------------------------------- building scripts

    private static final Pattern CONNECT_CMD = Pattern.compile("(?i)^\\s*(c|conn|connect)\\s+\\S.*");

    /** Steps for the hops of a route (everything after the first station). */
    public static List<Step> routeSteps(List<String> hops) {
        List<Step> out = new ArrayList<>();
        for (int i = 0; i < hops.size(); i++) {
            String h = hops.get(i).trim();
            if (h.isEmpty()) continue;
            boolean last = i == hops.size() - 1;
            if (CONNECT_CMD.matcher(h).matches()) {
                out.add(new Step(h, HOP_OK, HOP_FAIL, 180_000, false));
            } else if (last) {
                out.add(new Step(h, null, null, 0, false));              // e.g. "bbs": just send it
            } else {
                out.add(new Step(h, Pattern.compile("[>:}\\]]\\s*$|\\n"), null, 60_000, true));  // wait for a prompt
            }
        }
        return out;
    }

    /**
     * Steps for sending a BBS message: "S CALL", subject, body lines, "/EX".
     * Waits for the BBS to ask for the subject and the text, but carries on if it asks differently.
     */
    public static List<Step> messageSteps(String sendCmd, String to, String subject, String body) {
        List<Step> out = new ArrayList<>();
        out.add(new Step(sendCmd.trim() + " " + to.trim().toUpperCase(Locale.US),
                Pattern.compile("(?i)(subj|title)"), Pattern.compile("(?i)(unknown|invalid|not allowed|error)"),
                30_000, true));
        out.add(new Step(subject, Pattern.compile("(?i)(message|text|enter|body|/ex|ctrl)"), null, 30_000, true));
        for (String line : body.replace("\r\n", "\n").split("\n", -1)) {
            out.add(new Step(line, null, null, 0, false));
        }
        out.add(new Step("/EX", Pattern.compile("(?i)(saved|sent|stored|accepted|msg|message|#\\d|>\\s*$)"),
                null, 60_000, true));
        return out;
    }

    /**
     * A saved route line: "FARBBS BBS: MYNODE > c 1 nodeb s > c nodec s > bbs".
     * Returns {name, first station, hop, hop...} or null.
     */
    public static List<String> parseRoute(String line) {
        String l = line.trim();
        if (l.isEmpty() || l.startsWith("#")) return null;
        int colon = l.indexOf(':');
        if (colon <= 0) return null;
        String name = l.substring(0, colon).trim();
        String[] parts = l.substring(colon + 1).split(">");
        if (parts.length < 1 || parts[0].trim().isEmpty()) return null;
        List<String> out = new ArrayList<>();
        out.add(name);
        for (String p : parts) out.add(p.trim());
        if (TermSession.parseTarget(out.get(1)) == null) return null;
        return out;
    }
}
