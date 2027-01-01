package com.bubsgarage.pocketpacket.core;

import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Random;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Winlink email by APRS message, through Winlink's own APRS gateway, APRSLink (it answers as WLNK-1).
 * Written from Winlink's instructions: https://winlink.org/APRSLink. Plain Java: see tools/AprsLinkTest.java.
 *
 * Sending is "SP address subject", the text one packet at a time, then "/EX". Winlink asks for a login first if it
 * hasn't had one in about two hours: "Login [425]:" wants the 4th, 2nd and 5th characters of the account's password,
 * mixed with three made-up ones. The password itself never goes out.
 *
 * The packets, acks and repeats are AprsMessenger's. This only decides what comes next: nothing is sent until the
 * packet before it got there, and a message counts as sent only when Winlink says "Message sent to".
 */
public final class AprsLink {
    public static final String GATEWAY = "WLNK-1";
    /** As much as fits in one APRS message. */
    static final int LINE = 67;
    /** More packets of text than this is a job for a real Winlink gateway. */
    public static final int MAX_LINES = 10;
    /** How long Winlink gets to answer a packet it has acked. */
    static final long REPLY_MS = 3 * 60_000L, CONFIRM_MS = 5 * 60_000L;
    /** A list or a message comes as several packets; this long with nothing new and it's all here. */
    static final long QUIET_MS = 75_000L;
    private static final long LOGIN_MS = 2 * 3600_000L;

    public interface Io {
        long now();
        /** Winlink confirmed this message; it can go to the Sent folder. */
        void sent(String mid);
        /** Something to show, or a packet went out. */
        void changed();
    }

    public enum Job { NONE, SEND, LIST, READ }

    /** UNCONFIRMED: everything went out but Winlink never said "Message sent to", so it may or may not have gone. */
    public enum State { IDLE, WORKING, DONE, FAILED, STOPPED, UNCONFIRMED }

    /** One line of the list of waiting mail. */
    public static final class Waiting {
        public final int number;
        public final String text;

        Waiting(int n, String t) {
            number = n;
            text = t;
        }
    }

    /** A message worked out into packets, or what's wrong with it. */
    public static final class Plan {
        public final List<String> problems = new ArrayList<>();
        /** "SP ...", the text, "/EX": exactly what goes out. Empty if there's a problem. */
        public final List<String> packets = new ArrayList<>();
        public String address = "";
        /** True if the text had to be changed to fit what APRS can carry. */
        public boolean changed;
    }

    private final AprsMessenger messenger;
    private final Io io;
    private Random random = new SecureRandom();

    private Job job = Job.NONE;
    private State state = State.IDLE;
    private String mid = "", address = "", password = "", note = "", odd = "";
    private List<String> packets = new ArrayList<>();
    private int step;                               // the packet being worked on
    private AprsMessenger.Msg cur;                  // it, or the login answer, once sent
    private boolean loginAsked, loginWait;          // answered a login this time; waiting for "Hello"
    private boolean opened;                         // Winlink said "New message to"
    private long settledAt, lastNews;
    private int seen;                               // how many of the gateway's messages are dealt with
    private long loginUntil, draftUntil;
    private final List<Waiting> waiting = new ArrayList<>();
    private String listNote = "";
    private final List<String> reading = new ArrayList<>();
    private int readingNumber;

    public AprsLink(AprsMessenger m, Io io) {
        messenger = m;
        this.io = io;
    }

    void setRandom(Random r) {
        random = r;
    }

    // ================================================================ what goes out

    /** Works a Winlink message into packets. Nothing is sent. */
    public static Plan plan(WlMessage m) {
        Plan p = new Plan();
        int people = m.to().size() + m.cc().size();
        if (people != 1) p.problems.add(people == 0 ? "It has no address." : "It has " + people + " addresses. APRS can send to one at a time.");
        if (!m.files.isEmpty()) p.problems.add("It has an attachment. Only text can go by APRS.");
        String subject = clean(m.subject(), p).trim();
        if (subject.isEmpty()) p.problems.add("It has no subject.");
        if (people == 1) {
            p.address = WlMessage.display(m.to().isEmpty() ? m.cc().get(0) : m.to().get(0));
            if (!p.address.matches("[A-Za-z0-9._%+'@-]{3,}")) p.problems.add("APRS can't carry that address.");
        }
        String sp = "SP " + p.address + " " + subject;
        if (sp.length() > LINE) {
            p.problems.add("The address and subject are " + (sp.length() - LINE) + " character" + (sp.length() - LINE == 1 ? "" : "s")
                    + " too long together. Shorten the subject.");
        }
        List<String> lines = lines(clean(m.bodyText(), p), p);
        if (lines.isEmpty()) p.problems.add("It has no text.");
        if (lines.size() > MAX_LINES) {
            p.problems.add("It's too long for APRS: " + lines.size() + " packets of text, and " + MAX_LINES + " is the most.");
        }
        if (p.problems.isEmpty()) {
            p.packets.add(sp);
            p.packets.addAll(lines);
            p.packets.add("/EX");
        }
        return p;
    }

