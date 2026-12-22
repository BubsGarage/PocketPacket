package com.bubsgarage.pocketpacket;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ContentProvider;
import android.content.ContentProviderClient;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.database.Cursor;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.Settings;
import android.util.Log;

import java.util.Arrays;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

/**
 * Hands the Bluetooth radio from one HRL app to another, so nobody has to force-stop anything.
 *
 * Before an app connects, it asks the others (PocketPacket, PocketRepeater, PocketHF) to let go. An app that's
 * idle on the radio closes its link and answers once the link is really closed. One that's in the middle of
 * something says what, and the user decides. One that's writing to the radio refuses.
 *
 * This file is the same in all three apps except for the package line. Keep the copies in step.
 * It's a content provider because a call to one waits for the answer, reaches an app Android has frozen in
 * the background, and carries the caller's package name as checked by Android.
 */
public class RadioHandoff extends ContentProvider {
    private static final String TAG = "RadioHandoff";
    private static final String SELF = "com.bubsgarage.pocketpacket";
    /** package, name to show */
    private static final String[][] APPS = {
            {"com.bubsgarage.pocketpacket", "PocketPacket"},
            {"com.bubsgarage.pocketrepeater", "PocketRepeater"},
            {"com.bubsgarage.pockethf", "PocketHF"},
    };
    private static final String AUTHORITY = ".radio";
    private static final String RELEASE = "release";
    private static final long RELEASE_WAIT = 6000;     // for our own link to close
    private static final long ANSWER_WAIT = 9000;      // for another app to answer
    private static final long SETTLE = 800;            // the radio needs a moment before it takes a new link

    // answers
    static final int FREE = 0;       // not holding the radio (or it just let go)
    static final int BUSY = 1;       // in the middle of something; ask the user
    static final int LOCKED = 2;     // writing to the radio; can't be interrupted
    static final int OTHER = 3;      // connected, but it looks like a different radio
    static final int STUCK = 4;      // tried to let go and the link didn't close

    /** What this app does with the radio. All of it is called off the main thread. */
    interface Holder {
        /** The Bluetooth link is open or being opened. */
        boolean holding();

        String address();

        String name();

        /** What a takeover would interrupt ("in a session with SNMRCS"), or null if nothing. */
        String busy();

        /** True while cutting the link could leave the radio half written. */
        boolean locked();

        /** Start closing the link. holding() turns false when it has closed. */
        void release(Context c);
    }

    private static volatile Holder holder;

    static void setHolder(Holder h) {
        holder = h;
    }

    static void clearHolder(Holder h) {
        if (holder == h) holder = null;
    }

    // ================================================================ the rules (no Android in here: see HandoffTest)

    /** Same radio unless both the address and the name are known and both differ. */
    static boolean sameRadio(String addrA, String nameA, String addrB, String nameB) {
        // One radio can show different addresses for BLE and classic Bluetooth, so a matching name counts too.
        if (blank(addrA) || blank(addrB) || addrA.equalsIgnoreCase(addrB)) return true;
        return blank(nameA) || blank(nameB) || nameA.trim().equalsIgnoreCase(nameB.trim());
    }

    private static boolean blank(String s) {
        return s == null || s.trim().isEmpty();
    }

    /** FREE here means "go ahead and let go". */
    static int decide(boolean holding, boolean same, boolean locked, boolean busy, boolean force) {
        if (!holding) return FREE;
        if (!same && !force) return OTHER;
        if (locked) return LOCKED;
        return busy && !force ? BUSY : FREE;
    }

    // ================================================================ answering another app

