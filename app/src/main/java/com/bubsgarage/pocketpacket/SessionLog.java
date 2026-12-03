package com.bubsgarage.pocketpacket;

import android.content.Context;

import com.bubsgarage.pocketpacket.core.TermSession;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Saves every terminal session to a text file, like the desktop terminal's sessions folder:
 *   HH:MM:SS   received text
 *   HH:MM:SS > what you typed
 *   HH:MM:SS * *** system messages
 *   HH:MM:SS ! problems
 * One file per connection: sessions/2026-12-01_2030_MYNODE.txt. Lines outside a
 * connection go to sessions/2026-12-01_terminal.txt.
 */
final class SessionLog {
    private static final int KEEP = 200;   // newest files kept

    private final File dir;
    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private volatile String file;

    SessionLog(Context c) {
        dir = new File(c.getFilesDir(), "sessions");
        //noinspection ResultOfMethodCallIgnored
        dir.mkdirs();
    }

    void startSession(String remote) {
        String stamp = new SimpleDateFormat("yyyy-MM-dd_HHmm", Locale.US).format(new Date());
        file = stamp + "_" + remote.replaceAll("[^A-Za-z0-9-]", "") + ".txt";
        io.execute(this::prune);
    }

    void endSession() {
        // the "disconnected" line has already been written to the session file
        file = null;
    }

    void line(String text, TermSession.Kind kind) {
        String prefix;
        switch (kind) {
            case TX: prefix = "> "; break;
            case SYS: prefix = "* "; break;
            case ERR: prefix = "! "; break;
            case MON: prefix = "~ "; break;
            default: prefix = "  "; break;
        }
        final String t = new SimpleDateFormat("HH:mm:ss", Locale.US).format(new Date()) + " " + prefix + text + "\n";
        final String name = file != null ? file
                : new SimpleDateFormat("yyyy-MM-dd", Locale.US).format(new Date()) + "_terminal.txt";
        io.execute(() -> {
            try (Writer w = new OutputStreamWriter(new FileOutputStream(new File(dir, name), true),
                    StandardCharsets.UTF_8)) {
                w.write(t);
            } catch (IOException ignored) {
            }
        });
    }

    /** Newest first. */
    List<File> files() {
        File[] f = dir.listFiles((d, n) -> n.endsWith(".txt"));
        if (f == null) return new ArrayList<>();
        Arrays.sort(f, (a, b) -> b.getName().compareTo(a.getName()));
        return new ArrayList<>(Arrays.asList(f));
    }

    File dir() {
        return dir;
    }

    private void prune() {
        List<File> all = files();
        for (int i = KEEP; i < all.size(); i++) {
            //noinspection ResultOfMethodCallIgnored
            all.get(i).delete();
        }
    }
}
