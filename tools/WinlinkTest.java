import com.bubsgarage.pocketpacket.core.*;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;

/** Winlink: LZHUF (byte-exact vs wl2k-go's test data), secure login, messages, B2F sessions. */
public class WinlinkTest {
    static int f = 0;

    static void ck(String n, boolean ok, Object d) {
        System.out.printf("  %-58s %s %s%n", n, ok ? "ok" : "FAIL", ok ? "" : d);
        if (!ok) f++;
    }

    static String dir = "tools/testdata/lzhuf/";

    public static void main(String[] a) throws Exception {
        if (a.length > 0) dir = a[0];
        lzhuf();
        login();
        messages();
        attachments();
        System.out.println("B2F sessions:");
        scriptedCms();
        scriptedCmsOffersKnownMessage();
        fullExchange(new Random(1), 1, 1);
        fullExchange(new Random(2), 7, 40);         // dribbled through in small, slow pieces like packet
        wrongPassword();
        defer();
        linkDrops();
        noSid();
        System.out.println(f == 0 ? "ALL WINLINK TESTS PASSED" : f + " FAILED");
        System.exit(f == 0 ? 0 : 1);
    }

    // ================================================================ sending attachments

    static void attachments() throws Exception {
        System.out.println("Attachments:");
        byte[] jpg = new byte[30_000];
        new Random(7).nextBytes(jpg);
        byte[] txt = "hello\r\n".getBytes(StandardCharsets.ISO_8859_1);
        WlMessage m = WlMessage.create("N0CALL", Arrays.asList("N0TEST"), null, "Photos", "Two files", 1_700_000_000_000L);
        m.addFile("DCIM/Camera/photo 1.jpg", jpg);
        m.addFile("notes.txt", txt);
        byte[] raw = m.toBytes();
        WlMessage back = WlMessage.parse(raw);
        ck("two File headers", back.all("File").size() == 2, back.all("File"));
        ck("names kept, folder dropped", back.files.size() == 2 && back.files.get(0).name.equals("photo 1.jpg")
                && back.files.get(1).name.equals("notes.txt"), back.files.size() > 0 ? back.files.get(0).name : "-");
        ck("photo bytes intact", Arrays.equals(back.files.get(0).data, jpg), "");
        ck("text file intact", Arrays.equals(back.files.get(1).data, txt), "");
        ck("body intact", back.bodyText().trim().equals("Two files"), back.bodyText());
        byte[] lz = Lzhuf.compress(raw);
        ck("through LZHUF and back", Arrays.equals(Lzhuf.decompress(lz), raw), lz.length);
        ck("odd file names cleaned", WlMessage.cleanFileName("a:b*c?.jpg").equals("a_b_c_.jpg"), WlMessage.cleanFileName("a:b*c?.jpg"));
    }

    // ================================================================ LZHUF

