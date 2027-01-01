package com.bubsgarage.pocketpacket.core;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * APRS messaging: numbered messages that retry until the other station acks them,
 * automatic acks for messages to us (also for repeats, since our ack may have been lost),
 * duplicate suppression, and conversations per station.
 */
public final class AprsMessenger {

    public interface Io {
        /** Send one APRS info field (the frame wrapper: our call, tocall, path). */
        void send(String info);
        long now();
        void changed();
    }

    public static final class Msg {
        public final boolean outgoing;
        public final String other;     // the station we're talking with
        public final String text;
        public final String id;
        public final long time;
        public int tries;              // outgoing: times sent
        public boolean acked, failed, rejected;
        public boolean stopped;        // outgoing: we gave up on purpose

        /** Outgoing and not settled yet: it may still be sent again. */
        public boolean pending() {
            return outgoing && !acked && !failed && !rejected && !stopped;
        }

        long nextAt;
        public boolean unread;         // incoming

        Msg(boolean out, String other, String text, String id, long time) {
            this.outgoing = out;
            this.other = other;
            this.text = text;
            this.id = id;
            this.time = time;
        }
    }

    /** Seconds between tries: 30, 60, 120, 240, then give up. */
    static final int[] RETRY_S = {30, 60, 120, 240};
    private static final long DUP_MS = 30 * 60 * 1000L;
    /** Every retry of a message comes within about this long. */
    private static final long RETRY_MS = 10 * 60 * 1000L;

    private final Io io;
    private final Map<String, List<Msg>> convos = new LinkedHashMap<>();
    private final Map<String, Long> seen = new LinkedHashMap<>();
    private String myCall = "";
    private int nextId = 1;
    private boolean sentAny = false;

    public AprsMessenger(Io io) {
        this.io = io;
    }

    public synchronized void setMyCall(String call) {
        myCall = call == null ? "" : call.toUpperCase(Locale.US);
    }

    /**
     * Carry on numbering where the last run of the app left off. Starting at 1 every time would make a new
     * message look like a repeat of an old one to the other station. Only before the first message is sent.
     */
    public synchronized void startIdAt(int id) {
        if (!sentAny && id >= 1 && id <= 99999) nextId = id;
    }

    /** The number the next message gets; save it, and hand it to startIdAt next time. */
    public synchronized int nextId() {
        return nextId;
    }

    /** True if this same text to this station is still being sent (no ack yet, not given up). */
    public synchronized boolean sending(String to, String text) {
        for (Msg m : messages(to.trim())) {
            if (m.pending() && m.text.equals(text)) return true;
        }
        return false;
    }

    /** Queue a message; sent right away, then retried until acked. Returns the message. */
    public synchronized Msg send(String to, String text) {
        String other = to.trim().toUpperCase(Locale.US);
        String id = String.valueOf(nextId);
        nextId = nextId >= 99999 ? 1 : nextId + 1;
        sentAny = true;
        Msg m = new Msg(true, other, text, id, io.now());
        convo(other).add(m);
        transmit(m);
        io.changed();
        return m;
    }

    private void transmit(Msg m) {
        m.tries++;
        // after the last try, wait a minute for a late ack before calling it failed
        int wait = m.tries - 1 < RETRY_S.length ? RETRY_S[m.tries - 1] : 60;
        m.nextAt = io.now() + wait * 1000L;
        io.send(Aprs.messageInfo(m.other, m.text, m.id));
    }

    /** Don't send this one again. */
    public synchronized void stop(Msg m) {
        if (m.pending()) m.stopped = true;
    }

    /** The other station answered it, so it got there even if the ack was lost: no more repeats. */
    public synchronized void answered(Msg m) {
        if (m.pending()) m.acked = true;
    }

    /** Retries; call every second or so. */
    public void tick() {
        boolean changed = false;
        synchronized (this) {
            long now = io.now();
            for (List<Msg> l : convos.values()) {
                for (Msg m : l) {
                    if (!m.pending()) continue;
                    if (now >= m.nextAt) {
                        if (m.tries > RETRY_S.length) {
                            m.failed = true;
                            changed = true;
                        } else {
                            transmit(m);
                            changed = true;
                        }
                    }
                }
            }
        }
        if (changed) io.changed();
    }

    /** A decoded APRS packet. Returns true if it was a message for us. */
    public boolean onReport(Aprs.Report r) {
        if (r == null || myCall.isEmpty()) return false;
        boolean changed = false, forUs = false;
        synchronized (this) {
            if (!r.to.equalsIgnoreCase(myCall)) return false;
            String from = r.source;
            switch (r.type) {
                case ACK:
                case REJ:
                    for (Msg m : convo(from)) {
                        if (m.outgoing && m.id.equals(r.msgId) && !m.acked) {
                            if (r.type == Aprs.Type.ACK) m.acked = true;
                            else m.rejected = true;
                            changed = true;
                        }
                    }
                    break;
                case MESSAGE: {
                    forUs = true;
                    if (!r.msgId.isEmpty()) io.send(Aprs.ackInfo(from, r.msgId));   // ack every copy
                    // Number and text together: automatic stations use the same numbers again for new answers
                    String key = from + "|" + r.msgId + "|" + r.text;
                    Long t = seen.get(key);
                    long now = io.now();
                    if (t != null && now - t < DUP_MS && !askedAgain(from, t, now)) break;   // a repeat
                    seen.put(key, now);
                    if (seen.size() > 500) seen.remove(seen.keySet().iterator().next());
                    Msg m = new Msg(false, from, r.text, r.msgId, now);
                    m.unread = true;
                    convo(from).add(m);
                    changed = true;
                    break;
                }
                default:
                    break;
            }
        }
        if (changed) io.changed();
        return forUs;
    }

    /** The same words can be a new answer: we wrote to them since, and it's too late for a retry. */
    private boolean askedAgain(String from, long seenAt, long now) {
        if (now - seenAt < RETRY_MS) return false;
        for (Msg m : convo(from)) if (m.outgoing && m.time > seenAt) return true;
        return false;
    }

    private List<Msg> convo(String other) {
        List<Msg> l = convos.get(other);
        if (l == null) {
            l = new ArrayList<>();
            convos.put(other, l);
        }
        return l;
    }

    /** Stations we've talked with, most recent conversation first. */
    public synchronized List<String> conversations() {
        List<String> out = new ArrayList<>(convos.keySet());
        out.sort((a, b) -> Long.compare(last(b), last(a)));
        return out;
    }

    private long last(String other) {
        List<Msg> l = convos.get(other);
        return l == null || l.isEmpty() ? 0 : l.get(l.size() - 1).time;
    }

    public synchronized List<Msg> messages(String other) {
        List<Msg> l = convos.get(other.toUpperCase(Locale.US));
        return l == null ? new ArrayList<>() : new ArrayList<>(l);
    }

    public synchronized void markRead(String other) {
        List<Msg> l = convos.get(other.toUpperCase(Locale.US));
        if (l != null) for (Msg m : l) m.unread = false;
    }

    public synchronized int unread() {
        int n = 0;
        for (List<Msg> l : convos.values()) for (Msg m : l) if (m.unread) n++;
        return n;
    }

    public synchronized int unread(String other) {
        int n = 0;
        for (Msg m : messages(other)) if (m.unread) n++;
        return n;
    }

    public synchronized int pending() {
        int n = 0;
        for (List<Msg> l : convos.values())
            for (Msg m : l) if (m.pending()) n++;
        return n;
    }
}
