package com.bubsgarage.pocketpacket;

import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;

import com.bubsgarage.pocketpacket.core.GatewayList;
import com.bubsgarage.pocketpacket.core.RadioTuner;

import java.util.Locale;
import java.util.concurrent.Callable;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/**
 * Automatic tuning for the BTECH UV-Pro while the monitor is connected to it over Bluetooth.
 *
 *  - Holds back everything PocketPacket would transmit until the radio is known to be on the right frequency,
 *    and again if it's moved off it (the radio is asked every few seconds).
 *  - Puts the radio back a minute after the session ends, when the monitor stops, or when another HRL app takes
 *    the radio. After a dropped connection it does it as soon as the radio is connected again.
 *
 * All radio work runs on one thread, in order. The rules are in core/RadioTuner.java.
 */
final class RadioTune {
    private static final String TAG = "PocketPacket";
    private static final long WATCH_EVERY = 4;                // seconds
    static final long IDLE_BACK = 60_000;                     // how long after a session the radio goes back
    private static final long QUIET = 2500;                   // no frames sent for this long before retuning
    private static final String KEY_BEFORE = "tuneBefore:";   // + the radio's address: how it was before tuning
    static final String APRS = "APRS";

    interface Result<T> {
        /** On the main thread. error is null when it worked. */
        void done(T value, String error);
    }

    private static RadioTune instance;

    static synchronized RadioTune get(Context c) {
        if (instance == null) instance = new RadioTune(c.getApplicationContext());
        return instance;
    }

    /** For the transmit path, which has no context. Null until something has used tuning. */
    static RadioTune ifUsed() {
        return instance;
    }

    private final Context ctx;
    private final SharedPreferences prefs;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ScheduledExecutorService worker = Executors.newSingleThreadScheduledExecutor(r -> new Thread(r, "PocketPacket-tune"));

    private RadioControl ctl;                       // worker thread only
    private boolean lookOk;                         // worker: the user checked the screen themselves
    private int silent;                             // worker: checks in a row without an answer
    private volatile String addr = "";
    private volatile long tunedHz;                  // 0 = not tuned by us
    private volatile String tunedFor = "";          // a call sign, or APRS
    private volatile long aprsHz;                   // go back to this after a session, while in APRS mode
    private volatile String hold;                   // why nothing may be transmitted, or null
    private volatile boolean moved;                 // the radio was taken off the frequency
    private volatile boolean writing;
    private volatile boolean ending;                // the monitor is closing down
    private volatile long idleSince;
    private volatile boolean connected;             // the radio is connected and any repair is done

    private RadioTune(Context c) {
        ctx = c;
        prefs = c.getSharedPreferences(MainActivity.PREFS, Context.MODE_PRIVATE);
        worker.scheduleWithFixedDelay(this::watch, WATCH_EVERY, WATCH_EVERY, TimeUnit.SECONDS);
    }

    /** The UV-Pro is the radio this has been worked out for. Android sometimes cuts its name short. */
    static boolean isUvPro(String name) {
        return name != null && name.trim().toUpperCase(Locale.US).startsWith("UV-P");
    }

    // ================================================================ state

    boolean connected() {
        return connected;
    }

    long tunedHz() {
        return tunedHz;
    }

    String tunedFor() {
        return tunedFor;
    }

    boolean moved() {
        return moved;
    }

    boolean writing() {
        return writing;
    }

    /** Seconds until the radio goes back by itself, or -1 while it's in use. */
    long backIn() {
        long i = idleSince;
        return tunedHz == 0 || i == 0 ? -1 : Math.max(0, (IDLE_BACK - (SystemClock.elapsedRealtime() - i)) / 1000);
    }

    /** What the radio at this address was left on after a drop, in Hz, or 0. */
    long leftOn(String address) {
        return tunedHz != 0 || address.isEmpty() ? 0 : RadioTuner.leftOn(journal(address));
    }

    /** Why nothing may go out right now, or null. */
    String held() {
        return hold;
    }

    /** The same for APRS: not on a gateway's or node's frequency either. */
    String heldForAprs() {
        String h = hold;
        if (h != null) return h;
        return tunedHz != 0 && !APRS.equals(tunedFor) ? "the radio is on " + tunedFor + "'s frequency" : null;
    }

    /** Nothing goes out until letGo(): the user is being asked, or the radio is being set. */
    void holdBack() {
        hold = "waiting for the radio's frequency";
    }

    void letGo() {
        if (!moved) hold = null;
    }

    // ================================================================ from the screens

    /** Reads the radio and says what tuning would change. */
    void plan(long hz, Result<RadioTuner.Plan> r) {
        run(r, () -> tuner().plan(hz));
    }

    /** Tunes and checks. LOOK means: ask the user to read the radio's screen, then looked(). */
    void tune(long hz, String who, Result<RadioTuner.Check> r) {
        holdBack();
        run(r, () -> tuneNow(hz, who));
    }

