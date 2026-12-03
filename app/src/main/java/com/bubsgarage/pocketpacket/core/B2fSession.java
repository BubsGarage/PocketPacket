package com.bubsgarage.pocketpacket.core;

import java.io.ByteArrayOutputStream;
import java.io.EOFException;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Client side of a Winlink B2F exchange (B2 Forwarding Protocol), run on its own thread once a
 * link to an RMS gateway or the CMS is up. Sends the outbox, receives new mail, quits.
 *
 * Ported from wl2k-go's fbb package (Martin Hebnes Pedersen LA5NTA, MIT licence). The secure
 * login answer is the paclink-unix algorithm as ported there.
 */
public final class B2fSession {

    public interface Io {
        /** Bytes to the remote. */
        void write(byte[] data) throws IOException;

        /** Protocol trace: a line sent (out) or received. */
        void trace(String line, boolean out);

        /** Something for the person watching. */
        void status(String text);
    }

    public interface Mailbox {
        /** Messages to offer (the session sends up to 5 per turn). */
        List<WlMessage> outbound();

        /** Already have this message? (Then it's refused as a duplicate.) */
        boolean haveInbound(String mid);

        void received(WlMessage m, byte[] raw) throws IOException;

        /** Delivered (or the remote already had it). */
        void sent(String mid);

        void deferred(String mid);
    }

    public static final class Result {
        public final List<String> sent = new ArrayList<>();
        public final List<String> received = new ArrayList<>();
        public final List<String> pending = new ArrayList<>();   // ;PM lines: mail waiting that we didn't take
        public String remoteSid = "";
    }

    /** A login or protocol error reported by the remote ("*** ..."). */
    public static final class RemoteError extends IOException {
        public RemoteError(String m) {
            super(m);
        }

        public boolean isLoginFailure() {
            return getMessage().toLowerCase(Locale.US).contains("secure login failed")
                    || getMessage().toLowerCase(Locale.US).contains("password");
        }
    }

    static final int MAX_BLOCK = 5;
    static final int CHUNK = 250;              // bytes per STX block (protocol max 255)
    static final byte NUL = 0, SOH = 1, STX = 2, EOT = 4;
    public static final String SID_CODES = "B2FHM$";

    private final String myCall, target, locator, uaName, uaVersion, password;
    private final ByteStream in;
    private final Io io;
    private final Mailbox mb;
    public long timeoutMs = 120_000;

    private final Result result = new Result();
    private final Map<String, String> pm = new HashMap<>();
    private boolean remoteNoMsgs, quitSent, quitReceived;

    public B2fSession(String myCall, String target, String locator, String uaName, String uaVersion,
                      String password, ByteStream in, Io io, Mailbox mb) {
        this.myCall = myCall.toUpperCase(Locale.US);
        this.target = target.toUpperCase(Locale.US);
        this.locator = locator == null ? "" : locator;
        this.uaName = uaName.replace("-", "");
        this.uaVersion = uaVersion.replace("-", "");
        this.password = password == null ? "" : password;
        this.in = in;
        this.io = io;
        this.mb = mb;
    }

    // ================================================================ secure login

    private static final byte[] SALT = {
            77, (byte) 197, 101, (byte) 206, (byte) 190, (byte) 249, 93, (byte) 200, 51, (byte) 243, 93, (byte) 237,
            71, 94, (byte) 239, (byte) 138, 68, 108, 70, (byte) 185, (byte) 225, (byte) 137, (byte) 217, 16,
            51, 122, (byte) 193, 48, (byte) 194, (byte) 195, (byte) 198, (byte) 175, (byte) 172, (byte) 169, 70, 84,
            61, 62, 104, (byte) 186, 114, 52, 61, (byte) 168, 66, (byte) 129, (byte) 192, (byte) 208,
            (byte) 187, (byte) 249, (byte) 232, (byte) 193, 41, 113, 41, 45, (byte) 240, 16, 29, (byte) 228,
            (byte) 208, (byte) 228, 61, 20};

