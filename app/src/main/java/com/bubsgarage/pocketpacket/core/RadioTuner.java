package com.bubsgarage.pocketpacket.core;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/**
 * Puts a BTECH UV-Pro on a frequency, checks that it's really there, and puts it back the way it was.
 * Plain Java (no Android): the Bluetooth link is behind Port, so it's tested against a pretend radio in
 * tools/TunerTest.java.
 *
 * It uses the radio's own "any frequency" memory (the one you get by holding *), which is a hidden slot past the
 * numbered channels. No saved channel is ever written. What was there before is handed to Journal before the
 * first write, so it can be put back even after the connection drops or the app is closed.
 *
 * Adapted from PocketRepeater (Bub's Garage, MIT): the message and channel layouts. Written from what these
 * projects document, with none of their code: benlink by Kyle Husmann (Apache-2.0) for the protocol and the
 * settings layout, and HTCommander by Ylian Saint-Hilaire (Apache-2.0) for the hidden slot and the band list.
 */
public final class RadioTuner {
    /** The hidden slot behind the radio's "any frequency" mode. */
    static final int SLOT = 252;

    static final int GET_DEV_INFO = 4, READ_SETTINGS = 10, WRITE_SETTINGS = 11, READ_RF_CH = 13, WRITE_RF_CH = 14,
            GET_HT_STATUS = 20, READ_FREQ_RANGE = 39;

    /** The radio's command link. */
    public interface Port {
        /** The reply's body (its first byte is the status, 0 = fine), or null when nothing came back. */
        byte[] ask(int command, byte[] body) throws InterruptedException;

        /** False once the link is gone. */
        boolean up();

        void sleep(long ms) throws InterruptedException;
    }

    /** Where the "before" is kept until the radio is back. It has to survive the app being closed. */
    public interface Journal {
        String load();

        void save(String s);

        void clear();
    }

    public static final class TuneException extends Exception {
        TuneException(String m) {
            super(m);
        }
    }

    public enum Check {
        /** The frequency reads back right and the radio says it's using it. */
        RIGHT,
        /** The frequency reads back right, but the radio's status names another channel: look at its screen. */
        LOOK,
        /** The radio is on something else. */
        WRONG,
        /** The radio didn't answer. */
        SILENT
    }

    /** What tuning would do, for the user to agree to. */
    public static final class Plan {
        public final long hz;
        public final boolean already;          // the radio is on it now: nothing to change
        public final List<String[]> changes;   // {what, from, to}

        Plan(long hz, boolean already, List<String[]> changes) {
            this.hz = hz;
            this.already = already;
            this.changes = changes;
        }
    }

    private final Port port;
    private final Journal journal;

    public RadioTuner(Port p, Journal j) {
        port = p;
        journal = j;
    }

    // ================================================================ the radio's records

    /** The settings block, changed only in the bits named here. Everything else goes back as it was read. */
    static final class Settings {
        final byte[] b;

        Settings(byte[] raw) {
            b = raw.clone();
        }

        int channelA() {
            return ((b[0] >> 4) & 0x0F) | (b[9] & 0xF0);
        }

        int channelB() {
            return (b[0] & 0x0F) | ((b[9] & 0x0F) << 4);
        }

        /** 0 = one channel, 1 = dual watch with A selected, 2 = with B selected. */
        int dual() {
            return (b[1] >> 4) & 3;
        }

        boolean scan() {
            return (b[1] & 0x80) != 0;
        }

        int selected() {
            return dual() == 2 ? channelB() : channelA();
        }

        Settings with(int channelA, int dual, boolean scan) {
            Settings s = new Settings(b);
            s.b[0] = (byte) ((b[0] & 0x0F) | ((channelA & 0x0F) << 4));
            s.b[9] = (byte) ((b[9] & 0x0F) | (channelA & 0xF0));
            s.b[1] = (byte) ((b[1] & 0x4F) | ((dual & 3) << 4) | (scan ? 0x80 : 0));
            return s;
        }
    }

    /** One channel record: 25 bytes (27 on DMR radios). */
    static final class Chan {
        final byte[] b;

        Chan(byte[] raw) {
            b = raw.clone();
        }

        private long word(int at) {
            return ((b[at] & 0xFFL) << 24) | ((b[at + 1] & 0xFF) << 16) | ((b[at + 2] & 0xFF) << 8) | (b[at + 3] & 0xFF);
        }

        long txHz() {
            return word(1) & 0x3FFFFFFF;
        }

        long rxHz() {
            return word(5) & 0x3FFFFFFF;
        }

        boolean fm() {
            return word(1) >> 30 == 0 && word(5) >> 30 == 0;
        }

        boolean tones() {
            return (b[9] | b[10] | b[11] | b[12]) != 0;
        }

