import com.bubsgarage.pocketpacket.core.*;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** NET/ROM decoding and binary-frame summaries for the monitor.   java NetRomTest */
public class NetRomTest {
    static int f = 0;

    static void ck(String n, boolean ok, Object d) {
        System.out.printf("  %-58s %s %s%n", n, ok ? "ok" : "FAIL", ok ? "" : d);
        if (!ok) f++;
    }

    /** A call sign in AX.25 address form (shifted left one bit, space padded). */
    static void call(ByteArrayOutputStream o, String c) {
        String base = c.contains("-") ? c.substring(0, c.indexOf('-')) : c;
        int ssid = c.contains("-") ? Integer.parseInt(c.substring(c.indexOf('-') + 1)) : 0;
        for (int i = 0; i < 6; i++) o.write((i < base.length() ? base.charAt(i) : ' ') << 1);
        o.write(0x60 | (ssid << 1));
    }

    static void alias(ByteArrayOutputStream o, String a) {
        for (int i = 0; i < 6; i++) o.write(i < a.length() ? a.charAt(i) : ' ');
    }

    static Ax25Frame frame(String dst, String src, int ctl, int pid, byte[] info) {
        return Ax25Frame.parse(Ax25Frame.encode(dst, src, null, true, ctl, pid, info));
    }

    public static void main(String[] a) {
        // ---- a NODES broadcast like a BPQ node sends every half hour
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        o.write(0xFF);
        alias(o, "MYNODE");
        String[][] routes = {
                {"N0CALL-2", "MYBBS", "N0CALL-9", "255"},
                {"N0CALL-12", "MYRMS", "N0CALL-9", "255"},
                {"N0TEST-7", "NODEB", "N0TEST-7", "192"},
                {"N0NODE-8", "NODED", "N0TEST-7", "168"},
        };
        for (String[] r : routes) {
            call(o, r[0]);
            alias(o, r[1]);
            call(o, r[2]);
            o.write(Integer.parseInt(r[3]));
        }
        Ax25Frame nodes = frame("NODES", "N0CALL-9", 0x03, 0xCF, o.toByteArray());
        String text = nodes.infoText();
        ck("NODES: header names the node and counts routes", text.startsWith("NET/ROM NODES from MYNODE (N0CALL-9): 4 routes"), text);
        ck("NODES: each route readable, no junk characters", text.contains("MYBBS  N0CALL-2")
                && text.contains("NODED  N0NODE-8  via N0TEST-7  q168") && !text.contains("¬") && !text.contains("ÿ"), text);
        ck("NODES: direct neighbour shown without 'via'", text.contains("NODEB  N0TEST-7   q192") || text.contains("NODEB  N0TEST-7    q192")
                || text.matches("(?s).*NODEB +N0TEST-7 +q192.*"), text);
        List<NetRom.Route> rs = NetRom.routes(nodes.info);
        ck("routes() for a nodes-heard list later", rs.size() == 4 && rs.get(3).quality == 168 && rs.get(3).neighbour.equals("N0TEST-7"), rs.size());
        ck("header still shows pid=CF", nodes.header().contains("pid=CF"), nodes.header());
        System.out.println(text);

        // ---- node-to-node traffic carrying a user's text
        o = new ByteArrayOutputStream();
        call(o, "N0CALL-9");
        call(o, "N0TEST-7");
        o.write(7);                                   // time to live
        o.write(new byte[]{1, 2, 3, 4, 5}, 0, 5);     // circuit, id, tx, rx, opcode 5 = data
        o.writeBytes("Hello through the network\r".getBytes(StandardCharsets.US_ASCII));
        Ax25Frame data = frame("N0TEST-7", "N0CALL-9", 0x00, 0xCF, o.toByteArray());
        ck("NET/ROM data: route + the text inside", data.infoText().startsWith("NET/ROM N0CALL-9 > N0TEST-7: data")
                && data.infoText().contains("Hello through the network"), data.infoText());
        o.reset();
        call(o, "N0CALL-9");
        call(o, "N0TEST-7");
        o.write(7);
        o.write(new byte[]{1, 2, 0, 0, 1}, 0, 5);     // connect request
        o.write(new byte[15], 0, 15);
        ck("NET/ROM connect request named", frame("N0TEST-7", "N0CALL-9", 0x00, 0xCF, o.toByteArray()).infoText()
                .equals("NET/ROM N0CALL-9 > N0TEST-7: connect request"), "");

        // ---- binary data on an ordinary text PID (e.g. someone's Winlink transfer)
        byte[] comp = Lzhuf.compress("Some Winlink message being sent by another station on the channel.".repeat(5)
                .getBytes(StandardCharsets.US_ASCII));
        byte[] block = new byte[comp.length + 2];
        block[0] = 2;
        block[1] = (byte) comp.length;
        System.arraycopy(comp, 0, block, 2, comp.length);
        String b = frame("N0TEST-7", "N0CALL-9", 0x00, 0xF0, block).infoText();
        ck("compressed binary summarised", b.equals("[" + block.length + " bytes of binary data]"), b);

        // ---- ordinary text stays text
        ck("plain text untouched", frame("N0CALL-7", "N0CALL-9", 0x00, 0xF0,
                "Welcome to MYNODE\rType ? for help\r".getBytes(StandardCharsets.US_ASCII)).infoText()
                .equals("Welcome to MYNODE\nType ? for help\n"), "");
        ck("accented text stays text", frame("N0CALL-7", "N0CALL-9", 0x00, 0xF0,
                "Hei! Liten kveldstur, prøver meg på å sende\r".getBytes(StandardCharsets.ISO_8859_1)).infoText()
                .contains("prøver meg på"), "");
        ck("a few stray control bytes stay text", !Ax25Frame.isBinary("Line\u0007 with a bell and\u0000 a nul in a long sentence"
                .getBytes(StandardCharsets.ISO_8859_1)), "");
        ck("IP named", frame("N0CALL-7", "N0CALL-9", 0x00, 0xCC, new byte[40]).infoText().equals("[IP datagram, 40 bytes]"), "");
        ck("APRS untouched (decoder still reads it)", Aprs.parse(frame("APZPPK", "N0CALL-7", 0x03, 0xF0,
                "=3403.13N/11814.62W[PocketPacket".getBytes(StandardCharsets.ISO_8859_1))) != null, "");

        System.out.println(f == 0 ? "ALL NET/ROM TESTS PASSED" : f + " FAILED");
        System.exit(f == 0 ? 0 : 1);
    }
}
