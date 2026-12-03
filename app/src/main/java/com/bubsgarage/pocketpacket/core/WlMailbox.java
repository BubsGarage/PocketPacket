package com.bubsgarage.pocketpacket.core;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Winlink mail on disk: inbox, outbox, sent and archive folders of raw .b2f messages (the same
 * format Pat keeps), plus a list of messages already read.
 */
public final class WlMailbox implements B2fSession.Mailbox {
    public static final String INBOX = "inbox", OUTBOX = "outbox", SENT = "sent", ARCHIVE = "archive";
    public static final String[] FOLDERS = {INBOX, OUTBOX, SENT, ARCHIVE};

    public static final class Entry {
        public String folder, mid, from, subject;
        public List<String> to = new ArrayList<>();
        public long date;
        public int size, attachments;
        public boolean read;
    }

    private final File root;
    private final Set<String> read = new HashSet<>();
    private final Set<String> deferred = new HashSet<>();

    public WlMailbox(File root) {
        this.root = root;
        for (String f : FOLDERS) new File(root, f).mkdirs();
        File r = new File(root, "read.txt");
        if (r.exists()) {
            try {
                for (String l : new String(Files.readAllBytes(r.toPath()), StandardCharsets.UTF_8).split("\n")) {
                    if (!l.trim().isEmpty()) read.add(l.trim());
                }
            } catch (IOException ignored) {
            }
        }
    }

    private File file(String folder, String mid) {
        return new File(new File(root, folder), mid.replaceAll("[^A-Za-z0-9_]", "_") + ".b2f");
    }

    public synchronized void save(String folder, byte[] raw, String mid) throws IOException {
        File f = file(folder, mid);
        File tmp = new File(f.getPath() + ".tmp");
        try (FileOutputStream o = new FileOutputStream(tmp)) {
            o.write(raw);
            o.getFD().sync();
        }
        if (!tmp.renameTo(f)) throw new IOException("couldn't save " + f.getName());
    }

    public synchronized void save(String folder, WlMessage m) throws IOException {
        save(folder, m.toBytes(), m.mid());
    }

    public synchronized WlMessage load(String folder, String mid) {
        try {
            return WlMessage.parse(Files.readAllBytes(file(folder, mid).toPath()));
        } catch (Exception e) {
            return null;
        }
    }

    public synchronized boolean move(String from, String to, String mid) {
        File a = file(from, mid), b = file(to, mid);
        return a.exists() && a.renameTo(b);
    }

    public synchronized boolean delete(String folder, String mid) {
        return file(folder, mid).delete();
    }

    public synchronized List<Entry> list(String folder) {
        List<Entry> out = new ArrayList<>();
        File[] fs = new File(root, folder).listFiles((d, n) -> n.endsWith(".b2f"));
        if (fs == null) return out;
        for (File f : fs) {
            try {
                WlMessage m = WlMessage.parse(Files.readAllBytes(f.toPath()));
                Entry e = new Entry();
                e.folder = folder;
                e.mid = m.mid();
                e.from = WlMessage.display(m.from());
                for (String t : m.to()) e.to.add(WlMessage.display(t));
                for (String t : m.cc()) e.to.add(WlMessage.display(t));
                e.subject = m.subject();
                e.date = m.date();
                if (e.date == 0) e.date = f.lastModified();
                e.size = (int) f.length();
                e.attachments = m.files.size();
                e.read = !folder.equals(INBOX) || read.contains(m.mid());
                out.add(e);
            } catch (Exception ignored) {
                // unreadable file: leave it alone
            }
        }
        out.sort((x, y) -> Long.compare(y.date, x.date));
        return out;
    }

    public synchronized int count(String folder) {
        File[] fs = new File(root, folder).listFiles((d, n) -> n.endsWith(".b2f"));
        return fs == null ? 0 : fs.length;
    }

    public synchronized int unread() {
        int n = 0;
        for (Entry e : list(INBOX)) if (!e.read) n++;
        return n;
    }

    public synchronized void markRead(String mid) {
        if (read.add(mid)) {
            try (FileOutputStream o = new FileOutputStream(new File(root, "read.txt"), true)) {
                o.write((mid + "\n").getBytes(StandardCharsets.UTF_8));
            } catch (IOException ignored) {
            }
        }
    }

    // ---------------------------------------------------------------- B2fSession.Mailbox

    @Override
    public synchronized List<WlMessage> outbound() {
        List<WlMessage> out = new ArrayList<>();
        for (Entry e : list(OUTBOX)) {
            if (deferred.contains(e.mid)) continue;          // asked for later in this session
            WlMessage m = load(OUTBOX, e.mid);
            if (m != null) out.add(m);
        }
        return out;
    }

    @Override
    public synchronized boolean haveInbound(String mid) {
        for (String f : FOLDERS) if (file(f, mid).exists() && !f.equals(OUTBOX)) return true;
        return false;
    }

    @Override
    public synchronized void received(WlMessage m, byte[] raw) throws IOException {
        save(INBOX, raw, m.mid());
    }

    @Override
    public synchronized void sent(String mid) {
        move(OUTBOX, SENT, mid);
    }

    @Override
    public synchronized void deferred(String mid) {
        deferred.add(mid);
    }

    /** Start of a session: deferrals from earlier sessions don't count. */
    public synchronized void newSession() {
        deferred.clear();
    }
}