    /** The 8-digit answer to a ";PQ" challenge. The password itself never goes on the air. */
    public static String secureLoginResponse(String challenge, String password) {
        try {
            MessageDigest md = MessageDigest.getInstance("MD5");
            md.update(challenge.getBytes(StandardCharsets.UTF_8));
            md.update(password.getBytes(StandardCharsets.UTF_8));
            md.update(SALT);
            byte[] sum = md.digest();
            int pr = sum[3] & 0x3f;
            for (int i = 2; i >= 0; i--) pr = (pr << 8) | (sum[i] & 0xff);
            String s = String.format(Locale.US, "%08d", pr);
            return s.substring(s.length() - 8);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    // ================================================================ exchange

    public Result run() throws IOException {
        handshake();
        for (boolean myTurn = true; !quitSent && !quitReceived; myTurn = !myTurn) {
            if (myTurn) quitSent = outboundTurn();
            else quitReceived = inboundTurn();
        }
        for (Map.Entry<String, String> e : pm.entrySet()) {
            if (!result.received.contains(e.getKey())) result.pending.add(e.getValue());
        }
        return result;
    }

    private void handshake() throws IOException {
        String challenge = "";
        String sid = "";
        for (; ; ) {
            String line = nextLine(false);
            if (line.startsWith("[") && line.endsWith("]")) {
                int dash = line.lastIndexOf('-');
                sid = dash < 0 ? "" : line.substring(dash + 1, line.length() - 1).toUpperCase(Locale.US);
                if (!sid.contains("B2")) throw new IOException("The remote doesn't speak B2F (" + line + ")");
                result.remoteSid = line;
            } else if (line.startsWith(";PQ")) {
                challenge = line.length() > 5 ? line.substring(5).trim() : "";
            } else if (line.endsWith(">")) {
                break;
            }
        }
        if (sid.isEmpty()) throw new IOException("No Winlink greeting (SID) from the remote. Is it an RMS gateway?");
        StringBuilder hs = new StringBuilder();
        hs.append(";FW: ").append(myCall).append('\r');
        hs.append('[').append(uaName).append('-').append(uaVersion).append('-').append(SID_CODES).append("]\r");
        if (!challenge.isEmpty()) {
            if (password.isEmpty()) throw new IOException("The gateway asked for your Winlink password. Set it first (WINLINK settings)");
            hs.append(";PR: ").append(secureLoginResponse(challenge, password)).append('\r');
        }
        hs.append("; ").append(target).append(" DE ").append(myCall);
        if (!locator.isEmpty()) hs.append(" (").append(locator).append(')');
        hs.append('\r');
        for (String l : hs.toString().split("\r")) io.trace(l.startsWith(";PR") ? ";PR: ********" : l, true);
        io.write(hs.toString().getBytes(StandardCharsets.ISO_8859_1));
        io.status(challenge.isEmpty() ? "Logged in" : "Logged in (secure login)");
    }

    // ---------------------------------------------------------------- our turn

    private static final class Prop {
        WlMessage msg;
        String mid, title;
        byte[] data;            // compressed
        int size;
        char answer = '=';
        int offset;
    }

    private boolean outboundTurn() throws IOException {
        List<Prop> props = new ArrayList<>();
        for (WlMessage m : mb.outbound()) {
            if (m.validate() != null) {
                io.status("Skipping a message that isn't valid: " + m.validate());
                continue;
            }
            Prop p = new Prop();
            p.msg = m;
            p.mid = m.mid();
            p.title = m.get("Subject");
            if (p.title.isEmpty()) p.title = "No title";
            byte[] raw = m.toBytes();
            p.size = raw.length;
            p.data = Lzhuf.compress(raw);
            props.add(p);
        }
        // most urgent first, then smallest
        props.sort((a, b) -> {
            int c = Integer.compare(precedence(a.title), precedence(b.title));
            if (c != 0) return c;
            c = Integer.compare(a.data.length, b.data.length);
            return c != 0 ? c : a.mid.compareTo(b.mid);
        });
        if (props.size() > MAX_BLOCK) props = new ArrayList<>(props.subList(0, MAX_BLOCK));

        if (props.isEmpty()) {
            String cmd = remoteNoMsgs ? "FQ" : "FF";
            sendLine(cmd);
            return remoteNoMsgs;
        }

        int sum = 0;
        StringBuilder block = new StringBuilder();
        for (Prop p : props) {
            String line = "FC EM " + p.mid + " " + p.size + " " + p.data.length + " 0";
            io.trace(line, true);
            block.append(line).append('\r');
            for (char c : line.toCharArray()) sum += c;
            sum += '\r';
        }
        String end = String.format(Locale.US, "F> %02X", (-sum) & 0xff);
        io.trace(end, true);
        block.append(end).append('\r');
        io.write(block.toString().getBytes(StandardCharsets.ISO_8859_1));

        String reply;
        for (; ; ) {
            String line = nextLine(true);
            if (line.startsWith("FS ")) {
                reply = line;
                break;
            } else if (line.startsWith(";PM")) {
                notePending(line);
            } else if (line.startsWith(";") || line.isEmpty()) {
                // comment
            } else {
                throw new IOException("Expected an answer to our messages, got: " + line);
            }
        }
        parseAnswers(reply.substring(3), props);
        for (Prop p : props) {
            if (p.answer == '+') {
                io.status("Sending \"" + WlMessage.decodeWords(p.title) + "\" (" + p.data.length + " bytes)");
                writeCompressed(p);
            }
        }
        // the remote takes the turn with F... or a ; line; anything else is an error
        for (; ; ) {
            int c = in.peek(timeoutMs);
            if (c == '\r' || c == '\n' || c == ' ') {
                in.read(timeoutMs);
                continue;
            }
            if (c != 'F' && c != ';') {
                String line = nextLine(true);
                throw new IOException("Unexpected answer: " + line);
            }
            break;
        }
        for (Prop p : props) {
            if (p.answer == '+') {
                mb.sent(p.mid);
                result.sent.add(p.mid);
            } else if (p.answer == '-') {
                mb.sent(p.mid);              // they already have it
            } else {
                mb.deferred(p.mid);
            }
        }
        return false;
    }

    private static int precedence(String title) {
        if (title.contains("//WL2K Z/")) return 0;
        if (title.contains("//WL2K O/")) return 1;
        if (title.contains("//WL2K P/")) return 2;
        return 3;
    }

    private static void parseAnswers(String s, List<Prop> props) throws IOException {
        int i = 0;
        for (Prop p : props) {
            if (i >= s.length()) throw new IOException("Too few answers in FS line");
            char c = s.charAt(i++);
            switch (c) {
                case 'Y': case 'y': case '+':
                    p.answer = '+';
                    break;
                case 'N': case 'n': case 'R': case 'r': case '-':
                    p.answer = '-';
                    break;
                case 'L': case 'l': case '=': case 'H': case 'h':
                    p.answer = '=';
                    break;
                case 'A': case 'a': case '!': {
                    int j = i;
                    while (j < s.length() && Character.isDigit(s.charAt(j))) j++;
                    p.answer = '+';
                    p.offset = j > i ? Integer.parseInt(s.substring(i, j)) : 0;
                    if (p.offset > 999_999 || p.offset > p.data.length) p.offset = 0;
                    i = j;
                    break;
                }
                default:
                    throw new IOException("Bad answer character '" + c + "' in FS line");
            }
        }
        if (i < s.length() && !s.substring(i).trim().isEmpty()) throw new IOException("Too many answers in FS line");
    }

    private void writeCompressed(Prop p) throws IOException {
        String title = p.title.length() > 80 ? p.title.substring(0, 80) : p.title;
        String off = String.valueOf(p.offset);
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        b.write(SOH);
        b.write(title.length() + off.length() + 2);
        b.write(title.getBytes(StandardCharsets.ISO_8859_1), 0, title.length());
        b.write(NUL);
        b.write(off.getBytes(StandardCharsets.ISO_8859_1), 0, off.length());
        b.write(NUL);
        int sum = 0;
        for (int i = p.offset; i < p.data.length; i += CHUNK) {
            int n = Math.min(CHUNK, p.data.length - i);
            b.write(STX);
            b.write(n);
            for (int k = 0; k < n; k++) {
                int v = p.data[i + k] & 0xff;
                b.write(v);
                sum += v;
            }
        }
        b.write(EOT);
        b.write((-sum) & 0xff);
        io.trace("[message " + p.mid + ", " + (p.data.length - p.offset) + " bytes]", true);
        io.write(b.toByteArray());
    }

    // ---------------------------------------------------------------- their turn

    private boolean inboundTurn() throws IOException {
        int sum = 0;
        List<Prop> props = new ArrayList<>();
        boolean quit = false;
        for (; ; ) {
            String line = nextLine(true);
            if (line.startsWith(";PM")) {
                notePending(line);
                continue;
            }
            if (line.isEmpty() || line.startsWith(";")) continue;
            if (line.length() < 2 || line.charAt(0) != 'F') throw new IOException("Unexpected line: " + line);
            String cmd = line.substring(0, 2);
            if (cmd.equals("FA") || cmd.equals("FB") || cmd.equals("FC") || cmd.equals("FD")) {
                for (char c : line.toCharArray()) sum += c;
                sum += '\r';
                props.add(parseProposal(line));
            } else if (cmd.equals("FF")) {
                remoteNoMsgs = true;
                return false;
            } else if (cmd.equals("FQ")) {
                quit = true;
                break;
            } else if (cmd.equals("F>")) {
                int theirs;
                try {
                    theirs = Integer.parseInt(line.substring(2).trim(), 16);
                } catch (NumberFormatException e) {
                    throw new IOException("Bad checksum line: " + line);
                }
                if (theirs != ((-sum) & 0xff)) throw new IOException("Proposal checksum error");
                if (props.isEmpty()) {
                    remoteNoMsgs = true;
                    return false;
                }
                remoteNoMsgs = false;
                answer(props);
                break;
            } else {
                throw new IOException("Unknown command: " + line);
            }
        }
        if (quit) return true;
        for (Prop p : props) {
            if (p.answer != '+') continue;
            io.status("Receiving \"" + p.mid + "\" (" + p.data.length + " bytes)");
            readCompressed(p);
            byte[] raw;
            try {
                raw = Lzhuf.decompress(p.data);
            } catch (Lzhuf.FormatException e) {
                throw new IOException("Message " + p.mid + " arrived damaged (" + e.getMessage() + ")");
            }
            WlMessage m;
            try {
                m = WlMessage.parse(raw);
            } catch (IllegalArgumentException e) {
                throw new IOException("Message " + p.mid + " couldn't be read: " + e.getMessage());
            }
            mb.received(m, raw);
            result.received.add(p.mid);
            io.status("Received: " + m.subject());
        }
        return false;
    }

    private Prop parseProposal(String line) throws IOException {
        Prop p = new Prop();
        char code = line.charAt(1);
        String[] parts = line.substring(2).trim().split(" ");
        if (code == 'C') {
            if (parts.length < 5) throw new IOException("Malformed proposal: " + line);
            p.mid = parts[1];
            try {
                p.size = Integer.parseInt(parts[2]);
                p.data = new byte[Integer.parseInt(parts[3])];
            } catch (NumberFormatException e) {
                throw new IOException("Malformed proposal: " + line);
            }
            p.answer = '+';
        } else {
            p.mid = parts.length > 1 ? parts[1] : "?";
            p.data = new byte[0];
            p.answer = '=';           // A/B (old FBB) and D (gzip) aren't supported: ask for later
        }
        return p;
    }

    private void answer(List<Prop> props) throws IOException {
        Set<String> seen = new HashSet<>();
        StringBuilder a = new StringBuilder("FS ");
        for (Prop p : props) {
            if (p.answer == '+') {
                if (seen.contains(p.mid)) p.answer = '=';
                else if (mb.haveInbound(p.mid)) p.answer = '-';
            }
            seen.add(p.mid);
            a.append(p.answer);
        }
        sendLine(a.toString());
    }

    private void readCompressed(Prop p) throws IOException {
        int c = in.read(timeoutMs);
        if (c == '*') {
            throw new RemoteError(("*" + nextLine(false)).replaceFirst("^\\*+\\s*", ""));
        }
        if (c != SOH) throw new IOException("Expected the start of a message, got byte " + c);
        int hlen = in.read(timeoutMs);
        String title = readTo0();
        String off = readTo0();
        if (hlen != title.length() + off.length() + 2) throw new IOException("Message header length mismatch");
        p.title = title;
        ByteArrayOutputStream buf = new ByteArrayOutputStream();
        int sum = 0;
        for (; ; ) {
            c = in.read(timeoutMs);
            if (c == STX) {
                int n = in.read(timeoutMs);
                if (n == 0) n = 256;
                for (int i = 0; i < n; i++) {
                    int v = in.read(timeoutMs);
                    buf.write(v);
                    sum += v;
                }
                if (buf.size() > p.data.length + 512) throw new IOException("Message longer than proposed");
            } else if (c == EOT) {
                sum += in.read(timeoutMs);
                if ((sum & 0xff) != 0) throw new IOException("Message checksum error");
                if (buf.size() != p.data.length) throw new IOException("Message length mismatch");
                p.data = buf.toByteArray();
                io.trace("[message " + p.mid + ", " + p.data.length + " bytes]", false);
                return;
            } else {
                throw new IOException("Unexpected byte " + c + " in message data");
            }
        }
    }

    private String readTo0() throws IOException {
        StringBuilder sb = new StringBuilder();
        for (; ; ) {
            int c = in.read(timeoutMs);
            if (c == 0) return sb.toString();
            if (sb.length() > 300) throw new IOException("Message header too long");
            sb.append((char) c);
        }
    }

    private void notePending(String line) {
        // ;PM: TO MID SIZE FROM SUBJECT
        String[] parts = line.replaceFirst("^;PM:?\\s*", "").split(" ", 5);
        if (parts.length >= 2) {
            String desc = parts.length == 5 ? "from " + WlMessage.display(parts[3]) + ": " + parts[4] : parts[1];
            pm.put(parts[1], desc);
        }
    }

    // ---------------------------------------------------------------- lines

    private void sendLine(String line) throws IOException {
        io.trace(line, true);
        io.write((line + "\r").getBytes(StandardCharsets.ISO_8859_1));
    }

    /** A CR-terminated line. Lines starting with '*' are errors from the remote when strict. */
    private String nextLine(boolean strict) throws IOException {
        StringBuilder sb = new StringBuilder();
        for (; ; ) {
            int c;
            try {
                c = in.read(timeoutMs);
            } catch (EOFException e) {
                if (sb.length() > 0) break;
                throw e;
            }
            if (c == '\r') break;
            if (c == '\n') {
                if (sb.length() == 0) continue;
                break;
            }
            if (sb.length() < 2000) sb.append((char) c);
        }
        String line = sb.toString().trim();
        if (!line.isEmpty() && line.charAt(0) == 0) line = line.substring(1);
        if (!line.isEmpty() && line.charAt(line.length() - 1) == 0) line = line.substring(0, line.length() - 1);
        io.trace(line, false);
        if (strict && line.startsWith("*")) {
            int i = line.lastIndexOf('*');
            String msg = i + 1 < line.length() ? line.substring(i + 1).trim() : "";
            if (!msg.isEmpty()) throw new RemoteError(msg);
        }
        return line;
    }
}
