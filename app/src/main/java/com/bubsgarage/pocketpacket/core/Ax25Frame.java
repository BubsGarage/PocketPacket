package com.bubsgarage.pocketpacket.core;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** A parsed AX.25 frame (addresses, control field, PID, info). */
public final class Ax25Frame {
    public enum Kind { I, RR, RNR, REJ, SREJ, SABM, SABME, DISC, DM, UA, FRMR, UI, XID, TEST, UNKNOWN }

    public final String destination;
    public final String source;
    public final List<String> digipeaters;
    public final List<Boolean> digiRepeated;
    public final boolean command;      // true = command, false = response
    public final Kind kind;
    public final int control;
    public final boolean pollFinal;
    public final int ns;               // I frames
    public final int nr;               // I and S frames
    public final int pid;              // -1 if none
    public final byte[] info;

    private Ax25Frame(String dst, String src, List<String> digis, List<Boolean> rep, boolean cmd,
                      Kind kind, int control, boolean pf, int ns, int nr, int pid, byte[] info) {
        this.destination = dst;
        this.source = src;
        this.digipeaters = digis;
        this.digiRepeated = rep;
        this.command = cmd;
        this.kind = kind;
        this.control = control;
        this.pollFinal = pf;
        this.ns = ns;
        this.nr = nr;
        this.pid = pid;
        this.info = info;
    }

    /** Parse a frame without FCS. Returns null if it isn't valid AX.25. */
    public static Ax25Frame parse(byte[] f) {
        if (f.length < 15) return null;
        int p = 0;
        List<String> addrs = new ArrayList<>();
        List<Boolean> hbits = new ArrayList<>();
        boolean last = false;
        while (!last) {
            if (p + 7 > f.length || addrs.size() >= 10) return null;
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < 6; i++) {
                int c = (f[p + i] & 0xFF) >> 1;
                if ((f[p + i] & 1) != 0) return null;
                if (c != ' ') sb.append((char) c);
            }
            int ssidByte = f[p + 6] & 0xFF;
            int ssid = (ssidByte >> 1) & 0x0F;
            if (ssid != 0) sb.append('-').append(ssid);
            addrs.add(sb.toString());
            hbits.add((ssidByte & 0x80) != 0);
            last = (ssidByte & 1) != 0;
            p += 7;
        }
        if (addrs.size() < 2 || p >= f.length) return null;

        boolean cmd = hbits.get(0) && !hbits.get(1);
        int ctl = f[p++] & 0xFF;
        Kind kind;
        int ns = -1, nr = -1, pid = -1;
        boolean pf = (ctl & 0x10) != 0;
        if ((ctl & 1) == 0) {
            kind = Kind.I;
            ns = (ctl >> 1) & 7;
            nr = (ctl >> 5) & 7;
        } else if ((ctl & 3) == 1) {
            nr = (ctl >> 5) & 7;
            switch ((ctl >> 2) & 3) {
                case 0: kind = Kind.RR; break;
                case 1: kind = Kind.RNR; break;
                case 2: kind = Kind.REJ; break;
                default: kind = Kind.SREJ; break;
            }
        } else {
            switch (ctl & ~0x10) {
                case 0x2F: kind = Kind.SABM; break;
                case 0x6F: kind = Kind.SABME; break;
                case 0x43: kind = Kind.DISC; break;
                case 0x0F: kind = Kind.DM; break;
                case 0x63: kind = Kind.UA; break;
                case 0x87: kind = Kind.FRMR; break;
                case 0x03: kind = Kind.UI; break;
                case 0xAF: kind = Kind.XID; break;
                case 0xE3: kind = Kind.TEST; break;
                default: kind = Kind.UNKNOWN; break;
            }
        }
        if ((kind == Kind.I || kind == Kind.UI) && p < f.length) {
            pid = f[p++] & 0xFF;
        }
        byte[] info = new byte[f.length - p];
        System.arraycopy(f, p, info, 0, info.length);

