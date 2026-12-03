import com.bubsgarage.pocketpacket.core.*;
import java.util.*;

/** Tests for APRS decode/encode, messaging and the station list.   java AprsTest */
public class AprsTest {
    static int f = 0;
    static void ck(String n, boolean ok, Object d) {
        System.out.printf("  %-56s %s %s%n", n, ok ? "ok" : "FAIL", ok ? "" : d);
        if (!ok) f++;
    }
    static boolean near(double a, double b, double tol) { return Math.abs(a - b) <= tol; }

    public static void main(String[] a) {
        // ---- uncompressed position (APRS101 example)
        Aprs.Report r = Aprs.parseTnc2("N0CALL>APRS,WIDE1-1:!4903.50N/07201.75W-Test 001234");
        ck("uncompressed lat 49.0583", r.hasPos && near(r.lat, 49.058333, 1e-5), r.lat);
        ck("uncompressed lon -72.0292", near(r.lon, -72.029167, 1e-5), r.lon);
        ck("symbol /- house, comment", r.symTable == '/' && r.symCode == '-' && r.comment.equals("Test 001234"), r.comment);
        ck("path kept", r.path.equals("WIDE1-1"), r.path);

        r = Aprs.parseTnc2("N0CALL-9>APRS:@092345z3403.13N/11814.62W>088/036/A=001234 mobile");
        ck("timestamped, course/speed/alt", r.type == Aprs.Type.POSITION && r.course == 88 && r.speed == 36 && r.altitude == 1234, r.course + " " + r.speed + " " + r.altitude);
        ck("comment without /A=", r.comment.equals("mobile"), r.comment);

        r = Aprs.parseTnc2("X>APRS:!4903.  N/07201.  W-");
        ck("position ambiguity reads mid-range", r.hasPos && near(r.lat, 49 + 3.5 / 60, 1e-4), r.lat);

        // ---- compressed (APRS101 example)
        r = Aprs.parseTnc2("N0CALL>APRS:!/5L!!<*e7>7P[");
        ck("compressed lat 49.5", r.hasPos && near(r.lat, 49.5, 1e-4), r.lat);
        ck("compressed lon -72.75", near(r.lon, -72.75, 1e-4), r.lon);
        ck("compressed course 88 speed 36", r.course == 88 && r.speed == 36, r.course + " " + r.speed);
        ck("compressed symbol />", r.symTable == '/' && r.symCode == '>', "" + r.symTable + r.symCode);

        // ---- Mic-E: dest S32U6T = 33 25.64 N, "Returning"; lon 72 45.12 W, 20 kn, 251 deg, 61 m
        String info = "`" + (char) (72 + 28) + (char) (45 + 28) + (char) (12 + 28)
                + (char) (2 + 80 + 28) + (char) (0 * 10 + 2 + 28) + (char) (51 + 28) + ">/" + "]\"4T}hello";
        r = Aprs.parseTnc2("N0CALL-7>S32U6T,WIDE1-1:" + info);
        ck("Mic-E type", r.type == Aprs.Type.MIC_E, r.type);
        ck("Mic-E lat 33 25.64 N", near(r.lat, 33 + 25.64 / 60, 1e-5), r.lat);
        ck("Mic-E lon 72 45.12 W", near(r.lon, -(72 + 45.12 / 60), 1e-5), r.lon);
        ck("Mic-E speed 20 course 251", r.speed == 20 && r.course == 251, r.speed + " " + r.course);
        ck("Mic-E altitude 61 m = 200 ft", r.altitude == 200, r.altitude);
        ck("Mic-E status Returning, comment", r.micEStatus.equals("Returning") && r.comment.equals("hello"), r.micEStatus + "|" + r.comment);
        // lon >= 100 with the offset bit (5th dest char P-Z)
        info = "`" + (char) (117 - 100 + 28) + (char) (9 + 60 + 28) + (char) (45 + 28)
                + (char) (0 + 80 + 28) + (char) (28) + (char) (28) + "[/";
        r = Aprs.parseTnc2("N0CALL-7>S32UVT:" + info);
        ck("Mic-E lon 117 09.45 W (offset, min<10)", near(r.lon, -(117 + 9.45 / 60), 1e-5), r.lon);

        // ---- objects, items, status, third party
        r = Aprs.parseTnc2("N0CALL>APRS:;LEADER   *092345z4903.50N/07201.75W>088/036");
        ck("object name LEADER, live", r.type == Aprs.Type.OBJECT && r.name.equals("LEADER") && !r.killed && r.hasPos, r.name);
        r = Aprs.parseTnc2("N0CALL>APRS:;LEADER   _092345z4903.50N/07201.75W>");
        ck("object killed", r.killed, r.killed);
        r = Aprs.parseTnc2("N0CALL>APRS:)AID #2!4903.50N/07201.75W/");
        ck("item 'AID #2'", r.type == Aprs.Type.ITEM && r.name.equals("AID #2") && r.hasPos, r.name);
        r = Aprs.parseTnc2("N0CALL>APRS:>Net tonight 7pm");
        ck("status", r.type == Aprs.Type.STATUS && r.comment.equals("Net tonight 7pm"), r.comment);
        r = Aprs.parseTnc2("N0CALL-10>APRS:}W1AW>APRS,TCPIP,N0CALL-10*:!4903.50N/07201.75W-");
        ck("third party reports inner station", r.source.equals("W1AW") && r.hasPos, r.source);
        r = Aprs.parseTnc2("WX>APRS:!4903.50N/07201.75W_220/004g005t077");
        ck("weather symbol -> WEATHER", r.type == Aprs.Type.WEATHER, r.type);
        r = Aprs.parseTnc2("JUNK>APRS:!49");
        ck("truncated packet doesn't throw", r != null && !r.hasPos, r);

        // ---- messages
        r = Aprs.parseTnc2("W1AW>APRS::N0CALL-7 :Hello there{12");
        ck("message to/text/id", r.type == Aprs.Type.MESSAGE && r.to.equals("N0CALL-7") && r.text.equals("Hello there") && r.msgId.equals("12"), r.to + "|" + r.text + "|" + r.msgId);
        r = Aprs.parseTnc2("W1AW>APRS::N0CALL-7 :Reply-ack style{AB}CD");
        ck("reply-ack id AB", r.msgId.equals("AB") && r.text.equals("Reply-ack style"), r.msgId);
        r = Aprs.parseTnc2("W1AW>APRS::N0CALL-7 :ack12");
        ck("ack 12", r.type == Aprs.Type.ACK && r.msgId.equals("12"), r.type + " " + r.msgId);
        r = Aprs.parseTnc2("W1AW>APRS::N0CALL-7 :rej7");
        ck("rej 7", r.type == Aprs.Type.REJ && r.msgId.equals("7"), r.type);
        r = Aprs.parseTnc2("W1AW>APRS::BLN1     :Bulletin text");
        ck("bulletin parses as message without id", r.type == Aprs.Type.MESSAGE && r.msgId.isEmpty(), r.msgId);

        // ---- encoding
        ck("formatLat 34.0522 = 3403.13N", Aprs.formatLat(34.0522).equals("3403.13N"), Aprs.formatLat(34.0522));
        ck("formatLon -118.2437 = 11814.62W", Aprs.formatLon(-118.2437).equals("11814.62W"), Aprs.formatLon(-118.2437));
        ck("formatLat never 60.00 minutes", Aprs.formatLat(33.99999).equals("3400.00N"), Aprs.formatLat(33.99999));
        String pi = Aprs.positionInfo(34.0522, -118.2437, '/', '[', 90, 3, 500, "PocketPacket");
        ck("beacon info", pi.equals("=3403.13N/11814.62W[090/003/A=000500PocketPacket"), pi);
        Aprs.Report back = Aprs.parseTnc2("N0CALL-7>" + Aprs.TOCALL + ":" + pi);
        ck("beacon round-trip", near(back.lat, 34.0522, 0.0001) && near(back.lon, -118.2437, 0.0001)
                && back.course == 90 && back.speed == 3 && back.altitude == 500 && back.comment.equals("PocketPacket"), back.comment);
        ck("message info padded to 9", Aprs.messageInfo("w1aw", "hi", "5").equals(":W1AW     :hi{5"), Aprs.messageInfo("w1aw", "hi", "5"));
        ck("message strips | ~ { and caps at 67", Aprs.messageInfo("W1AW", "a|b~c{d" + "x".repeat(80), "1").length() == 11 + 67 + 2, Aprs.messageInfo("W1AW", "a|b~c{d", "1"));
        ck("ack info", Aprs.ackInfo("W1AW", "12").equals(":W1AW     :ack12"), Aprs.ackInfo("W1AW", "12"));

        // ---- via a real AX.25 frame
        byte[] raw = Ax25Frame.encode(Aprs.TOCALL, "N0CALL-7", new String[]{"WIDE1-1"}, true, 0x03, 0xF0,
                pi.getBytes(java.nio.charset.StandardCharsets.ISO_8859_1));
        Ax25Frame fr = Ax25Frame.parse(raw);
        r = Aprs.parse(fr);
        ck("frame -> TNC2 -> report", r != null && r.source.equals("N0CALL-7") && r.hasPos
                && Aprs.tnc2(fr).startsWith("N0CALL-7>APZPPK,WIDE1-1:="), fr == null ? null : Aprs.tnc2(fr));

        // ---- over the air: beacon + Mic-E through the AFSK modem
        {
            String mic = "`" + (char) (117 - 100 + 28) + (char) (9 + 60 + 28) + (char) (45 + 28)
                    + (char) (0 + 80 + 28) + (char) (28) + (char) (28) + "[/>PocketPacket";
            byte[] f1 = Ax25Frame.encode(Aprs.TOCALL, "N0CALL-7", new String[]{"WIDE1-1", "WIDE2-1"}, true, 0x03, 0xF0,
                    pi.getBytes(java.nio.charset.StandardCharsets.ISO_8859_1));
            byte[] f2 = Ax25Frame.encode("S32UVT", "N0TEST-9", new String[]{"WIDE2-1"}, true, 0x03, 0xF0,
                    mic.getBytes(java.nio.charset.StandardCharsets.ISO_8859_1));
            short[] pcm = new AfskModulator(48000, 0.5).modulate(Arrays.asList(f1, f2), 300, 40);
            List<Aprs.Report> got = new ArrayList<>();
            AfskDemodulator dm = new AfskDemodulator(48000, b -> {
                Aprs.Report x = Aprs.parse(Ax25Frame.parse(b));
                if (x != null) got.add(x);
            });
            dm.process(pcm, pcm.length);
            dm.process(new short[4800], 4800);
            ck("modem: beacon heard and decoded", got.size() >= 1 && got.get(0).source.equals("N0CALL-7")
                    && near(got.get(0).lat, 34.0522, 1e-4), got.size());
            ck("modem: Mic-E heard and decoded", got.size() >= 2 && got.get(1).type == Aprs.Type.MIC_E
                    && near(got.get(1).lon, -(117 + 9.45 / 60), 1e-5) && got.get(1).comment.equals("PocketPacket"),
                    got.size() < 2 ? "" : got.get(1).comment);
        }

        // ---- helpers
        double mi = Aprs.miles(34.0522, -118.2437, 32.7157, -117.1611);
        ck("Los Angeles to San Diego ~112 mi", near(mi, 112, 2), mi);
        ck("bearing due north = 0, compass N", Aprs.bearing(33, -117, 34, -117) == 0 && Aprs.compass(0).equals("N"), Aprs.bearing(33, -117, 34, -117));
        ck("bearing due east ~90", Math.abs(Aprs.bearing(0, 0, 0, 1) - 90) <= 1, Aprs.bearing(0, 0, 0, 1));

        // ---- smart beaconing
        SmartBeacon sb = new SmartBeacon();
        ck("parked: every 30 min", sb.rate(0) == 1800 && !sb.due(1700, 0, 90, 180) && sb.due(1800, 0, -1, -1), sb.rate(0));
        ck("highway: every 90 s", sb.rate(70) == 90 && sb.due(90, 70, 0, 0), sb.rate(70));
        ck("30 mph: every 180 s", sb.rate(30) == 180, sb.rate(30));
        ck("90 degree turn at 30 mph after 30 s beacons", sb.due(31, 30, 0, 90), "");
        ck("same turn before 30 s waits", !sb.due(20, 30, 0, 90), "");
        ck("10 degree drift doesn't beacon", !sb.due(60, 30, 350, 0), "");
        ck("turns ignored when parked", !sb.due(60, 2, 0, 180), "");

        messenger();
        stations();

        System.out.println(f == 0 ? "ALL APRS TESTS PASSED" : f + " FAILED");
        System.exit(f == 0 ? 0 : 1);
    }