    /** The user read the frequency off the radio's screen. */
    void looked() {
        worker.execute(() -> lookOk = true);
    }

    /** Is it still right? Used just before a session on a frequency that's already set. */
    void recheck(long hz, Result<RadioTuner.Check> r) {
        run(r, () -> {
            RadioTuner.Check c = tuner().check(hz);
            return c == RadioTuner.Check.LOOK && lookOk ? RadioTuner.Check.RIGHT : c;
        });
    }

    void putBack(Result<Boolean> r) {
        run(r, () -> {
            waitQuiet();
            backNow();
            return true;
        });
    }

    private <T> void run(Result<T> r, Callable<T> job) {
        worker.execute(() -> {
            T v = null;
            String err = null;
            try {
                v = job.call();
            } catch (RadioTuner.TuneException | java.io.IOException e) {
                err = e.getMessage();
            } catch (Exception e) {
                Log.w(TAG, "tune", e);
                err = "something went wrong (" + e.getClass().getSimpleName() + ")";
            }
            final T value = v;
            final String error = err;
            main.post(() -> r.done(value, error));
        });
    }

    // ================================================================ from the monitor's thread

    /** The radio just connected: if it was left tuned, put it back before anything is transmitted. */
    void onConnected(String address) {
        addr = address;
        ending = false;
        moved = false;
        // in APRS mode a beacon would go out at once: not before the frequency has been asked about
        final String after = PacketMonitor.get().aprs.enabled ? "waiting for the APRS frequency" : null;
        if (leftOn(address) == 0) {
            hold = after;
            connected = true;
            return;
        }
        holdBack();
        String on = GatewayList.mhz(leftOn(address));
        String err = wait(() -> {
            backNow();
            return true;
        }, 25_000);
        hold = after;
        connected = true;
        tell(err == null ? "The radio is back how it was (it had been left on " + on + ")"
                : "Couldn't put the radio back from " + on + " yet: " + err, err != null);
    }

    /** The monitor is stopping and the radio is still connected. Blocks until it's back, a few seconds at most. */
    void beforeClose() {
        ending = true;
        connected = false;
        hold = "the monitor is stopping";
        if (tunedHz != 0) {
            String err = wait(() -> {
                waitQuiet();
                backNow();
                return true;
            }, 5500);
            if (err != null) tell("The radio is still on " + GatewayList.mhz(tunedHz == 0 ? leftOn(addr) : tunedHz)
                    + ". PocketPacket puts it back when you connect again", true);
        }
        onGone();
    }

    /** The Bluetooth link is gone (or about to be). What the radio looked like before stays saved. */
    void onGone() {
        long hz = tunedHz;
        connected = false;
        tunedHz = 0;
        tunedFor = "";
        aprsHz = 0;
        idleSince = 0;
        moved = false;
        hold = null;
        worker.execute(() -> {
            closeControl();
            lookOk = false;
        });
        if (hz != 0 && !ending) tell("The radio is still on " + GatewayList.mhz(hz)
                + ". Connect again and PocketPacket puts it back", true);
    }

    private String wait(Callable<Boolean> job, long ms) {
        Future<Boolean> f = worker.submit(job);
        try {
            f.get(ms, TimeUnit.MILLISECONDS);
            return null;
        } catch (java.util.concurrent.ExecutionException e) {
            Throwable t = e.getCause();
            return t instanceof RadioTuner.TuneException || t instanceof java.io.IOException ? t.getMessage() : String.valueOf(t);
        } catch (java.util.concurrent.TimeoutException e) {
            f.cancel(true);
            return "it took too long";
        } catch (InterruptedException e) {
            f.cancel(true);
            return "interrupted";
        }
    }

    private void tell(String text, boolean bad) {
        PacketMonitor.get().tuneNotice(text, bad);
    }

    // ================================================================ on the worker thread

    private RadioTuner.Journal journal(String address) {
        final String key = KEY_BEFORE + address;
        return new RadioTuner.Journal() {
            @Override
            public String load() {
                return prefs.getString(key, null);
            }

            @Override
            @android.annotation.SuppressLint("ApplySharedPref")
            public void save(String s) {
                prefs.edit().putString(key, s).commit();      // on disk before the radio is touched
            }

            @Override
            public void clear() {
                prefs.edit().remove(key).apply();
            }
        };
    }

