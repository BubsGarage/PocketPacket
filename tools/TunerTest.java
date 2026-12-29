import com.bubsgarage.pocketpacket.core.*;
import java.util.*;

/** Tuning the UV-Pro and putting it back, against a pretend radio.   java TunerTest */
public class TunerTest {
    static int fails = 0;

    static void ok(boolean b, String m) {
        System.out.println((b ? "  ok    " : "  FAIL  ") + m);
        if (!b) fails++;
    }

    /** Behaves like the radio as benlink and HTCommander document it. Can drop the link at the Nth message. */
    static class Radio implements RadioTuner.Port {
        byte[] settings = new byte[22];
        int region = 0;
        final Map<Integer, byte[]> ch = new TreeMap<>();      // group * 1000 + channel; 252 is in every group
        boolean up = true, silentSettings, refuseWrite, ignoreSelect, ignoreRegion, needsDual, staleStatus, inTx;
        int dropAt = -1, asked, writes;
        final Set<Integer> written = new TreeSet<>();

        Radio() {
            for (int i = 0; i < settings.length; i++) settings[i] = (byte) (0x5A + 7 * i);   // junk that must survive
            for (int g = 0; g < 6; g++) for (int i = 0; i < 30; i++) put(g, i, 0, 0, 0, 0, "");
            set(4, 6, 1, false);
            put(0, 4, 146_730_000L, 146_130_000L, 10720, 0x54, "PALOMAR");
            put(0, 6, 144_390_000L, 144_390_000L, 0, 0x54, "APRS");
            put(0, 9, 145_050_000L, 145_050_000L, 0, 0x55, "RX ONLY");       // right frequency, but can't transmit
            put(0, 10, 145_050_000L, 145_050_000L, 10000, 0x54, "TONE");     // or sends a tone
            put(0, 29, 446_000_000L, 446_000_000L, 0, 0x54, "LAST");
            put(1, 3, 145_050_000L, 145_050_000L, 0, 0x14, "NODE");
            put(0, 252, 446_100_000L, 446_100_000L, 0, 0x10, "");
        }

        int key(int id) { return id >= 252 ? id : region * 1000 + id; }

        void set(int a, int b, int dual, boolean scan) {
            settings[0] = (byte) ((a & 15) << 4 | (b & 15));
            settings[9] = (byte) ((a & 0xF0) | (b >> 4 & 15));
            settings[1] = (byte) ((settings[1] & 0x4F) | dual << 4 | (scan ? 0x80 : 0));
        }

        int a() { return (settings[0] >> 4 & 15) | (settings[9] & 0xF0); }
        int b() { return (settings[0] & 15) | (settings[9] & 15) << 4; }
        int dual() { return settings[1] >> 4 & 3; }
        int cur() { return dual() == 2 ? b() : a(); }

        void put(int g, int id, long rx, long tx, int tone, int flags, String name) {
            byte[] c = new byte[25];
            c[0] = (byte) id;
            for (int i = 0; i < 4; i++) {
                c[1 + i] = (byte) (tx >> (24 - 8 * i));
                c[5 + i] = (byte) (rx >> (24 - 8 * i));
            }
            c[9] = (byte) (tone >> 8);
            c[10] = (byte) tone;
            c[13] = (byte) flags;
            System.arraycopy(name.getBytes(), 0, c, 15, name.length());
            ch.put(id >= 252 ? id : g * 1000 + id, c);
        }

        long rx(int key) {
            byte[] c = ch.get(key);
            return (c[5] & 0x3FL) << 24 | (c[6] & 0xFF) << 16 | (c[7] & 0xFF) << 8 | (c[8] & 0xFF);
        }

        /** The frequency it's on now. */
        long on() { return rx(key(cur())); }

        String state() {
            StringBuilder s = new StringBuilder(region + Arrays.toString(settings));
            for (byte[] c : ch.values()) s.append(Arrays.toString(c));
            return s.toString();
        }

        /** Group and settings only: what goes back when a channel was added. */
        String where() { return region + Arrays.toString(settings); }

        static byte[] reply(byte[] b) {
            byte[] r = new byte[b.length + 1];
            System.arraycopy(b, 0, r, 1, b.length);
            return r;
        }

