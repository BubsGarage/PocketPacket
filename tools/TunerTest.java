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
        final Map<Integer, byte[]> ch = new TreeMap<>();
        boolean up = true, silentSettings, refuseSlot, ignoreSelect, needsDual, staleStatus, inTx;
        int dropAt = -1, asked, writes;
        final Set<Integer> written = new TreeSet<>();

        Radio() {
            for (int i = 0; i < settings.length; i++) settings[i] = (byte) (0x5A + 7 * i);   // junk that must survive
            set(4, 6, 1, false);
            put(4, 146_730_000L, 146_130_000L, 10720, 0x54, "PALOMAR");
            put(6, 144_390_000L, 144_390_000L, 0, 0x54, "APRS");
            put(7, 145_050_000L, 145_050_000L, 0, 0x14, "PACKET");
            put(252, 446_000_000L, 446_000_000L, 0, 0x10, "");
        }

        void set(int a, int b, int dual, boolean scan) {
            settings[0] = (byte) ((a & 15) << 4 | (b & 15));
            settings[9] = (byte) ((a & 0xF0) | (b >> 4 & 15));
            settings[1] = (byte) ((settings[1] & 0x4F) | dual << 4 | (scan ? 0x80 : 0));
        }

        int a() { return (settings[0] >> 4 & 15) | (settings[9] & 0xF0); }
        int b() { return (settings[0] & 15) | (settings[9] & 15) << 4; }
        int dual() { return settings[1] >> 4 & 3; }
        int cur() { return dual() == 2 ? b() : a(); }

        void put(int id, long rx, long tx, int tone, int flags, String name) {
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
            ch.put(id, c);
        }

        long rx(int id) {
            byte[] c = ch.get(id);
            return (c[5] & 0x3FL) << 24 | (c[6] & 0xFF) << 16 | (c[7] & 0xFF) << 8 | (c[8] & 0xFF);
        }

        String state() {
            StringBuilder s = new StringBuilder(Arrays.toString(settings));
            for (byte[] c : ch.values()) s.append(Arrays.toString(c));
            return s.toString();
        }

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
                case 10: return reply(settings);
                case 11:
                    if (!ignoreSelect && !(needsDual && ((body[1] >> 4) & 3) == 0 && dual() != 0)) {
                        settings = body.clone();
                        writes++;
                    }
                    return silentSettings ? null : new byte[]{0};
                case 13:
                    byte[] c = ch.get(body[0] & 0xFF);
                    return c == null ? new byte[]{5} : reply(c);
                case 14:
                    if (refuseSlot) return new byte[]{5};
                    ch.put(body[0] & 0xFF, body.clone());
                    written.add(body[0] & 0xFF);
                    writes++;
                    return new byte[]{0, body[0]};
                case 20:
                    int n = staleStatus ? 4 : cur();
                    return new byte[]{0, (byte) (0x80 | (inTx ? 0x40 : 0) | dual() << 2 | ((settings[1] & 0x80) != 0 ? 2 : 0)),
                            (byte) (n << 4), 0, (byte) (n >> 4 << 2)};
                default: return new byte[]{1};
            }
        }

        @Override public boolean up() { return up; }
        @Override public void sleep(long ms) {}
    }

    static class Mem implements RadioTuner.Journal {
        String s;
        public String load() { return s; }
        public void save(String v) { s = v; }
        public void clear() { s = null; }
    }

    static final long F = 145_050_000L;

    static String fails(RadioTuner t, long hz) throws Exception {
        try {
            t.tune(hz);
            return null;
        } catch (RadioTuner.TuneException e) {
            return e.getMessage();
        }
    }

    public static void main(String[] x) throws Exception {
        Radio r = new Radio();
        Mem j = new Mem();
        RadioTuner t = new RadioTuner(r, j);
        String before = r.state();

        RadioTuner.Plan p = t.plan(F);
        ok(r.state().equals(before) && r.writes == 0 && j.s == null, "planning changes nothing");
        ok(!p.already && p.changes.size() == 4, "the plan lists frequency, mode, dual watch and power");
        for (String[] c : p.changes) System.out.println("          " + c[0] + ": " + c[1] + " -> " + c[2]);

        ok(t.tune(F) == RadioTuner.Check.RIGHT && r.cur() == 252 && r.rx(252) == F && r.dual() == 0, "tuned, and the radio says so");
        ok(RadioTuner.leftOn(j) == F, "remembers what it was left on");
        ok(t.check(F) == RadioTuner.Check.RIGHT, "check: right");
        r.put(252, 145_070_000L, 145_070_000L, 0, 0x54, "");
        ok(t.check(F) == RadioTuner.Check.WRONG, "check: someone typed another frequency");
        r.set(6, 6, 0, false);
        ok(t.check(F) == RadioTuner.Check.WRONG, "check: someone turned the knob");

        r = new Radio(); j = new Mem(); t = new RadioTuner(r, j);
        t.tune(F);
        t.putBack();
        ok(r.state().equals(before) && j.s == null, "put back: every byte of the radio is as it was");
        ok(r.written.equals(Collections.singleton(252)), "only the hidden slot was ever written: " + r.written);

        r = new Radio(); j = new Mem(); t = new RadioTuner(r, j);
        t.tune(F); t.tune(144_390_000L); t.retarget(144_390_000L);
        ok(r.rx(252) == 144_390_000L && RadioTuner.leftOn(j) == 144_390_000L, "tuned again to another frequency");
        t.putBack();
        ok(r.state().equals(before), "and still goes back to the first state");

        // every starting point
        int bad = 0, n = 0;
        for (int a : new int[]{4, 6, 7, 252}) for (int d = 0; d < 3; d++) for (int s = 0; s < 2; s++) {
            r = new Radio(); r.set(a, 6, d, s == 1); before = r.state(); j = new Mem(); t = new RadioTuner(r, j);
            n++;
            boolean good = t.tune(F) == RadioTuner.Check.RIGHT && r.cur() == 252;
            t.putBack();
            if (!good || !r.state().equals(before)) bad++;
        }
        ok(bad == 0, n + " starting points (channel, dual watch A/B, scan, typed frequency) all come back");

        // drop the link at every message, then reconnect
        r = new Radio(); r.set(4, 6, 2, true); before = r.state(); j = new Mem(); t = new RadioTuner(r, j);
        t.tune(F); int msgs = r.asked; t.putBack(); int all = r.asked;
        bad = 0;
        int lied = 0;
        for (int k = 0; k < all; k++) {
            r = new Radio(); r.set(4, 6, 2, true); r.dropAt = k; j = new Mem(); t = new RadioTuner(r, j);
            boolean said = false;
            try { t.tune(F); if (!r.up && k < msgs - 1) lied++; t.putBack(); } catch (RadioTuner.TuneException e) { said = true; }
            if (!said && !r.up && j.s != null) lied++;
            // the app may have been closed too: a new tuner with only the saved text
            r.up = true; r.dropAt = -1;
            Mem j2 = new Mem(); j2.s = j.s;
            new RadioTuner(r, j2).putBack();
            if (!r.state().equals(before) || j2.s != null) { bad++; System.out.println("          drop at " + k + " not restored"); }
        }
        ok(bad == 0, "dropped at each of " + all + " messages: always back after reconnecting");
        ok(lied == 0, "a drop is never reported as tuned or as put back");
        // drop during tuning, then again at every message of the repair
        bad = 0;
        for (int k = 0; k < msgs; k++) for (int m = 0; m < 14; m++) {
            r = new Radio(); r.set(4, 6, 2, true); r.dropAt = k; j = new Mem(); t = new RadioTuner(r, j);
            fails(t, F);
            r.up = true; r.asked = 0; r.dropAt = m;
            try { t.putBack(); } catch (RadioTuner.TuneException ignored) { }
            r.up = true; r.dropAt = -1;
            t.putBack();
            if (!r.state().equals(before)) bad++;
        }
        ok(bad == 0, "dropped twice, in the repair too: still comes back");

        // awkward radios
        before = new Radio().state();
        r = new Radio(); r.silentSettings = true; j = new Mem(); t = new RadioTuner(r, j);
        ok(t.tune(F) == RadioTuner.Check.RIGHT, "firmware that doesn't answer a settings write");
        r = new Radio(); r.refuseSlot = true; j = new Mem(); t = new RadioTuner(r, j);
        String m = fails(t, F);
        ok(m != null && r.state().equals(before), "radio refuses the frequency: " + m);
        r = new Radio(); r.ignoreSelect = true; j = new Mem(); t = new RadioTuner(r, j);
        m = fails(t, F);
        ok(m != null && r.state().equals(before) && j.s == null, "radio doesn't switch: " + m);
        r = new Radio(); r.needsDual = true; j = new Mem(); t = new RadioTuner(r, j);
        ok(t.tune(F) == RadioTuner.Check.RIGHT && r.dual() == 1 && r.a() == 252, "radio that won't drop dual watch: uses side A");
        t.putBack();
        ok(r.state().equals(before), "and goes back");
        r = new Radio(); r.staleStatus = true; j = new Mem(); t = new RadioTuner(r, j);
        ok(t.tune(F) == RadioTuner.Check.LOOK, "status names another channel: asks the user to look");
        r = new Radio(); r.ch.remove(252); j = new Mem(); t = new RadioTuner(r, j);
        ok(t.tune(F) == RadioTuner.Check.RIGHT, "slot never used before");
        t.putBack();
        ok(r.cur() == 4 && r.dual() == 1 && j.s == null, "and the channel comes back");
        r = new Radio(); j = new Mem(); t = new RadioTuner(r, j);
        ok(fails(t, 223_540_000L) != null && r.writes == 0, "a band the radio can't transmit on is refused before any change");
        r = new Radio(); r.set(7, 6, 0, false); t = new RadioTuner(r, new Mem());
        ok(t.plan(F).already, "already on it: nothing to change");

        // the user takes over
        r = new Radio(); j = new Mem(); t = new RadioTuner(r, j);
        t.tune(F); r.set(7, 6, 0, false); t.putBack();
        ok(r.a() == 7 && r.dual() == 1 && r.rx(252) == 446_000_000L && j.s == null, "user moved to another channel: that stays, the slot and dual watch go back");

        Mem junk = new Mem(); junk.s = "garbage;;";
        ok(RadioTuner.leftOn(junk) == 0, "a damaged note is ignored");
        byte[] msg = RadioTuner.message(13, new byte[]{5});
        ok(Arrays.equals(msg, new byte[]{0, 2, 0, 13, 5}) && RadioTuner.replyTo(msg) == -1
                && RadioTuner.replyTo(new byte[]{0, 2, (byte) 0x80, 13, 0}) == 13, "message layout");
        System.out.println(fails == 0 ? "TunerTest: all passed" : "TunerTest: " + fails + " FAILED");
        if (fails > 0) System.exit(1);
    }
}