    static void lzhuf() throws Exception {
        System.out.println("LZHUF:");
        String[] files = {"gettysburg.txt", "pi.txt", "e.txt", "LPE5NXDVLVSQ.b2f", "Mark.Twain-Tom.Sawyer.txt"};
        for (String name : files) {
            byte[] plain = Files.readAllBytes(Paths.get(dir + name));
            byte[] ref = Files.readAllBytes(Paths.get(dir + name + ".lzh"));
            long t0 = System.currentTimeMillis();
            byte[] mine = Lzhuf.compress(plain);
            long t1 = System.currentTimeMillis();
            ck("compress " + name + " = reference, byte for byte", Arrays.equals(mine, ref),
                    mine.length + " vs " + ref.length + " bytes, first diff at " + diff(mine, ref));
            byte[] back = Lzhuf.decompress(ref);
            ck("decompress reference " + name + " (" + (t1 - t0) + " ms to pack)", Arrays.equals(back, plain), back.length);
        }
        byte[] empty = Lzhuf.compress(new byte[0]);
        ck("empty input -> 6 bytes, back to empty", empty.length == 6 && Lzhuf.decompress(empty).length == 0, empty.length);
        Random r = new Random(5);
        boolean ok = true;
        for (int i = 0; i < 200; i++) {
            byte[] d = new byte[r.nextInt(3000)];
            for (int k = 0; k < d.length; k++) d[k] = (byte) (r.nextBoolean() ? r.nextInt(256) : "abcab ".charAt(r.nextInt(6)));
            if (!Arrays.equals(Lzhuf.decompress(Lzhuf.compress(d)), d)) ok = false;
        }
        ck("200 random round trips", ok, "");
        byte[] bad = Files.readAllBytes(Paths.get(dir + "gettysburg.txt.lzh"));
        bad[40] ^= 0x10;
        boolean caught = false;
        try {
            Lzhuf.decompress(bad);
        } catch (Lzhuf.FormatException e) {
            caught = true;
        }
        ck("one flipped bit is caught by the checksum", caught, "");
        caught = false;
        try {
            Lzhuf.decompress(Arrays.copyOf(Files.readAllBytes(Paths.get(dir + "gettysburg.txt.lzh")), 300));
        } catch (Lzhuf.FormatException e) {
            caught = true;
        }
        ck("cut-short data is caught", caught, "");
    }

    static int diff(byte[] x, byte[] y) {
        for (int i = 0; i < Math.min(x.length, y.length); i++) if (x[i] != y[i]) return i;
        return Math.min(x.length, y.length);
    }

    // ================================================================ login

    static void login() {
        System.out.println("Secure login:");
        ck("23753528 / FOOBAR -> 72768415", B2fSession.secureLoginResponse("23753528", "FOOBAR").equals("72768415"),
                B2fSession.secureLoginResponse("23753528", "FOOBAR"));
        ck("23753528 / FooBar -> 95074758 (case matters)", B2fSession.secureLoginResponse("23753528", "FooBar").equals("95074758"),
                B2fSession.secureLoginResponse("23753528", "FooBar"));
        ck("grid square Los Angeles = DM04vb", Aprs.maidenhead(34.0522, -118.2437).equals("DM04vb"), Aprs.maidenhead(34.0522, -118.2437));
        ck("grid square Oslo = JO59jv", Aprs.maidenhead(59.913, 10.752).equals("JO59jv"), Aprs.maidenhead(59.913, 10.752));
    }

    // ================================================================ messages

