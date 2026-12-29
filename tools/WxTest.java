import com.bubsgarage.pocketpacket.core.*;
import com.bubsgarage.pocketpacket.core.WxRequest.Place;
import com.bubsgarage.pocketpacket.core.WxRequest.Service;

import java.util.*;

/** Weather by APRS message: the text sent to each service, and its replies in the messenger.   java WxTest */
public class WxTest {
    static int fails = 0;

    static void ok(boolean b, String m) {
        System.out.println((b ? "  ok    " : "  FAIL  ") + m);
        if (!b) fails++;
    }

    static void is(String got, String want) {
        ok(want.equals(got), "\"" + got + "\"" + (want.equals(got) ? "" : " should be \"" + want + "\""));
    }

    public static void main(String[] a) {
        System.out.println("WXBOT:");
        is(WxRequest.message(Service.WXBOT, "90210", "today", "brief"), "90210");
        is(WxRequest.message(Service.WXBOT, "Boston,MA", "saturday", "full"), "Boston,MA saturday full");
        is(WxRequest.message(Service.WXBOT, "CN81UH", "tomorrow night", "brief"), "CN81UH tomorrow night");
        is(WxRequest.message(Service.WXBOT, WxRequest.position(41.1234, -121.3341), "tonight", "current"), "41.12/-121.33 current");
        System.out.println("WXYO:");
        is(WxRequest.message(Service.WXYO, "KN20ZZ", "now", "full"), "KN20ZZ full");
        is(WxRequest.message(Service.WXYO, "KN20", "12 hours", "brief"), "KN20 12");
        for (String w : Service.WXYO.whens) {
            if (w.equals("now")) continue;
            int h = Integer.parseInt(w.split(" ")[0]);
            ok(h % 3 == 0 && h <= 36, "hours it takes: " + h);
        }
        System.out.println("WXNOW:");
        is(WxRequest.message(Service.WXNOW, "", "", "1 station"), "n");
        is(WxRequest.message(Service.WXNOW, "", "", "3 stations"), "n 3");
        ok(Service.WXNOW.needsBeacon() && !Service.WXBOT.needsBeacon() && !Service.WXYO.needsBeacon(), "only WXNOW needs a beacon");

        System.out.println("Places:");
        is(WxRequest.cleanPlace(Place.TOWN, "  coeur d  alene , id "), "coeur d alene,ID");
        is(WxRequest.cleanPlace(Place.GRID, "dm13jc"), "DM13JC");
        is(WxRequest.position(-0.001, 179.999), "0.00/180.00");
        for (String bad : new String[]{"Boston", "Boston, Mass", "x{1,MA", ",MA", ""}) ok(WxRequest.cleanPlace(Place.TOWN, bad) == null, "town refused: \"" + bad + "\"");
        for (String bad : new String[]{"9021", "90210-1234", "abcde"}) ok(WxRequest.cleanPlace(Place.ZIP, bad) == null, "ZIP refused: " + bad);
        ok(WxRequest.cleanPlace(Place.GRID, "ZZ99") == null, "grid refused: ZZ99");
        String longest = WxRequest.cleanPlace(Place.TOWN, "Abcdefghij Abcdefghij Abcdefghij Abcdefg, CA");
        int max = 0;
        for (Service s : Service.values()) for (String w : s.whens.length == 0 ? new String[]{""} : s.whens) for (String r : s.reports) {
            String m = WxRequest.message(s, s.takes(Place.TOWN) ? longest : "33.12/-117.17", w, r);
            max = Math.max(max, m.length());
            if (!Aprs.messageInfo(s.name(), m, "99999").equals(":" + String.format("%-9s", s.name()) + ":" + m + "{99999")) ok(false, "changed on the way out: " + m);
        }
        ok(max <= 67, "every message fits in 67 characters (longest " + max + ")");
        is(WxRequest.step(Service.WXBOT.reports, "metar", 1), "brief");
        is(WxRequest.step(Service.WXBOT.reports, "brief", -1), "metar");
        is(WxRequest.pick(Service.WXYO.whens, "saturday"), "now");

        System.out.println("Replies:");
        long[] now = {0};
        List<String> sent = new ArrayList<>();
        AprsMessenger m = messenger(now, sent);
        m.startIdAt(4711);
        m.send("WXBOT", "90210");
        ok(sent.get(0).equals(":WXBOT    :90210{4711") && m.nextId() == 4712, "numbering carries on: " + sent.get(0));
        m.startIdAt(1);
        ok(m.nextId() == 4712, "and can't be set back once a message is out");
        ok(m.sending("wxbot", "90210") && !m.sending("WXBOT", "90210 full"), "knows it's still sending");
        reply(m, "ack4711");
        ok(!m.sending("WXBOT", "90210"), "until the ack");
        now[0] = 20_000;
        reply(m, "Tonight, clear. Low 50{01");
        reply(m, "Tonight, clear. Low 50{01");
        reply(m, "Beverly Hills CA{02");
        ok(count(m) == 2, "a two-part answer shows once each: " + count(m));
        now[0] = 5 * 60_000L;
        m.send("WXBOT", "90210 tomorrow");
        reply(m, "Tomorrow, rain. High 60{01");
        ok(count(m) == 3, "a new answer with a used number shows");
        reply(m, "Tonight, clear. Low 50{01");
        ok(count(m) == 3, "a late copy of the old answer doesn't");
        now[0] = 20 * 60_000L;
        m.send("WXBOT", "90210");
        reply(m, "Tonight, clear. Low 50{01");
        ok(count(m) == 4, "the same forecast, asked for again, shows");
        int acks = 0;
        for (String s : sent) if (s.contains(":ack")) acks++;
        ok(acks == 6, "every copy is acked: " + acks);
        ok(m.conversations().size() == 1 && m.messages("WXBOT").size() == 7, "requests and answers are in one conversation");
        System.out.println(fails == 0 ? "WxTest: all passed" : "WxTest: " + fails + " FAILED");
        System.exit(fails == 0 ? 0 : 1);
    }

    static AprsMessenger messenger(long[] now, List<String> sent) {
        AprsMessenger m = new AprsMessenger(new AprsMessenger.Io() {
            public void send(String i) { sent.add(i); }
            public long now() { return now[0]; }
            public void changed() { }
        });
        m.setMyCall("N0CALL-7");
        return m;
    }

    /** As an igate passes it to radio: inside a third-party packet. */
    static void reply(AprsMessenger m, String text) {
        m.onReport(Aprs.parseTnc2("N0GATE>APRS:}WXBOT>APRS,TCPIP,N0GATE*::N0CALL-7 :" + text));
    }

    static int count(AprsMessenger m) {
        int n = 0;
        for (AprsMessenger.Msg x : m.messages("WXBOT")) if (!x.outgoing) n++;
        return n;
    }
}