        boolean wide() {
            return (b[13] & 0x10) != 0;
        }

        boolean txOff() {
            return (b[13] & 0x01) != 0;
        }

        /** High 0x40, medium 0x02, low neither. */
        int power() {
            return b[13] & 0x42;
        }

        String powerName() {
            return (power() & 0x40) != 0 ? "high" : (power() & 0x02) != 0 ? "medium" : "low";
        }

        String name() {
            int n = 15;
            while (n < 25 && b[n] != 0) n++;
            return new String(b, 15, n - 15, java.nio.charset.StandardCharsets.UTF_8).trim();
        }

        /** Plain FM simplex on this frequency, able to transmit: what packet needs. */
        boolean isPacketOn(long hz) {
            return rxHz() == hz && txHz() == hz && fm() && !tones() && wide() && !txOff();
        }

        Chan tunedTo(long hz, int power) {
            Chan c = new Chan(b);
            c.b[0] = (byte) SLOT;
            for (int at = 1; at <= 5; at += 4) {                  // transmit, then receive; FM is 0 in the top 2 bits
                c.b[at] = (byte) (hz >> 24);
                c.b[at + 1] = (byte) (hz >> 16);
                c.b[at + 2] = (byte) (hz >> 8);
                c.b[at + 3] = (byte) hz;
            }
            for (int i = 9; i <= 12; i++) c.b[i] = 0;             // no tones
            c.b[13] = (byte) ((b[13] & 0x8C) | 0x10 | power);     // wide, this power, transmit on, no talkaround
            c.b[14] = (byte) (b[14] & 0x0F);                      // nothing locked, not muted
            return c;
        }
    }

    // ================================================================ talking to it

    private byte[] ask(int cmd, byte[] body, String what) throws InterruptedException, TuneException {
        byte[] r = port.ask(cmd, body);
        if (r == null) throw new TuneException(port.up() ? "the radio didn't answer (" + what + ")" : "the Bluetooth connection dropped");
        if (r.length == 0 || r[0] != 0) throw new TuneException("the radio refused (" + what + (r.length > 0 ? ", code " + (r[0] & 0xFF) : "") + ")");
        return Arrays.copyOfRange(r, 1, r.length);
    }

    private Settings settings() throws InterruptedException, TuneException {
        byte[] b = ask(READ_SETTINGS, new byte[0], "settings");
        if (b.length < 10) throw new TuneException("the radio's settings came back too short");
        return new Settings(b);
    }

    private Chan channel(int id) throws InterruptedException, TuneException {
        byte[] b = ask(READ_RF_CH, new byte[]{(byte) id}, "channel");
        if (b.length < 25 || (b[0] & 0xFF) != id) throw new TuneException("the radio sent a different channel than asked");
        return new Chan(b);
    }

    /** {channel now in use, transmitting, scanning}, or null if the radio doesn't say. */
    private int[] status() throws InterruptedException {
        byte[] r = port.ask(GET_HT_STATUS, new byte[0]);
        if (r == null || r.length < 5 || r[0] != 0) return null;
        int ch = ((r[2] >> 4) & 0x0F) | ((r[4] & 0x3C) << 2);
        return new int[]{ch, (r[1] & 0x40) != 0 ? 1 : 0, (r[1] & 0x02) != 0 ? 1 : 0};
    }

    /** Is it transmitting this moment? No answer counts as no. */
    public boolean transmitting() throws InterruptedException {
        int[] st = status();
        return st != null && st[1] == 1;
    }

    /** True if the radio can transmit FM on this frequency, going by the bands it reports. */
    private boolean canTransmit(long hz) throws InterruptedException {
        byte[] r = port.ask(READ_FREQ_RANGE, new byte[]{0});
        if (r == null || r.length < 5 || r[0] != 0) {
            return (hz >= 144_000_000L && hz <= 148_000_000L) || (hz >= 420_000_000L && hz <= 450_000_000L);
        }
        for (int i = 1; i + 3 < r.length; i += 4) {
            int lo = ((r[i] & 0xFF) << 8) | (r[i + 1] & 0xFF), hi = ((r[i + 2] & 0xFF) << 8) | (r[i + 3] & 0xFF);
            long low = (lo & 0x3FFF) * 1_000_000L, high = (hi & 0x3FFF) * 1_000_000L;
            if (low == 0 || high == 0) break;
            if ((lo >> 14 & 3) == 2 && hz >= low && hz <= high) return true;
        }
        return false;
    }

    // ================================================================ planning

