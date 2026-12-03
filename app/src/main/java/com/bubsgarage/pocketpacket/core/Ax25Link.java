package com.bubsgarage.pocketpacket.core;

import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.Locale;

/**
 * AX.25 v2.0 connected mode (modulo 8), one link at a time: what a TNC or Direwolf
 * does when you type "C MYNODE". Pure Java, no Android, driven by the caller:
 *
 *   - frames heard on the air go in through {@link #onFrame}
 *   - frames to transmit come out through {@link Io#send}
 *   - {@link #tick} is called often (every ~50 ms) to run the timers
 *
 * Follows the AX.25 2.0 state machine: SABM/UA/DM/DISC set-up and tear-down,
 * I frames with N(S)/N(R), RR/RNR/REJ, T1 retry with polling, T3 idle check,
 * N2 retries, window of K frames, and digipeater paths.
 */
public final class Ax25Link {

    public enum State { DISCONNECTED, CONNECTING, CONNECTED, TIMER_RECOVERY, DISCONNECTING }

    public interface Io {
        /** Queue one frame (no FCS) for transmission. */
        void send(byte[] frame);
        /** Milliseconds, monotonic. */
        long now();
    }

    public interface Events {
        void onConnected(String remote);
        /**
         * reason: "REMOTE" (the other station hung up), "DISCONNECTED" (you did), "CANCELLED"
         * (you stopped while calling), "BUSY", "NO ANSWER", "LINK FAILED", "RESET", "ABORTED"
         */
        void onDisconnected(String remote, String reason);
        void onData(byte[] data);
        void onStateChanged(State s);
    }

    // ---- control field values ----
    private static final int SABM = 0x2F, DISC = 0x43, DM = 0x0F, UA = 0x63, FRMR = 0x87;
    private static final int RR = 0x01, RNR = 0x05, REJ = 0x09;
    private static final int PF = 0x10;
    private static final int PID_TEXT = 0xF0;

    // ---- settings (TNC names) ----
    public int paclen = 128;       // max info bytes per I frame
    public int maxframe = 4;       // K: unacknowledged frames outstanding
    public int retries = 10;       // N2
    public int frackMs = 4000;     // T1 base, multiplied for digipeater hops
    public int ackDelayMs = 1500;  // T2: wait this long after the last I frame before acking
    public int checkMs = 180_000;  // T3: idle link check
    public int baud = 1200;

    private final Io io;
    private final Events ev;

    private State state = State.DISCONNECTED;
    private String myCall = "";
    private String remote = "";
    private String[] via = new String[0];

    private int vs, va, vr;            // send state, acknowledge state, receive state
    private int rc;                    // retry count
    private boolean peerBusy, rejSent, ackPending;
    private final byte[][] sent = new byte[8][];   // info of I frames not yet acked, by N(S)
    private final ArrayDeque<byte[]> outQueue = new ArrayDeque<>();

    private long t1 = -1, t2 = -1, t3 = -1;        // deadlines, -1 = stopped

    public Ax25Link(Io io, Events ev) {
        this.io = io;
        this.ev = ev;
    }

    // ================================================================ status

    public synchronized State state() {
        return state;
    }

    public synchronized String remote() {
        return remote;
    }

    public synchronized boolean isConnected() {
        return state == State.CONNECTED || state == State.TIMER_RECOVERY;
    }

    public synchronized boolean isIdle() {
        return state == State.DISCONNECTED;
    }

    /** Retry count shown while connecting / recovering. */
    public synchronized int retryCount() {
        return rc;
    }

    /** I frames sent but not yet acknowledged + bytes still waiting. */
    public synchronized int unacked() {
        return mod(vs - va);
    }

    public synchronized int queuedBytes() {
        int n = 0;
        for (byte[] b : outQueue) n += b.length;
        return n;
    }

    // ================================================================ requests from the user

