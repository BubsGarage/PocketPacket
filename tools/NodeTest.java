import com.bubsgarage.pocketpacket.core.*;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;

/** The packet node directory: reading the map, leaving out contact details, distances, saving.   java NodeTest
 *  Every station, name and number in here is made up. */
public class NodeTest {
    static int fails = 0;

    static void ok(boolean b, String m) {
        System.out.println((b ? "  ok    " : "  FAIL  ") + m);
        if (!b) fails++;
    }

    static MakeNodes.Entry e(String layer, String title, String text) {
        return new MakeNodes.Entry(layer, title, text, 33.1, -117.2);
    }

    static List<NodeList.Node> read(String layer, String title, String text) {
        return MakeNodes.read(e(layer, title, text), new String[]{""});
    }

    static String why(String layer, String title, String text) {
        String[] w = {""};
        return MakeNodes.read(e(layer, title, text), w).isEmpty() ? w[0] : "KEPT";
    }

    static String names(NodeList.Node n) {
        StringBuilder b = new StringBuilder();
        for (String[] x : n.names) b.append(x[0]).append('=').append(x[1]).append(' ');
        return b.toString().trim();
    }

    static String hz(List<NodeList.Node> l) {
        StringBuilder b = new StringBuilder();
        for (NodeList.Node n : l) b.append(n.mhz()).append(' ');
        return b.toString().trim();
    }

    static String mark(String layer, String title, String text, double lat, double lon) {
        return "<Placemark><name>" + title + "</name><description><![CDATA[" + text + "]]></description><Point><coordinates>\n "
                + lon + "," + lat + ",0\n</coordinates></Point></Placemark>";
    }