    @Override
    public Bundle call(String method, String arg, Bundle in) {
        Bundle out = new Bundle();
        String who = appName(getCallingPackage());       // Android checks this name; the caller can't fake it
        if (who == null) throw new SecurityException("not an HRL app");
        if (!RELEASE.equals(method)) return out;
        if (in == null) in = new Bundle();
        Holder h = holder;
        if (h == null) {                                  // the app isn't running
            out.putInt("answer", FREE);
            return out;
        }
        String busy = h.busy();
        boolean holding = h.holding();
        int answer = decide(holding, sameRadio(in.getString("addr"), in.getString("name"), h.address(), h.name()),
                h.locked(), busy != null, in.getBoolean("force"));
        out.putString("busy", busy);
        out.putString("radio", h.name());
        if (holding && answer == FREE) {
            Log.i(TAG, "letting go of the radio for " + who);
            Context c = getContext();
            h.release(c == null ? null : c.getApplicationContext());
            long end = SystemClock.elapsedRealtime() + RELEASE_WAIT;
            while (h.holding() && SystemClock.elapsedRealtime() < end) SystemClock.sleep(50);
            if (h.holding()) answer = STUCK;
            else tell(who + " has the radio now. Connect again to take it back.");
            out.putBoolean("released", answer == FREE);
        }
        out.putInt("answer", answer);
        return out;
    }

    // ---- telling the user, now or when they come back to the app
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static Consumer<String> screen;     // main thread only
    private static String waiting;              // main thread only

    private static void tell(String text) {
        MAIN.post(() -> {
            if (screen != null) screen.accept(text);
            else waiting = text;
        });
    }

    /** onResume: where to show messages. onPause: null. */
    static void setScreen(Consumer<String> s) {
        screen = s;
        if (s != null && waiting != null) {
            String t = waiting;
            waiting = null;
            s.accept(t);
        }
    }

    // ================================================================ asking the other apps

    /**
     * Gets the radio for this app, asking the user where needed. Call on the main thread; go or stop runs there
     * later. stop gets a message to show, or null when the user cancelled.
     */
    static void claim(Activity a, String addr, String name, Runnable go, Consumer<String> stop) {
        final Context app = a.getApplicationContext();
        new Thread(() -> {
            boolean released = false;
            for (String[] p : APPS) {
                if (p[0].equals(SELF)) continue;
                Bundle r = ask(app, p[0], addr, name, false);
                int answer = r.getInt("answer", FREE);
                if (answer == BUSY || answer == OTHER) {
                    int pick = question(a, p[1], answer, r);
                    if (pick < 0) {
                        MAIN.post(() -> stop.accept(null));
                        return;
                    }
                    if (pick == 0) continue;                                // connect anyway
                    r = ask(app, p[0], addr, name, true);
                    answer = r.getInt("answer", FREE);
                }
                if (answer != FREE) {
                    String why = problem(p[1], answer, r);
                    MAIN.post(() -> stop.accept(why));
                    return;
                }
                released |= r.getBoolean("released");
            }
            if (released) SystemClock.sleep(SETTLE);
            MAIN.post(go);
        }, "radio-handoff").start();
    }

    /** Same, with no questions: takes the radio from idle apps. Blocking. Returns null, or why not. */
    static String claimQuietly(Context c, String addr, String name) {
        boolean released = false;
        for (String[] p : APPS) {
            if (p[0].equals(SELF)) continue;
            Bundle r = ask(c, p[0], addr, name, false);
            int answer = r.getInt("answer", FREE);
            if (answer != FREE && answer != OTHER) return problem(p[1], answer, r);
            released |= r.getBoolean("released");
        }
        if (released) SystemClock.sleep(SETTLE);
        return null;
    }

    private static String problem(String app, int answer, Bundle r) {
        if (answer == LOCKED) return app + " is writing to the radio. Let it finish, then try again.";
        if (answer == BUSY) return app + " is using the radio (" + r.getString("busy") + ").";
        return app + " didn't let go of the radio. Force stop it in Android's app settings.";
    }