        List<String> digis = new ArrayList<>(addrs.subList(2, addrs.size()));
        List<Boolean> rep = new ArrayList<>(hbits.subList(2, hbits.size()));
        return new Ax25Frame(addrs.get(0), addrs.get(1), digis, rep, cmd, kind, ctl, pf, ns, nr, pid, info);
    }

    /** Header in the style of a TNC monitor: SRC>DST,DIGI* <I C S2 R1 P> */
    public String header() {
        StringBuilder sb = new StringBuilder();
        sb.append(source).append('>').append(destination);
        for (int i = 0; i < digipeaters.size(); i++) {
            sb.append(',').append(digipeaters.get(i));
            if (digiRepeated.get(i)) sb.append('*');
        }
        sb.append(" <").append(kind.name());
        sb.append(command ? " C" : " R");
        if (ns >= 0) sb.append(" S").append(ns);
        if (nr >= 0) sb.append(" R").append(nr);
        if (pollFinal) sb.append(command ? " P" : " F");
        if (pid >= 0 && pid != 0xF0) sb.append(String.format(Locale.US, " pid=%02X", pid));
        sb.append('>');
        return sb.toString();
    }

    /**
     * Info field for the monitor: text with CR as newline and control characters as dots;
     * NET/ROM routing and node traffic decoded; other binary data (IP, compressed Winlink
     * transfers, ...) summarised instead of printed as junk.
     */
    public String infoText() {
        if (pid == NetRom.PID && info.length > 0) return NetRom.describe(this);
        if (pid == 0xCC) return "[IP datagram, " + info.length + " bytes]";
        if (pid == 0xCD) return "[ARP, " + info.length + " bytes]";
        return printable(info);
    }

    /** Readable text, or a one-line summary if the bytes are mostly binary. */
    public static String printable(byte[] info) {
        if (isBinary(info)) return "[" + info.length + " bytes of binary data]";
        StringBuilder sb = new StringBuilder(info.length);
        for (byte b : info) {
            int c = b & 0xFF;
            if (c == '\r') sb.append('\n');
            else if (c == '\n' || c == '\t') sb.append((char) c);
            else if (c < 0x20 || c == 0x7F) sb.append('.');
            else sb.append(new String(new byte[]{b}, StandardCharsets.ISO_8859_1));
        }
        return sb.toString();
    }

    /**
     * True when more than 1 byte in 10 is a control code (other than CR, LF, tab) or in the
     * 0x7F-0x9F range: real text, even with accented letters, almost never has those.
     */
    public static boolean isBinary(byte[] b) {
        if (b.length < 8) return false;
        int odd = 0;
        for (byte x : b) {
            int c = x & 0xFF;
            if ((c < 0x20 && c != '\r' && c != '\n' && c != '\t') || (c >= 0x7F && c <= 0x9F)) odd++;
        }
        return odd * 10 > b.length;
    }

    public boolean involves(String call) {
        String c = call.toUpperCase(Locale.US);
        if (source.equals(c) || destination.equals(c)) return true;
        String base = c.contains("-") ? c.substring(0, c.indexOf('-')) : c;
        return source.startsWith(base + "-") || source.equals(base)
                || destination.startsWith(base + "-") || destination.equals(base);
    }

    // ---- encoding (used by tests now, by the connected-mode stage later) ----

    public static byte[] encode(String dst, String src, String[] digis, boolean command, int control, int pid, byte[] info) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        int n = 2 + (digis == null ? 0 : digis.length);
        writeAddr(out, dst, command, n == 1);
        writeAddr(out, src, !command, n == 2);
        if (digis != null) {
            for (int i = 0; i < digis.length; i++) writeAddr(out, digis[i], false, i == digis.length - 1);
        }
        out.write(control);
        if (pid >= 0) out.write(pid);
        if (info != null) out.write(info, 0, info.length);
        return out.toByteArray();
    }

    private static void writeAddr(ByteArrayOutputStream out, String call, boolean hbit, boolean last) {
        String c = call.toUpperCase(Locale.US);
        int ssid = 0;
        int dash = c.indexOf('-');
        if (dash >= 0) {
            ssid = Integer.parseInt(c.substring(dash + 1));
            c = c.substring(0, dash);
        }
        for (int i = 0; i < 6; i++) {
            char ch = i < c.length() ? c.charAt(i) : ' ';
            out.write(ch << 1);
        }
        out.write((hbit ? 0x80 : 0) | 0x60 | (ssid << 1) | (last ? 1 : 0));
    }
}
