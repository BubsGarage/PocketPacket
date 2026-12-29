import com.bubsgarage.pocketpacket.core.Aprs;
import com.bubsgarage.pocketpacket.core.GatewayList;
import com.bubsgarage.pocketpacket.core.NodeList;
import com.bubsgarage.pocketpacket.core.TermSession;

import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * Makes the packet node list the app carries, from the Nationwide Amateur Radio Packet Directory
 * (Prof. Chris Lance WW2BSA).
 *   java -cp build MakeNodes                 downloads the directory's map
 *   java -cp build MakeNodes directory.kml   uses a copy you already have (.kml or .kmz)
 *
 * The directory is free text written for people. This keeps only what it can recognise: call sign, aliases,
 * VHF/UHF frequencies, grid square, kind and date. The text itself, with any names, emails and phone numbers,
 * is never written out.
 */
public class MakeNodes {
    static final String MAP = "https://www.google.com/maps/d/kml?mid=1Fh1Ei9of2rGgB7OuBHjRAfW5LiNibYWR&forcekml=1";
    static final Path OUT = Paths.get("app/src/main/assets/nodes.txt");

    /** One entry of the map, as it comes. */
    static final class Entry {
        final String layer, title, text;
        final double lat, lon;

        Entry(String layer, String title, String text, double lat, double lon) {
            this.layer = layer;
            this.title = title;
            this.text = text;
            this.lat = lat;
            this.lon = lon;
        }
    }

    public static void main(String[] a) throws Exception {
        byte[] raw = a.length > 0 ? Files.readAllBytes(Paths.get(a[0])) : download();
        Document d = xml(unzip(raw));
        List<Entry> es = entries(d);
        TreeMap<String, Integer> skipped = new TreeMap<>();
        List<NodeList.Node> nodes = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (Entry e : es) {
            String[] why = {""};
            for (NodeList.Node n : read(e, why)) {
                if (seen.add(n.call + "|" + n.hz + "|" + n.grid)) nodes.add(n);
            }
            if (!why[0].isEmpty()) skipped.merge(why[0], 1, Integer::sum);
        }
        long date = mapDate(all(d.getDocumentElement(), "description"));
        NodeList l = new NodeList(date, System.currentTimeMillis() / 1000, nodes);
        String text = l.save();
        NodeList.parse(text);                       // refuses a list that's far too short
        String bad = contactIn(text);
        if (bad != null) throw new IOException("that looks like contact details in the list, nothing written: " + bad);

        int before = 0;
        if (Files.exists(OUT)) {
            try {
                before = NodeList.parse(new String(Files.readAllBytes(OUT), StandardCharsets.UTF_8)).nodes.size();
            } catch (IOException e) {
                // no usable old list to compare with
            }
        }
        Files.createDirectories(OUT.getParent());
        Files.write(OUT, text.getBytes(StandardCharsets.UTF_8));
        Set<String> calls = new HashSet<>();
        for (NodeList.Node n : nodes) calls.add(n.call);
        System.out.println(OUT + ": " + calls.size() + " stations, " + nodes.size() + " lines" + (before > 0 ? " (was " + before + ")" : "")
                + ", directory last updated " + LocalDate.ofEpochDay(date / 86400));
        System.out.println("Map entries read: " + es.size() + ". Left out:");
        for (Map.Entry<String, Integer> e : skipped.entrySet()) System.out.printf("  %5d  %s%n", e.getValue(), e.getKey());
    }

    // ================================================================ getting the map

    static byte[] download() throws IOException {
        HttpURLConnection c = (HttpURLConnection) URI.create(MAP).toURL().openConnection();
        c.setConnectTimeout(15000);
        c.setReadTimeout(60000);
        c.setRequestProperty("User-Agent", "PocketPacket-tools");
        try {
            if (c.getResponseCode() != 200) {
                throw new IOException("Google answered " + c.getResponseCode() + ". In a browser, open the map, then the "
                        + "three dots > Download KML, and give this tool that file");
            }
            try (InputStream in = c.getInputStream()) {
                return in.readAllBytes();
            }
        } finally {
            c.disconnect();
        }
    }

    /** A .kmz is a zip with the .kml in it. */
    static byte[] unzip(byte[] b) throws IOException {
        if (b.length < 4 || b[0] != 'P' || b[1] != 'K') return b;
        try (ZipInputStream z = new ZipInputStream(new ByteArrayInputStream(b))) {
            for (ZipEntry e; (e = z.getNextEntry()) != null; ) {
                if (e.getName().toLowerCase(Locale.US).endsWith(".kml")) return z.readAllBytes();
            }
        }
        throw new IOException("no .kml in that file");
    }

