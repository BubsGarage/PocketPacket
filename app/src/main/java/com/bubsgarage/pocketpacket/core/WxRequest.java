package com.bubsgarage.pocketpacket.core;

import java.util.Locale;

/**
 * Weather by APRS message: which services PocketPacket knows, what each one takes, and the exact text to send.
 * Plain Java (no Android): see tools/WxTest.java.
 *
 * Written from the services' own published instructions:
 *   WXBOT  https://sites.google.com/site/ki6wjp/wxbot  (Martin Nile KI6WJP)
 *   WXYO   http://www.aprs.ro/doc/WxYo.php             (Florin YO8SDE)
 *   WXNOW  https://www.aprslive.com/wxnow              (the APRSD project)
 */
public final class WxRequest {
    private WxRequest() {
    }

    public enum Service {
        WXBOT("US forecasts (National Weather Service)", new Place[]{Place.GPS, Place.GRID, Place.TOWN, Place.ZIP},
                new String[]{"today", "tonight", "tomorrow", "tomorrow night", "monday", "tuesday", "wednesday", "thursday",
                        "friday", "saturday", "sunday"},
                new String[]{"brief", "full", "current", "metar"}),
        WXYO("Worldwide forecasts, next 36 hours", new Place[]{Place.GPS, Place.GRID},
                new String[]{"now", "3 hours", "6 hours", "9 hours", "12 hours", "18 hours", "24 hours", "36 hours"},
                new String[]{"brief", "full", "current", "metar"}),
        WXNOW("Readings from the weather stations nearest you", new Place[]{Place.BEACON},
                new String[0], new String[]{"1 station", "2 stations", "3 stations", "5 stations"});

        public final String about;
        public final Place[] places;
        /** What can be picked; the first of each is what the service does when it isn't told. */
        public final String[] whens, reports;

        Service(String about, Place[] places, String[] whens, String[] reports) {
            this.about = about;
            this.places = places;
            this.whens = whens;
            this.reports = reports;
        }

        /** Works from the position the APRS network last heard for you, so you have to beacon first. */
        public boolean needsBeacon() {
            return places[0] == Place.BEACON;
        }

        public boolean takes(Place p) {
            for (Place x : places) if (x == p) return true;
            return false;
        }

        /** "current" and "metar" are for right now: no day or hour goes with them. */
        public boolean usesWhen(String report) {
            return whens.length > 0 && !report.equals("current") && !report.equals("metar");
        }
    }

    public enum Place {
        GPS("My position"), GRID("Grid square"), TOWN("Town, state"), ZIP("ZIP code"), BEACON("My last beacon");

        public final String label;

        Place(String label) {
            this.label = label;
        }
    }

    public static Service service(String name) {
        for (Service s : Service.values()) if (s.name().equalsIgnoreCase(name)) return s;
        return null;
    }

    /** "33.12/-117.17": about half a mile, plenty for weather. */
    public static String position(double lat, double lon) {
        return coord(lat) + "/" + coord(lon);
    }

    private static String coord(double d) {
        String s = String.format(Locale.US, "%.2f", d);
        return s.equals("-0.00") ? "0.00" : s;
    }

    /** A typed place the way the services want it, or null if it isn't one. */
    public static String cleanPlace(Place p, String typed) {
        String t = typed == null ? "" : typed.trim().replaceAll("\\s+", " ");
        switch (p) {
            case GRID:
                return GatewayList.gridCenter(t) == null ? null : t.toUpperCase(Locale.US);
            case ZIP:
                return t.matches("\\d{5}") ? t : null;
            case TOWN: {
                int c = t.lastIndexOf(',');
                if (c < 0) return null;
                String city = t.substring(0, c).trim(), st = t.substring(c + 1).trim().toUpperCase(Locale.US);
                // the longest US place names are under 40 letters; with "tomorrow night full" that still fits in 67
                if (!st.matches("[A-Z]{2}") || !city.matches("[\\p{L}][\\p{L} .'-]{1,39}")) return null;
                return city + "," + st;
            }
            default:
                return null;
        }
    }

    /**
     * The exact message. place is a cleaned place or position(); "" for WXNOW. when and report are entries of the
     * service's lists. What the service would do anyway isn't sent, to keep the packet short.
     */
    public static String message(Service s, String place, String when, String report) {
        if (s == Service.WXNOW) {
            String n = report.split(" ")[0];
            return n.equals("1") ? "n" : "n " + n;
        }
        StringBuilder b = new StringBuilder(place);
        if (s.usesWhen(report) && !when.equals(s.whens[0])) {
            b.append(' ').append(s == Service.WXYO ? when.split(" ")[0] : when);
        }
        if (!report.equals(s.reports[0])) b.append(' ').append(report);
        return b.toString();
    }

    /** The entry of list, or its first one if a saved choice doesn't belong to this service. */
    public static String pick(String[] list, String saved) {
        if (list.length == 0) return "";
        for (String x : list) if (x.equals(saved)) return x;
        return list[0];
    }

    /** The next (+1) or previous (-1) entry, going round. */
    public static String step(String[] list, String cur, int by) {
        if (list.length == 0) return "";
        for (int i = 0; i < list.length; i++) {
            if (list[i].equals(cur)) return list[(i + by + list.length) % list.length];
        }
        return list[0];
    }
}
