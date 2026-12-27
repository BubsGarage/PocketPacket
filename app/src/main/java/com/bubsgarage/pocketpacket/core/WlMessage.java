package com.bubsgarage.pocketpacket.core;

import java.io.ByteArrayOutputStream;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.TimeZone;

/**
 * A Winlink message (Winlink Message Structure, as in the B2F spec): header lines, a body and
 * optional attachments. Follows wl2k-go's fbb.Message (Martin Hebnes Pedersen LA5NTA, MIT).
 */
public final class WlMessage {
    /** Header lines in order, "Name: value" split into pairs. */
    public final List<String[]> headers = new ArrayList<>();
    public byte[] body = new byte[0];
    public final List<Attachment> files = new ArrayList<>();

    public static final class Attachment {
        public final String name;
        public final byte[] data;

        public Attachment(String name, byte[] data) {
            this.name = name;
            this.data = data;
        }
    }

    public static final String DATE_FORMAT = "yyyy/MM/dd HH:mm";

    // ================================================================ building

    /** A new private message from us. To/Cc: call signs or email addresses. */
    public static WlMessage create(String from, List<String> to, List<String> cc, String subject, String body, long when) {
        WlMessage m = new WlMessage();
        m.set("Mid", newMid(from, when));
        m.set("Date", formatDate(when));
        m.set("Type", "Private");
        m.set("From", address(from));
        for (String t : to) m.add("To", address(t));
        if (cc != null) for (String c : cc) m.add("Cc", address(c));
        m.set("Subject", encodeWord(subject.trim()));
        m.set("Mbo", from.toUpperCase(Locale.US));
        m.setBody(body);
        return m;
    }

    public void setBody(String text) {
        // CRLF line breaks, ISO-8859-1, nothing outside it
        String t = text.replace("\r\n", "\n").replace('\r', '\n');
        StringBuilder sb = new StringBuilder();
        for (String line : t.split("\n", -1)) {
            while (line.length() > 998) {
                sb.append(line, 0, 998).append("\r\n");
                line = line.substring(998);
            }
            sb.append(line).append("\r\n");
        }
        // one trailing line break, not two
        String s = sb.toString();
        while (s.endsWith("\r\n\r\n")) s = s.substring(0, s.length() - 2);
        body = latin1(s);
        set("Content-Transfer-Encoding", "8bit");
        set("Content-Type", "text/plain; charset=ISO-8859-1");
        set("Body", String.valueOf(body.length));
    }

    /**
     * Attaches a file: adds it to the message with its "File: size name" header (the order of the
     * File headers is the order the files follow the body). The name loses any folder part and
     * characters a Winlink client might choke on.
     */
    public void addFile(String name, byte[] data) {
        String n = cleanFileName(name);
        files.add(new Attachment(n, data));
        add("File", data.length + " " + encodeWord(n));
    }

    public static String cleanFileName(String name) {
        String n = name == null ? "" : name;
        int slash = Math.max(n.lastIndexOf('/'), n.lastIndexOf('\\'));
        if (slash >= 0) n = n.substring(slash + 1);
        StringBuilder sb = new StringBuilder();
        for (char c : n.toCharArray()) {
            if (c < 0x20 || c > 0xFF || c == ':' || c == '*' || c == '?' || c == '"' || c == '<' || c == '>' || c == '|') sb.append('_');
            else sb.append(c);
        }
        String out = sb.toString().trim();
        if (out.length() > 100) {
            int dot = out.lastIndexOf('.');
            String ext = dot > 0 && out.length() - dot <= 8 ? out.substring(dot) : "";
            out = out.substring(0, 100 - ext.length()) + ext;
        }
        return out.isEmpty() ? "attachment" : out;
    }