    static void messages() throws Exception {
        System.out.println("Messages:");
        byte[] raw = Files.readAllBytes(Paths.get(dir + "LPE5NXDVLVSQ.b2f"));
        WlMessage m = WlMessage.parse(raw);
        ck("real message: MID, subject, from, to", m.mid().equals("LPE5NXDVLVSQ") && m.subject().equals("73 fra Brekke")
                && m.from().equals("LA5NTA") && m.to().equals(List.of("LA4TTA")), m.subject());
        ck("real message: body and a 31028-byte photo", m.body.length == 104 && m.files.size() == 1
                && m.files.get(0).data.length == 31028 && m.files.get(0).name.equals("1469042410710.jpg"), m.files.size());
        ck("ISO-8859-1 body reads as text", m.bodyText().contains("prøver meg på å sende"), m.bodyText());
        ck("written back out byte for byte", Arrays.equals(m.toBytes(), raw), diff(m.toBytes(), raw));
        ck("date 2016/07/20 19:21 UTC", m.date() == 1469042460000L, m.date());

        long t = 1_700_000_000_000L;
        WlMessage n = WlMessage.create("n0call", List.of("n0test", "someone@example.com", "N0CALL@winlink.org"),
                List.of("N0CALL-7"), "Café test", "Line one\nLine two\n", t);
        ck("addresses: call, SMTP:email, winlink.org -> call", n.to().equals(List.of("N0TEST", "SMTP:someone@example.com", "N0CALL"))
                && n.cc().equals(List.of("N0CALL-7")), n.to());
        ck("non-ASCII subject is word-encoded and reads back", n.get("Subject").startsWith("=?ISO-8859-1?Q?")
                && n.subject().equals("Café test"), n.get("Subject"));
        ck("body CRLF, Body header counts it", new String(n.body, StandardCharsets.ISO_8859_1).equals("Line one\r\nLine two\r\n")
                && n.get("Body").equals("20"), n.get("Body"));
        ck("MID 12 characters, date in UTC", n.mid().matches("[A-Z2-7]{12}") && n.get("Date").equals("2023/11/14 22:13"), n.mid() + " " + n.get("Date"));
        WlMessage back = WlMessage.parse(n.toBytes());
        ck("new message round trip", back.mid().equals(n.mid()) && back.bodyText().equals("Line one\nLine two\n")
                && back.validate() == null, back.validate());
        ck("decode UTF-8 Q word", WlMessage.decodeWords("=?utf-8?q?R=C3=B8d_fisk?=").equals("Rød fisk"), WlMessage.decodeWords("=?utf-8?q?R=C3=B8d_fisk?="));
        ck("decode B word + plain text", WlMessage.decodeWords("Re: =?UTF-8?B?SGVsbG8=?= there").equals("Re: Hello there"),
                WlMessage.decodeWords("Re: =?UTF-8?B?SGVsbG8=?= there"));
        ck("blank text still becomes a valid one-line body", WlMessage.create("A", List.of("B"), null, "s", "", t).validate() == null, "");
    }

    // ================================================================ sessions

    /** Both ends of a connection: what the client writes arrives at the server and back. */
    static final class Pipe {
        final ByteStream toServer = new ByteStream(), toClient = new ByteStream();
        final Random rnd;
        final int maxChunk, maxDelay;

        Pipe(Random rnd, int maxChunk, int maxDelay) {
            this.rnd = rnd;
            this.maxChunk = maxChunk;
            this.maxDelay = maxDelay;
        }

        /** Deliver in random pieces, like packet frames. */
        void deliver(ByteStream to, byte[] data) {
            int i = 0;
            while (i < data.length) {
                int n = Math.min(data.length - i, 1 + rnd.nextInt(maxChunk));
                to.feed(data, i, n);
                i += n;
                if (maxDelay > 1) {
                    try {
                        Thread.sleep(rnd.nextInt(maxDelay));
                    } catch (InterruptedException ignored) {
                    }
                }
            }
        }
    }

    static final List<String> trace = Collections.synchronizedList(new ArrayList<>());

    static B2fSession.Io clientIo(Pipe p) {
        return new B2fSession.Io() {
            public void write(byte[] d) throws IOException {
                if (p.toServer.isClosed()) throw new IOException("closed");
                p.deliver(p.toServer, d);
            }

            public void trace(String line, boolean out) {
                trace.add((out ? "> " : "< ") + line);
            }

            public void status(String t) {
                trace.add("* " + t);
            }
        };
    }

    static File tmpMailbox() throws IOException {
        File d = Files.createTempDirectory("wl").toFile();
        d.deleteOnExit();
        return d;
    }

    /** A server line (CR-terminated). */
    static String srvLine(ByteStream in) throws IOException {
        StringBuilder sb = new StringBuilder();
        for (; ; ) {
            int c = in.read(5000);
            if (c == '\r') return sb.toString();
            sb.append((char) c);
        }
    }

    static void srvSend(Pipe p, String s) {
        p.deliver(p.toClient, s.getBytes(StandardCharsets.ISO_8859_1));
    }

