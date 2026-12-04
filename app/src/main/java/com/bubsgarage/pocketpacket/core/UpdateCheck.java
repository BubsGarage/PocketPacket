package com.bubsgarage.pocketpacket.core;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Asks GitHub for the newest published release of a repo and says whether it is newer than the
 * version running. Plain Java (no Android) so it can be tested on a PC: see tools/UpdateTest.java.
 *
 * Only reads the public "latest release" API, which leaves out drafts and pre-releases. Sends
 * nothing about the phone or the user.
 */
public final class UpdateCheck {

    /** What GitHub says the latest release is. */
    public static final class Release {
        public String tag = "";        // "v1.1"
        public String version = "";    // "1.1"
        public String name = "";       // "PocketPacket 1.1"
        public String notes = "";      // release notes (markdown, shown as plain text)
        public String page = "";       // https://github.com/.../releases/tag/v1.1
        public String apkUrl = "";     // direct download of the first .apk attached, or ""
    }

    private UpdateCheck() {}

    /** Fetches the latest release of owner/repo. Throws IOException on no network, timeouts, etc. */
    public static Release fetchLatest(String ownerRepo, String userAgent) throws IOException {
        URL u = java.net.URI.create("https://api.github.com/repos/" + ownerRepo + "/releases/latest").toURL();
        HttpURLConnection c = (HttpURLConnection) u.openConnection();
        c.setConnectTimeout(8000);
        c.setReadTimeout(8000);
        c.setRequestProperty("Accept", "application/vnd.github+json");
        c.setRequestProperty("User-Agent", userAgent);
        try {
            int code = c.getResponseCode();
            if (code == 404) throw new IOException("no releases published yet");
            if (code == 403 || code == 429) throw new IOException("GitHub is busy, try again later");
            if (code != 200) throw new IOException("GitHub answered " + code);
            try (InputStream in = c.getInputStream()) {
                return parse(new String(readAll(in, 1 << 20), StandardCharsets.UTF_8));
            }
        } finally {
            c.disconnect();
        }
    }

    /** Pulls the fields we need out of the GitHub release JSON. */
    public static Release parse(String json) throws IOException {
        Object root;
        try {
            root = new Json(json).value();
        } catch (RuntimeException e) {
            throw new IOException("couldn't read GitHub's answer");
        }
        if (!(root instanceof Map)) throw new IOException("couldn't read GitHub's answer");
        Map<?, ?> m = (Map<?, ?>) root;
        Release r = new Release();
        r.tag = str(m.get("tag_name"));
        r.version = clean(r.tag);
        r.name = str(m.get("name"));
        r.notes = str(m.get("body")).replace("\r\n", "\n").trim();
        r.page = str(m.get("html_url"));
        Object assets = m.get("assets");
        if (assets instanceof List) {
            for (Object a : (List<?>) assets) {
                if (!(a instanceof Map)) continue;
                String url = str(((Map<?, ?>) a).get("browser_download_url"));
                if (url.toLowerCase().endsWith(".apk")) { r.apkUrl = url; break; }
            }
        }
        if (r.version.isEmpty()) throw new IOException("the latest release has no version tag");
        return r;
    }

    /** "v1.0.2" → "1.0.2", "PocketPacket-1.1" → "1.1". */
    public static String clean(String tag) {
        String t = tag == null ? "" : tag.trim();
        int i = 0;
        while (i < t.length() && !Character.isDigit(t.charAt(i))) i++;
        return t.substring(i);
    }

    /** True if version a is newer than version b ("1.10" is newer than "1.9"; "1.1" equals "1.1.0"). */
    public static boolean isNewer(String a, String b) {
        return compare(a, b) > 0;
    }

    public static int compare(String a, String b) {
        int[] x = parts(clean(a)), y = parts(clean(b));
        for (int i = 0; i < Math.max(x.length, y.length); i++) {
            int p = i < x.length ? x[i] : 0, q = i < y.length ? y[i] : 0;
            if (p != q) return Integer.compare(p, q);
        }
        return 0;
    }

    private static int[] parts(String v) {
        // stop at the first thing that isn't digits and dots: "1.2-beta" → 1.2
        int end = 0;
        while (end < v.length() && (Character.isDigit(v.charAt(end)) || v.charAt(end) == '.')) end++;
        String[] s = v.substring(0, end).split("\\.");
        List<Integer> out = new ArrayList<>();
        for (String p : s) {
            if (p.isEmpty()) continue;
            try { out.add(Integer.parseInt(p)); } catch (NumberFormatException e) { out.add(0); }
        }
        int[] r = new int[out.size()];
        for (int i = 0; i < r.length; i++) r[i] = out.get(i);
        return r;
    }

    private static String str(Object o) {
        return o instanceof String ? (String) o : "";
    }

    private static byte[] readAll(InputStream in, int max) throws IOException {
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        while ((n = in.read(buf)) > 0) {
            b.write(buf, 0, n);
            if (b.size() > max) throw new IOException("GitHub's answer was too big");
        }
        return b.toByteArray();
    }

    /** Just enough JSON: objects, arrays, strings, numbers, true/false/null. */
    static final class Json {
        private final String s;
        private int i = 0;

        Json(String s) { this.s = s; }

        Object value() {
            ws();
            char c = s.charAt(i);
            if (c == '{') return object();
            if (c == '[') return array();
            if (c == '"') return string();
            if (s.startsWith("true", i)) { i += 4; return Boolean.TRUE; }
            if (s.startsWith("false", i)) { i += 5; return Boolean.FALSE; }
            if (s.startsWith("null", i)) { i += 4; return null; }
            int st = i;
            while (i < s.length() && "+-0123456789.eE".indexOf(s.charAt(i)) >= 0) i++;
            if (st == i) throw new IllegalStateException("bad JSON at " + i);
            return s.substring(st, i);
        }

        private Map<String, Object> object() {
            Map<String, Object> m = new LinkedHashMap<>();
            i++;
            ws();
            if (s.charAt(i) == '}') { i++; return m; }
            while (true) {
                ws();
                String k = string();
                ws();
                expect(':');
                m.put(k, value());
                ws();
                if (s.charAt(i) == ',') { i++; continue; }
                expect('}');
                return m;
            }
        }

        private List<Object> array() {
            List<Object> l = new ArrayList<>();
            i++;
            ws();
            if (s.charAt(i) == ']') { i++; return l; }
            while (true) {
                l.add(value());
                ws();
                if (s.charAt(i) == ',') { i++; continue; }
                expect(']');
                return l;
            }
        }

        private String string() {
            expect('"');
            StringBuilder b = new StringBuilder();
            while (true) {
                char c = s.charAt(i++);
                if (c == '"') return b.toString();
                if (c != '\\') { b.append(c); continue; }
                char e = s.charAt(i++);
                switch (e) {
                    case 'n': b.append('\n'); break;
                    case 't': b.append('\t'); break;
                    case 'r': b.append('\r'); break;
                    case 'b': b.append('\b'); break;
                    case 'f': b.append('\f'); break;
                    case 'u': b.append((char) Integer.parseInt(s.substring(i, i + 4), 16)); i += 4; break;
                    default: b.append(e);
                }
            }
        }

        private void ws() {
            while (i < s.length() && Character.isWhitespace(s.charAt(i))) i++;
        }

        private void expect(char c) {
            if (s.charAt(i) != c) throw new IllegalStateException("expected " + c + " at " + i);
            i++;
        }
    }
}