    /** "C remote VIA digi1,digi2". */
    public synchronized void connect(String mine, String to, String[] digis) {
        if (state != State.DISCONNECTED) return;
        myCall = mine.toUpperCase(Locale.US);
        remote = to.toUpperCase(Locale.US);
        via = digis == null ? new String[0] : digis.clone();
        for (int i = 0; i < via.length; i++) via[i] = via[i].toUpperCase(Locale.US);
        resetSequence();
        outQueue.clear();
        rc = 1;
        sendU(SABM, true, true);
        startT1();
        setState(State.CONNECTING);
    }

    /** Queue text/data to send on the link (split into PACLEN pieces). */
    public synchronized void send(byte[] data) {
        if (!isConnected()) return;
        for (int i = 0; i < data.length; i += paclen) {
            outQueue.add(Arrays.copyOfRange(data, i, Math.min(data.length, i + paclen)));
        }
        pump();
    }

    public synchronized void disconnect() {
        switch (state) {
            case CONNECTING:
                stopAll();
                finish("CANCELLED");
                break;
            case CONNECTED:
            case TIMER_RECOVERY:
                outQueue.clear();
                rc = 1;
                sendU(DISC, true, true);
                stopT3();
                stopT2();
                startT1();
                setState(State.DISCONNECTING);
                break;
            case DISCONNECTING:
                stopAll();
                finish("DISCONNECTED");
                break;
            default:
                break;
        }
    }

    /** Drop the link at once without sending anything (radio side is going away). */
    public synchronized void abort() {
        if (state == State.DISCONNECTED) return;
        stopAll();
        finish("ABORTED");
    }

    // ================================================================ frames heard

    /**
     * Offer a frame heard on the air. Returns true if it belonged to this link.
     * Only frames addressed to us, from the remote, that have been through every
     * digipeater, are used.
     */
    public synchronized boolean onFrame(Ax25Frame f) {
        if (f == null || myCall.isEmpty()) return false;
        if (!f.destination.equals(myCall)) return false;
        for (Boolean rep : f.digiRepeated) if (!rep) return false;   // not yet repeated: wait for the digi

        boolean fromRemote = f.source.equals(remote);
        if (state == State.DISCONNECTED || !fromRemote) {
            // Not our link. Answer connect / disconnect requests with DM so the other side isn't left hanging.
            if (f.command && (f.kind == Ax25Frame.Kind.SABM || f.kind == Ax25Frame.Kind.SABME
                    || f.kind == Ax25Frame.Kind.DISC || (f.kind == Ax25Frame.Kind.I && f.pollFinal))) {
                byte[] dm = Ax25Frame.encode(f.source, myCall, reverse(f.digipeaters), false,
                        DM | (f.pollFinal ? PF : 0), -1, null);
                io.send(dm);
            }
            return state != State.DISCONNECTED && fromRemote;
        }

        switch (state) {
            case CONNECTING: inConnecting(f); break;
            case CONNECTED: inConnected(f, false); break;
            case TIMER_RECOVERY: inConnected(f, true); break;
            case DISCONNECTING: inDisconnecting(f); break;
            default: break;
        }
        return true;
    }

    private void inConnecting(Ax25Frame f) {
        switch (f.kind) {
            case UA:
                if (!f.pollFinal) return;
                stopT1();
                resetSequence();
                startT3();
                setState(State.CONNECTED);
                ev.onConnected(remote);
                break;
            case DM:
                if (!f.pollFinal) return;
                stopAll();
                finish("BUSY");
                break;
            case SABM:          // both sides connecting at once
                sendU(UA, false, f.pollFinal);
                stopT1();
                resetSequence();
                startT3();
                setState(State.CONNECTED);
                ev.onConnected(remote);
                break;
            case DISC:
                sendU(DM, false, f.pollFinal);
                break;
            default:
                break;
        }
    }