    /** The tuner, with its control link open. */
    private RadioTuner tuner() throws Exception {
        String a = addr;
        if (a.isEmpty() || !PacketMonitor.get().tncOpen()) throw new java.io.IOException("not connected");
        if (ctl == null || !ctl.up()) {
            closeControl();
            // the monitor already has the radio; this makes sure no other HRL app does, like every new connection
            String other = RadioHandoff.claimQuietly(ctx, a, PacketMonitor.get().btName());
            if (other != null) throw new java.io.IOException(other);
            BluetoothAdapter ad = BtTnc.adapter(ctx);
            if (ad == null) throw new java.io.IOException("no Bluetooth");
            BluetoothDevice d = PacketMonitor.get().tncDevice();
            RadioControl c = new RadioControl();
            String err = c.open(ctx, d != null ? d : ad.getRemoteDevice(a));
            if (err != null) throw new java.io.IOException(err);
            ctl = c;
        }
        return new RadioTuner(ctl, journal(a));
    }

    private void closeControl() {
        if (ctl != null) ctl.close();
        ctl = null;
    }

    private RadioTuner.Check tuneNow(long hz, String who) throws Exception {
        writing = true;
        try {
            RadioTuner t = tuner();
            if (tunedHz != 0) waitQuiet();
            RadioTuner.Check c;
            try {
                c = t.tune(hz);
            } catch (RadioTuner.TuneException e) {
                if (leftOnNow() == 0) forget();               // it was put back
                throw e;
            }
            t.retarget(hz);
            lookOk = false;
            silent = 0;
            moved = false;
            idleSince = 0;
            tunedFor = who;
            tunedHz = hz;
            if (APRS.equals(who)) aprsHz = hz;
            return c;
        } finally {
            writing = false;
        }
    }

    private long leftOnNow() {
        return RadioTuner.leftOn(journal(addr));
    }

    private void backNow() throws Exception {
        writing = true;
        try {
            tuner().putBack();
            forget();
        } finally {
            writing = false;
        }
    }

    private void forget() {
        tunedHz = 0;
        tunedFor = "";
        aprsHz = 0;
        idleSince = 0;
        if (moved) {
            moved = false;
            hold = null;
        }
    }

    /** Lets the last packets leave the radio before its frequency changes. */
    private void waitQuiet() throws InterruptedException {
        long end = SystemClock.elapsedRealtime() + 3000;
        while (SystemClock.elapsedRealtime() < end && PacketMonitor.get().sinceSent() < QUIET) Thread.sleep(100);
        RadioControl c = ctl;
        if (c == null) return;
        RadioTuner t = new RadioTuner(c, journal(addr));
        for (int i = 0; i < 10 && c.up() && t.transmitting(); i++) Thread.sleep(200);
    }

    /** Every few seconds while tuned: still on the frequency? And is it time to put the radio back? */
    private void watch() {
        try {
            long hz = tunedHz;
            PacketMonitor m = PacketMonitor.get();
            if (hz == 0 || ending || !m.tncOpen()) return;

            boolean aprsNow = APRS.equals(tunedFor) && m.aprs.enabled;
            boolean busy = !m.link().isIdle() || m.winlinkActive() || aprsNow || hold != null && !moved;
            if (busy) idleSince = 0;
            else if (idleSince == 0) idleSince = SystemClock.elapsedRealtime();
            else if (SystemClock.elapsedRealtime() - idleSince >= IDLE_BACK) {
                finishSession();
                return;
            }

            RadioTuner.Check c;
            try {
                c = tuner().check(hz);
            } catch (Exception e) {
                c = RadioTuner.Check.SILENT;
            }
            if (tunedHz != hz) return;
            if (c == RadioTuner.Check.SILENT) {
                if (++silent == 3) tell("PocketPacket can't read the radio's frequency right now. It was right when last read", true);
                return;
            }
            silent = 0;
            if (c == RadioTuner.Check.WRONG && !moved) {
                moved = true;
                hold = "the radio was moved off " + GatewayList.mhz(hz);
                tell("The radio was moved off " + GatewayList.mhz(hz) + ". PocketPacket stopped transmitting", true);
            } else if (c != RadioTuner.Check.WRONG && moved) {
                moved = false;
                hold = null;
                tell("The radio is back on " + GatewayList.mhz(hz), false);
            }
        } catch (Exception e) {
            Log.w(TAG, "tune watch", e);
        }
    }

    /** A session has been over for a while: back to APRS if that's what we were doing, else how the radio was. */
    private void finishSession() {
        long a = aprsHz;
        boolean toAprs = a != 0 && PacketMonitor.get().aprs.enabled;
        idleSince = SystemClock.elapsedRealtime();           // if this fails, try again in a minute
        try {
            if (toAprs) {
                holdBack();
                try {
                    tuneNow(a, APRS);
                } finally {
                    letGo();
                }
                tell("The radio is back on APRS, " + GatewayList.mhz(a), false);
            } else {
                waitQuiet();
                backNow();
                if (PacketMonitor.get().aprs.enabled) hold = "waiting for the APRS frequency";
                tell("The radio is back how it was", false);
            }
        } catch (Exception e) {
            tell("Couldn't put the radio back yet: " + e.getMessage(), true);
        }
    }
}
