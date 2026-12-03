import com.bubsgarage.pocketpacket.core.*;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.*;

/**
 * Off-phone test for PocketPacket's AX.25 connected mode (Ax25Link).
 * Runs in simulated time against FakeNode, a separate, simpler AX.25 implementation that
 * behaves like a BPQ node, over a simulated 1200-baud channel that can lose frames and
 * route through a digipeater.
 *
 *   java LinkTest
 */
public class LinkTest {
    static final String ME = "N0CALL-7", NODE = "MYNODE", DIGI = "N0TEST-1";

    // ------------------------------------------------------------------ simulated time + channel
    static long now = 0;

    static final class Event {
        final long t;
        final Runnable r;
        final long seq;
        static long n;

        Event(long t, Runnable r) {
            this.t = t;
            this.r = r;
            this.seq = n++;
        }
    }

    static final PriorityQueue<Event> events = new PriorityQueue<>((a, b) ->
            a.t != b.t ? Long.compare(a.t, b.t) : Long.compare(a.seq, b.seq));

    static void at(long t, Runnable r) {
        events.add(new Event(t, r));
    }

    /** One transmitter per station: frames go out one after another, each taking air time. */
    static final class Station {
        long busyUntil = 0;
        final String name;

        Station(String name) {
            this.name = name;
        }
    }

    static Random rnd;
    static double loss;
    static boolean useDigi;
    static Ax25Link link;
    static FakeNode node;
    static final Station phone = new Station("phone"), nodeTx = new Station("node"), digiTx = new Station("digi");
    static int framesOnAir;
    static final List<String> trace = new ArrayList<>();

    static long airMs(byte[] f) {
        return 300 + (f.length + 4) * 8L * 1000 / 1200;    // TXDELAY + frame
    }

    static boolean viaModem;
    static int modemFrames, modemLost;

    /** Put the frame through the real modem: AFSK tones out, noise added, decoded back. */
    static byte[] throughModem(byte[] frame) {
        short[] pcm = new AfskModulator(48000, 0.5, 3).modulate(frame, 300, 30);
        Random r = new Random(frame.length * 31L + modemFrames);
        short[] noisy = new short[pcm.length + 4800];
        for (int i = 0; i < noisy.length; i++) {
            double v = (i < pcm.length ? pcm[i] : 0) + r.nextGaussian() * 2500;
            noisy[i] = (short) Math.max(-32768, Math.min(32767, v));
        }
        byte[][] got = new byte[1][];
        AfskDemodulator d = new AfskDemodulator(48000, f -> got[0] = f);
        d.process(noisy, noisy.length);
        modemFrames++;
        if (got[0] == null || !Arrays.equals(got[0], frame)) { modemLost++; return null; }
        return got[0];
    }

    static boolean viaKiss;

    /** Through KISS like a Bluetooth TNC: encode, chop into random BLE-sized pieces, decode. */
    static byte[] throughKiss(byte[] frame) {
        byte[] k = Kiss.encodeData(frame);
        byte[][] got = new byte[1][];
        Kiss.Decoder d = new Kiss.Decoder((port, f) -> got[0] = f);
        Random r = new Random(frame.length * 7L + framesOnAir);
        for (int i = 0; i < k.length; ) { int n = Math.min(k.length - i, 1 + r.nextInt(20)); d.feed(k, i, n); i += n; }
        return got[0];
    }

    static void transmit(Station from, byte[] frame) {
        if (viaKiss) {
            frame = throughKiss(frame);
            if (frame == null) throw new IllegalStateException("KISS lost a frame");
        }
        if (viaModem) {
            frame = throughModem(frame);
            if (frame == null) return;
        }
        long start = Math.max(now, from.busyUntil) + 50;
        long end = start + airMs(frame);
        from.busyUntil = end;
        framesOnAir++;
        final byte[] onAir = frame;
        at(end, () -> heard(from, onAir));
    }