    /** Plain ASCII, without the three characters APRS messages can't have. */
    private static String clean(String s, Plan p) {
        String t = s.replace('\u2018', '\'').replace('\u2019', '\'').replace('\u201c', '"').replace('\u201d', '"')
                .replace("\u2013", "-").replace("\u2014", "-").replace("\u2026", "...").replace('\u00a0', ' ').replace('\t', ' ')
                .replace('|', '/').replace('~', '-').replace('{', '(').replace('}', ')').replace("\r", "");
        t = java.text.Normalizer.normalize(t, java.text.Normalizer.Form.NFD).replaceAll("\\p{M}+", "");
        t = t.replaceAll("[^\\x20-\\x7e\\n]+", "?");
        if (!t.equals(s.replace("\r", ""))) p.changed = true;
        return t;
    }

    private static List<String> lines(String body, Plan p) {
        List<String> out = new ArrayList<>();
        for (String l : body.split("\n")) {
            l = l.trim().replaceAll(" +", " ");
            while (!l.isEmpty()) {
                int cut = l.length();
                if (cut > LINE) {
                    cut = l.lastIndexOf(' ', LINE);
                    if (cut < 30) cut = LINE;
                }
                String one = l.substring(0, cut).trim();
                l = l.substring(cut).trim();
                // Winlink takes these for commands, and APRS takes "ack12" for an ack
                if (one.equalsIgnoreCase("P") || one.toUpperCase(Locale.US).startsWith("/EX")
                        || one.matches("(?i)(ack|rej)[A-Za-z0-9]{1,5}")) {
                    one = "\"" + one + "\"";
                    p.changed = true;
                }
                out.add(one);
            }
        }
        return out;
    }

    /**
     * The answer to "Login [425]:": those three characters of the password and three made-up ones, shuffled.
     * Null if the password can't answer it.
     */
    static String loginAnswer(String password, String digits, Random r) {
        List<Character> c = new ArrayList<>();
        for (char d : digits.toCharArray()) {
            int at = d - '1';
            if (at < 0 || at >= password.length()) return null;
            char x = password.charAt(at);
            if (x <= ' ' || x > '~' || x == '{' || x == '|' || x == '~') return null;
            c.add(x);
        }
        String fill = "ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnpqrstuvwxyz23456789";
        String s;
        do {
            List<Character> all = new ArrayList<>(c);
            while (all.size() < 6) all.add(fill.charAt(r.nextInt(fill.length())));
            Collections.shuffle(all, r);
            StringBuilder b = new StringBuilder();
            for (char x : all) b.append(x);
            s = b.toString();
        } while (s.matches("(?i)(ack|rej).*"));
        return s;
    }

    // ================================================================ starting and stopping

    /** Send a planned message. Returns why not, or null. */
    public synchronized String send(Plan p, String mid, String password) {
        if (!p.problems.isEmpty() || p.packets.isEmpty()) return "That message can't go by APRS";
        String no = start(Job.SEND, p.packets, password);
        if (no != null) return no;
        this.mid = mid;
        address = p.address;
        next();
        return null;
    }

    /** Ask for the list of waiting mail. */
    public synchronized String list(String password) {
        String no = start(Job.LIST, Collections.singletonList("L"), password);
        if (no != null) return no;
        waiting.clear();
        listNote = "";
        reading.clear();
        next();
        return null;
    }

    /** Ask for one message from the list. It stays in the Winlink mailbox. */
    public synchronized String read(int number, String password) {
        if (number < 1 || number > 9) return "No such message";
        String no = start(Job.READ, Collections.singletonList("R" + number), password);
        if (no != null) return no;
        reading.clear();
        readingNumber = number;
        next();
        return null;
    }

    private String start(Job j, List<String> what, String pass) {
        if (state == State.WORKING) return "Already busy with Winlink by APRS";
        if (pass.isEmpty()) return "Set your Winlink password first (WINLINK 8)";
        if (j != Job.SEND && draftOpen()) {
            return "Winlink still has your unfinished message open and would add this to it. Send the message again, or wait two hours";
        }
        job = j;
        state = State.WORKING;
        packets = new ArrayList<>(what);
        password = pass;
        step = 0;
        cur = null;
        loginAsked = loginWait = opened = false;
        note = odd = mid = address = "";
        seen = messenger.messages(GATEWAY).size();
        return null;
    }

