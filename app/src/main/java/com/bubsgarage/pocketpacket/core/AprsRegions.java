package com.bubsgarage.pocketpacket.core;

import java.util.Arrays;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;

/**
 * Which 2 m frequency APRS (1200 baud) uses in each part of the world. Plain Java (no Android) so it can be
 * tested on a PC: see tools/AprsFreqTest.java.
 *
 * The frequencies are published facts, checked against two lists: Wikipedia's "Automatic Packet Reporting
 * System" and aprs.world's "APRS frequencies by country". Countries neither one names get the usual frequency
 * for their ITU region, and named() says so.
 */
public final class AprsRegions {
    public static final long NORTH_AMERICA = 144_390_000L, EUROPE = 144_800_000L;

    /** Frequency, the places to show on the pick list, and the countries (ISO codes) that use it. */
    public static final class Area {
        public final long hz;
        public final String places;
        private final Set<String> iso;

        Area(long hz, String places, String iso) {
            this.hz = hz;
            this.places = places;
            this.iso = set(iso);
        }
    }

    public static final Area[] AREAS = {
            new Area(NORTH_AMERICA, "North America, Chile, Colombia, Indonesia, Malaysia, Singapore, Thailand",
                    "US CA MX PR VI CL CO ID MY SG TH"),
            new Area(EUROPE, "Europe, Russia, South Africa",
                    "AD AL AT AX BA BE BG BY CH CY CZ DE DK EE ES FI FO FR GB GG GI GR HR HU IE IM IS IT JE LI LT LU LV "
                            + "MC MD ME MK MT NL NO PL PT RO RS RU SE SI SJ SK SM TR UA VA XK ZA"),
            new Area(144_575_000L, "New Zealand", "NZ"),
            new Area(144_620_000L, "South Korea", "KR"),
            new Area(144_640_000L, "China, Hong Kong, Taiwan", "CN HK TW"),
            new Area(144_660_000L, "Japan", "JP"),
            new Area(144_930_000L, "Argentina, Panama, Paraguay, Uruguay", "AR PA PY UY"),
            new Area(145_175_000L, "Australia", "AU"),
            new Area(145_570_000L, "Brazil", "BR"),
    };

    /** ITU Regions 2 and 3, where 144.390 is the usual choice. Everywhere else is Region 1: 144.800. */
    private static final Set<String> REGION_2_3 = set(
            "US CA MX PR VI GL BM PM BS CU JM HT DO KY TC VG AI AG KN MS GP DM MQ LC VC BB GD TT AW CW SX BQ BL MF "
            + "GT BZ SV HN NI CR PA CO VE GY SR GF EC PE BO PY CL AR UY BR FK GS "
            + "IR AF PK IN NP BT BD LK MV MM TH LA KH VN MY SG ID BN PH TL CN HK MO TW KP KR JP AU NZ "
            + "PG FJ SB VU NC PF WS TO TV KI NR FM MH PW CK NU TK WF GU MP AS PN NF CX CC UM IO");

    private AprsRegions() {}

    private static Set<String> set(String s) {
        return new HashSet<>(Arrays.asList(s.split(" ")));
    }

    private static String code(String iso) {
        return iso == null ? "" : iso.trim().toUpperCase(Locale.US);
    }

    public static boolean isCountry(String iso) {
        return code(iso).matches("[A-Z]{2}");
    }

    /** The APRS frequency in a country, in Hz. */
    public static long forCountry(String iso) {
        String c = code(iso);
        for (Area a : AREAS) if (a.iso.contains(c)) return a.hz;
        return REGION_2_3.contains(c) ? NORTH_AMERICA : EUROPE;
    }

    /** False when the lists don't name this country and it gets its ITU region's usual frequency. */
    public static boolean named(String iso) {
        String c = code(iso);
        for (Area a : AREAS) if (a.iso.contains(c)) return true;
        return false;
    }

    /**
     * The APRS frequency at a position, or 0 where a position alone doesn't settle it: near borders between
     * countries on different frequencies (most of South America and East Asia) it's better not to guess.
     */
    public static long forPosition(double lat, double lon) {
        if (in(lat, lon, 15, 72, -168, -74) || in(lat, lon, 15, 58, -74, -52)) return NORTH_AMERICA;
        if (in(lat, lon, 18, 23, -161, -154)) return NORTH_AMERICA;                 // Hawaii
        if (in(lat, lon, -35, 72, -31.5, 40) || in(lat, lon, 50, 70, 40, 60)) return EUROPE;
        if (in(lat, lon, -44, -12, 112, 154)) return forCountry("AU");
        if (in(lat, lon, -48, -34, 166, 179)) return forCountry("NZ");
        if (in(lat, lon, 30, 41.5, 130.5, 143) || in(lat, lon, 41.5, 45.6, 139.5, 146)
                || in(lat, lon, 24, 30, 122.9, 131.5)) return forCountry("JP");
        return 0;
    }

    private static boolean in(double lat, double lon, double s, double n, double w, double e) {
        return lat >= s && lat <= n && lon >= w && lon <= e;
    }
}
