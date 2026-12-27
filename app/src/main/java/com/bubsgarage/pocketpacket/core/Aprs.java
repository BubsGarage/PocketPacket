package com.bubsgarage.pocketpacket.core;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * APRS decoding and encoding (APRS 1.0.1 spec plus the common extensions):
 * uncompressed, compressed and Mic-E positions, objects, items, status, messages,
 * acks/rejects, third-party packets. Encodes position beacons, messages and acks.
 */
public final class Aprs {
    /** PocketPacket's destination ("tocall"). APZ = experimental software, per the APRS spec. */
    public static final String TOCALL = "APZPPK";

    public enum Type { POSITION, MIC_E, OBJECT, ITEM, MESSAGE, ACK, REJ, STATUS, WEATHER, TELEMETRY, OTHER }

    /** One decoded APRS packet. */
    public static final class Report {
        public Type type = Type.OTHER;
        public String source = "";       // who sent the packet (or the third-party source)
        public String name = "";         // station, object or item name (same as source for stations)
        public String dest = "";
        public String path = "";
        public String tnc2 = "";         // SRC>DST,PATH:info
        public boolean killed;           // object/item deleted
        public boolean hasPos;
        public double lat, lon;
        public char symTable = '/', symCode = ' ';
        public int course = -1;          // degrees, -1 unknown
        public int speed = -1;           // knots, -1 unknown
        public int altitude = Integer.MIN_VALUE;   // feet
        public String comment = "";
        public String micEStatus = "";
        // messages
        public String to = "", text = "", msgId = "";
    }

    private Aprs() {}

    // ================================================================ decoding

    /** A heard AX.25 frame; null if it isn't APRS (UI frame with PID F0). */
    public static Report parse(Ax25Frame f) {
        if (f == null || f.kind != Ax25Frame.Kind.UI || f.pid != 0xF0 || f.info.length == 0) return null;
        return parseTnc2(tnc2(f));
    }

    /** "SRC>DST,DIGI*,...:info" as APRS-IS and most apps write it. */
    public static String tnc2(Ax25Frame f) {
        StringBuilder sb = new StringBuilder(f.source).append('>').append(f.destination);
        for (int i = 0; i < f.digipeaters.size(); i++) {
            sb.append(',').append(f.digipeaters.get(i));
            if (f.digiRepeated.get(i)) sb.append('*');
        }
        sb.append(':').append(new String(f.info, StandardCharsets.ISO_8859_1));
        return sb.toString();
    }

    public static Report parseTnc2(String tnc2) {
        int colon = tnc2.indexOf(':');
        int gt = tnc2.indexOf('>');
        if (colon < 0 || gt < 0 || gt > colon) return null;
        Report r = new Report();
        r.tnc2 = tnc2;
        r.source = tnc2.substring(0, gt).trim().toUpperCase(Locale.US);
        String[] hdr = tnc2.substring(gt + 1, colon).split(",");
        r.dest = hdr[0].trim().toUpperCase(Locale.US);
        StringBuilder path = new StringBuilder();
        for (int i = 1; i < hdr.length; i++) {
            if (path.length() > 0) path.append(',');
            path.append(hdr[i]);
        }
        r.path = path.toString();
        r.name = r.source;
        String info = tnc2.substring(colon + 1);
        if (info.isEmpty()) return r;
        try {
            decodeInfo(r, info);
        } catch (RuntimeException e) {
            r.type = Type.OTHER;          // malformed: keep what we have
            r.hasPos = false;
        }
        return r;
    }