    public synchronized void stop() {
        if (state != State.WORKING) return;
        if (cur != null) messenger.stop(cur);
        boolean last = job == Job.SEND && step == packets.size() - 1 && cur != null && !loginWait;
        if (last) {
            finish(State.UNCONFIRMED, "Stopped, but the last packet may already have reached Winlink, so the email may have gone. It's still in your Outbox.");
        } else {
            finish(State.STOPPED, job == Job.SEND ? "Stopped. Nothing was emailed, and it's still in your Outbox." : "Stopped.");
        }
    }

    // ================================================================ one thing after another

    private void next() {
        cur = messenger.send(GATEWAY, packets.get(step));
        settledAt = 0;
        lastNews = io.now();
        if (job == Job.SEND) draftUntil = io.now() + LOGIN_MS;
        io.changed();
    }

    private void finish(State s, String why) {
        state = s;
        note = why;
        password = "";
        io.changed();
    }

    private void fail(String why) {
        if (cur != null) messenger.stop(cur);
        finish(State.FAILED, why + (job == Job.SEND ? " Nothing was emailed, and it's still in your Outbox." : ""));
    }

    /** Call often: looks at what came in and sends what's next. */
    public synchronized void tick() {
        if (state != State.WORKING && state != State.UNCONFIRMED) return;
        List<AprsMessenger.Msg> all = messenger.messages(GATEWAY);
        for (; seen < all.size(); seen++) {
            AprsMessenger.Msg m = all.get(seen);
            if (!m.outgoing) heard(m.text.trim());
        }
        if (state != State.WORKING || cur == null) return;

        long now = io.now();
        if (cur.rejected) {
            fail("Winlink's gateway refused a packet.");
            return;
        }
        if (cur.failed) {
            if (job == Job.SEND && step == packets.size() - 1 && !loginWait) {
                finish(State.UNCONFIRMED, "The last packet got no ack, so the email may or may not have gone. It's still in your Outbox.");
            } else {
                fail("No ack. Either no igate heard you, or igates here don't pass replies back to RF.");
            }
            return;
        }
        if (!cur.acked) return;
        if (settledAt == 0) {
            settledAt = now;
            lastNews = Math.max(lastNews, now);
            io.changed();
        }
        if (loginWait) {
            if (now - settledAt > REPLY_MS) fail("Winlink didn't answer the login.");
            return;
        }
        if (job == Job.SEND) {
            boolean first = step == 0, last = step == packets.size() - 1;
            if (!first && !last) {                                  // text: an ack is all there is
                step++;
                next();
            } else if (first && opened) {
                step++;
                next();
            } else if (first && now - settledAt > REPLY_MS) {
                fail("Winlink got the first packet but didn't say it started a message." + oddly());
            } else if (last && now - settledAt > CONFIRM_MS) {
                finish(State.UNCONFIRMED, "Winlink never confirmed it, so the email may or may not have gone. It's still in your Outbox." + oddly());
            }
            return;
        }
        boolean some = job == Job.LIST ? !waiting.isEmpty() || !listNote.isEmpty() : !reading.isEmpty();
        if (some && now - lastNews > QUIET_MS) finish(State.DONE, "");
        else if (!some && now - settledAt > REPLY_MS) fail("Winlink got the request but no answer came back over the air.");
    }

    private String oddly() {
        return odd.isEmpty() ? "" : " It said: \"" + odd + "\".";
    }

    private static final Pattern LOGIN = Pattern.compile("(?i)^login\\s*\\[(\\d{3})\\].*");
    private static final Pattern ITEM = Pattern.compile("^(\\d)\\)\\s*(.+)$");