    static Document xml(byte[] kml) throws Exception {
        javax.xml.parsers.DocumentBuilderFactory f = javax.xml.parsers.DocumentBuilderFactory.newInstance();
        f.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);    // no outside files
        f.setNamespaceAware(false);
        return f.newDocumentBuilder().parse(new ByteArrayInputStream(kml));
    }

    static List<Entry> entries(Document d) {
        List<Entry> out = new ArrayList<>();
        org.w3c.dom.NodeList ps = d.getElementsByTagName("Placemark");
        for (int i = 0; i < ps.getLength(); i++) {
            Element p = (Element) ps.item(i);
            org.w3c.dom.NodeList cs = p.getElementsByTagName("coordinates");
            if (cs.getLength() == 0) continue;
            String[] c = cs.item(0).getTextContent().trim().split("[,\\s]+");
            if (c.length < 2) continue;
            String layer = "";
            for (Node n = p.getParentNode(); n != null; n = n.getParentNode()) {
                if (n.getNodeName().equals("Folder")) {
                    layer = child((Element) n, "name");
                    break;
                }
            }
            String text = child(p, "description");
            // layers made from a spreadsheet keep their columns here, and may repeat the name and description
            org.w3c.dom.NodeList ds = p.getElementsByTagName("Data");
            for (int k = 0; k < ds.getLength(); k++) {
                Element x = (Element) ds.item(k);
                String v = child(x, "value");
                if (!text.contains(v)) text += "\n" + v;
            }
            try {
                out.add(new Entry(layer, plain(child(p, "name")).trim(), plain(text),
                        Double.parseDouble(c[1]), Double.parseDouble(c[0])));
            } catch (NumberFormatException e) {
                // no usable position
            }
        }
        return out;
    }

    static String child(Element e, String tag) {
        for (Node n = e.getFirstChild(); n != null; n = n.getNextSibling()) {
            if (n.getNodeName().equals(tag)) return n.getTextContent();
        }
        return "";
    }

    static String all(Element e, String tag) {
        StringBuilder b = new StringBuilder();
        org.w3c.dom.NodeList l = e.getElementsByTagName(tag);
        for (int i = 0; i < l.getLength(); i++) b.append(plain(l.item(i).getTextContent())).append('\n');
        return b.toString();
    }

    /** HTML to lines of text. */
    static String plain(String s) {
        return s.replaceAll("(?i)<br\\s*/?>|</(div|p|li)>", "\n").replaceAll("<[^>]*>", " ")
                .replace("&nbsp;", " ").replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"")
                .replace("&#39;", "'").replace("&amp;", "&").replace('\u00a0', ' ');
    }

    /** "Last Map Update: 02-02-2026." in the map's own description. */
    static long mapDate(String text) throws IOException {
        Matcher m = Pattern.compile("(?i)last\\s+map\\s+update\\W+(\\d{1,2})[-/](\\d{1,2})[-/](\\d{4})").matcher(text);
        if (!m.find()) throw new IOException("the map no longer says \"Last Map Update: MM-DD-YYYY\", so the list would have no date");
        return LocalDate.of(Integer.parseInt(m.group(3)), Integer.parseInt(m.group(1)), Integer.parseInt(m.group(2)))
                .atStartOfDay(ZoneOffset.UTC).toEpochSecond();
    }

    // ================================================================ reading one entry

    /** An amateur call sign: one or two letters (or digit-letter), a digit, one to four letters, maybe an SSID. */
    static final Pattern CALL = Pattern.compile(
            "(?<![A-Z0-9/-])((?:[A-Z]{1,2}|[2-9][A-Z])\\d[A-Z]{1,4})(?:-(\\d{1,2}))?(?![A-Z0-9])");
    /** Not part of a longer number, a phone number or a date. */
    static final Pattern FREQ = Pattern.compile("(?<![\\d.,/()-])(\\d{2,3}\\.\\d{1,4})\\d*(?![\\d/-]|\\.\\d)");
    static final Pattern GONE = Pattern.compile("(?i)\\boff[ -]?(the[ -]?)?air\\b|\\boff[ -]?line\\b|under construction"
            + "|\\bQRT\\b|silent key|decommission|no longer (active|on)|out of service");
    /** Modes and speeds PocketPacket's 1200 baud modem can't work, and links between nodes. */
    static final Pattern NOT_1200 = Pattern.compile("(?i)\\b(9600|9k6|4800|2400|19\\.?2k?|19200|300 ?baud|VARA|ARDOP|PACTOR|robust|RPR|back ?bone"
            + "|DMR|C4FM|D-?STAR|voice|repeater)\\b");
    private static final String WHAT = "KA-?NODES?|PBBS|BBS|MAILBOX|NODES?|DIGI(?:PEATER)?|RMS|CHAT";
    /** "KA-node: OAKND" */
    static final Pattern WHAT_NAME = Pattern.compile("(?<![\\w-])((?i:" + WHAT + "))(?i:\\s+(?:alias|call))?\\s*[:=]\\s*([A-Z0-9]{2,6}(?:-\\d{1,2})?)(?![\\w-])");
    /** "BUCKND KA-Node" */
    static final Pattern NAME_WHAT = Pattern.compile("(?<![\\w-])([A-Z0-9]{2,6}(?:-\\d{1,2})?)\\s+((?i:" + WHAT + "))(?![\\w-])");
    static final Pattern ALIAS = Pattern.compile("(?<![\\w-])(?i:alias)(?i:\\s+is)?\\s*[:=]?\\s*([A-Z0-9]{2,6}(?:-\\d{1,2})?)(?![\\w-])");
    /** Words in capitals that aren't aliases. */
    static final Set<String> WORDS = new HashSet<>(Arrays.asList(("THE AND FOR WITH FROM VIA ALL OUR NEW OLD ONE TWO ARES RACES EOC CLUB HAM "
            + "KA NODE NODES PBBS BBS DIGI CHAT RMS MAIL BOX PORT PORTS TNC BPQ LINBPQ BPQ32 FBB XFBB JNOS TNOS NOS URO XNET FLEX NET NETROM ROM "
            + "THENET KNET OPENBC WIN LINK HF VHF UHF MHZ KHZ FM LSB USB AX25 KPC3 KPC9612 KAM TCP IP TELNET AXIP AXUDP APRS PACKET RADIO MULTI "
            + "LOCAL USER USERS PUBLIC PRIV SYSOP INFO TYPE IS AT IN ON OF TO A AN NO OR MY HAS ALSO FULL MAIN").split(" ")));

    static String kind(String layer) {
        String l = layer.toUpperCase(Locale.US);
        if (l.startsWith("BPQ")) return "BPQ node";
        if (l.startsWith("FBB")) return "BBS";
        if (l.startsWith("FLEXNET")) return "FlexNet/XNet node";
        if (l.startsWith("MAILBOX")) return "Mailbox/KA-Node";
        if (l.startsWith("NOS") || l.contains("JNOS")) return "NOS/TheNet node";
        return "Packet station";
    }

    /** The lines for the list from one map entry; none, with the reason in why[0], if it can't be used. */
    static List<NodeList.Node> read(Entry e, String[] why) {
        List<NodeList.Node> none = new ArrayList<>();
        String lay = e.layer.toUpperCase(Locale.US);
        if (lay.startsWith("WINLINK")) return no(why, "Winlink gateways (the gateway finder has these)", none);
        if (lay.startsWith("NETWORK 105") || lay.startsWith("NETWORK105")) return no(why, "HF: Network 105 and Robust Packet", none);
        if (e.title.toLowerCase(Locale.US).startsWith("info")) return no(why, "notes about the map", none);
        if (GONE.matcher(e.title).find()) return no(why, "off the air or not finished", none);
        for (String l : e.text.split("\n")) {
            Matcher g = GONE.matcher(l.trim());
            if (g.lookingAt()) return no(why, "off the air or not finished", none);
        }

        Matcher m = CALL.matcher(e.title.toUpperCase(Locale.US));
        String base = null, ssid = null;
        if (m.find()) {
            base = m.group(1);
            ssid = m.group(2);
        } else {
            m = CALL.matcher(e.text);
            if (m.find()) {
                base = m.group(1);
                ssid = m.group(2);
            }
        }
        if (base == null || base.length() > 6) return no(why, "no call sign found", none);
        String call = base + ssid(ssid);

        Set<Long> hz = new LinkedHashSet<>();
        boolean[] other = {false};
        for (String l : (e.title + "\n" + e.text).split("\n")) frequencies(l, hz, other);
        if (hz.isEmpty()) return no(why, other[0] ? "only modes or links PocketPacket can't use" : "no VHF or UHF frequency found", none);

        String grid = Aprs.maidenhead(e.lat, e.lon).toUpperCase(Locale.US);
        if (GatewayList.gridCenter(grid) == null) return no(why, "no usable position", none);
        List<String[]> names = names(e.title + "\n" + e.text, base, call);
        int asOf = entryDate(e.text);
        for (long f : hz) none.add(new NodeList.Node(call, f, grid, asOf, kind(e.layer), names));
        return none;
    }

    private static List<NodeList.Node> no(String[] why, String reason, List<NodeList.Node> none) {
        why[0] = reason;
        return none;
    }

    private static String ssid(String s) {
        int n = s == null ? 0 : Integer.parseInt(s);
        return n < 1 || n > 15 ? "" : "-" + n;
    }

    /** VHF and UHF packet frequencies on one line. What follows a frequency, up to the next one, says what it's for. */
    static void frequencies(String line, Set<Long> out, boolean[] other) {
        List<int[]> at = new ArrayList<>();
        List<Long> f = new ArrayList<>();
        Matcher m = FREQ.matcher(line);
        while (m.find()) {
            long hz = GatewayList.parseMhz(m.group(1));
            if (hz < 0) continue;
            at.add(new int[]{m.start(), m.end()});
            f.add(hz);
        }
        for (int i = 0; i < f.size(); i++) {
            String after = line.substring(at.get(i)[1], i + 1 < f.size() ? at.get(i + 1)[0] : line.length());
            int stop = after.indexOf(". ");                       // the next sentence is about something else
            if (stop >= 0) after = after.substring(0, stop);
            // with one frequency on the line, words before it count too: "9600 baud on 441.050"
            String about = f.size() == 1 && stop < 0 ? line.substring(0, at.get(0)[0]) + " " + after : after;
            boolean aprs = f.get(i) == 144_390_000L;
            if (aprs || NOT_1200.matcher(about).find() && !Pattern.compile("(?<!\\d)1200(?!\\d)").matcher(about).find()) other[0] = true;
            else out.add(f.get(i));
        }
    }

    /** Aliases and other SSIDs of this station: the names people type to connect. At most 5. */
    static List<String[]> names(String text, String base, String call) {
        LinkedHashMap<String, String> out = new LinkedHashMap<>();
        for (String l : text.split("\n")) {
            Matcher m = WHAT_NAME.matcher(l);
            while (m.find()) name(out, m.group(2), what(m.group(1)), base, call);
            m = NAME_WHAT.matcher(l);
            while (m.find()) name(out, m.group(1), what(m.group(2)), base, call);
            m = ALIAS.matcher(l);
            while (m.find()) name(out, m.group(1), "alias", base, call);
            m = Pattern.compile("(?<![A-Z0-9])" + base + "-(\\d{1,2})(?!\\d)").matcher(l.toUpperCase(Locale.US));
            while (m.find()) name(out, base + ssid(m.group(1)), "", base, call);
        }
        List<String[]> l = new ArrayList<>();
        for (Map.Entry<String, String> e : out.entrySet()) if (l.size() < 5) l.add(new String[]{e.getKey(), e.getValue()});
        return l;
    }

    private static void name(Map<String, String> out, String n, String what, String base, String call) {
        if (n.equals(call) || n.equals(base) || WORDS.contains(n) || !n.matches(TermSession.CALL_RX)
                || !n.matches(".*[A-Z].*")) return;                     // numbers alone are never a name
        Matcher c = CALL.matcher(n);
        if (c.matches() && !c.group(1).equals(base)) return;            // some other station it mentions
        if (!out.containsKey(n) || out.get(n).isEmpty()) out.put(n, what);
    }

    private static String what(String w) {
        w = w.toUpperCase(Locale.US);
        if (w.startsWith("KA")) return "KA-Node";
        if (w.startsWith("DIGI")) return "digipeater";
        if (w.startsWith("NODE")) return "node";
        if (w.equals("MAILBOX") || w.equals("PBBS")) return "mailbox";
        return w.equals("CHAT") ? "chat" : w;
    }

    /** The newest "07/2021" or "7/14/2021" in the entry, as 202107; 0 if there's none (or it's in the future). */
    static int entryDate(String text) {
        Matcher m = Pattern.compile("(?<![\\d/-])(0?[1-9]|1[0-2])[/-](?:\\d{1,2}[/-])?(20\\d\\d)(?!\\d)").matcher(text);
        LocalDate now = LocalDate.now();
        int max = now.getYear() * 100 + now.getMonthValue(), best = 0;
        while (m.find()) {
            int d = Integer.parseInt(m.group(2)) * 100 + Integer.parseInt(m.group(1));
            if (d <= max) best = Math.max(best, d);
        }
        return best;
    }

    // ================================================================ no contact details

    /** An email address or phone number in the finished list, or null. The comment lines at the top are ours. */
    static String contactIn(String list) {
        Pattern p = Pattern.compile("\\S*@\\S*|(?<!\\d)(?:\\(\\d{3}\\)|\\d{3})[ .-]\\d{3}[ .-]\\d{4}(?!\\d)|(?i)https?:|www\\.");
        for (String l : list.split("\n")) {
            if (l.startsWith("#")) continue;
            if (p.matcher(l).find()) return l;
            if (!l.matches("[A-Z0-9-]+\\|\\d+\\|[A-Z]{2}\\d\\d[A-Z]{2}\\|\\d+\\|[A-Za-z/ -]+\\|[A-Za-z0-9=, -]*")) return l;
        }
        return null;
    }
}
