package com.bubsgarage.pocketpacket;

import android.app.PendingIntent;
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
import android.os.PowerManager;
import android.util.Log;

import java.util.TreeSet;

/**
 * Tells PocketCommander (the HRL widget app) what this app is doing, and takes its commands.
 *
 * This file is the same in every HRL app except for the package line. What this app reports is in CommanderHost.
 * Nothing leaves the phone. Only PocketCommander gets an answer: Android checks the caller's package name.
 *
 * Buttons are PendingIntents this app makes itself and hands over, so its services stay private and no other
 * app can start them.
 */
public class CommanderLink extends ContentProvider {
    private static final String TAG = "CommanderLink";
    static final String COMMANDER = "com.bubsgarage.pocketcommander";
    private static final String SCHEME = "hrlcmd";
    private static final long EVERY = 5000;

    interface Host {
        /** Fill in what the widget shows. Called off the main thread. */
        void status(Context c, Bundle out);

        /** Let go of the Bluetooth radio. Blocking. Null when it's free, or why not. */
        String release(Context c);

        /** True while something is going on that's worth watching for changes. */
        boolean active();
    }

    private static final Host HOST = new CommanderHost();

    // ================================================================ buttons

    /** A button that sends cmd to one of this app's foreground services. */
    static PendingIntent button(Context c, Class<?> service, String cmd) {
        Intent i = new Intent(c, service).setData(Uri.fromParts(SCHEME, cmd, null));
        return PendingIntent.getForegroundService(c, 0, i,
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
    }

    /** The command in an intent made by button(), or null. */
    static String command(Intent i) {
        Uri u = i == null ? null : i.getData();
        return u != null && SCHEME.equals(u.getScheme()) ? u.getSchemeSpecificPart() : null;
    }

    // ================================================================ answering PocketCommander

    @Override
    public Bundle call(String method, String arg, Bundle in) {
        if (!COMMANDER.equals(getCallingPackage())) throw new SecurityException("only PocketCommander can ask");
        Context c = getContext();
        if (c == null) return new Bundle();
        c = c.getApplicationContext();
        String problem = "release".equals(method) ? HOST.release(c) : null;
        Bundle out = status(c);
        out.putString("problem", problem);
        if (HOST.active()) watch(c);
        return out;
    }

    private static Bundle status(Context c) {
        Bundle b = new Bundle();
        b.putInt("link", 1);
        try {
            HOST.status(c, b);
        } catch (RuntimeException e) {
            Log.w(TAG, "status", e);
        }
        return b;
    }

    // ================================================================ telling PocketCommander

    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static Context app;          // main thread only
    private static volatile String sent = "";

    /** Something changed: tell the widget now. */
    static void push(Context c) {
        final Context a = c.getApplicationContext();
        new Thread(() -> send(a, true), "commander-push").start();
    }

    /** Checks for changes every few seconds for as long as the app is active. Safe to call again. */
    static void watch(Context c) {
        final Context a = c.getApplicationContext();
        MAIN.post(() -> {
            app = a;
            MAIN.removeCallbacks(WATCH);
            MAIN.postDelayed(WATCH, 1000);
        });
    }

    private static final Runnable WATCH = new Runnable() {
        @Override
        public void run() {
            final Context a = app;
            PowerManager pm = a.getSystemService(PowerManager.class);
            // nobody sees the widget with the screen off
            if (pm == null || pm.isInteractive()) new Thread(() -> send(a, false), "commander-push").start();
            if (HOST.active()) MAIN.postDelayed(this, EVERY);
        }
    };

    private static synchronized void send(Context c, boolean always) {
        Bundle b = status(c);
        String now = text(b);
        if (!always && now.equals(sent)) return;
        ContentProviderClient client = null;
        try {
            client = c.getContentResolver().acquireUnstableContentProviderClient(COMMANDER + ".status");
            if (client == null) return;                   // PocketCommander isn't installed
            client.call("update", null, b);
            sent = now;
        } catch (Exception e) {
            Log.w(TAG, "push: " + e);
        } finally {
            if (client != null) client.close();
        }
    }

    private static String text(Bundle b) {
        StringBuilder s = new StringBuilder();
        for (String k : new TreeSet<>(b.keySet())) {
            Object v = b.get(k);
            if (!(v instanceof PendingIntent)) s.append(k).append('=').append(v).append('\n');
        }
        return s.toString();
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