    /** One message from the gateway. */
    private void heard(String t) {
        String low = t.toLowerCase(Locale.US);
        if (low.startsWith("message sent to")) {
            // only for the message that's finishing now, and only if the address is ours
            boolean finishing = job == Job.SEND && (state == State.UNCONFIRMED || step == packets.size() - 1) && !loginWait;
            if (finishing && sameAddress(t.substring("message sent to".length()))) {
                if (cur != null) messenger.answered(cur);
                draftUntil = 0;
                String m = mid;
                finish(State.DONE, "Winlink says: " + t);
                io.sent(m);
            }
            return;
        }
        if (state != State.WORKING) return;
        if (low.startsWith("you have ") && low.contains("pending")) return;      // its once-a-day notice
        lastNews = io.now();

        Matcher l = LOGIN.matcher(t);
        if (l.matches()) {
            // Anyone can send a fake one to collect characters of the password, so: one answer each time you tap
            if (loginAsked) {
                if (loginWait) return;                                          // the same question again
                fail("Winlink asked for a second login.");
                return;
            }
            if (step > 0) {
                fail("Winlink logged you out partway.");
                return;
            }
            String a = loginAnswer(password, l.group(1), random);
            if (a == null) {
                fail("Winlink asked for characters " + l.group(1).replaceAll("(.)(.)(.)", "$1, $2 and $3")
                        + " of your password, and it's too short or has one APRS can't carry. Check WINLINK 8, or try again.");
                return;
            }
            messenger.answered(cur);
            loginAsked = loginWait = true;
            cur = messenger.send(GATEWAY, a);
            settledAt = 0;
            io.changed();
            return;
        }
        if (low.contains("invalid login") || low.contains("login failed")) {
            fail("Winlink refused the login: \"" + t + "\". Check your password (WINLINK 8) before trying again: a few wrong ones lock you out for a while.");
            return;
        }
        if (low.contains("login valid")) {
            loginUntil = io.now() + LOGIN_MS;
            if (!loginWait) return;
            messenger.answered(cur);
            loginWait = false;
            opened = false;
            next();                       // what was asked before the login; for SP that simply starts the message over
            return;
        }
        if (loginWait) {
            odd = t;
            return;
        }
        if (job == Job.SEND) {
            if (step == 0 && low.startsWith("new message to")) {
                messenger.answered(cur);
                opened = true;
            } else if (!low.startsWith("new message to")) {
                odd = t;
            }
        } else if (job == Job.LIST) {
            messenger.answered(cur);
            Matcher i = ITEM.matcher(t);
            if (i.matches()) {
                int n = Integer.parseInt(i.group(1));
                for (Waiting w : waiting) if (w.number == n) return;
                waiting.add(new Waiting(n, i.group(2).trim()));
            } else {
                listNote = low.contains("no messages") ? "No mail waiting." : t;
            }
        } else if (job == Job.READ) {
            messenger.answered(cur);
            reading.add(t);
        }
        io.changed();
    }

    /** " SMTP:a@b.com" or "N0CALL@winlink.org" against what we sent to; a long one may have been cut short. */
    private boolean sameAddress(String got) {
        String g = bare(got), a = bare(address);
        if (g.isEmpty() || a.isEmpty()) return false;
        return g.equals(a) || g.length() >= 20 && a.startsWith(g);
    }

    private static String bare(String s) {
        s = s.trim().toLowerCase(Locale.US);
        if (s.startsWith(":")) s = s.substring(1).trim();
        if (s.startsWith("smtp:")) s = s.substring(5).trim();
        while (s.endsWith(".")) s = s.substring(0, s.length() - 1);
        return s.endsWith("@winlink.org") ? s.substring(0, s.length() - 12) : s;
    }

    // ================================================================ for the screen

    public synchronized boolean busy() {
        return state == State.WORKING;
    }

    public synchronized State state() {
        return state;
    }

    public synchronized Job job() {
        return job;
    }

    /** The message being sent, or the last one; "" if the last job wasn't a send. */
    public synchronized String mid() {
        return mid;
    }

    /** How it ended, in words. */
    public synchronized String note() {
        return note;
    }

    /** True if Winlink may have a message of ours it's still waiting for the end of. */
    public synchronized boolean draftOpen() {
        return job == Job.SEND && state != State.DONE && state != State.WORKING && opened && io.now() < draftUntil;
    }

    public synchronized boolean loggedIn() {
        return io.now() < loginUntil;
    }

    /** "Packet 3 of 6: sending (try 2 of 5)". */
    public synchronized String progress() {
        if (state != State.WORKING || cur == null) return "";
        String what = loginWait ? "Logging in" : job == Job.SEND ? "Packet " + (step + 1) + " of " + packets.size()
                : job == Job.LIST ? "Asking for the list" : "Asking for message " + readingNumber;
        boolean some = job == Job.LIST ? !waiting.isEmpty() || !listNote.isEmpty() : job == Job.READ && !reading.isEmpty();
        return what + ": " + (cur.pending() ? "sending (try " + cur.tries + " of 5)" : some ? "getting the answer" : "waiting for Winlink");
    }

    /** How many packets of the message have got there. */
    public synchronized int delivered() {
        return job != Job.SEND ? 0 : state == State.DONE ? packets.size() : step;
    }

    public synchronized List<Waiting> waiting() {
        return new ArrayList<>(waiting);
    }

    public synchronized String listNote() {
        return listNote;
    }

    public synchronized List<String> reading() {
        return new ArrayList<>(reading);
    }

    public synchronized int readingNumber() {
        return readingNumber;
    }
}