        @Override
        public byte[] ask(int cmd, byte[] body) {
            if (!up) return null;
            boolean drop = asked++ == dropAt;
            byte[] r = answer(cmd, body);
            if (drop) {           // the message got there; the answer didn't
                up = false;
                return null;
            }
            return r;
        }

        byte[] answer(int cmd, byte[] body) {
            switch (cmd) {
                case 4: return new byte[]{0, 1, 1, 4, 1, 9, 6, 0x30, 0x62, 30, 0x40};
                case 39: return new byte[]{0, 0x40, 0x6C, 0x40, (byte) 0x88, (byte) 0x80, (byte) 0x88, 0, (byte) 0xAE, (byte) 0x81, (byte) 0x90, 2, 8, 0, 0, 0, 0};
                case 60:
                    if (!ignoreRegion) region = body[0];
                    return null;                       // the radio never answers this one
                case 10: return reply(settings);
                case 11:
                    if (!ignoreSelect && !(needsDual && ((body[1] >> 4) & 3) == 0 && dual() != 0)) {
                        settings = body.clone();
                        writes++;
                    }
                    return silentSettings ? null : new byte[]{0};
                case 13:
                    byte[] c = ch.get(key(body[0] & 0xFF));
                    return c == null ? new byte[]{5} : reply(c);
                case 14:
                    if (refuseWrite) return new byte[]{5};
                    written.add(key(body[0] & 0xFF));
                    ch.put(key(body[0] & 0xFF), body.clone());
                    writes++;
                    return new byte[]{0, body[0]};
                case 20:
                    int n = staleStatus ? 4 : cur();
                    return new byte[]{0, (byte) (0x80 | (inTx ? 0x40 : 0) | dual() << 2 | ((settings[1] & 0x80) != 0 ? 2 : 0)),
                            (byte) (n << 4), (byte) (region >> 2), (byte) (n >> 4 << 2 | (region & 3) << 6)};
                default: return new byte[]{1};
            }
        }

        @Override public boolean up() { return up; }
        @Override public void sleep(long ms) {}
    }

    static class Mem implements RadioTuner.Journal {
        String s, seen;
        public String load() { return s; }
        public void save(String v) { s = v; }
        public void clear() { s = null; }
        public String loadSeen() { return seen; }
        public void saveSeen(String v) { seen = v; }
    }

    static final long F = 145_050_000L, A = 144_390_000L;
    static Radio r;
    static Mem j;
    static RadioTuner t;

    static void fresh() {
        r = new Radio();
        j = new Mem();
        t = new RadioTuner(r, j, x -> { });
    }

    static String fails(long hz) throws Exception {
        try {
            t.tune(hz);
            return null;
        } catch (RadioTuner.TuneException e) {
            return e.getMessage();
        }
    }