    /** Characters ISO-8859-1 can't hold become '?' (the Winlink body is single-byte). */
    static byte[] latin1(String s) {
        byte[] out = new byte[s.length()];
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            out[i] = (byte) (c <= 0xff ? c : '?');
        }
        return out;
    }

    /** "user@winlink.org" -> USER; other email -> SMTP:email; call sign upper case. */
    public static String address(String a) {
        a = a.trim();
        int at = a.indexOf('@');
        if (a.regionMatches(true, 0, "SMTP:", 0, 5)) return "SMTP:" + a.substring(5);
        if (at < 0) return a.toUpperCase(Locale.US);
        if (a.substring(at + 1).equalsIgnoreCase("winlink.org")) return a.substring(0, at).toUpperCase(Locale.US);
        return "SMTP:" + a;
    }

    /** How an address reads to a person: call sign, or the email without "SMTP:". */
    public static String display(String a) {
        return a.regionMatches(true, 0, "SMTP:", 0, 5) ? a.substring(5) : a;
    }

    static String newMid(String call, long when) {
        try {
            MessageDigest md = MessageDigest.getInstance("MD5");
            md.update((when + "-" + System.nanoTime() + "-" + call).getBytes(StandardCharsets.UTF_8));
            byte[] h = md.digest();
            String alpha = "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567";
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < 12; i++) sb.append(alpha.charAt((h[i] & 0xff) % 32));
            return sb.toString();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    public static String formatDate(long when) {
        SimpleDateFormat f = new SimpleDateFormat(DATE_FORMAT, Locale.US);
        f.setTimeZone(TimeZone.getTimeZone("UTC"));
        return f.format(new Date(when));
    }

    // ================================================================ headers

    public String get(String name) {
        for (String[] h : headers) if (h[0].equalsIgnoreCase(name)) return h[1];
        return "";
    }

    public List<String> all(String name) {
        List<String> out = new ArrayList<>();
        for (String[] h : headers) if (h[0].equalsIgnoreCase(name)) out.add(h[1]);
        return out;
    }

    public void set(String name, String value) {
        for (String[] h : headers) {
            if (h[0].equalsIgnoreCase(name)) {
                h[1] = value;
                return;
            }
        }
        headers.add(new String[]{name, value});
    }

    public void add(String name, String value) {
        headers.add(new String[]{name, value});
    }

    public String mid() {
        return get("Mid");
    }

    public String subject() {
        return decodeWords(get("Subject"));
    }

    public String from() {
        return get("From");
    }

    public List<String> to() {
        return all("To");
    }

    public List<String> cc() {
        return all("Cc");
    }

    /** Message time (ms) from the Date header, 0 if unreadable. */
    public long date() {
        String d = get("Date").trim();
        String[] formats = {DATE_FORMAT, "yyyy.MM.dd HH:mm", "yyyy-MM-dd HH:mm", "yyyyMMddHHmmss"};
        for (String fmt : formats) {
            try {
                SimpleDateFormat f = new SimpleDateFormat(fmt, Locale.US);
                f.setTimeZone(TimeZone.getTimeZone("UTC"));
                f.setLenient(false);
                return f.parse(d).getTime();
            } catch (Exception ignored) {
            }
        }
        return 0;
    }

    public String bodyText() {
        String ct = get("Content-Type").toLowerCase(Locale.US);
        Charset cs = ct.contains("utf-8") ? StandardCharsets.UTF_8 : StandardCharsets.ISO_8859_1;
        return new String(body, cs).replace("\r\n", "\n");
    }

    public String validate() {
        if (mid().isEmpty() || mid().length() > 12) return "bad message ID";
        if (to().isEmpty() && cc().isEmpty()) return "no recipient";
        if (from().isEmpty()) return "no From";
        if (body.length == 0) return "empty message";
        if (get("Subject").isEmpty()) return "no subject";
        if (get("Subject").length() > 128) return "subject too long";
        return null;
    }

    // ================================================================ wire format

    public byte[] toBytes() {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        StringBuilder h = new StringBuilder();
        h.append("Mid: ").append(mid()).append("\r\n");
        for (String[] kv : headers) {
            if (kv[0].equalsIgnoreCase("Mid")) continue;
            h.append(kv[0]).append(": ").append(kv[1].trim()).append("\r\n");
        }
        h.append("\r\n");
        out.write(h.toString().getBytes(StandardCharsets.ISO_8859_1), 0, h.length());
        out.write(body, 0, body.length);
        if (!files.isEmpty()) out.write('\r');
        if (!files.isEmpty()) out.write('\n');
        for (Attachment a : files) {
            out.write(a.data, 0, a.data.length);
            out.write('\r');
            out.write('\n');
        }
        return out.toByteArray();
    }

    public static WlMessage parse(byte[] raw) throws IllegalArgumentException {
        WlMessage m = new WlMessage();
        int p = 0;
        while (p < raw.length && (raw[p] == '\r' || raw[p] == '\n' || raw[p] == ' ' || raw[p] == '\t')) p++;
        // headers to the blank line
        for (; ; ) {
            int e = p;
            while (e < raw.length && raw[e] != '\n') e++;
            if (e >= raw.length) throw new IllegalArgumentException("no end of header");
            int le = e > p && raw[e - 1] == '\r' ? e - 1 : e;
            String line = new String(raw, p, le - p, StandardCharsets.ISO_8859_1);
            p = e + 1;
            if (line.isEmpty()) break;
            if ((line.startsWith(" ") || line.startsWith("\t")) && !m.headers.isEmpty()) {
                String[] last = m.headers.get(m.headers.size() - 1);
                last[1] = last[1] + " " + line.trim();
                continue;
            }
            int c = line.indexOf(':');
            if (c <= 0) throw new IllegalArgumentException("bad header line: " + line);
            m.headers.add(new String[]{canonical(line.substring(0, c).trim()), line.substring(c + 1).trim()});
        }
        int bodyLen = parseInt(m.get("Body"));
        if (bodyLen < 0 || p + bodyLen > raw.length) throw new IllegalArgumentException("body shorter than its Body header");
        m.body = java.util.Arrays.copyOfRange(raw, p, p + bodyLen);
        p += bodyLen;
        p = skipCrlf(raw, p);
        for (String f : m.all("File")) {
            int sp = f.indexOf(' ');
            if (sp < 0) throw new IllegalArgumentException("bad File header: " + f);
            int size = parseInt(f.substring(0, sp));
            String name = decodeWords(f.substring(sp + 1));
            if (size < 0 || p + size > raw.length) throw new IllegalArgumentException("attachment " + name + " is cut short");
            m.files.add(new Attachment(name, java.util.Arrays.copyOfRange(raw, p, p + size)));
            p = skipCrlf(raw, p + size);
        }
        return m;
    }

    private static int skipCrlf(byte[] raw, int p) {
        if (p < raw.length && raw[p] == '\r') p++;
        if (p < raw.length && raw[p] == '\n') p++;
        return p;
    }

    private static int parseInt(String s) {
        try {
            return Integer.parseInt(s.trim());
        } catch (Exception e) {
            return -1;
        }
    }

    /** "content-type" -> "Content-Type", like Go's textproto. */
    static String canonical(String k) {
        StringBuilder b = new StringBuilder(k.length());
        boolean up = true;
        for (char c : k.toCharArray()) {
            b.append(up ? Character.toUpperCase(c) : Character.toLowerCase(c));
            up = c == '-';
        }
        return b.toString();
    }

    // ================================================================ RFC 2047 words

    /** Plain ASCII stays as it is; anything else becomes =?ISO-8859-1?Q?...?=. */
    public static String encodeWord(String s) {
        boolean ascii = true;
        for (char c : s.toCharArray()) if (c > 126 || c < 32) ascii = false;
        if (ascii) return s;
        StringBuilder b = new StringBuilder("=?ISO-8859-1?Q?");
        for (byte x : latin1(s)) {
            int c = x & 0xff;
            if (c == ' ') b.append('_');
            else if (c > 32 && c < 127 && c != '=' && c != '?' && c != '_') b.append((char) c);
            else b.append(String.format(Locale.US, "=%02X", c));
        }
        return b.append("?=").toString();
    }

    /** Decodes =?charset?Q|B?text?= words (subjects and file names from Winlink Express). */
    public static String decodeWords(String s) {
        if (!s.contains("=?")) return s;
        StringBuilder out = new StringBuilder();
        int i = 0;
        boolean lastWasWord = false;
        while (i < s.length()) {
            int a = s.indexOf("=?", i);
            if (a < 0) {
                out.append(s.substring(i));
                break;
            }
            int q1 = s.indexOf('?', a + 2);
            int q2 = q1 < 0 ? -1 : s.indexOf('?', q1 + 1);
            int end = q2 < 0 ? -1 : s.indexOf("?=", q2 + 1);
            if (end < 0) {
                out.append(s.substring(i));
                break;
            }
            String between = s.substring(i, a);
            if (!(lastWasWord && between.trim().isEmpty())) out.append(between);
            String cs = s.substring(a + 2, q1);
            char enc = Character.toUpperCase(s.charAt(q1 + 1));
            String text = s.substring(q2 + 1, end);
            byte[] bytes;
            try {
                if (enc == 'B') {
                    bytes = java.util.Base64.getDecoder().decode(text);
                } else {
                    ByteArrayOutputStream bo = new ByteArrayOutputStream();
                    for (int k = 0; k < text.length(); k++) {
                        char c = text.charAt(k);
                        if (c == '_') bo.write(' ');
                        else if (c == '=' && k + 2 < text.length()) {
                            bo.write(Integer.parseInt(text.substring(k + 1, k + 3), 16));
                            k += 2;
                        } else bo.write(c);
                    }
                    bytes = bo.toByteArray();
                }
                Charset charset;
                try {
                    charset = Charset.forName(cs);
                } catch (Exception e) {
                    charset = StandardCharsets.ISO_8859_1;
                }
                out.append(new String(bytes, charset));
            } catch (Exception e) {
                out.append(s, a, end + 2);
            }
            i = end + 2;
            lastWasWord = true;
        }
        return out.toString();
    }
}