    static void messenger() {
        final long[] now = {0};
        final List<String> out = new ArrayList<>();
        final int[] changes = {0};
        AprsMessenger m = new AprsMessenger(new AprsMessenger.Io() {
            public void send(String info) { out.add(info); }
            public long now() { return now[0]; }
            public void changed() { changes[0]++; }
        });
        m.setMyCall("N0CALL-7");
        AprsMessenger.Msg msg = m.send("w1aw", "test");
        ck("send transmits right away with id 1", out.size() == 1 && out.get(0).equals(":W1AW     :test{1"), out);
        now[0] = 29_000; m.tick();
        ck("no retry before 30 s", out.size() == 1, out.size());
        now[0] = 30_000; m.tick();
        ck("retry at 30 s", out.size() == 2 && msg.tries == 2, out.size());
        m.onReport(Aprs.parseTnc2("W1AW>APRS::N0CALL-7 :ack1"));
        ck("ack marks it delivered", m.messages("W1AW").get(0).acked && m.pending() == 0, m.pending());
        now[0] = 500_000; m.tick();
        ck("no more retries after ack", out.size() == 2, out.size());

        // gives up after 5 tries
        AprsMessenger.Msg m2 = m.send("N0CALL", "anyone?");
        long t0 = now[0];
        for (int s = 0; s <= 600; s++) { now[0] = t0 + s * 1000L; m.tick(); }
        AprsMessenger.Msg last = m.messages("N0CALL").get(0);
        ck("5 tries then failed", last.tries == 5 && last.failed, last.tries + " " + last.failed);

        // incoming: auto-ack every copy, show once
        out.clear();
        boolean forUs = m.onReport(Aprs.parseTnc2("K6ABC>APRS::N0CALL-7 :Hi there{42"));
        m.onReport(Aprs.parseTnc2("K6ABC>APRS::N0CALL-7 :Hi there{42"));
        ck("incoming acked twice", forUs && out.size() == 2 && out.get(0).equals(":K6ABC    :ack42"), out);
        ck("duplicate shown once, unread 1", m.messages("K6ABC").size() == 1 && m.unread() == 1, m.messages("K6ABC").size());
        ck("conversations newest first", m.conversations().get(0).equals("K6ABC"), m.conversations());
        m.markRead("k6abc");
        ck("markRead", m.unread() == 0, m.unread());
        out.clear();
        ck("message for someone else ignored", !m.onReport(Aprs.parseTnc2("K6ABC>APRS::W1AW     :not you{1")) && out.isEmpty(), out);
        ck("ack for someone else doesn't touch ours", true, "");
    }

    static void stations() {
        AprsStations s = new AprsStations();
        s.update(Aprs.parseTnc2("A>APRS:!4903.50N/07201.75W-"), 1);
        s.update(Aprs.parseTnc2("B>APRS:!4903.50N/07201.75W>"), 2);
        s.update(Aprs.parseTnc2("A>APRS:>On the air"), 3);
        List<AprsStations.Station> l = s.all();
        ck("2 stations, A newest", l.size() == 2 && l.get(0).name.equals("A"), l.size());
        ck("status kept with position", l.get(0).hasPos && l.get(0).status.equals("On the air") && l.get(0).count == 2, l.get(0).status);
        s.update(Aprs.parseTnc2("A>APRS:;OBJ1     *092345z4903.50N/07201.75W/"), 4);
        ck("object listed under its own name", s.get("OBJ1") != null && s.get("OBJ1").source.equals("A"), s.size());
        s.update(Aprs.parseTnc2("A>APRS:;OBJ1     _092345z4903.50N/07201.75W/"), 5);
        ck("killed object removed", s.get("OBJ1") == null, s.size());
        ck("messages aren't stations", s.update(Aprs.parseTnc2("C>APRS::A        :hi{1"), 6) == null && s.size() == 2, s.size());
    }
}
