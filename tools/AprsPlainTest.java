import com.bubsgarage.pocketpacket.core.Aprs;

/** APRS in plain English for the monitor and packet log.   java AprsPlainTest */
public class AprsPlainTest {
    static int fails = 0;

    static void check(String tnc2, String... want) {
        String got = Aprs.plain(Aprs.parseTnc2(tnc2), 33.13, -117.17);
        for (String w : want) {
            if (got == null ? w != null : (w == null || !got.contains(w))) {
                fails++;
                System.out.println("FAIL " + tnc2 + "\n  got:  " + got + "\n  want: " + w);
            }
        }
    }

    public static void main(String[] a) {
        check("N0CALL>APRS:=3304.99N/11712.87W>145/032/A=000412Monitoring 146.730",
                "Car", "33.08317 -117.21450", "4.1 mi SW", "37 mph SE", "412 ft", "\"Monitoring 146.730\"");
        check("N0WX>APRS:@092345z3304.99N/11712.87W_220/004g005t077r000p000P000h50b09900",
                "Weather station", "wind 220° 4 mph gust 5", "77°F", "50% humidity", "990.0 mb");
        check("N0WX>APRS:_10090556c220s004g005t077r000p000P000h50b09900wRSW", "wind 220° 4 mph gust 5", "77°F");
        check("N0CALL>APRS::KO6GVH-9 :Are you on the net?{12", "Message to KO6GVH-9: Are you on the net?", "(#12)");
        check("KO6GVH-9>APZPPK::N0CALL   :ack12", "KO6GVH-9 confirms message #12 to N0CALL");
        check("N0CALL>APRS:;PARKING  *092345z3304.99N/11712.87W>Red dot", "Object PARKING from N0CALL", "\"Red dot\"");
        check("N0CALL>APRS:>On the trail", "Status: On the trail");
        check("N0CALL>APRS:T#005,199,000,255,073,123,01101001", (String) null);
        // no position of our own: no distance
        String noMe = Aprs.plain(Aprs.parseTnc2("N0CALL>APRS:=3304.99N/11712.87W>"), Double.NaN, Double.NaN);
        if (noMe == null || noMe.contains(" mi ")) { fails++; System.out.println("FAIL no-position distance: " + noMe); }
        System.out.println(fails == 0 ? "AprsPlainTest: all passed" : "AprsPlainTest: " + fails + " FAILED");
        if (fails > 0) System.exit(1);
    }
}