    /** Pat's TestSessionCMS: no mail either way. */
    static void scriptedCms() throws Exception {
        Pipe p = new Pipe(new Random(3), 50, 1);
        WlMailbox mb = new WlMailbox(tmpMailbox());
        List<String> got = new ArrayList<>();
        Thread srv = new Thread(() -> {
            try {
                srvSend(p, "[WL2K-2.8.4.8-B2FWIHJM$]\rFoobar should be ignored\rTest CMS >\r");
                for (int i = 0; i < 4; i++) got.add(srvLine(p.toServer));
                srvSend(p, "FQ\r");
            } catch (IOException ignored) {
            }
        });
        srv.start();
        B2fSession s = new B2fSession("N0CALL", "LA1B-10", "DM04vb", "PocketPacket", "0.9", "", p.toClient, clientIo(p), mb);
        B2fSession.Result r = s.run();
        srv.join();
        ck("handshake lines exactly as Pat sends them", got.equals(List.of(";FW: N0CALL", "[PocketPacket-0.9-B2FHM$]",
                "; LA1B-10 DE N0CALL (DM04vb)", "FF")), got);
        ck("ends cleanly on FQ, nothing moved", r.sent.isEmpty() && r.received.isEmpty(), r.sent);
    }

    /** Pat's TestSessionCMSv4: ;PM and ;WARNING lines, a message we already have. */
    static void scriptedCmsOffersKnownMessage() throws Exception {
        Pipe p = new Pipe(new Random(4), 50, 1);
        WlMailbox mb = new WlMailbox(tmpMailbox());
        WlMessage have = WlMessage.create("LA5NTA", List.of("N0CALL"), null, "hi", "x", 0);
        have.set("Mid", "TJKYEIMMHSRB");
        mb.save(WlMailbox.INBOX, have);
        List<String> got = new ArrayList<>();
        Thread srv = new Thread(() -> {
            try {
                srvSend(p, "[WL2K-4.0-B2FWIHJM$]\rTest CMS >\r");
                for (int i = 0; i < 4; i++) srvLine(p.toServer);
                srvSend(p, ";PM: N0CALL TJKYEIMMHSRB 123 martin.h.pedersen@gmail.com\r;WARNING: Foo bar baz\r");
                srvSend(p, "FC EM TJKYEIMMHSRB 527 123 0\rF> 3b\r");
                got.add(srvLine(p.toServer));
                got.add(srvLine(p.toServer));
                srvSend(p, ";WARNING: Foo bar baz\rFQ\r");
            } catch (IOException ignored) {
            }
        });
        srv.start();
        B2fSession s = new B2fSession("N0CALL", "LA1B-10", "", "PocketPacket", "0.9", "", p.toClient, clientIo(p), mb);
        B2fSession.Result r = s.run();
        srv.join();
        ck("checksum F> 3b accepted, known message refused (FS -), then FF", got.equals(List.of("FS -", "FF")), got);
        ck("no login line grid when none is set", trace.contains("> ; LA1B-10 DE N0CALL"), "");
        ck("nothing new received", r.received.isEmpty(), r.received);
    }

    /** A gateway that does the whole thing: secure login, takes our mail, gives us one. */
    static final class FakeCms {
        final Pipe p;
        final String password;
        final char answerFirst;
        final List<WlMessage> forClient;
        final List<WlMessage> got = new ArrayList<>();
        String error;
        int dropAfterBytes = -1;

        FakeCms(Pipe p, String password, char answerFirst, List<WlMessage> forClient) {
            this.p = p;
            this.password = password;
            this.answerFirst = answerFirst;
            this.forClient = forClient;
        }

        Thread start() {
            Thread t = new Thread(() -> {
                try {
                    run();
                } catch (Exception e) {
                    if (error == null) error = e.toString();
                } finally {
                    p.toClient.close("the gateway disconnected");
                }
            });
            t.start();
            return t;
        }

