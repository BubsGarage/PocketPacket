package com.bubsgarage.pocketpacket.core;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/**
 * Puts a BTECH UV-Pro on a frequency by switching it to a saved channel, checks that it's really there, and
 * switches it back afterwards. Plain Java (no Android): the Bluetooth link is behind Port, so it's tested against
 * a pretend radio in tools/TunerTest.java.
 *
 * It looks for a channel that's already on the frequency: in the radio's current group, then in the groups it has
 * read before. If there's none, it saves one in an empty spot, and that one stays. A channel that has something in
 * it is never written. (2.0 used the radio's typed-frequency mode, but the radio doesn't transmit packets there.)
 * How the radio was is handed to Journal before the first change, so it can be switched back even after the
 * connection drops or the app is closed.
 *
 * Adapted from PocketRepeater (Bub's Garage, MIT): the message and channel layouts, switching groups, and filling
 * an empty channel. Written from what these projects document, with none of their code: benlink by Kyle Husmann
 * (Apache-2.0) for the protocol and the settings layout, and HTCommander by Ylian Saint-Hilaire (Apache-2.0) for
 * holding the radio on one channel during a session (dual watch and scan off, then all of it restored).
 */
public final class RadioTuner {
    /** The hidden slot behind the radio's "any frequency" mode. Only used to undo what 2.0 did. */
    static final int SLOT = 252;

    static final int GET_DEV_INFO = 4, READ_SETTINGS = 10, WRITE_SETTINGS = 11, READ_RF_CH = 13, WRITE_RF_CH = 14,
            GET_HT_STATUS = 20, READ_FREQ_RANGE = 39, SET_REGION = 60;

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

        /** The packet channels seen in each group, from earlier reads: "GROUP:CH=HZ,CH=HZ;GROUP:..." */
        String loadSeen();