    public static void main(String[] x) throws Exception {
        final RadioTuner.Check RIGHT = RadioTuner.Check.RIGHT;
        // a channel that's already there
        fresh();
        String before = r.state();
        RadioTuner.Plan p = t.plan(A);
        ok(r.state().equals(before) && r.writes == 0 && j.s == null && !p.already, "planning changes nothing");
        for (String[] c : p.changes) System.out.println("          " + c[0] + ": " + c[1] + " -> " + c[2]);
        ok(t.tune(A) == RIGHT && r.cur() == 6 && r.on() == A && r.dual() == 0 && r.written.isEmpty(), "uses the saved channel, writes none");
        ok(RadioTuner.leftOn(j) == A && t.check(A) == RIGHT, "remembers it, and checks right");
        r.set(4, 6, 0, false);
        ok(t.check(A) == RadioTuner.Check.WRONG, "check: someone turned the knob");
        r.set(6, 6, 0, false); r.region = 1;
        ok(t.check(A) == RadioTuner.Check.WRONG, "check: someone changed the group");
        r.region = 0; t.putBack();
        ok(!r.state().equals("") && j.s == null, "put back");
        fresh(); t.tune(A); t.putBack();
        ok(r.state().equals(before) && j.s == null, "put back: every byte of the radio is as it was");

        // no channel for it: an empty one is filled and stays
        fresh();
        String where = r.where();
        p = t.plan(F);
        for (String[] c : p.changes) System.out.println("          " + c[0] + ": " + c[1] + " -> " + c[2]);
        ok(p.changes.get(0)[0].equals("NEW"), "says a new channel will be saved");
        ok(t.tune(F) == RIGHT && r.on() == F && r.cur() == 28 && r.written.equals(Collections.singleton(28)), "filled the last empty channel: " + r.written);
        ok(new String(r.ch.get(28), 15, 10).equals("PKT145.050") && (r.ch.get(28)[13] & 0x42) == 0x40, "named, with the power that was in use");
        t.putBack();
        ok(r.where().equals(where) && r.rx(28) == F && j.s == null, "radio back, the new channel stays");
        r.asked = 0; r.written.clear(); t.tune(F);
        ok(r.cur() == 28 && r.written.isEmpty() && r.asked < 15, "next time it uses that one, quickly (" + r.asked + " messages)");
        t.putBack();

        // in another group it has seen
        fresh(); r.region = 1; t.plan(A); r.region = 0;
        where = r.where(); before = r.state();
        ok(t.tune(F) == RIGHT && r.region == 1 && r.cur() == 3 && r.written.isEmpty(), "found in group 2 from an earlier read, no new channel");
        t.putBack();
        ok(r.state().equals(before), "group and channel back");
        r.put(1, 3, 146_520_000L, 146_520_000L, 0, 0x14, "CHANGED");
        before = r.state();
        String m = fails(F);
        ok(m != null && r.state().equals(before) && j.s == null, "that channel was changed since: " + m);
        ok(t.tune(F) == RIGHT && r.region == 0 && r.cur() == 28, "and the next try saves one instead");

        // full group, and never writing over anything
        fresh();
        for (int i = 0; i < 30; i++) if (r.rx(i) == 0) r.put(0, i, 446_500_000L, 446_500_000L, 0, 0x54, "FULL");
        before = r.state();
        m = fails(F);
        ok(m != null && r.state().equals(before), "no empty channel: " + m);

        // switching from one to the other
        fresh(); where = r.where();
        t.tune(F); t.tune(A);
        ok(r.on() == A && RadioTuner.leftOn(j) == A, "tuned again to another frequency");
        t.putBack();
        ok(r.where().equals(where), "and still goes back to the first state");

        // every starting point
        int bad = 0, n = 0;
        for (int g = 0; g < 3; g++) for (int a : new int[]{4, 6, 9, 252}) for (int d = 0; d < 3; d++) for (int s = 0; s < 2; s++) {
            fresh(); r.region = g; r.set(a, 6, d, s == 1); where = r.where();
            n++;
            boolean good = t.tune(F) == RIGHT && r.on() == F && r.cur() < 30;
            t.putBack();
            if (!good || !r.where().equals(where)) bad++;
        }
        ok(bad == 0, n + " starting points (group, channel, typed frequency, dual watch A/B, scan) all come back");

        // drop the link at every message, then reconnect. With a group change, and with a new channel.
        for (int mode = 0; mode < 2; mode++) {
            String known = mode == 0 ? "1:3=145050000" : null;
            fresh(); j.seen = known; r.set(4, 6, 2, true); where = r.where();
            t.tune(F); int msgs = r.asked; t.putBack(); int all = r.asked;
            bad = 0;
            int lied = 0;
            for (int k = 0; k < all; k++) {
                fresh(); j.seen = known; r.set(4, 6, 2, true); r.dropAt = k;
                boolean said = false;
                try { t.tune(F); if (!r.up && k < msgs - 1) lied++; t.putBack(); } catch (RadioTuner.TuneException e) { said = true; }
                if (!said && !r.up && j.s != null) lied++;
                r.up = true; r.dropAt = -1;                 // the app may have been closed too: only the saved text is left
                Mem j2 = new Mem(); j2.s = j.s;
                new RadioTuner(r, j2, q -> { }).putBack();
                boolean clean = r.written.isEmpty() || r.written.equals(Collections.singleton(28));
                if (!r.where().equals(where) || j2.s != null || !clean) { bad++; System.out.println("          drop at " + k + " not restored"); }
            }
            ok(bad == 0, (mode == 0 ? "other group" : "new channel") + ": dropped at each of " + all + " messages, always back after reconnecting");
            ok(lied == 0, "a drop is never reported as tuned or as put back");
            bad = 0;
            for (int k = 0; k <= msgs; k++) for (int q = 0; q < 16; q++) {
                fresh(); j.seen = known; r.set(4, 6, 2, true); r.dropAt = k;
                fails(F);
                r.up = true; r.asked = 0; r.dropAt = q;
                try { t.putBack(); } catch (RadioTuner.TuneException ignored) { }
                r.up = true; r.dropAt = -1;
                t.putBack();
                if (!r.where().equals(where)) bad++;
            }
            ok(bad == 0, "dropped twice, in the repair too: still comes back");
        }

        // awkward radios
        fresh(); r.silentSettings = true;
        ok(t.tune(A) == RIGHT, "firmware that doesn't answer a settings write");
        fresh(); before = r.state(); r.refuseWrite = true;
        m = fails(F);
        ok(m != null && r.state().equals(before), "radio refuses the new channel: " + m);
        fresh(); r.ignoreSelect = true;
        m = fails(A);
        ok(m != null && r.state().equals(before) && j.s == null, "radio doesn't switch: " + m);
        fresh(); j.seen = "1:3=145050000"; r.ignoreRegion = true;
        m = fails(F);
        ok(m != null && r.state().equals(before) && j.s == null, "group doesn't switch: " + m);
        fresh(); r.needsDual = true;
        ok(t.tune(A) == RIGHT && r.dual() == 1 && r.a() == 6, "radio that won't drop dual watch: uses side A");
        t.putBack();
        ok(r.state().equals(before), "and goes back");
        fresh(); r.staleStatus = true;
        ok(t.tune(A) == RadioTuner.Check.LOOK, "status names another channel: asks the user to look");
        fresh();
        ok(fails(223_540_000L) != null && r.writes == 0, "a band the radio can't transmit on is refused before any change");
        fresh(); r.set(6, 6, 0, false);
        ok(t.plan(A).already, "already on it: nothing to change");
        fresh(); r.put(0, 252, A, A, 0, 0x14, ""); r.set(252, 6, 0, false);
        ok(!t.plan(A).already, "on it, but typed in: moved to a channel, since typed frequencies don't send packets");

        // the user takes over
        fresh(); t.tune(A); r.set(9, 6, 0, false); before = r.state(); t.putBack();
        ok(r.state().equals(before) && j.s == null, "user moved to another channel: the radio is left alone");

        // what 2.0 may have left behind
        fresh(); before = r.state();
        String old = "1;145050000;" + hex(r.settings) + ";" + hex(r.ch.get(252));
        r.put(0, 252, F, F, 0, 0x14, ""); r.set(252, 6, 0, false); j.s = old;
        ok(RadioTuner.leftOn(j) == F, "sees what 2.0 left");
        t.putBack();
        ok(r.state().equals(before) && j.s == null, "and undoes it");

        Mem junk = new Mem(); junk.s = "garbage;;"; junk.seen = "x:y=z;;";
        ok(RadioTuner.leftOn(junk) == 0 && new RadioTuner(new Radio(), junk, q -> { }).tune(A) == RIGHT, "damaged notes are ignored");
        byte[] msg = RadioTuner.message(13, new byte[]{5});
        ok(Arrays.equals(msg, new byte[]{0, 2, 0, 13, 5}) && RadioTuner.replyTo(msg) == -1
                && RadioTuner.replyTo(new byte[]{0, 2, (byte) 0x80, 13, 0}) == 13, "message layout");
        System.out.println(fails == 0 ? "TunerTest: all passed" : "TunerTest: " + fails + " FAILED");
        if (fails > 0) System.exit(1);
    }

    static String hex(byte[] b) {
        StringBuilder s = new StringBuilder();
        for (byte c : b) s.append(String.format("%02x", c & 0xFF));
        return s.toString();
    }
}