        void run() throws Exception {
            srvSend(p, "[WL2K-5.0-B2FWIHJM$]\r;PQ: 23753528\rCMS via N0CALL-10 >\r");
            String pr = null;
            for (; ; ) {
                String l = srvLine(p.toServer);
                if (l.startsWith(";PR: ")) pr = l.substring(5);
                if (l.startsWith("; ")) break;
            }
            if (!B2fSession.secureLoginResponse("23753528", password).equals(pr)) {
                srvSend(p, "*** [1] Secure login failed - account password does not match. - Disconnecting (127.0.0.1)\r");
                return;
            }
            boolean clientHadNone;
            // client's turn
            List<String[]> props = new ArrayList<>();
            for (; ; ) {
                String l = srvLine(p.toServer);
                if (l.equals("FF")) break;
                if (l.startsWith("FC ")) props.add(l.split(" "));
                if (l.startsWith("F>")) break;
            }
            clientHadNone = props.isEmpty();
            if (!props.isEmpty()) {
                StringBuilder fs = new StringBuilder("FS ");
                for (int i = 0; i < props.size(); i++) fs.append(i == 0 ? answerFirst : '+');
                srvSend(p, fs + "\r");
                for (int i = 0; i < props.size(); i++) {
                    if (i == 0 && answerFirst != '+') continue;
                    byte[] comp = readBlock(Integer.parseInt(props.get(i)[4]));
                    got.add(WlMessage.parse(Lzhuf.decompress(comp)));
                }
            }
            // our turn
            if (forClient.isEmpty()) {
                srvSend(p, clientHadNone ? "FQ\r" : "FF\r");
                if (clientHadNone) return;
            } else {
                List<byte[]> comp = new ArrayList<>();
                int sum = 0;
                StringBuilder block = new StringBuilder();
                for (WlMessage m : forClient) {
                    byte[] raw = m.toBytes();
                    byte[] c = Lzhuf.compress(raw);
                    comp.add(c);
                    String line = "FC EM " + m.mid() + " " + raw.length + " " + c.length + " 0";
                    block.append(line).append('\r');
                    for (char ch : line.toCharArray()) sum += ch;
                    sum += '\r';
                }
                block.append(String.format("F> %02x\r", (-sum) & 0xff));       // lower case, like the CMS
                srvSend(p, block.toString());
                String fs = srvLine(p.toServer);
                for (int i = 0; i < forClient.size(); i++) {
                    if (fs.charAt(3 + i) != '+') continue;
                    sendBlock(forClient.get(i).get("Subject"), comp.get(i));
                }
            }
            // client's turn again: should have nothing left -> FF, we quit
            String l = srvLine(p.toServer);
            if (l.equals("FQ")) return;                 // nothing left on either side: client quits
            if (!l.equals("FF")) error = "expected FF or FQ, got " + l;
            srvSend(p, "FQ\r");
        }

        byte[] readBlock(int size) throws IOException {
            ByteStream in = p.toServer;
            if (in.read(5000) != 1) throw new IOException("no SOH");
            int hl = in.read(5000);
            for (int i = 0; i < hl; i++) in.read(5000);
            ByteArrayOutputStream b = new ByteArrayOutputStream();
            int sum = 0;
            for (; ; ) {
                int c = in.read(5000);
                if (c == 2) {
                    int n = in.read(5000);
                    if (n == 0) n = 256;
                    for (int i = 0; i < n; i++) {
                        int v = in.read(5000);
                        b.write(v);
                        sum += v;
                    }
                } else if (c == 4) {
                    sum += in.read(5000);
                    if ((sum & 0xff) != 0) throw new IOException("checksum");
                    if (b.size() != size) throw new IOException("size");
                    return b.toByteArray();
                } else throw new IOException("bad byte " + c);
            }
        }