        void saveSeen(String s);
    }

    /** What happened, step by step, for when something doesn't work. */
    public interface Log {
        void line(String s);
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
    private final Log log;

    public RadioTuner(Port p, Journal j, Log l) {
        port = p;
        journal = j;
        log = l;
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

        /** Nothing saved here, and the radio lets us use it. */
        boolean empty() {
            return rxHz() == 0 && txHz() == 0 && (b[14] & 0x80) == 0;
        }

        /** A new plain FM channel for this empty spot. Not in the scan list, so scanning stays as the user set it up. */
        Chan filled(long hz, int power) {
            Chan c = new Chan(new byte[b.length]);
            c.b[0] = b[0];
            for (int at = 1; at <= 5; at += 4) {                  // transmit, then receive; FM is 0 in the top 2 bits
                c.b[at] = (byte) (hz >> 24);
                c.b[at + 1] = (byte) (hz >> 16);
                c.b[at + 2] = (byte) (hz >> 8);
                c.b[at + 3] = (byte) hz;
            }
            c.b[13] = (byte) (0x10 | 0x04 | power);               // wide, "sign" (the UV-Pro sets it on every channel), power
            byte[] n = channelName(hz).getBytes(java.nio.charset.StandardCharsets.US_ASCII);
            System.arraycopy(n, 0, c.b, 15, Math.min(10, n.length));
            return c;
        }
    }

    /** "PKT145.050", ten characters at most. */
    static String channelName(long hz) {
        String m = GatewayList.mhz(hz);
        return m.length() <= 7 ? "PKT" + m : m.substring(0, Math.min(10, m.length()));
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

    /** What the radio says it's doing. */
    private static final class Status {
        int channel, region = -1;
        boolean tx, scan;
    }

    private Status status() throws InterruptedException {
        byte[] r = port.ask(GET_HT_STATUS, new byte[0]);
        if (r == null || r.length < 3 || r[0] != 0) return null;
        Status s = new Status();
        s.tx = (r[1] & 0x40) != 0;
        s.scan = (r[1] & 0x02) != 0;
        s.channel = (r[2] >> 4) & 0x0F;
        if (r.length >= 5) {
            s.channel |= (r[4] & 0x3C) << 2;
            s.region = (r[3] & 0x0F) << 2 | (r[4] & 0xC0) >> 6;
        }
        return s;
    }

    /** Is it transmitting this moment? No answer counts as no. */
    public boolean transmitting() throws InterruptedException {
        Status st = status();
        return st != null && st.tx;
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

    // ================================================================ finding the channel

    /** Where the frequency is, or will be: a channel in a group. */
    private static final class Spot {
        final int region, ch;
        final Chan was;              // what's there now; null when it's in a group that isn't showing
        final boolean fill;          // it's empty and has to be saved first

        Spot(int region, int ch, Chan was, boolean fill) {
            this.region = region;
            this.ch = ch;
            this.was = was;
            this.fill = fill;
        }
    }

    private int channels;            // in each group

    private void readInfo() throws InterruptedException, TuneException {
        byte[] info = ask(GET_DEV_INFO, new byte[]{3}, "radio info");
        // vendor 8, product 16, hw 8, fw 16, 6 flags + groups 6, 4 flags, channels 8
        channels = info.length > 8 ? info[8] & 0xFF : 0;
        if (channels < 1 || channels > 250) channels = 30;
        log.line("radio: product " + (info.length > 2 ? (info[1] & 0xFF) << 8 | (info[2] & 0xFF) : 0) + ", firmware "
                + (info.length > 5 ? (info[4] & 0xFF) + "." + (info[5] & 0xFF) : "?") + ", " + channels + " channels a group");
    }

    /** group -> channel -> Hz, from earlier reads. */
    private java.util.TreeMap<Integer, java.util.TreeMap<Integer, Long>> seen() {
        java.util.TreeMap<Integer, java.util.TreeMap<Integer, Long>> out = new java.util.TreeMap<>();
        String t = journal.loadSeen();
        if (t == null) return out;
        try {
            for (String g : t.split(";")) {
                int c = g.indexOf(':');
                if (c < 0) continue;
                java.util.TreeMap<Integer, Long> m = new java.util.TreeMap<>();
                for (String e : g.substring(c + 1).split(",")) {
                    int q = e.indexOf('=');
                    if (q > 0) m.put(Integer.parseInt(e.substring(0, q)), Long.parseLong(e.substring(q + 1)));
                }
                out.put(Integer.parseInt(g.substring(0, c)), m);
            }
        } catch (NumberFormatException e) {
            out.clear();
        }
        return out;
    }

    private void remember(int region, java.util.TreeMap<Integer, Long> chans) {
        java.util.TreeMap<Integer, java.util.TreeMap<Integer, Long>> all = seen();
        all.put(region, chans);
        StringBuilder sb = new StringBuilder();
        for (java.util.Map.Entry<Integer, java.util.TreeMap<Integer, Long>> g : all.entrySet()) {
            if (sb.length() > 0) sb.append(';');
            sb.append(g.getKey()).append(':');
            boolean first = true;
            for (java.util.Map.Entry<Integer, Long> e : g.getValue().entrySet()) {
                sb.append(first ? "" : ",").append(e.getKey()).append('=').append(e.getValue());
                first = false;
            }
        }
        journal.saveSeen(sb.toString());
    }

    /** Reads the showing group and picks the channel to use. Changes nothing. */
    private Spot locate(long hz, int region) throws InterruptedException, TuneException {
        java.util.TreeMap<Integer, Long> known = seen().get(region);
        if (known != null) {                                     // it was here last time: one read instead of thirty
            for (java.util.Map.Entry<Integer, Long> e : known.entrySet()) {
                if (e.getValue() != hz || e.getKey() >= channels) continue;
                Chan c = channel(e.getKey());
                if (c.isPacketOn(hz)) return new Spot(region, e.getKey(), c, false);
            }
        }
        java.util.TreeMap<Integer, Long> found = new java.util.TreeMap<>();
        Spot hit = null, empty = null;
        for (int i = 0; i < channels; i++) {
            Chan c;
            try {
                c = channel(i);
            } catch (TuneException e) {
                if (!port.up()) throw e;
                continue;                                        // one channel it won't show doesn't stop the rest
            }
            if (c.rxHz() > 0 && c.isPacketOn(c.rxHz())) found.put(i, c.rxHz());
            if (hit == null && c.isPacketOn(hz)) hit = new Spot(region, i, c, false);
            if (c.empty()) empty = new Spot(region, i, c, true); // the last one: out of the way
        }
        remember(region, found);
        if (hit != null) return hit;
        for (java.util.Map.Entry<Integer, java.util.TreeMap<Integer, Long>> g : seen().entrySet()) {
            if (g.getKey() == region || region < 0) continue;
            for (java.util.Map.Entry<Integer, Long> e : g.getValue().entrySet()) {
                if (e.getValue() == hz) return new Spot(g.getKey(), e.getKey(), null, false);
            }
        }
        if (empty != null) return empty;
        throw new TuneException("no channel is on " + GatewayList.mhz(hz) + " and this group has no empty one. "
                + "Clear a channel, or switch the radio to another group");
    }

    // ================================================================ planning

    /** Reads the radio and says what would change. Changes nothing. */
    public Plan plan(long hz) throws InterruptedException, TuneException {
        readInfo();
        if (!canTransmit(hz)) throw new TuneException("this radio can't transmit on " + GatewayList.mhz(hz) + " MHz");
        Settings s = settings();
        Status st = status();
        int region = st == null ? -1 : st.region;
        Chan now = channel(s.selected());
        log.line("now: group " + (region + 1) + ", " + describe(s.selected(), now) + ", A " + (s.channelA() + 1) + ", B "
                + (s.channelB() + 1) + ", dual " + s.dual() + ", scan " + s.scan());
        List<String[]> ch = new ArrayList<>();
        if (s.selected() < channels && now.isPacketOn(hz) && s.dual() == 0 && !s.scan()) {
            log.line("already on it");
            return new Plan(hz, true, ch);
        }
        Spot to = locate(hz, region);
        log.line("use: group " + (to.region + 1) + ", CH " + (to.ch + 1) + (to.fill ? " (empty, will be saved)" : ""));
        if (to.fill) ch.add(new String[]{"NEW", "CH " + (to.ch + 1) + " is empty", channelName(hz) + ", and it stays"});
        if (to.region != region) ch.add(new String[]{"GROUP", String.valueOf(region + 1), String.valueOf(to.region + 1)});
        if (to.region != region || to.ch != s.selected()) {
            ch.add(new String[]{"CHANNEL", describe(s.selected(), now),
                    to.was == null || to.fill ? "CH " + (to.ch + 1) + " " + GatewayList.mhz(hz) : describe(to.ch, to.was)});
        }
        if (s.dual() != 0) ch.add(new String[]{"DUAL WATCH", "on", "off"});
        if (s.scan()) ch.add(new String[]{"SCAN", "on", "off"});
        return new Plan(hz, false, ch);
    }

    private static String describe(int id, Chan c) {
        if (id == SLOT) return GatewayList.mhz(c.rxHz()) + " (typed in)";
        String n = c.name();
        return "CH " + (id + 1) + " " + GatewayList.mhz(c.rxHz()) + (n.isEmpty() ? "" : " " + n);
    }

    // ================================================================ tuning

    /**
     * Switches, then checks. If it can't be made sure, switches the radio back and says why. How it was is saved
     * first, and an earlier note that hasn't been used yet is kept: that's what the user's radio really looked like.
     */
    public Check tune(long hz) throws InterruptedException, TuneException {
        readInfo();
        if (!canTransmit(hz)) throw new TuneException("this radio can't transmit on " + GatewayList.mhz(hz) + " MHz");
        Settings s = settings();
        Status st = status();
        int region = st == null ? -1 : st.region;
        Spot to = locate(hz, region);
        Entry e = Entry.parse(journal.load());
        if (e != null && e.slot != null) throw new TuneException("the radio has to be put back first");       // left by 2.0
        e = e == null ? new Entry(hz, s.b, region, to.region, to.ch, true) : new Entry(hz, e.settings, e.region, to.region, to.ch, true);
        journal.save(e.toString());
        try {
            if (to.fill) fill(to, hz);
            if (to.region != region) {
                toRegion(to.region);
                if (!channel(to.ch).isPacketOn(hz)) {
                    java.util.TreeMap<Integer, Long> m = seen().get(to.region);
                    if (m != null) m.remove(to.ch);
                    remember(to.region, m == null ? new java.util.TreeMap<>() : m);
                    throw new TuneException("CH " + (to.ch + 1) + " in group " + (to.region + 1) + " isn't on "
                            + GatewayList.mhz(hz) + " any more. Try again");
                }
            }
            s = settings();
            // dual watch off is best (it can't wander to the other channel). If the radio won't have that, A selected.
            if (!select(s.with(to.ch, 0, false)) && !(s.dual() != 0 && select(s.with(to.ch, 1, false)))) {
                throw new TuneException("the radio didn't switch to CH " + (to.ch + 1));
            }
            Check c = Check.SILENT;
            for (int i = 0; i < 10; i++) {
                c = check(hz);
                if (c == Check.RIGHT) break;
                port.sleep(250);
            }
            log.line("check: " + c);
            if (c == Check.RIGHT || c == Check.LOOK) {
                journal.save(new Entry(hz, e.settings, e.region, to.region, to.ch, false).toString());
                return c;
            }
            throw new TuneException("the radio isn't on " + GatewayList.mhz(hz) + " MHz");
        } catch (TuneException x) {
            log.line("failed: " + x.getMessage());
            if (!port.up()) throw new TuneException("the Bluetooth connection dropped. Reconnect and PocketPacket puts the radio back");
            try {
                putBack();
            } catch (TuneException e2) {
                throw new TuneException(x.getMessage() + ", and it couldn't be put back yet: " + e2.getMessage());
            }
            throw new TuneException(x.getMessage() + ". It's back how it was");
        }
    }

    /** Saves the frequency in an empty channel, after looking once more that it really is empty. */
    private void fill(Spot to, long hz) throws InterruptedException, TuneException {
        Chan c = channel(to.ch);
        if (c.isPacketOn(hz)) return;
        if (!c.empty()) throw new TuneException("CH " + (to.ch + 1) + " isn't empty any more");
        Chan sel = channel(settings().selected());
        ask(WRITE_RF_CH, c.filled(hz, sel.power()).b, "saving the channel");
        for (int i = 0; i < 6; i++) {
            if (channel(to.ch).isPacketOn(hz)) {
                log.line("saved CH " + (to.ch + 1));
                java.util.TreeMap<Integer, Long> m = seen().get(to.region);
                if (m == null) m = new java.util.TreeMap<>();
                m.put(to.ch, hz);
                remember(to.region, m);
                return;
            }
            port.sleep(200);
        }
        throw new TuneException("the radio didn't save the new channel");
    }

    /** Switches channel group. The radio doesn't answer that, so its status is asked until it says so. */
    private void toRegion(int g) throws InterruptedException, TuneException {
        port.ask(SET_REGION, new byte[]{(byte) g});
        for (int i = 0; i < 20; i++) {
            Status st = status();
            if (st != null && st.region == g) {
                log.line("group " + (g + 1));
                port.sleep(300);
                return;
            }
            if (!port.up()) break;
            port.sleep(300);
        }
        throw new TuneException(port.up() ? "the radio didn't switch to group " + (g + 1) : "the Bluetooth connection dropped");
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

    /** Is the radio on this frequency right now, on the channel we put it on? */
    public Check check(long hz) throws InterruptedException {
        try {
            Entry e = Entry.parse(journal.load());
            Settings s = settings();
            if (s.scan() || e != null && s.selected() != e.toCh || !channel(s.selected()).isPacketOn(hz)) return Check.WRONG;
            Status st = status();
            if (st == null) return Check.LOOK;
            if (st.scan || e != null && st.region != e.toRegion) return Check.WRONG;
            return st.channel == s.selected() ? Check.RIGHT : Check.LOOK;
        } catch (TuneException x) {
            return Check.SILENT;
        }
    }

    // ================================================================ putting it back

    /** The frequency the radio was left on, in Hz, or 0 when there's nothing to put back. */
    public static long leftOn(Journal j) {
        Entry e = Entry.parse(j.load());
        return e == null ? 0 : e.hz;
    }

    /**
     * Switches the radio back. Safe to run again after a drop at any point. If the user has changed the channel or
     * group by hand since it was tuned, the radio is left alone.
     */
    public void putBack() throws InterruptedException, TuneException {
        Entry e = Entry.parse(journal.load());
        if (e == null) return;
        if (e.slot != null) {
            putBackOld(e);
            return;
        }
        Settings was = new Settings(e.settings), now = settings();
        Status st = status();
        if (st == null) throw new TuneException("the radio didn't answer (status)");
        if (!e.moving) {
            if (st.region != e.toRegion || now.selected() != e.toCh) {
                log.line("the user moved it: left alone");
                journal.clear();
                return;
            }
            // from here on the radio is halfway, and that's our doing: a second run mustn't take it for the user's
            journal.save(new Entry(e.hz, e.settings, e.region, e.toRegion, e.toCh, true).toString());
        }
        if (st.region != e.region && e.region >= 0) {
            toRegion(e.region);
            now = settings();
        }
        Settings want = now.with(was.channelA(), was.dual(), was.scan());
        if (!Arrays.equals(want.b, now.b) && !select(want)) throw new TuneException("the radio didn't switch back");
        log.line("put back: group " + (e.region + 1) + ", A " + (was.channelA() + 1) + ", dual " + was.dual());
        journal.clear();
    }

    /** Undoes what version 2.0 did: its typed-frequency slot, and the channel that was selected. */
    private void putBackOld(Entry e) throws InterruptedException, TuneException {
        Settings was = new Settings(e.settings), now = settings();
        if (now.channelA() == SLOT) {
            Settings want = now.with(was.channelA(), was.dual(), was.scan());
            if (!Arrays.equals(want.b, now.b) && !select(want)) throw new TuneException("the radio didn't switch back");
        }
        if (e.slot.length >= 25 && new Chan(e.slot).rxHz() > 0) ask(WRITE_RF_CH, e.slot, "putting the typed frequency back");
        journal.clear();
    }

    /** "2;HZ;SETTINGS;GROUP;TO GROUP;TO CHANNEL;1 while moving", or 2.0's "1;HZ;SETTINGS;SLOT". Bytes in hex. */
    private static final class Entry {
        final long hz;
        final byte[] settings, slot;
        final int region, toRegion, toCh;
        final boolean moving;

        Entry(long hz, byte[] settings, int region, int toRegion, int toCh, boolean moving) {
            this(hz, settings, null, region, toRegion, toCh, moving);
        }

        private Entry(long hz, byte[] settings, byte[] slot, int region, int toRegion, int toCh, boolean moving) {
            this.hz = hz;
            this.settings = settings;
            this.slot = slot;
            this.region = region;
            this.toRegion = toRegion;
            this.toCh = toCh;
            this.moving = moving;
        }

        static Entry parse(String s) {
            if (s == null) return null;
            String[] p = s.split(";", -1);
            try {
                if (p.length < 4) return null;
                byte[] st = unhex(p[2]);
                if (st.length < 10) return null;
                if (p[0].equals("1") && p.length == 4) return new Entry(Long.parseLong(p[1]), st, unhex(p[3]), 0, 0, SLOT, true);
                if (!p[0].equals("2") || p.length != 7) return null;
                return new Entry(Long.parseLong(p[1]), st, Integer.parseInt(p[3]), Integer.parseInt(p[4]),
                        Integer.parseInt(p[5]), p[6].equals("1"));
            } catch (NumberFormatException e) {
                return null;
            }
        }

        @Override
        public String toString() {
            return "2;" + hz + ";" + hex(settings) + ";" + region + ";" + toRegion + ";" + toCh + ";" + (moving ? 1 : 0);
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
