package com.bubsgarage.pocketpacket.core;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Which of PocketPacket's settings go in a backup (HrlBackup). Every setting has to be in one of the two lists:
 * tools/BackupTest.java reads the source and fails if a new one is in neither, so a password can't slip in.
 */
public final class BackupKeys {
    private BackupKeys() {
    }

    public static final String APP = "PocketPacket";
    private static final Map<String, Class<?>> SAVED = new LinkedHashMap<>();

    private static void save(Class<?> type, String names) {
        for (String n : names.split(" ")) SAVED.put(n, type);
    }

    static {
        save(String.class, "call theme termCall ptt rxSource stations routes link msgCmd wlCall wlGate wlGrid wlGates findGrid mode "
                + "aprsCall aprsPath aprsSym aprsComment aprsRate aprsFixed wxService wxPlace wxGrid wxTown wxZip wxWhen wxReport");
        save(Boolean.class, "crt mineOnly btKeep autocorrect updAuto aprsTak foldA foldM foldT foldW foldC foldR foldH");
        save(Integer.class, "txDelay txLevel txTail wlPhotoSize");
        save(Long.class, "heardWindow findFreq nodeFreq aprsFreq");
    }

    /** Never in a backup: the password, what was typed in the terminal, and what only means something on this phone. */
    public static final Set<String> LEFT_OUT = new HashSet<>(Arrays.asList(("wlPass termHist btAddr btName btLe updLast updVer updApk updPage "
            + "updNotes updSkip findLast setupDone aprsMsgId aprsFreqTold lastCountry widgetHold fold").split(" ")));

    /** Settings that are lists with one entry per line. */
    public static final List<String> LISTS = Arrays.asList("stations", "routes", "wlGates");

    public static Set<String> saved() {
        return SAVED.keySet();
    }

    /** True if this setting belongs in a backup and has the right type. */
    public static boolean ok(String key, Object value) {
        Class<?> t = SAVED.get(key);
        return t != null && t.isInstance(value);
    }

    /** Picks what to save out of all the app's settings. */
    public static void collect(Map<String, ?> all, HrlBackup into) {
        for (String k : SAVED.keySet()) {
            Object v = all.get(k);
            if (v != null && ok(k, v)) into.settings.put(k, v);
        }
    }

    /**
     * What to write on this phone. replace: the file's settings win. Otherwise only what this phone doesn't have yet,
     * with the lists joined. Only settings that really change are returned.
     */
    public static Map<String, Object> changes(HrlBackup b, Map<String, ?> now, boolean replace) {
        Map<String, Object> out = new LinkedHashMap<>();
        for (Map.Entry<String, Object> e : b.settings.entrySet()) {
            String k = e.getKey();
            if (!ok(k, e.getValue())) continue;
            Object v = e.getValue(), cur = now.get(k);
            if (!replace && cur != null && !"".equals(cur)) {
                if (!LISTS.contains(k)) continue;
                v = join(cur.toString(), v.toString());
            }
            if (!v.equals(cur)) out.put(k, v);
        }
        return out;
    }

    /** mine, then the lines of theirs that aren't in it. */
    static String join(String mine, String theirs) {
        Set<String> have = new LinkedHashSet<>();
        for (String l : mine.split("\n")) have.add(l.trim());
        StringBuilder b = new StringBuilder(mine);
        if (b.length() > 0 && b.charAt(b.length() - 1) != '\n') b.append('\n');
        boolean added = false;
        for (String l : theirs.split("\n")) {
            if (l.trim().isEmpty() || l.trim().startsWith("#") || !have.add(l.trim())) continue;
            b.append(l).append('\n');
            added = true;
        }
        return added ? b.toString() : mine;
    }

    /** Entries in a list setting, not counting blank lines and comments. */
    public static int count(Object list) {
        int n = 0;
        if (list != null) for (String l : list.toString().split("\n")) if (!l.trim().isEmpty() && !l.trim().startsWith("#")) n++;
        return n;
    }

    /** Lines of the routes that type something other than connect commands: they could have a node's password in them. */
    public static List<String> typedInRoutes(Object routes) {
        List<String> out = new ArrayList<>();
        if (routes == null) return out;
        for (String l : routes.toString().split("\n")) {
            if (l.trim().startsWith("#")) continue;
            String[] hops = l.split(">");
            for (int i = 1; i < hops.length; i++) {
                String h = hops[i].trim();
                if (h.isEmpty() || h.matches("(?i)(c|connect)\\s+.*") || h.matches("(?i)(bbs|b|bye|chat|nodes|n|info|i|users|u|rms|\\?)")) continue;
                out.add(h);
            }
        }
        return out;
    }

    /** Which mail has been read: one message id per line. */
    public static final String READ_LIST = "winlink/read.txt";

    /** "winlink/inbox/ABC123.b2f": the only files this app takes out of a backup. */
    public static boolean mail(String path) {
        return path.matches("winlink/(inbox|outbox|sent|archive)/[A-Za-z0-9_]{1,40}\\.b2f");
    }
}