    private static void decodeInfo(Report r, String info) {
        char dti = info.charAt(0);
        switch (dti) {
            case '!':
            case '=':
                r.type = Type.POSITION;
                position(r, info, 1);
                break;
            case '/':
            case '@':
                r.type = Type.POSITION;
                position(r, info, 8);
                break;
            case ';': {
                r.type = Type.OBJECT;
                r.name = info.substring(1, 10).trim();
                r.killed = info.charAt(10) == '_';
                position(r, info, 18);
                break;
            }
            case ')': {
                r.type = Type.ITEM;
                int i = 1;
                while (i < info.length() && i <= 10 && info.charAt(i) != '!' && info.charAt(i) != '_') i++;
                r.name = info.substring(1, i).trim();
                r.killed = info.charAt(i) == '_';
                position(r, info, i + 1);
                break;
            }
            case '`':
            case '\'':
            case 0x1c:
            case 0x1d:
                r.type = Type.MIC_E;
                micE(r, info);
                break;
            case ':':
                message(r, info);
                break;
            case '>':
                r.type = Type.STATUS;
                r.comment = info.substring(1).trim();
                break;
            case '_':
                r.type = Type.WEATHER;
                r.comment = info.substring(1).trim();
                break;
            case 'T':
                r.type = Type.TELEMETRY;
                r.comment = info.substring(1).trim();
                break;
            case '}': {
                // third-party: a whole packet inside; report the inner station, keep the outer path
                Report in = parseTnc2(info.substring(1));
                if (in != null) {
                    in.tnc2 = r.tnc2;
                    copy(in, r);
                }
                break;
            }
            default:
                r.type = Type.OTHER;
                r.comment = info.trim();
                break;
        }
        if (r.hasPos && r.symCode == '_' && r.type == Type.POSITION) r.type = Type.WEATHER;
    }

    private static void copy(Report from, Report to) {
        to.type = from.type; to.source = from.source; to.name = from.name; to.killed = from.killed;
        to.hasPos = from.hasPos; to.lat = from.lat; to.lon = from.lon; to.symTable = from.symTable;
        to.symCode = from.symCode; to.course = from.course; to.speed = from.speed; to.altitude = from.altitude;
        to.comment = from.comment; to.micEStatus = from.micEStatus; to.to = from.to; to.text = from.text;
        to.msgId = from.msgId; to.dest = from.dest;
    }

    // ---------------------------------------------------------------- positions

    private static final Pattern CSE_SPD = Pattern.compile("^(\\d{3})/(\\d{3})");
    private static final Pattern ALT = Pattern.compile("/A=(-?\\d{1,6})");

    /** Uncompressed (DDMM.hhN/DDDMM.hhW) or compressed (base-91) position at p. */
    private static void position(Report r, String s, int p) {
        char first = s.charAt(p);
        String rest;
        if (Character.isDigit(first) || first == ' ') {
            String lat = s.substring(p, p + 8);
            r.symTable = s.charAt(p + 8);
            String lon = s.substring(p + 9, p + 18);
            r.symCode = s.charAt(p + 18);
            r.lat = latitude(lat);
            r.lon = longitude(lon);
            r.hasPos = true;
            rest = s.substring(p + 19);
            Matcher cs = CSE_SPD.matcher(rest);
            if (cs.find()) {
                int c = Integer.parseInt(cs.group(1));
                int v = Integer.parseInt(cs.group(2));
                if (c > 0 && c <= 360) r.course = c % 360;
                r.speed = v;
                rest = rest.substring(7);
            }
        } else {
            r.symTable = first;
            r.lat = 90.0 - base91(s, p + 1, 4) / 380926.0;
            r.lon = -180.0 + base91(s, p + 5, 4) / 190463.0;
            r.symCode = s.charAt(p + 9);
            r.hasPos = true;
            char c = s.charAt(p + 10), sp = s.charAt(p + 11), t = s.charAt(p + 12);
            if (c != ' ') {
                int type = (t - 33) & 0x18;
                if (type == 0x10) {
                    r.altitude = (int) Math.round(Math.pow(1.002, (c - 33) * 91 + (sp - 33)));
                } else if (c >= '!' && c <= 'z') {
                    r.course = ((c - 33) * 4) % 360;
                    r.speed = (int) Math.round(Math.pow(1.08, sp - 33) - 1);
                }
            }
            rest = s.substring(p + 13);
        }
        Matcher a = ALT.matcher(rest);
        if (a.find()) {
            r.altitude = Integer.parseInt(a.group(1));
            rest = rest.substring(0, a.start()) + rest.substring(a.end());
        }
        r.comment = rest.trim();
        if (r.lat < -90 || r.lat > 90 || r.lon < -180 || r.lon > 180) r.hasPos = false;
    }