    private void inDisconnecting(Ax25Frame f) {
        switch (f.kind) {
            case UA:
            case DM:
                if (!f.pollFinal) return;
                stopAll();
                finish("DISCONNECTED");
                break;
            case SABM:
                sendU(DM, false, f.pollFinal);
                break;
            case DISC:
                sendU(UA, false, f.pollFinal);
                break;
            case I:
            case RR:
            case RNR:
            case REJ:
                if (f.command && f.pollFinal) sendU(DM, false, true);
                break;
            default:
                break;
        }
    }

    private void inConnected(Ax25Frame f, boolean recovery) {
        switch (f.kind) {
            case DISC:
                sendU(UA, false, f.pollFinal);
                stopAll();
                finish("REMOTE");
                return;
            case DM:
                stopAll();
                finish("REMOTE");
                return;
            case SABM:
                // Remote reset the link: accept and start over.
                sendU(UA, false, f.pollFinal);
                resetSequence();
                outQueue.clear();
                stopT1();
                startT3();
                setState(State.CONNECTED);
                return;
            case FRMR:
                stopAll();
                finish("RESET");
                return;
            case UA:
                return;
            case RR:
            case RNR:
            case REJ:
                peerBusy = f.kind == Ax25Frame.Kind.RNR;
                if (f.command && f.pollFinal) sendS(RR, false, true);
                if (!validNr(f.nr)) return;
                if (recovery) {
                    if (!f.command && f.pollFinal) {
                        // answer to our poll: we now know exactly what they have
                        stopT1();
                        ackTo(f.nr);
                        rc = 0;
                        setState(State.CONNECTED);
                        if (vs != va) retransmitFrom(va);
                        else startT3();
                    } else {
                        ackTo(f.nr);
                        if (f.kind == Ax25Frame.Kind.REJ) {
                            // keep recovering, but the REJ tells us what to resend after the poll answer
                        }
                    }
                } else {
                    checkAck(f.nr);
                    if (f.kind == Ax25Frame.Kind.REJ) {
                        retransmitFrom(va);
                    }
                }
                pump();
                return;
            case I:
                if (!validNr(f.nr)) return;
                if (recovery) ackTo(f.nr);
                else checkAck(f.nr);
                if (f.ns == vr) {
                    vr = mod(vr + 1);
                    rejSent = false;
                    if (f.info.length > 0) ev.onData(f.info);
                    if (f.pollFinal) {
                        sendS(RR, false, true);
                        stopT2();
                    } else {
                        ackPending = true;
                        t2 = io.now() + ackDelayMs;
                    }
                } else {
                    // out of sequence (lost frame, or a repeat of one we already have)
                    if (!rejSent) {
                        sendS(REJ, false, f.pollFinal);
                        rejSent = true;
                        stopT2();
                    } else if (f.pollFinal) {
                        sendS(RR, false, true);
                        stopT2();
                    }
                }
                pump();
                return;
            default:
                return;
        }
    }

    // ================================================================ timers

    public synchronized void tick() {
        long now = io.now();
        if (t2 >= 0 && now >= t2) {
            t2 = -1;
            if (ackPending && isConnected()) sendS(RR, false, false);
        }
        if (t1 >= 0 && now >= t1) {
            t1 = -1;
            onT1();
        }
        if (t3 >= 0 && now >= t3) {
            t3 = -1;
            if (state == State.CONNECTED) {
                rc = 0;
                enquiry();
                setState(State.TIMER_RECOVERY);
            }
        }
    }

    private void onT1() {
        switch (state) {
            case CONNECTING:
                if (rc >= retries) {
                    stopAll();
                    finish("NO ANSWER");
                } else {
                    rc++;
                    sendU(SABM, true, true);
                    startT1();
                    ev.onStateChanged(state);
                }
                break;
            case CONNECTED:
                rc = 1;
                enquiry();
                setState(State.TIMER_RECOVERY);
                break;
            case TIMER_RECOVERY:
                if (rc >= retries) {
                    sendU(DM, false, true);
                    stopAll();
                    finish("LINK FAILED");
                } else {
                    rc++;
                    enquiry();
                    ev.onStateChanged(state);
                }
                break;
            case DISCONNECTING:
                if (rc >= retries) {
                    stopAll();
                    finish("DISCONNECTED");
                } else {
                    rc++;
                    sendU(DISC, true, true);
                    startT1();
                }
                break;
            default:
                break;
        }
    }