    /** Everyone in range hears it (unless lost). Digipeater repeats unrepeated frames. */
    static void heard(Station from, byte[] frame) {
        Ax25Frame f = Ax25Frame.parse(frame);
        if (f == null) throw new IllegalStateException("bad frame on air");
        trace.add(String.format("%7.1fs %-5s %s", now / 1000.0, from.name, f.header()));
        // phone hears everything (including the node directly when using the digi)
        if (from != phone && rnd.nextDouble() >= loss) link.onFrame(f);
        if (from != nodeTx && rnd.nextDouble() >= loss) node.heard(f);
        // digipeater: repeat a frame whose next unrepeated hop is us
        if (useDigi && from != digiTx && rnd.nextDouble() >= loss) {
            int next = f.digiRepeated.indexOf(false);
            if (next >= 0 && f.digipeaters.get(next).equals(DIGI)) {
                byte[] rep = frame.clone();
                rep[14 + 7 * next + 6] |= (byte) 0x80;           // set the has-been-repeated bit
                transmit(digiTx, rep);
            }
        }
    }

    // ------------------------------------------------------------------ the node
    /** A small, separate AX.25 responder that behaves like a BPQ node. */
    static final class FakeNode {
        boolean answer = true, busy = false;
        boolean connected = false;
        int vs, va, vr;
        final byte[][] out = new byte[8][];
        final ArrayDeque<byte[]> q = new ArrayDeque<>();
        final StringBuilder got = new StringBuilder();
        final StringBuilder line = new StringBuilder();
        long t1 = -1;
        String peer = "";
        String[] path = new String[0];
        String disconnectReason = "";

        void heard(Ax25Frame f) {
            if (!answer || !f.destination.equals(NODE)) return;
            for (boolean r : f.digiRepeated) if (!r) return;
            peer = f.source;
            path = new String[f.digipeaters.size()];
            for (int i = 0; i < path.length; i++) path[i] = f.digipeaters.get(path.length - 1 - i);
            switch (f.kind) {
                case SABM:
                    if (busy) { send(false, 0x0F | 0x10, -1, null); return; }
                    send(false, 0x63 | (f.pollFinal ? 0x10 : 0), -1, null);
                    if (!connected) {
                        connected = true;
                        vs = va = vr = 0;
                        Arrays.fill(out, null);
                        q.clear();
                        text("MYNODE:N0CALL-9} Welcome to the MYNODE packet node in the hills.\r"
                                + "Type ? for commands, BBS for mail, CHAT to chat.\r");
                    }
                    break;
                case DISC:
                    send(false, 0x63 | 0x10, -1, null);
                    connected = false;
                    disconnectReason = "remote DISC";
                    t1 = -1;
                    break;
                case UA:
                case DM:
                    discT = -1;     // our DISC was answered
                    break;
                case I:
                    if (!connected) { if (f.pollFinal) send(false, 0x0F | 0x10, -1, null); return; }
                    ack(f.nr);
                    if (f.ns == vr) {
                        vr = (vr + 1) & 7;
                        String s = new String(f.info, StandardCharsets.ISO_8859_1);
                        got.append(s);
                        for (char c : s.toCharArray()) {
                            if (c == '\r') { command(line.toString()); line.setLength(0); }
                            else line.append(c);
                        }
                        if (q.isEmpty() || f.pollFinal) send(false, 0x01 | (vr << 5) | (f.pollFinal ? 0x10 : 0), -1, null);
                    } else {
                        send(false, 0x09 | (vr << 5) | (f.pollFinal ? 0x10 : 0), -1, null);   // REJ
                    }
                    pump();
                    break;
                case RR:
                case REJ:
                case RNR:
                    if (!connected) { if (f.command && f.pollFinal) send(false, 0x0F | 0x10, -1, null); return; }
                    ack(f.nr);
                    if (f.command && f.pollFinal) send(false, 0x01 | (vr << 5) | 0x10, -1, null);
                    if (f.kind == Ax25Frame.Kind.REJ || (!f.command && f.pollFinal)) {
                        resend = true;   // go back and resend everything not acked
                    }
                    pump();
                    break;
                default:
                    break;
            }
        }