    /** "3311.80N" (spaces = position ambiguity, read as the middle of the range). */
    static double latitude(String s) {
        String d = ambiguous(s.substring(0, 7));
        double deg = Integer.parseInt(d.substring(0, 2));
        double min = Double.parseDouble(d.substring(2, 7));
        double v = deg + min / 60.0;
        char h = Character.toUpperCase(s.charAt(7));
        if (h == 'S') v = -v;
        else if (h != 'N') throw new IllegalArgumentException("lat");
        return v;
    }

    /** "11712.44W". */
    static double longitude(String s) {
        String d = ambiguous(s.substring(0, 8));
        double deg = Integer.parseInt(d.substring(0, 3));
        double min = Double.parseDouble(d.substring(3, 8));
        double v = deg + min / 60.0;
        char h = Character.toUpperCase(s.charAt(8));
        if (h == 'W') v = -v;
        else if (h != 'E') throw new IllegalArgumentException("lon");
        return v;
    }

    private static String ambiguous(String s) {
        // first blanked digit becomes 5 (middle of the range), the rest 0
        StringBuilder b = new StringBuilder(s);
        boolean first = true;
        for (int i = 0; i < b.length(); i++) {
            if (b.charAt(i) == ' ') {
                b.setCharAt(i, first ? '5' : '0');
                first = false;
            }
        }
        return b.toString();
    }

    private static long base91(String s, int p, int n) {
        long v = 0;
        for (int i = 0; i < n; i++) {
            int c = s.charAt(p + i) - 33;
            if (c < 0 || c > 90) throw new IllegalArgumentException("base91");
            v = v * 91 + c;
        }
        return v;
    }

    // ---------------------------------------------------------------- Mic-E

    private static final String[] MIC_E_STD = {"Emergency", "Priority", "Special", "Committed",
            "Returning", "In Service", "En Route", "Off Duty"};

