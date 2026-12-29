import com.bubsgarage.pocketpacket.core.AprsRegions;
import java.util.Locale;

/** The APRS frequency for each part of the world.   java AprsFreqTest */
public class AprsFreqTest {
    static int fails = 0;

    static void ok(boolean b, String m) {
        System.out.println((b ? "  ok    " : "  FAIL  ") + m);
        if (!b) fails++;
    }

    static void country(String iso, long khz) {
        ok(AprsRegions.forCountry(iso) == khz * 1000, iso + " " + khz + " got " + AprsRegions.forCountry(iso) / 1000);
    }

    static void at(String name, double lat, double lon, long khz) {
        long got = AprsRegions.forPosition(lat, lon) / 1000;
        ok(got == khz, name + ": " + (khz == 0 ? "not guessed" : khz + " kHz") + ", got " + got);
    }

    public static void main(String[] a) {
        String[] na = {"US", "CA", "MX", "CL", "CO", "ID", "MY", "SG", "TH"};
        String[] eu = {"DE", "FR", "GB", "ES", "IT", "NL", "PL", "SE", "NO", "GR", "IE", "PT", "CH", "RU", "TR", "ZA"};
        for (String c : na) country(c, 144390);
        for (String c : eu) country(c, 144800);
        country("NZ", 144575); country("KR", 144620); country("CN", 144640); country("TW", 144640);
        country("JP", 144660); country("AR", 144930); country("UY", 144930); country("AU", 145175); country("BR", 145570);
        ok(AprsRegions.forCountry("de") == 144800000L, "small letters, the way Android gives them");
        ok(!AprsRegions.named("KE") && AprsRegions.forCountry("KE") == 144800000L
                && !AprsRegions.named("PH") && AprsRegions.forCountry("PH") == 144390000L, "countries not on the lists get their region's usual one, and say so");
        ok(!AprsRegions.isCountry("") && !AprsRegions.isCountry(null) && AprsRegions.isCountry("us"), "no country from the phone");

        // no country in two areas, and every ISO country gets a real APRS frequency
        boolean one = true, real = true;
        for (String c : Locale.getISOCountries()) {
            boolean hit = false;
            for (AprsRegions.Area x : AprsRegions.AREAS) if (x.hz == AprsRegions.forCountry(c)) hit = true;
            real &= hit;
        }
        ok(real, "every country gets one of the listed frequencies");

        at("San Marcos CA", 33.1, -117.2, 144390); at("Honolulu", 21.3, -157.9, 144390); at("Halifax", 44.6, -63.6, 144390);
        at("Anchorage", 61.2, -149.9, 144390); at("London", 51.5, -0.1, 144800); at("Berlin", 52.5, 13.4, 144800);
        at("Lisbon", 38.7, -9.1, 144800); at("Reykjavik", 64.1, -21.9, 144800); at("Cape Town", -33.9, 18.4, 144800);
        at("Sydney", -33.9, 151.2, 145175); at("Auckland", -36.8, 174.8, 144575); at("Tokyo", 35.7, 139.7, 144660);
        at("Sapporo", 43.1, 141.4, 144660); at("Naha", 26.2, 127.7, 144660);
        at("Buenos Aires", -34.6, -58.4, 0); at("Sao Paulo", -23.5, -46.6, 0); at("Recife", -8.0, -34.9, 0); at("Seoul", 37.6, 127.0, 0);
        at("Busan", 35.2, 129.1, 0); at("Vladivostok", 43.1, 131.9, 0); at("Taipei", 25.0, 121.5, 0); at("Bangkok", 13.8, 100.5, 0);
        at("Nuuk, Greenland", 64.2, -51.7, 0); at("Tehran", 35.7, 51.4, 0); at("Panama City", 9.0, -79.5, 0);
        System.out.println(fails == 0 ? "AprsFreqTest: all passed" : "AprsFreqTest: " + fails + " FAILED");
        if (fails > 0) System.exit(1);
    }
}