        void command(String c) {
            String u = c.trim().toUpperCase(Locale.US);
            if (u.equals("BBS")) {
                StringBuilder sb = new StringBuilder("MYNODE BBS. Messages:\r");
                for (int i = 1; i <= 12; i++) sb.append(String.format("%4d  %-8s  Test bulletin number %d with some text%n\r", i, "N0CALL", i));
                sb.append("de SMBBS>\r");
                text(sb.toString());
            } else if (u.equals("B") || u.equals("BYE")) {
                text("73 de MYNODE\r");
                disconnectAfterSend = true;
            } else if (u.startsWith("ECHO ")) {
                text("You said: " + c.substring(5) + "\r");
            } else {
                text("MYNODE:N0CALL-9} " + (u.isEmpty() ? "" : "Unknown command " + u) + "\r");
            }
        }

        boolean disconnectAfterSend;

        void text(String s) {
            byte[] b = s.getBytes(StandardCharsets.ISO_8859_1);
            for (int i = 0; i < b.length; i += 128) q.add(Arrays.copyOfRange(b, i, Math.min(b.length, i + 128)));
            pump();
        }

        void ack(int nr) {
            while (va != nr && ((nr - va) & 7) <= ((vs - va) & 7)) {
                out[va] = null;
                va = (va + 1) & 7;
            }
            if (va == vs) t1 = -1;
            if (va == vs && q.isEmpty() && disconnectAfterSend) {
                disconnectAfterSend = false;
                send(true, 0x43 | 0x10, -1, null);
                connected = false;
                disconnectReason = "node said bye";
                discT = now + 8000;
                discTries = 1;
            }
        }

        void pump() {
            // resend what isn't acked (after a REJ / poll answer), then new frames, window 4
            int s = va;
            while (s != vs) {
                if (out[s] != null && resend) sendI(s, out[s]);
                s = (s + 1) & 7;
            }
            resend = false;
            while (connected && !q.isEmpty() && ((vs - va) & 7) < 4) {
                byte[] info = q.poll();
                out[vs] = info;
                sendI(vs, info);
                vs = (vs + 1) & 7;
            }
            if (va != vs && t1 < 0) t1 = now + 8000;
        }

        boolean resend;

        void sendI(int ns, byte[] info) {
            send(true, (vr << 5) | (ns << 1), 0xF0, info);
        }

        long discT = -1;
        int discTries;

        void tick() {
            if (discT >= 0 && now >= discT) {
                if (discTries++ < 10) { send(true, 0x43 | 0x10, -1, null); discT = now + 8000; }
                else discT = -1;
            }
            if (t1 >= 0 && now >= t1 && connected) {
                send(true, 0x01 | (vr << 5) | 0x10, -1, null);   // poll: RR command, P=1
                resend = true;
                t1 = now + 8000;
            }
        }

        void send(boolean cmd, int ctl, int pid, byte[] info) {
            transmit(nodeTx, Ax25Frame.encode(peer, NODE, path, cmd, ctl, pid, info));
        }
    }

    // ------------------------------------------------------------------ the phone side
    static final StringBuilder rx = new StringBuilder();
    static final List<String> events2 = new ArrayList<>();

    static void setup(long seed, double lossRate, boolean digi) {
        now = 0;
        events.clear();
        trace.clear();
        rx.setLength(0);
        events2.clear();
        framesOnAir = 0;
        rnd = new Random(seed);
        loss = lossRate;
        useDigi = digi;
        phone.busyUntil = nodeTx.busyUntil = digiTx.busyUntil = 0;
        node = new FakeNode();
        link = new Ax25Link(new Ax25Link.Io() {
            public void send(byte[] frame) { transmit(phone, frame); }
            public long now() { return now; }
        }, new Ax25Link.Events() {
            public void onConnected(String r) { events2.add("connected " + r); }
            public void onDisconnected(String r, String why) { events2.add("disconnected " + why); }
            public void onData(byte[] d) { rx.append(new String(d, StandardCharsets.ISO_8859_1)); }
            public void onStateChanged(Ax25Link.State s) { }
        });
    }

