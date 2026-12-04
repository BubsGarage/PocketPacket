import com.bubsgarage.pocketpacket.core.UpdateCheck;

/** Tests for the GitHub update check (no network).   java UpdateTest */
public class UpdateTest {
    static int f = 0;
    static void ck(String n, boolean ok, Object d) {
        System.out.printf("  %-52s %s %s%n", n, ok ? "ok" : "FAIL", ok ? "" : d);
        if (!ok) f++;
    }

    public static void main(String[] a) throws Exception {
        ck("1.1 newer than 1.0.2", UpdateCheck.isNewer("v1.1", "1.0.2"), "");
        ck("1.10 newer than 1.9", UpdateCheck.isNewer("1.10", "1.9"), "");
        ck("1.0.2 not newer than 1.0.2", !UpdateCheck.isNewer("v1.0.2", "1.0.2"), "");
        ck("1.1 equals 1.1.0", UpdateCheck.compare("1.1", "1.1.0") == 0, "");
        ck("1.0 not newer than 1.0.1", !UpdateCheck.isNewer("1.0", "1.0.1"), "");
        ck("suffix ignored: 1.2-beta vs 1.2", UpdateCheck.compare("1.2-beta", "1.2") == 0, "");
        ck("clean PocketPacket-1.1 -> 1.1", UpdateCheck.clean("PocketPacket-1.1").equals("1.1"), UpdateCheck.clean("PocketPacket-1.1"));

        String json = "{\n \"url\": \"x\", \"id\": 123, \"draft\": false, \"prerelease\": false,\n"
                + " \"tag_name\": \"v1.1\", \"name\": \"PocketPacket 1.1\",\n"
                + " \"html_url\": \"https://github.com/BubsGarage/PocketPacket/releases/tag/v1.1\",\n"
                + " \"author\": {\"login\": \"BubsGarage\", \"id\": 1, \"site_admin\": false},\n"
                + " \"assets\": [\n"
                + "  {\"name\": \"notes.txt\", \"size\": 10, \"browser_download_url\": \"https://github.com/x/notes.txt\"},\n"
                + "  {\"name\": \"PocketPacket-1.1.apk\", \"size\": 2.5e6, \"uploader\": null,\n"
                + "   \"browser_download_url\": \"https://github.com/BubsGarage/PocketPacket/releases/download/v1.1/PocketPacket-1.1.apk\"}\n"
                + " ],\n"
                + " \"body\": \"## What's new\\r\\n- Update check \\u2713\\r\\n- \\\"quoted\\\" \\\\ slash\", \"reactions\": []\n}";
        UpdateCheck.Release r = UpdateCheck.parse(json);
        ck("tag v1.1", r.tag.equals("v1.1"), r.tag);
        ck("version 1.1", r.version.equals("1.1"), r.version);
        ck("name", r.name.equals("PocketPacket 1.1"), r.name);
        ck("page url", r.page.endsWith("/releases/tag/v1.1"), r.page);
        ck("picks the .apk asset", r.apkUrl.endsWith("PocketPacket-1.1.apk"), r.apkUrl);
        ck("notes: escapes and CRLF", r.notes.equals("## What's new\n- Update check ✓\n- \"quoted\" \\ slash"), r.notes);

        UpdateCheck.Release n = UpdateCheck.parse("{\"tag_name\":\"v2.0\",\"assets\":[],\"body\":null}");
        ck("no APK attached -> empty apkUrl", n.apkUrl.isEmpty() && n.version.equals("2.0"), n.apkUrl);

        boolean threw = false;
        try { UpdateCheck.parse("<html>rate limited</html>"); } catch (java.io.IOException e) { threw = true; }
        ck("garbage answer -> IOException", threw, "");
        threw = false;
        try { UpdateCheck.parse("{\"message\":\"Not Found\"}"); } catch (java.io.IOException e) { threw = true; }
        ck("no tag -> IOException", threw, "");

        System.out.println(f == 0 ? "UpdateTest: all passed" : "UpdateTest: " + f + " FAILED");
        if (f > 0) System.exit(1);
    }
}
