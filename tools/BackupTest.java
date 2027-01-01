import com.bubsgarage.pocketpacket.core.*;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.regex.*;
import java.util.zip.*;

/** Moving to a new phone: what's in the file, what's left out, and reading it back.   java BackupTest */
public class BackupTest {
    static int fails = 0;

    static void ok(boolean b, String m) {
        System.out.println((b ? "  ok    " : "  FAIL  ") + m);
        if (!b) fails++;
    }

    static byte[] bytes(HrlBackup b) throws IOException {
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        b.write(o);
        return o.toByteArray();
    }

    static HrlBackup read(byte[] d) throws IOException {
        return HrlBackup.read(new ByteArrayInputStream(d));
    }

    static String why(byte[] d) {
        try {
            read(d);
            return "READ";
        } catch (IOException e) {
            return e.getMessage();
        }
    }

    static byte[] zip(String... nameText) throws IOException {
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        try (ZipOutputStream z = new ZipOutputStream(o)) {
            for (int i = 0; i < nameText.length; i += 2) {
                z.putNextEntry(new ZipEntry(nameText[i]));
                z.write(nameText[i + 1].getBytes(StandardCharsets.UTF_8));
            }
        }
        return o.toByteArray();
    }

    public static void main(String[] a) throws Exception {
        Map<String, Object> phone = new HashMap<>();
        phone.put("call", "N0CALL");
        phone.put("theme", "amber");
        phone.put("stations", "N0TEST-7 # 145.050 \\n odd\nN0TEST-1 # BBS\n");
        phone.put("routes", "# NAME: ...\nhome: N0TEST-7 > c N0TEST-1 > BBS\nfar: N0TEST-7 > SECRET99\n");
        phone.put("wlGates", "N0TEST-10 via N0TEST-7\n");
        phone.put("crt", true);
        phone.put("txDelay", 400);
        phone.put("aprsFreq", 144390000L);
        phone.put("wlPass", "hunter2pass");
        phone.put("termHist", "my node password");
        phone.put("btAddr", "00:11:22:33:44:55");
        phone.put("txLevel", "not a number");
        HrlBackup b = new HrlBackup();
        b.app = BackupKeys.APP;
        b.appVersion = "2.4.0";
        b.made = 1790000000000L;
        BackupKeys.collect(phone, b);
        b.files.put("winlink/inbox/ABC123.b2f", "Mid: ABC123\r\n".getBytes());

        System.out.println("The file:");
        byte[] d = bytes(b);
        StringBuilder all = new StringBuilder();
        try (ZipInputStream z = new ZipInputStream(new ByteArrayInputStream(d))) {
            while (z.getNextEntry() != null) all.append(new String(z.readAllBytes(), StandardCharsets.UTF_8));
        }
        ok(all.toString().startsWith("HRL-BACKUP 1\napp PocketPacket\nversion 2.4.0\nmade 1790000000000\n"), "starts with its format number");
        for (String s : new String[]{"hunter2pass", "my node password", "00:11:22", "wlPass"}) ok(all.indexOf(s) < 0, "\"" + s + "\" isn't in it");
        HrlBackup r = read(d);
        ok(r.settings.equals(b.settings) && r.settings.get("stations").equals(phone.get("stations")), "settings come back the same, types too: " + r.settings.size());
        ok(Arrays.equals(r.files.get("winlink/inbox/ABC123.b2f"), "Mid: ABC123\r\n".getBytes()) && r.skipped == 0, "so does mail");
        ok(!r.settings.containsKey("txLevel"), "a setting with the wrong type isn't saved");

        System.out.println("Other versions and bad files:");
        ok(why(zip("backup.txt", "HRL-BACKUP 2\napp PocketPacket\n")).contains("newer version"), "a later format is refused: " + why(zip("backup.txt", "HRL-BACKUP 2\napp PocketPacket\n")));
        r = read(zip("backup.txt", "HRL-BACKUP 1\napp PocketPacket\nphone X\nset string call N0CALL\nset colour newThing blue\nset string later 1\nset int txDelay lots\n", "later.txt", "x"));
        ok(r.settings.get("call").equals("N0CALL") && r.skipped == 3, "things added later are skipped, the rest is read: " + r.skipped + " skipped");
        ok(BackupKeys.changes(r, new HashMap<>(), true).keySet().equals(Set.of("call")), "a setting this version doesn't know isn't written");
        ok(read(zip("backup.txt", "HRL-BACKUP 1\napp PocketRepeater\n")).app.equals("PocketRepeater"), "another app's file says so");
        ok(why("hello".getBytes()).contains("isn't a Hamer"), "not a zip");
        ok(why(zip("a.txt", "x")).contains("isn't a Hamer"), "some other zip");
        ok(!why(Arrays.copyOf(d, d.length / 3)).equals("READ"), "a cut-off file");
        r = read(zip("backup.txt", "HRL-BACKUP 1\napp PocketPacket\nset string wlPass x\n", "files/../../evil", "x", "files/winlink/../evil.b2f", "x", "files//abs", "x"));
        ok(r.files.isEmpty() && r.skipped == 3, "paths that lead out of the folder are refused");
        ok(BackupKeys.changes(r, new HashMap<>(), true).isEmpty(), "a password someone put in the file isn't restored");
        ok(BackupKeys.mail("winlink/sent/A1.b2f") && !BackupKeys.mail("winlink/read.txt") && !BackupKeys.mail("sessions/a.b2f"), "only mail files are taken");

        System.out.println("Restoring:");
        Map<String, Object> other = new HashMap<>();
        other.put("call", "N0NEW");
        other.put("crt", true);
        other.put("wlCall", "");
        other.put("stations", "N0TEST-1 # BBS\nN0OLD-2");
        r = read(d);
        Map<String, Object> c = BackupKeys.changes(r, other, true);
        ok(c.get("call").equals("N0CALL") && c.get("stations").equals(phone.get("stations")) && !c.containsKey("crt"), "replace: the file wins, and what's the same is left alone");
        c = BackupKeys.changes(r, other, false);
        ok(!c.containsKey("call") && c.get("theme").equals("amber") && c.get("txDelay").equals(400), "add: only what's missing");
        ok(c.get("stations").equals("N0TEST-1 # BBS\nN0OLD-2\nN0TEST-7 # 145.050 \\n odd\n"), "add: lists are joined without repeats");
        ok(BackupKeys.changes(r, phone, false).isEmpty(), "add: nothing to do on the same phone");
        ok(BackupKeys.count(phone.get("routes")) == 2 && BackupKeys.count(null) == 0, "counting");
        ok(BackupKeys.typedInRoutes(phone.get("routes")).equals(List.of("SECRET99")), "routes that type something are pointed out");

        System.out.println("Every setting is accounted for:");
        Path src = Paths.get("app/src/main/java/com/bubsgarage/pocketpacket");
        StringBuilder code = new StringBuilder();
        try (DirectoryStream<Path> s = Files.newDirectoryStream(src, "*.java")) {
            for (Path f : s) code.append(new String(Files.readAllBytes(f), StandardCharsets.UTF_8));
        }
        Map<String, String> keys = new TreeMap<>();
        Matcher m = Pattern.compile("\\b(KEY_[A-Z_0-9]+)\\s*=\\s*\"([^\"]+)\"").matcher(code);
        while (m.find()) keys.put(m.group(1), m.group(2));
        ok(keys.size() > 50, keys.size() + " settings in the source");
        for (Map.Entry<String, String> k : keys.entrySet()) {
            boolean in = BackupKeys.saved().contains(k.getValue()), out = BackupKeys.LEFT_OUT.contains(k.getValue());
            if (in == out) ok(false, k.getValue() + (in ? " is in both lists" : " is in neither list: decide in BackupKeys"));
            Matcher t = Pattern.compile("\\.(?:get|put)(String|Boolean|Int|Long)\\((?:MainActivity\\.)?" + k.getKey() + "\\b").matcher(code);
            Object sample = null;
            while (t.find()) {
                switch (t.group(1)) {
                    case "String": sample = ""; break;
                    case "Boolean": sample = true; break;
                    case "Int": sample = 1; break;
                    default: sample = 1L;
                }
                if (in && !BackupKeys.ok(k.getValue(), sample)) ok(false, k.getValue() + " has the wrong type in BackupKeys: the app uses " + t.group(1));
            }
        }
        for (String s : BackupKeys.saved()) if (!s.startsWith("fold") && !keys.containsValue(s)) ok(false, s + " isn't a setting any more");
        for (String s : BackupKeys.saved()) if (s.toLowerCase().contains("pass")) ok(false, "a password setting is saved: " + s);
        System.out.println(fails == 0 ? "BackupTest: all passed" : "BackupTest: " + fails + " FAILED");
        System.exit(fails == 0 ? 0 : 1);
    }
}