    /** Ask the other side where it is: RR command with the poll bit. */
    private void enquiry() {
        sendS(RR, true, true);
        stopT2();
        startT1();
    }

    // ================================================================ sending

    /** Send new I frames while the window has room. */
    private void pump() {
        if (state != State.CONNECTED) return;
        while (!peerBusy && !outQueue.isEmpty() && mod(vs - va) < maxframe) {
            byte[] info = outQueue.poll();
            sent[vs] = info;
            sendI(vs, info);
            vs = mod(vs + 1);
            if (t1 < 0) {
                stopT3();
                startT1();
            }
        }
    }

    private void retransmitFrom(int from) {
        int n = mod(vs - from);
        for (int i = 0; i < n; i++) {
            int s = mod(from + i);
            if (sent[s] != null) sendI(s, sent[s]);
        }
        if (n > 0) {
            stopT3();
            startT1();
        }
    }

    private void sendI(int ns, byte[] info) {
        int ctl = (vr << 5) | (ns << 1);
        io.send(Ax25Frame.encode(remote, myCall, via, true, ctl, PID_TEXT, info));
        ackPending = false;
        stopT2();
    }

    private void sendS(int type, boolean command, boolean pf) {
        int ctl = (vr << 5) | (pf ? PF : 0) | type;
        io.send(Ax25Frame.encode(remote, myCall, via, command, ctl, -1, null));
        if (type == RR || type == REJ) ackPending = false;
    }

    private void sendU(int type, boolean command, boolean pf) {
        io.send(Ax25Frame.encode(remote, myCall, via, command, type | (pf ? PF : 0), -1, null));
    }

    // ================================================================ acknowledgements

    private boolean validNr(int nr) {
        return mod(nr - va) <= mod(vs - va);
    }

    /** Acknowledge frames up to nr; no timer changes. */
    private void ackTo(int nr) {
        while (va != nr) {
            sent[va] = null;
            va = mod(va + 1);
        }
    }

    /** Acknowledge in the normal (connected) state and manage T1/T3. */
    private void checkAck(int nr) {
        if (nr == va) {
            return;
        }
        ackTo(nr);
        rc = 0;
        if (va == vs) {
            stopT1();
            startT3();
        } else {
            startT1();
        }
    }

    // ================================================================ helpers

    private void startT1() {
        int hops = via.length;
        // round trip through the digipeaters plus air time for a full window at this baud rate
        long airMs = (long) maxframe * (paclen + 20) * 8L * 1000L / baud;
        t1 = io.now() + (long) frackMs * (2 * hops + 1) + airMs;
    }

    private void stopT1() {
        t1 = -1;
    }

    private void stopT2() {
        t2 = -1;
        ackPending = false;
    }

    private void startT3() {
        t3 = io.now() + checkMs;
    }

    private void stopT3() {
        t3 = -1;
    }

    private void stopAll() {
        t1 = t2 = t3 = -1;
    }

    private void resetSequence() {
        vs = va = vr = 0;
        rc = 0;
        peerBusy = rejSent = ackPending = false;
        Arrays.fill(sent, null);
    }

    private void finish(String reason) {
        String who = remote;
        outQueue.clear();
        resetSequence();
        setState(State.DISCONNECTED);
        ev.onDisconnected(who, reason);
    }

    private void setState(State s) {
        if (state != s) {
            state = s;
            ev.onStateChanged(s);
        }
    }

    private static int mod(int x) {
        return x & 7;
    }

    private static String[] reverse(java.util.List<String> digis) {
        String[] out = new String[digis.size()];
        for (int i = 0; i < out.length; i++) out[i] = digis.get(digis.size() - 1 - i);
        return out;
    }
}