        void sendBlock(String title, byte[] data) {
            ByteArrayOutputStream b = new ByteArrayOutputStream();
            b.write(1);
            b.write(title.length() + 3);
            b.writeBytes(title.getBytes(StandardCharsets.ISO_8859_1));
            b.write(0);
            b.write('0');
            b.write(0);
            int sum = 0;
            for (int i = 0; i < data.length; i += 250) {
                int n = Math.min(250, data.length - i);
                b.write(2);
                b.write(n);
                for (int k = 0; k < n; k++) {
                    b.write(data[i + k]);
                    sum += data[i + k] & 0xff;
                }
            }
            b.write(4);
            b.write((-sum) & 0xff);
            byte[] all = b.toByteArray();
            if (dropAfterBytes >= 0) {
                p.deliver(p.toClient, Arrays.copyOf(all, dropAfterBytes));
                throw new RuntimeException("dropped on purpose");
            }
            p.deliver(p.toClient, all);
        }
    }

    static WlMessage sample(String from, String to, String subj, int bodyLen, boolean attach) {
        StringBuilder sb = new StringBuilder();
        Random r = new Random(subj.hashCode());
        while (sb.length() < bodyLen) sb.append("word").append(r.nextInt(100)).append(r.nextInt(9) == 0 ? "\n" : " ");
        WlMessage m = WlMessage.create(from, List.of(to), null, subj, sb.toString(), 1_700_000_000_000L + bodyLen);
        if (attach) {
            byte[] d = new byte[1500];
            r.nextBytes(d);
            m.files.add(new WlMessage.Attachment("photo.jpg", d));
            m.add("File", d.length + " photo.jpg");
        }
        return m;
    }

    static void fullExchange(Random rnd, int maxChunk, int maxDelay) throws Exception {
        String label = maxChunk == 1 ? "" : " (in tiny slow pieces)";
        Pipe p = new Pipe(rnd, maxChunk == 1 ? 200 : maxChunk, maxDelay);
        WlMailbox mb = new WlMailbox(tmpMailbox());
        WlMessage o1 = sample("N0CALL", "N0TEST", "Net report", 900, false);
        WlMessage o2 = sample("N0CALL", "someone@example.com", "Photo from the field", 300, true);
        mb.save(WlMailbox.OUTBOX, o1);
        mb.save(WlMailbox.OUTBOX, o2);
        WlMessage in1 = sample("N0TEST", "N0CALL", "Re: Net report", 2000, false);
        FakeCms cms = new FakeCms(p, "Secret1", '+', List.of(in1));
        Thread t = cms.start();
        B2fSession s = new B2fSession("N0CALL", "N0CALL-10", "DM04vb", "PocketPacket", "0.9", "Secret1",
                p.toClient, clientIo(p), mb);
        long t0 = System.currentTimeMillis();
        B2fSession.Result r = s.run();
        t.join();
        ck("secure login + 2 sent + 1 received" + label, cms.error == null && r.sent.size() == 2 && r.received.size() == 1,
                cms.error + " " + r.sent + " " + r.received);
        boolean same = cms.got.size() == 2;
        for (WlMessage g : cms.got) {
            WlMessage orig = g.mid().equals(o1.mid()) ? o1 : o2;
            same &= Arrays.equals(g.toBytes(), orig.toBytes());
        }
        ck("gateway got our messages intact (with the attachment)", same, cms.got.size());
        WlMessage inbox = mb.load(WlMailbox.INBOX, in1.mid());
        ck("inbox has theirs, unread; outbox empty; sent has 2", inbox != null && Arrays.equals(inbox.body, in1.body)
                && mb.unread() == 1 && mb.count(WlMailbox.OUTBOX) == 0 && mb.count(WlMailbox.SENT) == 2,
                mb.count(WlMailbox.OUTBOX) + " " + mb.count(WlMailbox.SENT));
        ck("password never sent, only the ;PR answer", !String.join("\n", trace).contains("Secret1"), "");
        System.out.println("      (" + (System.currentTimeMillis() - t0) + " ms)");
    }