    private static void micE(Report r, String info) {
        String d = r.dest.contains("-") ? r.dest.substring(0, r.dest.indexOf('-')) : r.dest;
        if (d.length() < 6) throw new IllegalArgumentException("mic-e dest");
        StringBuilder digits = new StringBuilder();
        int msg = 0;
        boolean custom = false;
        for (int i = 0; i < 6; i++) {
            char c = d.charAt(i);
            if (c >= '0' && c <= '9') {
                digits.append(c);
            } else if (c >= 'A' && c <= 'J') {
                digits.append((char) ('0' + c - 'A'));
                if (i < 3) { msg |= 4 >> i; custom = true; }
            } else if (c == 'K') {
                digits.append('0');
                if (i < 3) { msg |= 4 >> i; custom = true; }
            } else if (c == 'L') {
                digits.append('0');
            } else if (c >= 'P' && c <= 'Y') {
                digits.append((char) ('0' + c - 'P'));
                if (i < 3) msg |= 4 >> i;
            } else if (c == 'Z') {
                digits.append('0');
                if (i < 3) msg |= 4 >> i;
            } else {
                throw new IllegalArgumentException("mic-e dest char");
            }
        }
        double lat = Integer.parseInt(digits.substring(0, 2))
                + Double.parseDouble(digits.substring(2, 4) + "." + digits.substring(4, 6)) / 60.0;
        boolean north = d.charAt(3) >= 'P' && d.charAt(3) <= 'Z';
        boolean offset = d.charAt(4) >= 'P' && d.charAt(4) <= 'Z';
        boolean west = d.charAt(5) >= 'P' && d.charAt(5) <= 'Z';
        r.lat = north ? lat : -lat;

        int lonDeg = info.charAt(1) - 28;
        if (offset) lonDeg += 100;
        if (lonDeg >= 180 && lonDeg <= 189) lonDeg -= 80;
        else if (lonDeg >= 190 && lonDeg <= 199) lonDeg -= 190;
        int lonMin = info.charAt(2) - 28;
        if (lonMin >= 60) lonMin -= 60;
        int lonHun = info.charAt(3) - 28;
        double lon = lonDeg + (lonMin + lonHun / 100.0) / 60.0;
        r.lon = west ? -lon : lon;

        int sp = (info.charAt(4) - 28) * 10 + (info.charAt(5) - 28) / 10;
        if (sp >= 800) sp -= 800;
        int cse = ((info.charAt(5) - 28) % 10) * 100 + (info.charAt(6) - 28);
        if (cse >= 400) cse -= 400;
        r.speed = sp;
        r.course = cse > 0 && cse <= 360 ? cse % 360 : -1;
        r.symCode = info.charAt(7);
        r.symTable = info.charAt(8);
        r.hasPos = r.lat >= -90 && r.lat <= 90 && r.lon >= -180 && r.lon <= 180;

        String rest = info.length() > 9 ? info.substring(9) : "";
        // radio type byte (Kenwood '>' ']', Yaesu '`' ...) at the start
        if (!rest.isEmpty() && (rest.charAt(0) == '>' || rest.charAt(0) == ']'
                || rest.charAt(0) == '`' || rest.charAt(0) == '\'')) rest = rest.substring(1);
        // altitude: 3 base-91 chars + '}' (meters + 10000)
        int brace = rest.indexOf('}');
        if (brace >= 3) {
            try {
                long m = base91(rest, brace - 3, 3) - 10000;
                r.altitude = (int) Math.round(m * 3.28084);
                rest = rest.substring(0, brace - 3) + rest.substring(brace + 1);
            } catch (IllegalArgumentException ignored) {
            }
        }
        // trailing Yaesu/Kenwood model codes like "_%" "_)" "=" are left in the comment as-is
        r.comment = rest.trim();
        r.micEStatus = custom ? "Custom-" + (7 - msg) : MIC_E_STD[msg];
    }

    // ---------------------------------------------------------------- messages

    private static void message(Report r, String info) {
        if (info.length() < 11 || info.charAt(10) != ':') {
            r.type = Type.OTHER;
            r.comment = info;
            return;
        }
        r.to = info.substring(1, 10).trim().toUpperCase(Locale.US);
        String body = info.substring(11);
        String low = body.toLowerCase(Locale.US);
        if (low.startsWith("ack") && body.length() <= 9 && !body.contains(" ")) {
            r.type = Type.ACK;
            r.msgId = body.substring(3).trim().replace("}", "");
            return;
        }
        if (low.startsWith("rej") && body.length() <= 9 && !body.contains(" ")) {
            r.type = Type.REJ;
            r.msgId = body.substring(3).trim().replace("}", "");
            return;
        }
        r.type = Type.MESSAGE;
        int brace = body.lastIndexOf('{');
        if (brace >= 0) {
            String id = body.substring(brace + 1);
            int close = id.indexOf('}');                 // reply-ack form {MM}AA
            if (close >= 0) id = id.substring(0, close);
            r.msgId = id.trim();
            body = body.substring(0, brace);
        }
        r.text = body.trim();
    }

    // ================================================================ encoding

    /** "3311.80N" with minutes rounded to hundredths (never "60.00"). */
    public static String formatLat(double lat) {
        char h = lat < 0 ? 'S' : 'N';
        long hund = Math.round(Math.abs(lat) * 60 * 100);       // hundredths of a minute
        long deg = hund / 6000, min = hund % 6000;
        return String.format(Locale.US, "%02d%02d.%02d%c", deg, min / 100, min % 100, h);
    }

