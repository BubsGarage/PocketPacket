import com.bubsgarage.pocketpacket.core.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.zip.GZIPOutputStream;

/** The Winlink gateway finder: filtering, distances, saved lines, the list in the app (no network).   java GatewayTest */
public class GatewayTest {
    static int fails = 0;

    static void ok(boolean b, String m) {
        System.out.println((b ? "  ok    " : "  FAIL  ") + m);
        if (!b) fails++;
    }

    static String ch(String mode, String svc, String baud, String hz, String grid) {
        return "{\"SupportedModes\":\"" + mode + "\",\"ServiceCode\":\"" + svc + "\",\"Baud\":\"" + baud + "\",\"Frequency\":" + hz
                + ",\"Gridsquare\":\"" + grid + "\",\"OperatingHours\":\"00-23\"}";
    }

    static String gw(String call, String last, String... chans) {
        return "{\"Callsign\":\"" + call + "\",\"LastStatus\":\"" + last + "\",\"GatewayChannels\":[" + String.join(",", chans) + "]}";
    }

    static boolean refuses(String json) {
        try {
            GatewayList.fromJson(json);
            return false;
        } catch (IOException e) {
            return true;
        }
    }

    public static void main(String[] a) throws Exception {
        final String T = "Sun, 06 Dec 2026 15:30:00 UTC", LATER = "Sun, 06 Dec 2026 17:00:00 UTC";
        List<String> g = new ArrayList<>();
        for (int i = 0; i < 250; i++) g.add(gw("W" + i % 10 + "A" + (char) ('A' + i / 26) + (char) ('A' + i % 26) + "-10", T,
                ch("Packet 1200", "PUBLIC", "1200", "145010000", "FN42AA")));
        g.add(gw("GOOD-10", T, ch("Packet 1200", "PUBLIC", "1200", "145050000", "DM13JC"),
                ch("Packet 1200", "PUBLIC", "1200", "145050000", "DM13JC"),          // listed twice
                ch("Packet 1200", "PUBLIC", "1200", "4.41e8", "DM13JC")));
        g.add(gw("FAST-10", T, ch("Packet 9600", "PUBLIC", "9600", "145050000", "DM13JC")));
        g.add(gw("VARA-10", LATER, ch("VARA FM WIDE", "PUBLIC", "0", "145050000", "DM13JC")));
        g.add(gw("ROB-10", T, ch("Robust Packet", "PUBLIC", "600", "145050000", "DM13JC")));
        g.add(gw("EMC-10", T, ch("Packet 1200", "EMCOMM", "1200", "145050000", "DM13JC")));
        g.add(gw("M73-10", T, ch("Packet 1200", "MODEM73", "1200", "145050000", "DM13JC")));
        g.add(gw("HF300-1", T, ch("Packet 1200", "PUBLIC", "300", "14105000", "DM13JC")));
        g.add(gw("HF-1", T, ch("Packet 1200", "PUBLIC", "1200", "14105000", "DM13JC")));
        g.add(gw("TYPO-1", T, ch("Packet 1200", "PUBLIC", "1200", "145", "DM13JC")));
        g.add(gw("NOGRID-1", T, ch("Packet 1200", "PUBLIC", "1200", "145050000", "")));
        g.add(gw("BAD CALL", T, ch("Packet 1200", "PUBLIC", "1200", "145050000", "DM13JC")));
        String json = "{\"Gateways\":[" + String.join(",", g) + "],\"ResponseStatus\":{}}";
        GatewayList l = GatewayList.fromJson(json);
        ok(l.gateways.size() == 252, "only 1200 baud, public, VHF/UHF FM gateways are kept, once each: " + l.gateways.size());
        ok(l.find("GOOD-10", 145050000) != null && l.find("GOOD-10", 441000000) != null, "a gateway with two frequencies is listed on both");
        for (String c : new String[]{"FAST-10", "VARA-10", "ROB-10", "EMC-10", "M73-10", "NOGRID-1", "BAD CALL"})
            ok(l.find(c, 145050000) == null, "left out: " + c);
        ok(l.dateSec == 1796576400L, "list date is the newest report from any gateway: " + l.dateSec);
        ok(l.find("GOOD-10", 145050000).lastSec == 1796571000L, "each gateway keeps its own last report");

        ok(refuses("<html>oops</html>") && refuses("{\"Gateways\":[]}") && refuses("{\"message\":\"no\"}") && refuses("[1,2"),
                "web pages, empty and broken lists are refused");
        ByteArrayOutputStream z = new ByteArrayOutputStream();
        try (GZIPOutputStream gz = new GZIPOutputStream(z)) { gz.write(json.getBytes(StandardCharsets.UTF_8)); }
        ok(GatewayList.fromGzip(z.toByteArray()).gateways.size() == 252, "reads the packed file");
        boolean threw = false;
        try { GatewayList.fromGzip(Arrays.copyOf(z.toByteArray(), z.size() / 2)); } catch (IOException e) { threw = true; }
        ok(threw, "a download that stops halfway is refused");

        GatewayList r = GatewayList.parse(l.save());
        ok(r.dateSec == l.dateSec && r.gateways.size() == 252 && r.save().equals(l.save()), "save and load give the same list");
        threw = false;
        try { GatewayList.parse(l.save().substring(0, 300)); } catch (IOException e) { threw = true; }
        ok(threw, "a damaged saved list is refused");

        double[] p = GatewayList.gridCenter("dm13jc");
        ok(p != null && Aprs.maidenhead(p[0], p[1]).equalsIgnoreCase("DM13JC"), "grid to position and back (6 characters)");
        p = GatewayList.gridCenter("DM13");
        ok(p != null && p[0] == 33.5 && p[1] == -117, "4 character grid");
        p = GatewayList.gridCenter("QF56OD");
        ok(p != null && p[0] < -33 && p[1] > 151, "southern and eastern hemispheres (Sydney)");
        ok(GatewayList.gridCenter("DM1") == null && GatewayList.gridCenter("ZZ99") == null && GatewayList.gridCenter("DM13ZZ") == null
                && GatewayList.gridCenter("") == null && GatewayList.gridCenter(null) == null, "bad grids are refused");

        ok(GatewayList.mhz(145050000).equals("145.050") && GatewayList.mhz(145012500).equals("145.0125")
                && GatewayList.mhz(441000000).equals("441.000"), "frequency text");
        ok(GatewayList.distance(8.44).equals("8.4 mi") && GatewayList.distance(112.3).equals("112 mi"), "distance text");

        List<TermSession.Target> saved = TermSession.parseStations(GatewayList.savedLine(l.find("GOOD-10", 145050000)));
        ok(saved.size() == 1 && saved.get(0).call.equals("GOOD-10") && saved.get(0).note.equals("145.050 MHz DM13JC"),
                "the saved line reads back in the saved gateways");
        ok(GatewayList.isSaved(saved, l.find("GOOD-10", 145050000)) && !GatewayList.isSaved(saved, l.find("GOOD-10", 441000000)),
                "already saved: same call and frequency only");
        ok(GatewayList.isSaved(TermSession.parseStations("GOOD-10 via DIGI # hilltop 145.05"), l.find("GOOD-10", 145050000)),
                "already saved: a note typed by hand counts");

        // the list the app ships
        Path asset = Paths.get("app/src/main/assets/gateways.txt");
        GatewayList app = GatewayList.parse(new String(Files.readAllBytes(asset), StandardCharsets.UTF_8));
        int lines = 0;
        for (String s : Files.readAllLines(asset)) if (!s.startsWith("#")) lines++;
        ok(app.gateways.size() == lines && lines > 1000, "every line of the app's list reads: " + lines);
        double[] here = GatewayList.gridCenter("DM13JC");
        List<GatewayList.Near> near = app.near(here[0], here[1]);
        boolean sorted = true;
        for (int i = 1; i < near.size(); i++) if (near.get(i).miles < near.get(i - 1).miles) sorted = false;
        ok(sorted && near.get(0).miles < 5, "nearest first");
        for (int i = 0; i < 5; i++) {
            GatewayList.Near n = near.get(i);
            System.out.println("          " + n.gw.call + "  " + n.gw.mhz() + "  " + GatewayList.distance(n.miles) + " " + Aprs.compass(n.bearing));
        }
        // the frequency filter
        ok(GatewayList.parseMhz("145.05") == 145050000L && GatewayList.parseMhz(" 145.050 MHz ") == 145050000L
                && GatewayList.parseMhz("441") == 441000000L && GatewayList.parseMhz("145.0125") == 145012500L, "typed frequencies");
        ok(GatewayList.parseMhz("14505") < 0 && GatewayList.parseMhz("14.105") < 0 && GatewayList.parseMhz("abc") < 0
                && GatewayList.parseMhz("") < 0 && GatewayList.parseMhz("145,05") < 0, "typing mistakes are refused");
        List<GatewayList.Near> one = GatewayList.onFrequency(near, 145050000L);
        boolean right = !one.isEmpty();
        for (int i = 0; i < one.size(); i++)
            if (one.get(i).gw.hz != 145050000L || (i > 0 && one.get(i).miles < one.get(i - 1).miles)) right = false;
        int want = 0;
        for (GatewayList.Gateway x : app.gateways) if (x.hz == 145050000L) want++;
        ok(right && one.size() == want, "filter keeps every gateway on 145.050 and nothing else, nearest first: " + one.size());
        ok(GatewayList.onFrequency(near, 0).size() == near.size() && GatewayList.onFrequency(near, 145999000L).isEmpty(), "no filter, and nothing found");
        int sum = 0, close = 0;
        for (int v : GatewayList.frequencies(near, 100).values()) sum += v;
        for (GatewayList.Near x : near) if (x.miles <= 100) close++;
        ok(sum == close && close > 5, "frequencies in use within 100 miles add up: " + GatewayList.frequencies(near, 100));

        // frequencies in the notes of saved stations
        ok(GatewayList.noteHz("Hilltop 145.050 MHz") == 145050000L && GatewayList.noteHz("145.05") == 145050000L
                && GatewayList.noteHz("v1.45 at 9.6k, 441.5") == 441500000L && GatewayList.noteHz("44.128.0.1 node") == 0
                && GatewayList.noteHz("on 145.050.") == 145050000L && GatewayList.noteHz("") == 0 && GatewayList.noteHz("14.105 HF") == 0, "frequency from a note");
        String mine = "# my list\nN0CALL-5 via DIGI # Hilltop\nN0CALL-5\nW1AW-10 # 145.050 home\n";
        List<TermSession.Target> ml = TermSession.parseStations(mine);
        String s1 = GatewayList.withFrequency(mine, ml.get(0), 145070000L), s2 = GatewayList.withFrequency(mine, ml.get(1), 145070000L);
        ok(s1.equals("# my list\nN0CALL-5 via DIGI # 145.070 MHz Hilltop\nN0CALL-5\nW1AW-10 # 145.050 home\n"), "adds it to a note, other lines untouched");
        ok(s2.equals("# my list\nN0CALL-5 via DIGI # Hilltop\nN0CALL-5 # 145.070 MHz\nW1AW-10 # 145.050 home\n"), "adds a note where there was none");

        System.out.println(fails == 0 ? "GatewayTest: all passed" : "GatewayTest: " + fails + " FAILED");
        if (fails > 0) System.exit(1);
    }
}