    /** Reads the radio and says what would change. Changes nothing. */
    public Plan plan(long hz) throws InterruptedException, TuneException {
        byte[] info = ask(GET_DEV_INFO, new byte[]{3}, "radio info");
        // vendor 8, product 16, hw 8, fw 16, 6 flags + groups 6, 4 flags, channels 8
        if (info.length >= 9 && (info[8] & 0xFF) > SLOT) throw new TuneException("this radio has no free-frequency slot");
        if (!canTransmit(hz)) throw new TuneException("this radio can't transmit on " + GatewayList.mhz(hz) + " MHz");
        Settings s = settings();
        Chan now = channel(s.selected());
        List<String[]> ch = new ArrayList<>();
        boolean already = now.isPacketOn(hz) && s.dual() == 0 && !s.scan();
        if (!now.isPacketOn(hz)) {
            ch.add(new String[]{"FREQUENCY", describe(s.selected(), now), GatewayList.mhz(hz)});
            ch.add(new String[]{"MODE", (now.fm() ? "FM" : "not FM") + (now.wide() ? " wide" : " narrow") + (now.tones() ? ", tone" : "")
                    + (now.rxHz() != now.txHz() ? ", offset" : ""), "FM wide, simplex, no tone"});
        }
        if (s.dual() != 0) ch.add(new String[]{"DUAL WATCH", "on", "off"});
        if (s.scan()) ch.add(new String[]{"SCAN", "on", "off"});
        if (!already) ch.add(new String[]{"POWER", now.powerName(), "same"});
        return new Plan(hz, already, ch);
    }

    private static String describe(int id, Chan c) {
        if (id == SLOT) return GatewayList.mhz(c.rxHz()) + " (typed in)";
        String n = c.name();
        return GatewayList.mhz(c.rxHz()) + " (CH " + (id + 1) + (n.isEmpty() ? "" : " " + n) + ")";
    }

    // ================================================================ tuning

    /**
     * Tunes, then checks. If it can't be made sure, puts the radio back and says why. The "before" is saved first,
     * and an earlier one that hasn't been put back yet is kept: that's what the user's radio really looked like.
     */
    public Check tune(long hz) throws InterruptedException, TuneException {
        if (!canTransmit(hz)) throw new TuneException("this radio can't transmit on " + GatewayList.mhz(hz) + " MHz");
        Settings s = settings();
        Chan now = channel(s.selected());
        Chan slot;
        try {
            slot = channel(SLOT);
        } catch (TuneException e) {
            if (!port.up()) throw e;
            slot = null;                                           // never used: some radios have nothing to show
        }
        if (Entry.parse(journal.load()) == null) {
            journal.save(new Entry(hz, s.b, slot == null ? new byte[0] : slot.b).toString());
        }
        try {
            Chan want = (slot != null ? slot : new Chan(new byte[now.b.length])).tunedTo(hz, now.power());
            ask(WRITE_RF_CH, want.b, "setting the frequency");
            if (!waitSlot(hz)) throw new TuneException("the radio didn't take the frequency");
            // dual watch off is best (it can't wander to the other channel). If the radio won't have that, A selected.
            if (!select(s.with(SLOT, 0, false)) && !(s.dual() != 0 && select(s.with(SLOT, 1, false)))) {
                throw new TuneException("the radio didn't switch to the frequency");
            }
            Check c = Check.SILENT;
            for (int i = 0; i < 6; i++) {
                c = check(hz);
                if (c == Check.RIGHT) return c;
                port.sleep(250);
            }
            if (c == Check.LOOK) return c;
            throw new TuneException("the radio isn't on " + GatewayList.mhz(hz) + " MHz");
        } catch (TuneException e) {
            if (!port.up()) throw new TuneException("the Bluetooth connection dropped. Reconnect and PocketPacket puts the radio back");
            try {
                putBack();
            } catch (TuneException e2) {
                throw new TuneException(e.getMessage() + ", and it couldn't be put back yet: " + e2.getMessage());
            }
            throw new TuneException(e.getMessage() + ". It's back how it was");
        }
    }

    private boolean waitSlot(long hz) throws InterruptedException, TuneException {
        for (int i = 0; i < 5; i++) {
            if (channel(SLOT).isPacketOn(hz)) return true;
            port.sleep(200);
        }
        return false;
    }

    /** Writes the settings and waits until they read back. Some firmware doesn't answer the write itself. */
    private boolean select(Settings want) throws InterruptedException, TuneException {
        byte[] r = port.ask(WRITE_SETTINGS, want.b);
        if (r != null && r.length > 0 && r[0] != 0) return false;
        for (int i = 0; i < 6; i++) {
            Settings s = settings();
            if (s.channelA() == want.channelA() && s.dual() == want.dual() && s.scan() == want.scan()) return true;
            port.sleep(200);
        }
        return false;
    }