    static void wrongPassword() throws Exception {
        Pipe p = new Pipe(new Random(9), 100, 1);
        WlMailbox mb = new WlMailbox(tmpMailbox());
        mb.save(WlMailbox.OUTBOX, sample("N0CALL", "N0TEST", "x", 100, false));
        FakeCms cms = new FakeCms(p, "right", '+', List.of());
        Thread t = cms.start();
        B2fSession s = new B2fSession("N0CALL", "N0CALL-10", "", "PocketPacket", "0.9", "wrong", p.toClient, clientIo(p), mb);
        String err = "";
        boolean login = false;
        try {
            s.run();
        } catch (B2fSession.RemoteError e) {
            err = e.getMessage();
            login = e.isLoginFailure();
        } catch (IOException e) {
            err = e.toString();
        }
        t.join();
        ck("wrong password: login failure reported, mail stays in outbox", login && mb.count(WlMailbox.OUTBOX) == 1, err);

        Pipe p2 = new Pipe(new Random(9), 100, 1);
        FakeCms cms2 = new FakeCms(p2, "right", '+', List.of());
        Thread t2 = cms2.start();
        B2fSession s2 = new B2fSession("N0CALL", "N0CALL-10", "", "PocketPacket", "0.9", "", p2.toClient, clientIo(p2), mb);
        String e2 = "";
        try {
            s2.run();
        } catch (IOException e) {
            e2 = e.getMessage();
        }
        p2.toServer.close(null);
        t2.join();
        ck("no password set: clear message, nothing sent", e2.contains("password"), e2);
    }

    static void defer() throws Exception {
        Pipe p = new Pipe(new Random(11), 100, 1);
        WlMailbox mb = new WlMailbox(tmpMailbox());
        WlMessage a = sample("N0CALL", "N0TEST", "aaa", 100, false), b = sample("N0CALL", "N0TEST", "bbb", 4000, false);
        mb.save(WlMailbox.OUTBOX, a);
        mb.save(WlMailbox.OUTBOX, b);
        FakeCms cms = new FakeCms(p, "pw", '=', List.of());
        Thread t = cms.start();
        mb.newSession();
        B2fSession.Result r = new B2fSession("N0CALL", "N0CALL-10", "", "PocketPacket", "0.9", "pw", p.toClient, clientIo(p), mb).run();
        t.join();
        ck("deferred message stays in the outbox, the other is sent", r.sent.size() == 1 && mb.count(WlMailbox.OUTBOX) == 1
                && cms.error == null, r.sent + " " + cms.error);
    }

    static void linkDrops() throws Exception {
        Pipe p = new Pipe(new Random(13), 100, 1);
        WlMailbox mb = new WlMailbox(tmpMailbox());
        FakeCms cms = new FakeCms(p, "pw", '+', List.of(sample("N0TEST", "N0CALL", "long one", 3000, false)));
        cms.dropAfterBytes = 700;
        Thread t = cms.start();
        String err = "";
        try {
            new B2fSession("N0CALL", "N0CALL-10", "", "PocketPacket", "0.9", "pw", p.toClient, clientIo(p), mb).run();
        } catch (IOException e) {
            err = e.getMessage();
        }
        t.join();
        ck("link drops mid-message: error, nothing half-saved", !err.isEmpty() && mb.count(WlMailbox.INBOX) == 0, err);
    }

    static void noSid() throws Exception {
        Pipe p = new Pipe(new Random(15), 100, 1);
        Thread t = new Thread(() -> {
            srvSend(p, "MYNODE:N0CALL-9} Welcome to the node.\rType ? for commands >\r");
            p.toClient.close(null);
        });
        t.start();
        String err = "";
        try {
            new B2fSession("N0CALL", "N0CALL-9", "", "PocketPacket", "0.9", "pw", p.toClient, clientIo(p),
                    new WlMailbox(tmpMailbox())).run();
        } catch (IOException e) {
            err = e.getMessage();
        }
        t.join();
        ck("connected to a plain node by mistake: says it isn't a gateway", err.contains("gateway"), err);
    }
}