    public static void main(String[] a) throws Exception {
        System.out.println("One entry:");
        List<NodeList.Node> l = read("Mailboxes (PBBS), KA-Node", "145.050 N0AAA",
                "145.050 Mhz N0AAA\nKA-node: AAAND\nPBBS: AAAMB\nRuns on 145.05 (or 144.91) MHz. On 144.91 MHz, I can hear BBBND.\n07/2021");
        ok(hz(l).equals("145.050 144.910"), "both frequencies, each once: " + hz(l));
        ok(names(l.get(0)).equals("AAAND=KA-Node AAAMB=mailbox"), "aliases: " + names(l.get(0)));
        ok(l.get(0).asOfText().equals("Jul 2021"), "entry date: " + l.get(0).asOfText());
        ok(l.get(0).grid.equals("DM13JC") && l.get(0).kind.equals("Mailbox/KA-Node"), l.get(0).grid + ", " + l.get(0).kind);
        l = read("BPQ", "144.910 N0BBB Multi", "High-level Node.\n144.910 Mhz\nBUKND KA-Node\nBUKMB PBBS\nBUKDG Digipeater\n223.660 Mhz Backbone\n07/2021");
        ok(hz(l).equals("144.910"), "backbone link left out: " + hz(l));
        ok(names(l.get(0)).equals("BUKND=KA-Node BUKMB=mailbox BUKDG=digipeater"), "alias before the word: " + names(l.get(0)));
        l = read("BPQ", "N0CCC", "N0CCC-7 NODE, N0CCC-1 BBS\n145.090 1200, 441.050 9600\nFeb 3 2020");
        ok(l.get(0).call.equals("N0CCC") && names(l.get(0)).equals("N0CCC-7=node N0CCC-1=BBS"), "SSIDs from the text: " + names(l.get(0)));
        ok(hz(l).equals("145.090"), "9600 baud port left out: " + hz(l));
        ok(l.get(0).asOf == 0 && l.get(0).asOfText().isEmpty(), "no date it can read: none shown");
        ok(hz(read("BPQ", "N0CCC", "9600 baud on 441.050\n1200 baud on 145.010")).equals("145.010"), "speed before the frequency");
        ok(hz(read("BPQ", "145.010 HF N0DDD", "14.105 LSB, 144.390 APRS, 145.010")).equals("145.010"), "HF and APRS left out");
        ok(read("BPQ", "145.090 KD0EEE (EOC73)", "").get(0).call.equals("KD0EEE"), "EOC73 isn't taken for a call");
        ok(read("Misc", "145.010 N0FFF-4 EastNet Packet", "").get(0).call.equals("N0FFF-4"), "SSID in the title kept");
        ok(MakeNodes.entryDate("12/31/2019 then 5/2020, planned 11/2099") == 202005, "newest date, not one in the future");

        System.out.println("Left out:");
        ok(why("Winlink", "145.050 N0AAA-10", "").startsWith("Winlink"), "Winlink layer");
        ok(why("Network 105 and ROBUST Packet (RPR)", "14.105 N0AAA", "").startsWith("HF"), "Network 105 layer");
        ok(why("BPQ", "145.030 N0AAA - OFF AIR", "").startsWith("off the air"), "off the air, in the title");
        ok(why("BPQ", "145.030 N0AAA", "Off the air since 2020").startsWith("off the air"), "off the air, in the text");
        ok(why("BPQ", "145.030 N0AAA", "HF port is off the air").equals("KEPT"), "one port off the air: still listed");
        ok(why("FlexNet", "N0AAA - Under Construction", "145.01").startsWith("off the air"), "under construction");
        ok(why("BPQ", "Info: BPQ", "145.01 N0AAA").startsWith("notes"), "notes about the map");
        ok(why("BPQ", "N0AAA HF Node", "7.104 LSB").startsWith("no VHF"), "HF only");
        ok(why("BPQ", "N0AAA", "441.050 9600 baud").startsWith("only modes"), "9600 only");
        ok(why("BPQ", "145.010 Hilltop", "").startsWith("no call"), "no call sign");

        System.out.println("Contact details:");
        String personal = "Sysop: PAT EXAMPLE, pat.example@example.com, n0aaa@example.org\nPhone: 555-010-1234 or (555) 010-1234, 145.010.1234\n"
                + "Cell 144-555-0101 / 145.555.0102\nNODE: PAT\n123 MAIN ST, TOWN CA 90210\nwww.example.com\n145.070";
        l = read("BPQ", "145.050 N0AAA", personal);
        StringBuilder sb = new StringBuilder();
        List<NodeList.Node> many = new ArrayList<>(l);
        for (int i = 0; i < 120; i++) many.add(new NodeList.Node("W0A" + (char) ('A' + i / 26) + (char) ('A' + i % 26), 145010000, "EN34AA", 202001, "BPQ node", List.of()));
        String out = new NodeList(1770000000L, 1790000000L, many).save();
        ok(hz(l).equals("145.050 145.070"), "phone numbers aren't taken for frequencies: " + hz(l));
        for (String s : new String[]{"example.com", "example.org", "555", "0101", "1234", "EXAMPLE", "90210", "MAIN"}) {
            boolean in = false;
            for (String x : out.split("\n")) in |= !x.startsWith("#") && x.contains(s);
            ok(!in, "\"" + s + "\" isn't in the list");
        }
        ok(MakeNodes.contactIn(out) == null, "the last check passes a clean list");
        ok(MakeNodes.contactIn("N0AAA|145010000|EN34AA|0|BPQ node|A=a@b.c") != null, "and stops an email");
        ok(MakeNodes.contactIn("N0AAA|145010000|EN34AA|0|BPQ node|555-010-1234") != null, "and a phone number");
        ok(MakeNodes.contactIn("N0AAA|145010000|EN34AA|0|BPQ node|5550101234, call me!") != null, "and anything else unexpected");

        System.out.println("The whole map:");
        String kml = "<?xml version=\"1.0\" encoding=\"UTF-8\"?><kml xmlns=\"http://www.opengis.net/kml/2.2\"><Document><name>Test</name>"
                + "<description><![CDATA[ABOUT<br>Last Map Update: 02-03-2026.<br>x]]></description><Folder><name>BPQ</name>"
                + mark("", "145.050 N0AAA-7", "Line one<br>Alias: AAAA<br>05/2024", 40, -75)
                + "<Placemark><name>N0BBB</name><description>N0BBB</description><ExtendedData><Data name=\"Freq\"><value>145.010</value></Data></ExtendedData>"
                + "<Point><coordinates>-117.2,33.1,0</coordinates></Point></Placemark></Folder></Document></kml>";
        org.w3c.dom.Document d = MakeNodes.xml(kml.getBytes(StandardCharsets.UTF_8));
        List<MakeNodes.Entry> es = MakeNodes.entries(d);
        ok(es.size() == 2 && es.get(0).layer.equals("BPQ") && es.get(0).lat == 40, "entries, layer and position");
        NodeList.Node n0 = MakeNodes.read(es.get(0), new String[]{""}).get(0);
        ok(names(n0).equals("AAAA=alias") && n0.asOf == 202405, "line breaks in the text: " + names(n0));
        ok(hz(MakeNodes.read(es.get(1), new String[]{""})).equals("145.010"), "frequency in a spreadsheet column");
        ok(MakeNodes.mapDate(MakeNodes.all(d.getDocumentElement(), "description")) == 1770076800L, "map date");

        System.out.println("The list:");
        NodeList nl = NodeList.parse(out);
        ok(nl.nodes.size() == many.size() && nl.dateSec == 1770000000L && nl.madeSec == 1790000000L && nl.save().equals(out), "saved and read back the same");
        ok(NodeList.parse(out + "garbage|x\nN0AAA|7100000|EN34AA|0|BPQ node|\n").nodes.size() == many.size(), "bad lines and HF skipped");
        boolean refused = false;
        try {
            NodeList.parse("# date 1\n# made 1\nN0AAA|145010000|EN34AA|0|BPQ node|\n");
        } catch (IOException e) {
            refused = true;
        }
        ok(refused, "a cut-off list is refused");
        List<NodeList.Near> near = nl.near(33.1, -117.2);
        ok(near.get(0).node.call.equals("N0AAA") && near.get(0).miles < 4 && near.get(5).miles > 1000, "nearest first");
        ok(NodeList.onFrequency(near, 145070000).size() == 1 && NodeList.onFrequency(near, 0).size() == near.size(), "frequency filter");
        ok(NodeList.frequencies(near, 100).toString().equals("{145050000=1, 145070000=1}"), "frequencies in use near by");
        NodeList.Node s = near.get(0).node;
        List<TermSession.Target> saved = TermSession.parseStations(NodeList.savedLine(s));
        ok(saved.size() == 1 && saved.get(0).call.equals("N0AAA") && NodeList.isSaved(saved, s) && !NodeList.isSaved(saved, near.get(1).node),
                "saved station: " + NodeList.savedLine(s));
        ok(nl.find("N0AAA", s.hz, s.grid) == s && nl.find("N0AAA", 1, s.grid) == null, "find");

        System.out.println("The list in the app:");
        Path p = Paths.get("app/src/main/assets/nodes.txt");
        if (!Files.exists(p)) System.out.println("  --    not made yet: run  java -cp build MakeNodes");
        else {
            String t = new String(Files.readAllBytes(p), StandardCharsets.UTF_8);
            NodeList app = NodeList.parse(t);
            ok(app.nodes.size() > 150, app.nodes.size() + " lines");
            String bad = MakeNodes.contactIn(t);
            ok(bad == null, "no contact details" + (bad == null ? "" : ": " + bad));
            ok(app.save().equals(t), "every line can be read");
        }
        System.out.println(fails == 0 ? "NodeTest: all passed" : "NodeTest: " + fails + " FAILED");
        System.exit(fails == 0 ? 0 : 1);
    }
}