    /** Is the radio on this frequency right now? */
    public Check check(long hz) throws InterruptedException {
        try {
            Settings s = settings();
            if (s.selected() != SLOT || s.scan() || !channel(SLOT).isPacketOn(hz)) return Check.WRONG;
            int[] st = status();
            if (st == null) return Check.LOOK;
            if (st[2] == 1) return Check.WRONG;
            return st[0] == SLOT ? Check.RIGHT : Check.LOOK;
        } catch (TuneException e) {
            return Check.SILENT;
        }
    }

    // ================================================================ putting it back

    /** The frequency the radio was left on, in Hz, or 0 when there's nothing to put back. */
    public static long leftOn(Journal j) {
        Entry e = Entry.parse(j.load());
        return e == null ? 0 : e.hz;
    }

    /** Remembers the newest frequency for messages; the "before" stays what it was. */
    public void retarget(long hz) {
        Entry e = Entry.parse(journal.load());
        if (e != null) journal.save(new Entry(hz, e.settings, e.slot).toString());
    }

    /**
     * Puts the radio back. Safe to run again after a drop at any point. If the user has moved the radio to another
     * channel by hand since, that choice is left alone and only the hidden slot is put back.
     */
    public void putBack() throws InterruptedException, TuneException {
        Entry e = Entry.parse(journal.load());
        if (e == null) return;
        Settings was = new Settings(e.settings), now = settings();
        if (now.selected() == SLOT || now.channelA() == SLOT) {
            Settings want = now.with(was.channelA(), was.dual(), was.scan());
            if (!Arrays.equals(want.b, now.b) && !select(want)) throw new TuneException("the radio didn't switch back");
        } else if (was.dual() != 0 && now.dual() == 0) {
            // their channel stays, only dual watch comes back
            if (!select(now.with(now.channelA(), 1, now.scan()))) throw new TuneException("dual watch didn't come back on");
        }
        if (e.slot.length >= 25) {
            Chan old = new Chan(e.slot);
            if (old.rxHz() > 0 && !same(channel(SLOT), old)) {
                ask(WRITE_RF_CH, old.b, "putting the frequency back");
                boolean ok = false;
                for (int i = 0; i < 5 && !ok; i++) {
                    ok = same(channel(SLOT), old);
                    if (!ok) port.sleep(200);
                }
                if (!ok) throw new TuneException("the radio didn't take its old frequency back");
            }
        }
        journal.clear();
    }

    /** The parts a person would notice; the radio may fill in spare bits itself. */
    private static boolean same(Chan a, Chan b) {
        for (int i = 1; i < 13; i++) if (a.b[i] != b.b[i]) return false;
        return (a.b[13] & 0x73) == (b.b[13] & 0x73) && ((a.b[14] ^ b.b[14]) & 0x10) == 0;
    }

    /** "1;HZ;SETTINGS;SLOT", the last two in hex. */
    private static final class Entry {
        final long hz;
        final byte[] settings, slot;

        Entry(long hz, byte[] settings, byte[] slot) {
            this.hz = hz;
            this.settings = settings;
            this.slot = slot;
        }

        static Entry parse(String s) {
            if (s == null) return null;
            String[] p = s.split(";", -1);
            try {
                if (p.length != 4 || !p[0].equals("1")) return null;
                byte[] st = unhex(p[2]);
                return st.length < 10 ? null : new Entry(Long.parseLong(p[1]), st, unhex(p[3]));
            } catch (NumberFormatException e) {
                return null;
            }
        }

        @Override
        public String toString() {
            return "1;" + hz + ";" + hex(settings) + ";" + hex(slot);
        }
    }

    static String hex(byte[] b) {
        StringBuilder sb = new StringBuilder();
        for (byte x : b) sb.append(String.format(Locale.US, "%02x", x & 0xFF));
        return sb.toString();
    }

    static byte[] unhex(String s) {
        byte[] out = new byte[s.length() / 2];
        for (int i = 0; i < out.length; i++) out[i] = (byte) Integer.parseInt(s.substring(2 * i, 2 * i + 2), 16);
        return out;
    }

    // ================================================================ messages on the Bluetooth link

    /** Group 2 (basic), command, body. */
    public static byte[] message(int command, byte[] body) {
        byte[] m = new byte[4 + body.length];
        m[1] = 2;
        m[2] = (byte) (command >> 8 & 0x7F);
        m[3] = (byte) command;
        System.arraycopy(body, 0, m, 4, body.length);
        return m;
    }

    /** The command a reply answers, or -1 if this isn't a reply. */
    public static int replyTo(byte[] m) {
        if (m == null || m.length < 5 || m[0] != 0 || m[1] != 2 || (m[2] & 0x80) == 0) return -1;
        return (m[2] & 0x7F) << 8 | (m[3] & 0xFF);
    }
}