    /** Run simulated time until cond is true or the time limit passes. */
    static boolean runUntil(java.util.function.BooleanSupplier cond, long limitMs) {
        long end = now + limitMs;
        while (now < end) {
            if (cond.getAsBoolean()) return true;
            long next = now + 50;
            while (!events.isEmpty() && events.peek().t <= next) {
                Event e = events.poll();
                now = Math.max(now, e.t);
                e.r.run();
            }
            now = next;
            link.tick();
            node.tick();
        }
        return cond.getAsBoolean();
    }

    static int fails = 0;

    static void check(String name, boolean ok, String detail) {
        System.out.printf("  %-44s %s%s%n", name, ok ? "ok" : "FAIL", ok ? "" : "  " + detail);
        if (!ok) {
            fails++;
            int from = Math.max(0, trace.size() - 25);
            for (String t : trace.subList(from, trace.size())) System.out.println("      " + t);
        }
    }

    static void sendLine(String s) {
        link.send((s + "\r").getBytes(StandardCharsets.ISO_8859_1));
    }

    // ------------------------------------------------------------------ scenarios
    static void fullSession(String label, long seed, double lossRate, boolean digi) {
        setup(seed, lossRate, digi);
        String[] via = digi ? new String[]{DIGI} : new String[0];
        link.connect(ME, NODE, via);
        long t0 = now;
        long k = digi ? 5 : 1;      // through a digipeater everything takes longer
        boolean c = runUntil(() -> link.isConnected(), 120_000 * k);
        boolean welcome = c && runUntil(() -> rx.toString().contains("CHAT to chat.\r"), 180_000 * k);
        sendLine("BBS");
        boolean bbs = welcome && runUntil(() -> rx.toString().contains("de SMBBS>\r"), 300_000 * k);
        StringBuilder big = new StringBuilder("ECHO ");
        for (int i = 0; i < 40; i++) big.append("abcdefghij");      // 405-byte line, several frames
        sendLine(big.toString());
        boolean echo = bbs && runUntil(() -> rx.toString().contains("You said: " + big.substring(5) + "\r"), 300_000 * k);
        sendLine("BYE");
        boolean bye = echo && runUntil(() -> link.isIdle(), 300_000 * k);
        boolean textOk = node.got.toString().equals("BBS\r" + big + "\rBYE\r");
        String expectRx = expectedRx(big.toString());
        boolean rxOk = rx.toString().equals(expectRx);
        boolean nodeOff = !node.connected && events2.contains("disconnected REMOTE");
        check(label, c && welcome && bbs && echo && bye && textOk && rxOk && nodeOff,
                "connected=" + c + " welcome=" + welcome + " bbs=" + bbs + " echo=" + echo + " bye=" + bye
                        + " nodeGotExact=" + textOk + " phoneGotExact=" + rxOk + " events=" + events2);
        System.out.printf("      %.0f s simulated, %d frames on the air, events %s%n",
                (now - t0) / 1000.0, framesOnAir, events2);
    }

    static String expectedRx(String big) {
        FakeNode n = new FakeNode();
        StringBuilder sb = new StringBuilder("MYNODE:N0CALL-9} Welcome to the MYNODE packet node in the hills.\r"
                + "Type ? for commands, BBS for mail, CHAT to chat.\r");
        sb.append("MYNODE BBS. Messages:\r");
        for (int i = 1; i <= 12; i++) sb.append(String.format("%4d  %-8s  Test bulletin number %d with some text%n\r", i, "N0CALL", i));
        sb.append("de SMBBS>\r");
        sb.append("You said: ").append(big.substring(5)).append("\r");
        sb.append("73 de MYNODE\r");
        return sb.toString();
    }

