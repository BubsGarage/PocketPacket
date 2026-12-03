import com.bubsgarage.pocketpacket.core.*;
import java.util.*;

/** Tests for the KISS encoder/decoder.   java KissTest */
public class KissTest {
    static int f = 0;
    static void ck(String n, boolean ok, Object d) {
        System.out.printf("  %-52s %s %s%n", n, ok ? "ok" : "FAIL", ok ? "" : d);
        if (!ok) f++;
    }
    static String hex(byte[] b) { StringBuilder s = new StringBuilder(); for (byte x : b) s.append(String.format("%02X ", x & 0xFF)); return s.toString().trim(); }

    public static void main(String[] a) {
        byte[] e = Kiss.encodeData(new byte[]{(byte) 0xC0, (byte) 0xDB, 0x01});
        ck("escapes FEND and FESC (C0 00 DB DC DB DD 01 C0)", hex(e).equals("C0 00 DB DC DB DD 01 C0"), hex(e));
        ck("TXDELAY 30 (300 ms) = C0 01 1E C0", hex(Kiss.encodeParam(Kiss.TXDELAY, 30)).equals("C0 01 1E C0"), hex(Kiss.encodeParam(Kiss.TXDELAY, 30)));

        Random r = new Random(5);
        List<byte[]> sent = new ArrayList<>();
        java.io.ByteArrayOutputStream wire = new java.io.ByteArrayOutputStream();
        wire.write(0x55); wire.write(0x41);                        // junk before the first frame
        for (int i = 0; i < 500; i++) {
            byte[] fr = new byte[41 + r.nextInt(300)];
            r.nextBytes(fr);
            if (i % 7 == 0) Arrays.fill(fr, 20, Math.min(fr.length, 40), (byte) 0xC0);   // lots of FENDs inside
            if (i % 11 == 0) Arrays.fill(fr, 20, Math.min(fr.length, 40), (byte) 0xDB);  // and FESCs
            sent.add(fr);
            byte[] k = Kiss.encodeData(fr);
            wire.write(k, 0, k.length);
            if (i % 13 == 0) { byte[] p = Kiss.encodeParam(Kiss.PERSIST, 63); wire.write(p, 0, p.length); }  // non-data frames
            if (i % 17 == 0) wire.write(0xC0);                    // extra FENDs (many TNCs send them)
        }
        byte[] all = wire.toByteArray();
        List<byte[]> got = new ArrayList<>();
        Kiss.Decoder d = new Kiss.Decoder((port, fr) -> got.add(fr));
        for (int i = 0; i < all.length; ) {                      // Bluetooth-style random chunks
            int n = Math.min(all.length - i, 1 + r.nextInt(40));
            d.feed(all, i, n);
            i += n;
        }
        boolean same = got.size() == sent.size();
        for (int i = 0; same && i < sent.size(); i++) same = Arrays.equals(sent.get(i), got.get(i));
        ck("500 frames, random 1-40 byte chunks, junk + extra FENDs", same, got.size() + " of " + sent.size());

        List<Integer> ports = new ArrayList<>();
        Kiss.Decoder d2 = new Kiss.Decoder((port, fr) -> ports.add(port));
        byte[] p1 = Kiss.encode(1, Kiss.DATA, new byte[20]);
        d2.feed(p1, 0, p1.length);
        ck("port number comes through (dual-port TNCs)", ports.size() == 1 && ports.get(0) == 1, ports);

        byte[] huge = new byte[3000];
        byte[] hk = Kiss.encodeData(huge);
        List<byte[]> g3 = new ArrayList<>();
        Kiss.Decoder d3 = new Kiss.Decoder((port, fr) -> g3.add(fr));
        d3.feed(hk, 0, hk.length);
        byte[] ok = Kiss.encodeData(new byte[20]);
        d3.feed(ok, 0, ok.length);
        ck("oversize frame dropped, next frame still fine", g3.size() == 1 && g3.get(0).length == 20, g3.size());

        System.out.println(f == 0 ? "ALL PASSED" : f + " FAILED");
        System.exit(f == 0 ? 0 : 1);
    }
}