    /** One call to another app, on its own thread so an app that hangs can't hang us. */
    private static Bundle ask(Context c, String pkg, String addr, String name, boolean force) {
        final Bundle in = new Bundle();
        in.putString("addr", addr);
        in.putString("name", name);
        in.putBoolean("force", force);
        final Bundle[] out = {null};
        final CountDownLatch done = new CountDownLatch(1);
        new Thread(() -> {
            // "unstable": if the other app dies while answering, Android doesn't take us down with it
            ContentProviderClient client = null;
            try {
                client = c.getContentResolver().acquireUnstableContentProviderClient(pkg + AUTHORITY);
                if (client != null) out[0] = client.call(RELEASE, null, in);
            } catch (Exception e) {
                Log.w(TAG, pkg + ": " + e);
            } finally {
                if (client != null) client.close();
                done.countDown();
            }
        }, "radio-handoff-ask").start();
        try {
            if (!done.await(ANSWER_WAIT, TimeUnit.MILLISECONDS)) {
                Bundle stuck = new Bundle();
                stuck.putInt("answer", STUCK);
                return stuck;
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        // not installed, an older version without this, or it just died: nothing to wait for
        return out[0] == null ? new Bundle() : out[0];
    }

    /** 1 = take over, 0 = connect anyway, -1 = cancel. */
    private static int question(Activity a, String app, int answer, Bundle r) {
        final int[] pick = {-1};
        final CountDownLatch done = new CountDownLatch(1);
        MAIN.post(() -> {
            if (a.isFinishing() || a.isDestroyed()) {
                done.countDown();
                return;
            }
            String busy = r.getString("busy");
            AlertDialog.Builder b = new AlertDialog.Builder(a);
            if (answer == OTHER) {
                b.setMessage(app + " is connected to " + r.getString("radio") + (busy == null ? "" : " (" + busy + ")")
                        + ". Disconnect it, or leave it and connect anyway?");
                b.setNeutralButton("Leave it", (d, w) -> pick[0] = 0);
                b.setPositiveButton("Disconnect it", (d, w) -> pick[0] = 1);
            } else {
                b.setMessage(app + " is using the radio (" + busy + "). Take over?");
                b.setPositiveButton("Take over", (d, w) -> pick[0] = 1);
            }
            b.setNegativeButton("Cancel", null);
            b.setOnDismissListener(d -> done.countDown());
            b.show();
        });
        try {
            done.await();
        } catch (InterruptedException e) {
            return -1;
        }
        return pick[0];
    }

    /** After a failed connection: an app that isn't ours may have the radio, and only the user can stop it. */
    static void offerAppSettings(Activity a, String why) {
        if (a.isFinishing() || a.isDestroyed()) return;
        new AlertDialog.Builder(a)
                .setMessage(why + "\n\nIf the radio is on and close by, another app may have it (the radio's own app, "
                        + "APRSdroid...). Android won't let one app disconnect another, so open that app's page in Settings "
                        + "and tap Force stop.")
                .setPositiveButton("Open app settings", (d, w) -> {
                    try {
                        a.startActivity(new Intent(Settings.ACTION_APPLICATION_SETTINGS));
                    } catch (Exception e) {
                        Log.w(TAG, "settings", e);
                    }
                })
                .setNegativeButton("Close", null)
                .show();
    }

    private static String appName(String pkg) {
        List<String[]> l = Arrays.asList(APPS);
        for (String[] p : l) if (p[0].equals(pkg)) return p[1];
        return null;
    }

    // ================================================================ unused provider parts

    @Override
    public boolean onCreate() {
        return true;
    }

    @Override
    public Cursor query(Uri u, String[] p, String s, String[] a, String o) {
        return null;
    }

    @Override
    public String getType(Uri u) {
        return null;
    }

    @Override
    public Uri insert(Uri u, ContentValues v) {
        return null;
    }

    @Override
    public int delete(Uri u, String s, String[] a) {
        return 0;
    }

    @Override
    public int update(Uri u, ContentValues v, String s, String[] a) {
        return 0;
    }
}