    public static String formatLon(double lon) {
        char h = lon < 0 ? 'W' : 'E';
        long hund = Math.round(Math.abs(lon) * 60 * 100);
        long deg = hund / 6000, min = hund % 6000;
        return String.format(Locale.US, "%03d%02d.%02d%c", deg, min / 100, min % 100, h);
    }

    /** Position beacon info: "=DDMM.hhN/DDDMM.hhW>comment" ('=' = can take messages). */
    public static String positionInfo(double lat, double lon, char table, char code, int course, int speedKn,
                                      int altFt, String comment) {
        StringBuilder sb = new StringBuilder("=").append(formatLat(lat)).append(table)
                .append(formatLon(lon)).append(code);
        if (course >= 0 && speedKn >= 0) {
            sb.append(String.format(Locale.US, "%03d/%03d", course == 0 ? 360 : Math.min(360, course),
                    Math.min(999, speedKn)));
        }
        if (altFt != Integer.MIN_VALUE) sb.append(String.format(Locale.US, "/A=%06d", Math.max(-99999, altFt)));
        if (comment != null && !comment.isEmpty()) sb.append(comment);
        return sb.toString();
    }

    /** Message info: ":ADDRESSEE:text{id". Text is trimmed to 67 characters without | ~ {. */
    public static String messageInfo(String to, String text, String id) {
        String t = text.replace("|", "/").replace("~", "-").replace("{", "(");
        if (t.length() > 67) t = t.substring(0, 67);
        return ":" + pad9(to) + ":" + t + (id == null || id.isEmpty() ? "" : "{" + id);
    }

    public static String ackInfo(String to, String id) {
        return ":" + pad9(to) + ":ack" + id;
    }

    private static String pad9(String s) {
        StringBuilder b = new StringBuilder(s.toUpperCase(Locale.US));
        if (b.length() > 9) b.setLength(9);
        while (b.length() < 9) b.append(' ');
        return b.toString();
    }

    // ================================================================ plain English

    /**
     * One plain-English line for a decoded packet, for the monitor and packet log, e.g.
     * "Car · 33.08317 -117.21450 · 4.8 mi SW · 38 mph SE · En Route · "Heading home"".
     * myLat/myLon: our position for distance and direction (NaN when unknown).
     * Null when there's nothing to add (telemetry and packets that aren't APRS).
     */
    public static String plain(Report r, double myLat, double myLon) {
        if (r == null) return null;
        List<String> p = new ArrayList<>();
        switch (r.type) {
            case MESSAGE:
                return "Message to " + r.to + ": " + r.text + (r.msgId.isEmpty() ? "" : "  (#" + r.msgId + ")");
            case ACK:
                return r.source + " confirms message #" + r.msgId + " to " + r.to + " arrived";
            case REJ:
                return r.source + " rejected message #" + r.msgId;
            case STATUS:
                return r.comment.isEmpty() ? null : "Status: " + r.comment;
            case TELEMETRY:
                return null;
            case OTHER:
                return null;
            default:
                break;
        }
        if (r.type == Type.OBJECT || r.type == Type.ITEM) {
            p.add((r.type == Type.OBJECT ? "Object " : "Item ") + r.name + " from " + r.source
                    + (r.killed ? " (deleted)" : ""));
        }
        if (r.hasPos) {
            String sym = symbolName(r.symTable, r.symCode);
            if (sym != null && !sym.isEmpty()) p.add(sym);
            p.add(String.format(Locale.US, "%.5f %.5f", r.lat, r.lon));
            if (!Double.isNaN(myLat) && !Double.isNaN(myLon)) {
                double mi = miles(myLat, myLon, r.lat, r.lon);
                String d = mi < 10 ? String.format(Locale.US, "%.1f mi", mi) : Math.round(mi) + " mi";
                p.add(d + " " + compass(bearing(myLat, myLon, r.lat, r.lon)));
            }
        }
        boolean wxPos = r.type == Type.WEATHER && r.hasPos;
        if (r.speed > 0 && !wxPos) {
            String sp = Math.round(r.speed * 1.15078) + " mph";
            if (r.course >= 0) sp += " " + compass(r.course % 360);
            p.add(sp);
        }
        if (r.altitude != Integer.MIN_VALUE) p.add(r.altitude + " ft");
        if (!r.micEStatus.isEmpty()) p.add(r.micEStatus);
        String wx = null;
        if (r.type == Type.WEATHER) {
            // on a weather station's position the "course/speed" is wind direction/speed (mph)
            String w = r.comment;
            if (wxPos && r.course >= 0 && r.speed >= 0) w = String.format(Locale.US, "%03d/%03d", r.course % 360, r.speed) + w;
            wx = weather(w);
        }
        if (wx != null) p.add(wx);
        else if (!r.comment.trim().isEmpty()) p.add("\"" + r.comment.trim() + "\"");
        return p.isEmpty() ? null : String.join(" · ", p);
    }

