package com.bubsgarage.pocketpacket.core;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.TreeMap;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

/**
 * The backup file the Hamer Radio Labs apps share, for moving to another phone. Nothing in here belongs to one app:
 * copy it to the next one and change only the package name. What goes in is each app's business (see BackupKeys).
 * The format is written down in docs/BACKUP-FORMAT.md. Plain Java: see tools/BackupTest.java.
 *
 * It's a zip. backup.txt has the format number, the app, and one setting per line; anything else is under files/.
 */
public final class HrlBackup {
    /**
     * Raise this only when an older app would read the file wrongly. New settings and new lines at the top don't need
     * it: a reader skips what it doesn't know.
     */
    public static final int FORMAT = 1;
    private static final String MAGIC = "HRL-BACKUP", TEXT = "backup.txt", FILES = "files/";
    private static final int MAX_TEXT = 4 << 20, MAX_FILE = 8 << 20, MAX_TOTAL = 128 << 20, MAX_COUNT = 20000;

    public int format = FORMAT;
    public String app = "", appVersion = "";
    /** When it was made, in milliseconds. */
    public long made;
    /** String, Boolean, Integer or Long, by name. */
    public final Map<String, Object> settings = new TreeMap<>();
    /** Other files, by path: "winlink/inbox/ABC.b2f". */
    public final Map<String, byte[]> files = new LinkedHashMap<>();
    /** Lines this version couldn't make sense of. */
    public int skipped;

    public void write(OutputStream to) throws IOException {
        StringBuilder b = new StringBuilder();
        b.append(MAGIC).append(' ').append(FORMAT).append('\n');
        b.append("app ").append(esc(app)).append('\n');
        b.append("version ").append(esc(appVersion)).append('\n');
        b.append("made ").append(made).append('\n');
        for (Map.Entry<String, Object> e : settings.entrySet()) {
            Object v = e.getValue();
            String t = v instanceof String ? "string" : v instanceof Boolean ? "bool" : v instanceof Integer ? "int" : v instanceof Long ? "long" : null;
            if (t == null) throw new IOException("can't save " + e.getKey());
            b.append("set ").append(t).append(' ').append(e.getKey()).append(' ').append(esc(v.toString())).append('\n');
        }
        try (ZipOutputStream z = new ZipOutputStream(to)) {
            z.putNextEntry(new ZipEntry(TEXT));
            z.write(b.toString().getBytes(StandardCharsets.UTF_8));
            z.closeEntry();
            for (Map.Entry<String, byte[]> f : files.entrySet()) {
                z.putNextEntry(new ZipEntry(FILES + f.getKey()));
                z.write(f.getValue());
                z.closeEntry();
            }
        }
    }

    /** Reads a whole backup into memory; nothing is changed or unpacked. The message of an exception is for people. */
    public static HrlBackup read(InputStream in) throws IOException {
        HrlBackup b = new HrlBackup();
        String text = null;
        long total = 0;
        int count = 0;
        try (ZipInputStream z = new ZipInputStream(in)) {
            for (ZipEntry e; (e = z.getNextEntry()) != null; ) {
                if (++count > MAX_COUNT) throw new IOException("too many files in it");
                String n = e.getName();
                if (e.isDirectory()) continue;
                boolean isText = n.equals(TEXT);
                if (!isText && !n.startsWith(FILES)) continue;
                byte[] d = bytes(z, isText ? MAX_TEXT : MAX_FILE);
                if ((total += d.length) > MAX_TOTAL) throw new IOException("it's too big");
                if (isText) text = new String(d, StandardCharsets.UTF_8);
                else if (safe(n.substring(FILES.length()))) b.files.put(n.substring(FILES.length()), d);
                else b.skipped++;
            }
        } catch (IllegalArgumentException e) {
            throw new IOException("the file is damaged");
        }
        if (text == null || !text.startsWith(MAGIC + " ")) throw new IOException("it isn't a Hamer Radio Labs backup");
        String[] lines = text.split("\n");
        try {
            b.format = Integer.parseInt(lines[0].substring(MAGIC.length() + 1).trim());
        } catch (NumberFormatException e) {
            throw new IOException("the file is damaged");
        }
        if (b.format > FORMAT) throw new IOException("it was made by a newer version of the app. Update the app on this phone first");
        for (int i = 1; i < lines.length; i++) {
            if (!lines[i].isEmpty()) b.line(lines[i]);
        }
        if (b.app.isEmpty()) throw new IOException("the file is damaged");
        return b;
    }

    private void line(String l) {
        String[] p = l.split(" ", 2);
        String v = p.length > 1 ? p[1] : "";
        try {
            switch (p[0]) {
                case "app":
                    app = unesc(v);
                    break;
                case "version":
                    appVersion = unesc(v);
                    break;
                case "made":
                    made = Long.parseLong(v.trim());
                    break;
                case "set": {
                    String[] s = v.split(" ", 3);
                    String x = unesc(s.length > 2 ? s[2] : "");
                    if (s[0].equals("string")) settings.put(s[1], x);
                    else if (s[0].equals("bool") && (x.equals("true") || x.equals("false"))) settings.put(s[1], x.equals("true"));
                    else if (s[0].equals("int")) settings.put(s[1], Integer.parseInt(x));
                    else if (s[0].equals("long")) settings.put(s[1], Long.parseLong(x));
                    else skipped++;
                    break;
                }
                default:
                    skipped++;               // something a later version added
            }
        } catch (RuntimeException e) {
            skipped++;
        }
    }

    /** No way out of the folder it's unpacked to. */
    private static boolean safe(String path) {
        if (!path.matches("[A-Za-z0-9_./-]{1,200}") || path.startsWith("/")) return false;
        for (String s : path.split("/", -1)) if (s.isEmpty() || s.startsWith(".")) return false;
        return true;
    }

    private static byte[] bytes(InputStream in, int max) throws IOException {
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        byte[] buf = new byte[16384];
        for (int n; (n = in.read(buf)) > 0; ) {
            o.write(buf, 0, n);
            if (o.size() > max) throw new IOException("something in it is too big");
        }
        return o.toByteArray();
    }

    private static String esc(String s) {
        return s.replace("\\", "\\\\").replace("\n", "\\n").replace("\r", "\\r");
    }

    private static String unesc(String s) {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c != '\\' || i + 1 == s.length()) {
                b.append(c);
                continue;
            }
            char n = s.charAt(++i);
            b.append(n == 'n' ? '\n' : n == 'r' ? '\r' : n);
        }
        return b.toString();
    }
}