    public static void main(String[] a) {
        if (a.length > 1 && a[0].equals("one")) {
            fullSession("seed " + a[1], Long.parseLong(a[1]), 0.25, true);
            for (String t : trace) System.out.println("      " + t);
            System.exit(0);
        }
        if (a.length > 0 && a[0].equals("stress")) {
            int bad = 0;
            for (long seed = 1000; seed < 1200; seed++) {
                int before = fails;
                java.io.PrintStream o = System.out;
                System.setOut(new java.io.PrintStream(new java.io.ByteArrayOutputStream()));
                fullSession("stress " + seed, seed, 0.25, seed % 2 == 0);
                System.setOut(o);
                if (fails > before) { bad++; System.out.println("  FAIL seed " + seed + " digi=" + (seed % 2 == 0) + " " + events2); }
            }
            System.out.println("stress: " + (200 - bad) + "/200 sessions completed exactly");
            System.exit(bad == 0 ? 0 : 1);
        }
        System.out.println("== AX.25 connected mode vs simulated node ==");
        fullSession("clean channel", 1, 0.0, false);
        fullSession("10% frames lost", 2, 0.10, false);
        fullSession("20% frames lost", 3, 0.20, false);
        fullSession("30% frames lost", 4, 0.30, false);
        fullSession("via digipeater, clean", 5, 0.0, true);
        fullSession("via digipeater, 10% lost", 6, 0.10, true);
        for (long seed = 100; seed < 120; seed++) {
            fullSession("20% lost, seed " + seed, seed, 0.20, false);
        }

        // busy: node answers with DM
        setup(7, 0, false);
        node.busy = true;
        link.connect(ME, NODE, null);
        runUntil(() -> link.isIdle(), 60_000);
        check("busy node -> BUSY", events2.contains("disconnected BUSY"), events2.toString());

        // no answer: nobody there
        setup(8, 0, false);
        node.answer = false;
        link.connect(ME, NODE, null);
        long t0 = now;
        runUntil(() -> link.isIdle(), 300_000);
        check("no node -> NO ANSWER after retries", events2.contains("disconnected NO ANSWER"), events2.toString());
        System.out.printf("      gave up after %.0f s (%d tries)%n", (now - t0) / 1000.0, framesOnAir);

        // we disconnect
        setup(9, 0.1, false);
        link.connect(ME, NODE, null);
        runUntil(() -> rx.toString().contains("CHAT to chat.\r"), 120_000);
        link.disconnect();
        runUntil(() -> link.isIdle(), 120_000);
        check("our /d -> DISC/UA", link.isIdle() && !node.connected && events2.contains("disconnected DISCONNECTED"),
                events2 + " node.connected=" + node.connected);

        // node vanishes mid-session
        setup(10, 0, false);
        link.connect(ME, NODE, null);
        runUntil(() -> rx.toString().contains("CHAT to chat.\r"), 120_000);
        node.answer = false;
        sendLine("BBS");
        runUntil(() -> link.isIdle(), 900_000);
        check("node goes off air -> LINK FAILED", events2.contains("disconnected LINK FAILED"), events2.toString());

        // every frame through KISS (Bluetooth TNC path), with some loss on the air
        viaKiss = true;
        fullSession("through KISS (Bluetooth TNC path)", 12, 0.0, false);
        fullSession("through KISS, 20% lost", 13, 0.2, false);
        viaKiss = false;

        // the full modem path: frames really modulated, then demodulated
        viaModem = true;
        fullSession("through the real modem (tones + noise)", 11, 0.0, false);
        System.out.printf("      %d frames through the modem, %d lost%n", modemFrames, modemLost);
        viaModem = false;
        System.out.println(fails == 0 ? "ALL PASSED" : fails + " FAILED");
        System.exit(fails == 0 ? 0 : 1);
    }
}