    /**
     * Weather fields in plain English: "wind 220° 4 mph gust 5, 77°F, 50%, 990.0 mb, rain 0.00 in/h".
     * Reads the standard APRS weather letters (c s g t r p P h b) from the start of the text,
     * with or without a leading DDD/SSS wind pair. Null if there's no weather data.
     */
    public static String weather(String w) {
        if (w == null) return null;
        String s = w.trim();
        int dir = -1, spd = -1, gust = -1, temp = Integer.MIN_VALUE, hum = -1, baro = -1, rain = -1;
        int i = 0;
        // a positionless report starts with an MDHM time stamp (8 digits)
        if (s.length() >= 9 && isDigits(s, 0, 8) && !isDigits(s, 8, 9)) s = s.substring(8);
        if (s.length() >= 7 && s.charAt(3) == '/' && isDigits(s, 0, 3) && isDigits(s, 4, 7)) {
            dir = Integer.parseInt(s.substring(0, 3));
            spd = Integer.parseInt(s.substring(4, 7));
            i = 7;
        }
        boolean any = dir >= 0;
        while (i < s.length()) {
            char k = s.charAt(i);
            int len;
            switch (k) {
                case 'c': case 's': case 'g': case 't': case 'r': case 'p': case 'P': len = 3; break;
                case 'h': len = 2; break;
                case 'b': len = 5; break;
                default: len = -1; break;
            }
            if (len < 0 || i + 1 + len > s.length()) break;
            String v = s.substring(i + 1, i + 1 + len);
            i += 1 + len;
            if (v.matches("[.\\s]+")) continue;              // "..." = no reading
            int n;
            try {
                n = Integer.parseInt(v.trim());
            } catch (NumberFormatException e) {
                break;
            }
            any = true;
            switch (k) {
                case 'c': dir = n; break;
                case 's': spd = n; break;
                case 'g': gust = n; break;
                case 't': temp = n; break;
                case 'r': rain = n; break;
                case 'h': hum = n == 0 ? 100 : n; break;
                case 'b': baro = n; break;
                default: break;
            }
        }
        if (!any) return null;
        List<String> o = new ArrayList<>();
        if (dir >= 0 || spd >= 0) {
            String wind = "wind";
            if (dir >= 0) wind += " " + dir + "°";
            if (spd >= 0) wind += " " + spd + " mph";
            if (gust >= 0) wind += " gust " + gust;
            o.add(wind);
        }
        if (temp != Integer.MIN_VALUE) o.add(temp + "°F");
        if (hum >= 0) o.add(hum + "% humidity");
        if (baro >= 0) o.add(String.format(Locale.US, "%.1f mb", baro / 10.0));
        if (rain >= 0) o.add(String.format(Locale.US, "rain %.2f in last hour", rain / 100.0));
        return o.isEmpty() ? null : String.join(", ", o);
    }

    private static boolean isDigits(String s, int a, int b) {
        for (int i = a; i < b; i++) if (!Character.isDigit(s.charAt(i))) return false;
        return true;
    }

    // ================================================================ helpers

    /** Great-circle distance in miles. */
    public static double miles(double lat1, double lon1, double lat2, double lon2) {
        double r = 3958.8;
        double p1 = Math.toRadians(lat1), p2 = Math.toRadians(lat2);
        double dp = p2 - p1, dl = Math.toRadians(lon2 - lon1);
        double a = Math.sin(dp / 2) * Math.sin(dp / 2) + Math.cos(p1) * Math.cos(p2) * Math.sin(dl / 2) * Math.sin(dl / 2);
        return 2 * r * Math.asin(Math.min(1, Math.sqrt(a)));
    }

    /** Initial bearing in degrees 0-359. */
    public static int bearing(double lat1, double lon1, double lat2, double lon2) {
        double p1 = Math.toRadians(lat1), p2 = Math.toRadians(lat2), dl = Math.toRadians(lon2 - lon1);
        double y = Math.sin(dl) * Math.cos(p2);
        double x = Math.cos(p1) * Math.sin(p2) - Math.sin(p1) * Math.cos(p2) * Math.cos(dl);
        return (int) ((Math.toDegrees(Math.atan2(y, x)) + 360) % 360);
    }

    /** 6-character Maidenhead grid square, like DM13kd (Winlink sends it in the login). */
    public static String maidenhead(double lat, double lon) {
        double x = Math.max(0, Math.min(359.9999, lon + 180)), y = Math.max(0, Math.min(179.9999, lat + 90));
        int fx = (int) (x / 20), fy = (int) (y / 10);
        x -= fx * 20;
        y -= fy * 10;
        int sx = (int) (x / 2), sy = (int) y;
        x -= sx * 2;
        y -= sy;
        int ssx = (int) (x * 12), ssy = (int) (y * 24);
        return "" + (char) ('A' + fx) + (char) ('A' + fy) + sx + sy + (char) ('a' + ssx) + (char) ('a' + ssy);
    }

    public static String compass(int deg) {
        String[] d = {"N", "NE", "E", "SE", "S", "SW", "W", "NW"};
        return d[(int) Math.round(deg / 45.0) % 8];
    }

    /** Names for the common symbols (primary table '/', and a few alternates). */
    public static String symbolName(char table, char code) {
        if (table == '/') {
            switch (code) {
                case '>': return "Car";
                case '[': return "Person";
                case '-': return "House";
                case 'k': return "Truck";
                case 'v': return "Van";
                case 'u': return "Truck (18 wheeler)";
                case 'j': return "Jeep";
                case 'R': return "RV";
                case 'b': return "Bicycle";
                case '<': return "Motorcycle";
                case 's': return "Boat";
                case 'Y': return "Yacht";
                case '\'': return "Small aircraft";
                case '^': return "Large aircraft";
                case 'X': return "Helicopter";
                case 'O': return "Balloon";
                case 'U': return "Bus";
                case 'f': return "Fire truck";
                case 'a': return "Ambulance";
                case 'P': return "Police";
                case '_': return "Weather station";
                case '#': return "Digipeater";
                case '&': return "Gateway";
                case 'r': return "Antenna / repeater";
                case 'y': return "House with yagi";
                case 'n': return "Node";
                case 'e': return "Horse";
                case '$': return "Phone";
                case 'l': return "Laptop";
                case 'h': return "Hospital";
                case ';': return "Campground";
                case '/': return "Red dot";
                default: break;
            }
        } else if (table == '\\') {
            switch (code) {
                case '#': return "Digipeater (alt)";
                case '&': return "Gateway (alt)";
                case '-': return "House (HF)";
                case '>': return "Car (alt)";
                case 'k': return "SUV";
                case 'a': return "ARES / RACES";
                case 'n': return "Node (alt)";
                default: break;
            }
        } else {
            // overlay character on an alternate symbol
            switch (code) {
                case '#': return "Digipeater (" + table + ")";
                case '&': return "Gateway (" + table + ")";
                case 'n': return "Node (" + table + ")";
                default: break;
            }
        }
        return "Symbol " + table + code;
    }
}
