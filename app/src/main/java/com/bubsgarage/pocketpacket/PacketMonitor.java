package com.bubsgarage.pocketpacket;

import android.content.ContentValues;
import android.content.Context;
import android.net.Uri;
import android.os.Environment;
import android.provider.MediaStore;
import android.media.AudioDeviceInfo;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioRecord;
import android.media.MediaRecorder;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;

import com.bubsgarage.pocketpacket.core.AfskDemodulator;
import com.bubsgarage.pocketpacket.core.Aprs;
import com.bubsgarage.pocketpacket.core.Ax25Frame;
import com.bubsgarage.pocketpacket.core.Ax25Link;
import com.bubsgarage.pocketpacket.core.ByteStream;
import com.bubsgarage.pocketpacket.core.HeardList;
import com.bubsgarage.pocketpacket.core.Kiss;
import com.bubsgarage.pocketpacket.core.NodeTracker;
import com.bubsgarage.pocketpacket.core.ScriptRunner;
import com.bubsgarage.pocketpacket.core.TermSession;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * The radio engine, one for the whole app (runs inside MonitorService):
 * captures audio from the DigiRig, demodulates it, keeps the packet log, and runs
 * the terminal's AX.25 connection and transmitter. Screens come and go; this stays.
 */
public final class PacketMonitor {
    private static final String TAG = "PocketPacket";
    private static final int[] RATES = {48000, 44100, 22050, 16000};
    private static final int HISTORY = 500;

    public static final class Entry {
        public final String time;
        public final Ax25Frame frame;   // null if the bytes weren't valid AX.25
        public final String raw;
        public final boolean tx;        // sent by us

        Entry(String time, Ax25Frame frame, String raw, boolean tx) {
            this.time = time;
            this.frame = frame;
            this.raw = raw;
            this.tx = tx;
        }
    }

    public interface Listener {
        void onFrame(Entry e);
        /** percent = peak of the last ~0.2 s; clipping = more than a few samples at full scale. */
        void onLevel(int percent, boolean clipping);
        void onStatus(String status, boolean running);
        /** Terminal session or connection changed. */
        void onTerminal();
        void onTx(boolean on);
        /** Something worth a footer message: recorder saved, transmit audio problem... */
        void onNotice(String text, boolean bad);

        /** APRS stations, messages or beacon state changed. */
        void onAprs();
    }

    // RX audio source choices (CONFIG)
    public static final String[] RX_SOURCES = {"raw", "voice", "mic"};

    private static PacketMonitor instance;

    public static synchronized PacketMonitor get() {
        if (instance == null) instance = new PacketMonitor();
        return instance;
    }

    private final Handler main = new Handler(Looper.getMainLooper());
    private final List<Entry> history = new ArrayList<>();
    private Listener listener;
    private Thread thread;
    private volatile boolean running;
    private volatile String status = "Stopped";
    private volatile String input = "n/a";
    private volatile int sampleRate;
    private int frameCount;

    // ---- terminal
    private final TermSession session = new TermSession();
    /** Stations heard on the channel (HEARD list); saved to heard.txt between runs. */
    final HeardList heard = new HeardList();
    private boolean heardLoaded = false;
    private long heardSavedAt = 0;
    private final NodeTracker tracker = new NodeTracker();
    private final StringBuilder rxLine = new StringBuilder();
    private final ScriptRunner runner;
    private volatile String pendingRouteName;
    private volatile List<String> pendingRouteHops;
    private volatile String pendingRouteFirst;
    private SessionLog log;

    // ---- radio link: the DigiRig (phone does the modem) or a Bluetooth KISS TNC
    private volatile boolean btMode;
    private volatile String btAddr = "", btName = "";
    private volatile boolean btLe;                 // picked from the BLE scan
    private volatile BtTnc tnc;
    /** Counts runTnc threads, so an old one finishing late can't hide a new one. */
    private final java.util.concurrent.atomic.AtomicInteger btHeld = new java.util.concurrent.atomic.AtomicInteger();   // from the first connection attempt until the link has closed
    private volatile int txDelayMs = 300, txTailMs = 40;
    private final Ax25Link link;
    private Transmitter tx;
    private volatile AfskDemodulator demod;
    private volatile boolean termMonitor = true;      // channel monitor in the terminal starts on (MON or /m turns it off)
    private volatile long connectedSince;
    private volatile String[] via = new String[0];
    // ---- own-echo filter: the DigiRig cable feeds some of our transmit audio back into receive
    private volatile long txEndAt;
    private final long[] sentHash = new long[16];
    private final long[] sentAt = new long[16];
    private int sentIdx;
    private volatile int echoes;

    // ---- receive audio
    private volatile String rxSource = "raw";
    private volatile boolean silent;
    private volatile String txOut = "";
    private volatile boolean txOutUsb = true;
    private volatile boolean txRouteWarned;

    // ---- recorder
    private volatile short[] recBuf;
    private volatile int recPos;
    private Context appCtx;

    final AprsEngine aprs = new AprsEngine(new AprsEngine.Radio() {
        @Override
        public String sendUi(String from, String[] path, String info) {
            return PacketMonitor.this.sendUi(from, path, info);
        }

        @Override
        public boolean running() {
            return running;
        }

        @Override
        public void changed() {
            main.post(() -> {
                Listener l = listener;
                if (l != null) l.onAprs();
            });
        }

        @Override
        public void notice(String text, boolean bad) {
            PacketMonitor.this.notice(text, bad);
        }

        @Override
        public String held() {
            RadioTune t = btMode ? RadioTune.ifUsed() : null;
            return t == null ? null : t.heldForAprs();
        }
    });

    /** A Winlink session that owns the AX.25 link while it runs. */
    interface WinlinkLink {
        void up();

        void down(String why);
    }

    private volatile WinlinkLink wl;
    private volatile ByteStream wlIn;

    /** Connect to a Winlink gateway; its data goes to the stream, not the terminal. */
    String winlinkConnect(String myCall, String gateway, String[] via, ByteStream in, WinlinkLink cb) {
        if (!running) return "Start the monitor first (MONITOR 1)";
        if (!link.isIdle()) return "The radio link is busy";
        if (gateway.equalsIgnoreCase(myCall)) return "The gateway can't be your own call sign";
        if (!btMode) {
            String err = tx.preparePtt();
            if (err != null) return err;
        }
        wl = cb;
        wlIn = in;
        this.via = via;
        link.connect(myCall, gateway, via);
        session.add("*** Winlink: calling " + gateway + " ...", TermSession.Kind.SYS);
        notifyTerminal();
        return null;
    }

    void winlinkDone() {
        wl = null;
        wlIn = null;
    }

    boolean winlinkActive() {
        return wl != null;
    }

    private static String friendly(String reason, String remote) {
        switch (reason) {
            case "REMOTE": return remote + " hung up";
            case "CANCELLED": return "Stopped calling " + remote;
            case "BUSY": return remote + " is busy or won't take the connection";
            case "NO ANSWER": return "No answer from " + remote + " (off the air or out of range?)";
            case "LINK FAILED": return "Lost the connection to " + remote + " (it stopped answering)";
            case "RESET": return remote + " reset the connection";
            case "ABORTED": return "The monitor stopped";
            default: return "Disconnected from " + remote;
        }
    }

    private final Object pendingLock = new Object();
    private TermSession.Target pending;
    private String pendingCall;

    private PacketMonitor() {
        link = new Ax25Link(new Ax25Link.Io() {
            @Override
            public void send(byte[] frame) {
                if (sendFrame(frame)) logFrame(frame, true);
            }

            @Override
            public long now() {
                return SystemClock.elapsedRealtime();
            }
        }, new Ax25Link.Events() {
            @Override
            public void onConnected(String remote) {
                connectedSince = SystemClock.elapsedRealtime();
                WinlinkLink w = wl;
                if (w != null) {
                    session.add("*** Winlink: connected to " + remote + " (mail exchange on the Winlink screen)", TermSession.Kind.SYS);
                    notifyTerminal();
                    w.up();
                    return;
                }
                tracker.reset(remote);
                synchronized (rxLine) {
                    rxLine.setLength(0);
                }
                if (log != null) log.startSession(remote);
                session.add("*** Connected to " + remote, TermSession.Kind.SYS);
                String rn = pendingRouteName;
                if (rn != null && remote.equals(pendingRouteFirst)) {
                    List<String> hops = pendingRouteHops;
                    pendingRouteName = null;
                    runner.start(rn, ScriptRunner.routeSteps(hops));
                }
                notifyTerminal();
            }

            @Override
            public void onDisconnected(String remote, String reason) {
                WinlinkLink w = wl;
                if (w != null) {
                    session.add("*** Winlink: " + friendly(reason, remote), TermSession.Kind.SYS);
                    notifyTerminal();
                    w.down(friendly(reason, remote));
                    return;
                }
                String msg;
                TermSession.Kind k = TermSession.Kind.SYS;
                pendingRouteName = null;
                runner.cancel("stopped: the connection ended");
                switch (reason) {
                    case "REMOTE":
                        msg = "*** " + remote + " disconnected you";
                        break;
                    case "CANCELLED":
                        msg = "*** Stopped calling " + remote;
                        break;
                    case "BUSY":
                        msg = "*** " + remote + " is busy or won't take the connection (DM)";
                        k = TermSession.Kind.ERR;
                        break;
                    case "NO ANSWER":
                        msg = "*** No answer from " + remote
                                + "   (the station may be off the air or out of range)";
                        k = TermSession.Kind.ERR;
                        break;
                    case "LINK FAILED":
                        msg = "*** Lost the connection to " + remote + "   (it stopped answering)";
                        k = TermSession.Kind.ERR;
                        break;
                    case "RESET":
                        msg = "*** " + remote + " reset the connection";
                        k = TermSession.Kind.ERR;
                        break;
                    case "ABORTED":
                        msg = "*** The connection to " + remote + " is gone (the monitor stopped)";
                        k = TermSession.Kind.ERR;
                        break;
                    default:
                        msg = "*** You disconnected from " + remote;
                        break;
                }
                session.add(msg, k);
                tracker.reset("");
                if (log != null) log.endSession();
                notifyTerminal();
            }

            @Override
            public void onData(byte[] data) {
                ByteStream w = wlIn;
                if (w != null) {
                    w.feed(data);
                    return;
                }
                String text = new String(data, StandardCharsets.ISO_8859_1);
                session.addRx(text);
                feedTracker(text);
                runner.onRx(text);
                notifyTerminal();
            }

            @Override
            public void onStateChanged(Ax25Link.State s) {
                notifyTerminal();
            }
        });
        runner = new ScriptRunner(new ScriptRunner.Io() {
            @Override
            public void sendLine(String line) {
                if (sendLine2(line)) session.add(line, TermSession.Kind.TX);
            }

            @Override
            public long now() {
                return SystemClock.elapsedRealtime();
            }

            @Override
            public void progress(String message, boolean error) {
                session.add(message, error ? TermSession.Kind.ERR : TermSession.Kind.SYS);
                notifyTerminal();
            }

            @Override
            public void finished(boolean ok) {
                notifyTerminal();
            }
        });
    }

    /**
     * Out to whichever radio link is in use. False: held back, because the radio isn't known to be on the right
     * frequency (RadioTune). Everything PocketPacket transmits goes through here.
     */
    private boolean sendFrame(byte[] frame) {
        if (btMode) {
            if (txHeld() != null) return false;
            BtTnc t = tnc;
            if (t == null || !t.isOpen()) return false;
            sentLast = SystemClock.elapsedRealtime();
            t.write(Kiss.encodeData(frame));
            RadioTune rt = RadioTune.ifUsed();
            if (rt != null) rt.sent();
        } else {
            Transmitter t = tx;
            if (t != null) t.send(frame);
        }
        return true;
    }

    private volatile long sentLast = -60_000;       // when a frame last went to the Bluetooth radio

    private String txHeld() {
        RadioTune t = btMode ? RadioTune.ifUsed() : null;
        return t == null ? null : t.held();
    }

    /** Milliseconds since the last frame went to the Bluetooth radio. */
    long sinceSent() {
        return SystemClock.elapsedRealtime() - sentLast;
    }

    /** The Bluetooth radio is connected and taking frames. */
    boolean tncOpen() {
        BtTnc t = tnc;
        return running && btMode && t != null && t.isOpen() || closing && t != null && t.isOpen();
    }

    // The UV-Pro takes one Bluetooth link at a time, so the KISS link steps aside while the frequency is set.
    private static final int RUN = 0, STEP_ASIDE = 1, ASIDE = 2, COME_BACK = 3;
    private volatile int turn = RUN;

    /** Closes the KISS link but keeps the monitor running. Blocking. False if it couldn't. */
    boolean stepAside() throws InterruptedException {
        if (!tncOpen() || closing) return false;
        turn = STEP_ASIDE;
        for (int i = 0; i < 100 && running && turn != ASIDE; i++) Thread.sleep(50);
        if (turn != ASIDE) turn = RUN;                 // it never got to it: carry on as before
        return running && turn == ASIDE;
    }

    /** Opens the KISS link again. Blocking. False when it didn't come back (the monitor then stops by itself). */
    boolean comeBack() throws InterruptedException {
        if (turn == RUN) return tncOpen();
        turn = COME_BACK;
        for (int i = 0; i < 1200 && running && turn != RUN; i++) Thread.sleep(50);
        return running && turn == RUN && tncOpen();
    }

    private volatile boolean closing;               // stopping, but the Bluetooth link is still open

    /** The control service, when it's on the connection KISS is using. Null otherwise. */
    RadioControl sharedControl() {
        BtTnc t = tnc;
        return t instanceof BtTnc.Ble && ((BtTnc.Ble) t).controlUp() ? new RadioControl((BtTnc.Ble) t) : null;
    }

    android.bluetooth.BluetoothDevice tncDevice() {
        BtTnc t = tnc;
        return t == null ? null : t.device();
    }

    /** News about the radio's frequency: on the screen, and in the terminal so it's there later. */
    void tuneNotice(String text, boolean bad) {
        session.add("*** " + text, bad ? TermSession.Kind.ERR : TermSession.Kind.SYS);
        notifyTerminal();
        notice(text, bad);
    }

    public boolean btMode() {
        return btMode;
    }

    public String btName() {
        return btName;
    }

    /** Bluetooth TNC instead of the DigiRig. Takes effect next time the monitor starts. */
    public void configureLink(boolean bluetooth, String address, String name, boolean le) {
        btMode = bluetooth;
        btLe = le;
        btAddr = address == null ? "" : address;
        btName = name == null ? "" : name;
    }

    /** Complete received lines go to the node tracker. */
    private void feedTracker(String text) {
        synchronized (rxLine) {
            for (int i = 0; i < text.length(); i++) {
                char c = text.charAt(i);
                if (c == '\r' || c == '\n') {
                    if (rxLine.length() > 0) tracker.onLine(rxLine.toString());
                    rxLine.setLength(0);
                } else if (rxLine.length() < 400) {
                    rxLine.append(c);
                }
            }
        }
    }

    /** The node or BBS at the far end of the chain right now (for the prompt). */
    public String currentNode() {
        String c = tracker.current();
        return c.isEmpty() ? link.remote() : c;
    }

    /** Saved session files, newest first. */
    public List<File> sessionFiles() {
        return log == null ? new ArrayList<>() : log.files();
    }

    public boolean scriptRunning() {
        return runner.active();
    }

    public String scriptName() {
        return runner.name();
    }

    public void stopScript() {
        runner.cancel("stopped");
        pendingRouteName = null;
    }

    /**
     * Run a saved route: connect to the first station (if needed), then type each hop,
     * waiting for "Connected to" before the next. Returns like connect().
     */
    public String startRoute(Context c, String name, TermSession.Target first, List<String> hops, String myCall) {
        if (runner.active()) return "A route or message is already running - /stop first";
        if (link.isConnected() && link.remote().equals(first.call)) {
            runner.start(name, ScriptRunner.routeSteps(hops));
            return null;
        }
        if (!link.isIdle()) return "Connected to " + link.remote() + " - /d first, then run the route";
        pendingRouteName = name;
        pendingRouteHops = hops;
        pendingRouteFirst = first.call;
        session.add("*** " + name + ": starting at " + first.describe(), TermSession.Kind.SYS);
        String r = connect(c, first, myCall);
        if (r != null && !r.equals("START")) pendingRouteName = null;
        return r;
    }

    /** Send a BBS message on the open connection (you must already be at the BBS prompt). */
    public String sendMessage(String cmd, String to, String subject, String body) {
        if (!link.isConnected()) return "Connect to the BBS first";
        if (runner.active()) return "A route or message is already running - /stop first";
        runner.start("Message to " + to.toUpperCase(Locale.US), ScriptRunner.messageSteps(cmd, to, subject, body));
        return null;
    }

    public synchronized void setListener(Listener l) {
        listener = l;
    }

    public List<Entry> history() {
        synchronized (history) {
            return new ArrayList<>(history);
        }
    }

    public void clearHistory() {
        synchronized (history) {
            history.clear();
        }
    }

    public boolean isRunning() {
        return running;
    }

    public String status() {
        return status;
    }

    /** Which audio input is in use, e.g. "DigiRig (USB Audio Device)", or "n/a". */
    public String input() {
        return input;
    }

    public int sampleRate() {
        return sampleRate;
    }

    public int frameCount() {
        return frameCount;
    }

    // ================================================================ terminal

    public TermSession session() {
        return session;
    }

    public Ax25Link link() {
        return link;
    }

    public String[] via() {
        return via;
    }

    public long connectedSince() {
        return connectedSince;
    }

    public boolean transmitting() {
        Transmitter t = tx;
        return t != null && t.isTransmitting();
    }

    /** Android is giving us pure silence (another app holds the audio input). */
    public boolean silent() {
        return silent;
    }

    public int echoes() {
        return echoes;
    }

    /** Where the last transmission's audio actually went. */
    public String txOut() {
        return txOut;
    }

    public boolean txOutUsb() {
        return txOutUsb;
    }

    public boolean recording() {
        return recBuf != null;
    }

    public boolean termMonitor() {
        return termMonitor;
    }

    public boolean toggleTermMonitor() {
        termMonitor = !termMonitor;
        return termMonitor;
    }

    /** Settings from CONFIG. */
    public synchronized void configure(Context c, int txDelayMs, int txTailMs, int levelPercent, boolean rtsPtt,
                                       String rxSrc) {
        appCtx = c.getApplicationContext();
        loadHeard();
        if (log == null) {
            log = new SessionLog(appCtx);
            session.setSink(log::line);
        }
        if (tx == null) tx = new Transmitter(c, txHooks);
        tx.txDelayMs = txDelayMs;
        tx.txTailMs = txTailMs;
        tx.levelPercent = levelPercent;
        this.txDelayMs = txDelayMs;
        this.txTailMs = txTailMs;
        tx.useRts = rtsPtt;
        rxSource = rxSrc;
    }

    /** An APRS UI frame to the APRS tocall. Returns an error or null. */
    String sendUi(String from, String[] path, String info) {
        if (from == null || from.isEmpty()) return "no APRS call set";
        if (!running) return "the monitor isn't running";
        if (btMode) {
            BtTnc t = tnc;
            if (t == null || !t.isOpen()) return "the Bluetooth TNC isn't connected";
            RadioTune rt = RadioTune.ifUsed();
            if (rt != null && rt.heldForAprs() != null) return rt.heldForAprs();
        } else {
            Transmitter t = tx;
            if (t == null) return "the monitor isn't running";
            String err = t.preparePtt();
            if (err != null) return err;
        }
        byte[] f = Ax25Frame.encode(Aprs.TOCALL, from, path, true, 0x03, 0xF0,
                info.getBytes(StandardCharsets.ISO_8859_1));
        if (sendFrame(f)) logFrame(f, true);
        return null;
    }

    /** One UI frame to TEST, so the node's Direwolf log shows how it hears us. Returns an error or null. */
    public String sendTest(String myCall) {
        if (myCall == null || myCall.isEmpty()) return "Set your terminal call first";
        if (!running) return "Start the monitor first (MONITOR 1)";
        if (btMode) {
            if (tnc == null || !tnc.isOpen()) return "The Bluetooth TNC isn't connected yet";
            if (txHeld() != null) return "Not sent: " + txHeld();
        } else {
            if (tx == null) return "Start the monitor first (MONITOR 1)";
            String err = tx.preparePtt();
            if (err != null) return err;
        }
        byte[] f = Ax25Frame.encode("TEST", myCall, null, true, 0x03, 0xF0,
                ("PocketPacket test from " + myCall).getBytes(StandardCharsets.US_ASCII));
        if (sendFrame(f)) logFrame(f, true);
        return null;
    }

    /** Start recording 30 s of exactly what the decoder hears. */
    public String startRecording() {
        if (!running || sampleRate == 0) return "Start the monitor first (MONITOR 1)";
        if (recBuf != null) return "Already recording";
        recPos = 0;
        recBuf = new short[sampleRate * 30];
        return null;
    }

    /**
     * Connect the terminal. Returns null when the connect is under way, "START" when the
     * monitor must be started first (the connect then happens by itself), or an error message.
     */
    public String connect(Context c, TermSession.Target t, String myCall) {
        if (myCall == null || myCall.isEmpty()) return "Set your terminal call sign first:  /call N0CALL-7";
        if (t.call.equals(myCall)) return t.call + " is this terminal's own call sign - pick another SSID with /call";
        if (!link.isIdle()) return "Already connected to " + link.remote() + " - type /d first";
        synchronized (pendingLock) {
            if (!running) {
                pending = t;
                pendingCall = myCall;
                session.add("*** Starting the radio ...", TermSession.Kind.SYS);
                notifyTerminal();
                return "START";
            }
        }
        return doConnect(t, myCall);
    }

    private String doConnect(TermSession.Target t, String myCall) {
        if (!btMode) {
            String err = tx.preparePtt();
            if (err != null) return err;
        }
        via = t.via;
        link.connect(myCall, t.call, t.via);
        session.add("*** Connecting to " + t.describe() + " ...", TermSession.Kind.SYS);
        notifyTerminal();
        return null;
    }

    /** A line typed while connected. */
    public boolean sendLine(String text) {
        return sendLine2(text);
    }

    private boolean sendLine2(String text) {
        if (!link.isConnected() || wl != null) return false;     // Winlink has the link
        tracker.onTyped(text);
        link.send((text + "\r").getBytes(StandardCharsets.ISO_8859_1));
        return true;
    }

    public boolean disconnect() {
        if (link.isIdle()) return false;
        link.disconnect();
        return true;
    }

    private final Transmitter.Hooks txHooks = new Transmitter.Hooks() {
        @Override
        public boolean channelBusy() {
            AfskDemodulator d = demod;
            return d != null && d.dcd();
        }

        @Override
        public void onTxRoute(String device, boolean usb) {
            txOut = device;
            txOutUsb = usb;
            if (!usb && !txRouteWarned) {
                txRouteWarned = true;
                session.add("Transmit audio went to \"" + device + "\", not the DigiRig. The radio keyed up "
                        + "but sent no data. Unplug the DigiRig, plug it back in, and stop/start the monitor.",
                        TermSession.Kind.ERR);
                notifyTerminal();
                notice("Transmit audio went to " + device + ", not the DigiRig", true);
            }
            if (usb) txRouteWarned = false;
        }

        @Override
        public void onTx(boolean on) {
            if (!on) txEndAt = SystemClock.elapsedRealtime();
            main.post(() -> {
                Listener l = listener;
                if (l != null) l.onTx(on);
            });
        }

        @Override
        public void onTxError(String message) {
            session.add(message, TermSession.Kind.ERR);
            notifyTerminal();
        }
    };

    private void notice(String text, boolean bad) {
        main.post(() -> {
            Listener l = listener;
            if (l != null) l.onNotice(text, bad);
        });
    }

    private void notifyTerminal() {
        main.post(() -> {
            Listener l = listener;
            if (l != null) l.onTerminal();
        });
    }

    /** Lets the other HRL apps take the Bluetooth radio (RadioHandoff). */
    static final RadioHandoff.Holder HANDOFF = new RadioHandoff.Holder() {
        @Override
        public boolean holding() {
            return get().btHeld.get() > 0;
        }

        @Override
        public String address() {
            return get().btAddr;
        }

        @Override
        public String name() {
            return get().btName;
        }

        @Override
        public String busy() {
            PacketMonitor m = get();
            if (m.wl != null) return "moving Winlink mail";
            return m.link.isIdle() ? null : "in a session with " + m.link.remote();
        }

        @Override
        public boolean locked() {
            RadioTune t = RadioTune.ifUsed();
            return t != null && t.writing();         // the radio's frequency is being set
        }

        @Override
        public void release(Context c) {
            RadioTune t = RadioTune.ifUsed();
            if (t != null) t.hurry();                // the other app only waits a few seconds
            MonitorService.stop(c);
        }
    };

    // ================================================================ start / stop

    public synchronized void start(Context context) {
        if (running) return;
        running = true;
        final Context app = context.getApplicationContext();
        if (tx == null) tx = new Transmitter(app, txHooks);
        if (btMode) btHeld.incrementAndGet();
        thread = btMode ? new Thread(() -> {
            try {
                runTnc(app);
            } finally {
                btHeld.decrementAndGet();
            }
        }, "PocketPacket-tnc")
                : new Thread(() -> runCapture(app), "PocketPacket-audio");
        thread.setPriority(Thread.MAX_PRIORITY);
        thread.start();
        aprs.updateGps(app, true);
        if (aprs.enabled) aprs.announce(true);
    }

    public void stop() {
        running = false;
        if (btHeld.get() > 0 && tnc == null) BtTnc.cancelConnect();     // still connecting: don't wait it out
        Thread t = thread;
        if (t != null) {
            try {
                t.join(1500);
            } catch (InterruptedException ignored) {
            }
        }
        thread = null;
        if (aprs.enabled) aprs.announce(false);
        postStatus("Stopped", false);
    }

    /** Finds the DigiRig (or any USB audio input). */
    static AudioDeviceInfo findUsbInput(Context ctx) {
        AudioManager am = (AudioManager) ctx.getSystemService(Context.AUDIO_SERVICE);
        for (AudioDeviceInfo d : am.getDevices(AudioManager.GET_DEVICES_INPUTS)) {
            int t = d.getType();
            if (t == AudioDeviceInfo.TYPE_USB_DEVICE || t == AudioDeviceInfo.TYPE_USB_HEADSET) {
                return d;
            }
        }
        return null;
    }

    private void runCapture(Context ctx) {
        AudioManager am = (AudioManager) ctx.getSystemService(Context.AUDIO_SERVICE);
        // raw = UNPROCESSED (no AGC / noise suppression), voice = VOICE_RECOGNITION (also meant to be
        // unprocessed), mic = MIC (what many apps use; may have AGC). Different phones behave differently.
        int source;
        switch (rxSource) {
            case "mic": source = MediaRecorder.AudioSource.MIC; break;
            case "voice": source = MediaRecorder.AudioSource.VOICE_RECOGNITION; break;
            default:
                source = "true".equals(am.getProperty(AudioManager.PROPERTY_SUPPORT_AUDIO_SOURCE_UNPROCESSED))
                        ? MediaRecorder.AudioSource.UNPROCESSED : MediaRecorder.AudioSource.VOICE_RECOGNITION;
                break;
        }

        AudioDeviceInfo usb = findUsbInput(ctx);
        AudioRecord rec = null;
        int rate = 0;
        for (int r : RATES) {
            int min = AudioRecord.getMinBufferSize(r, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT);
            if (min <= 0) continue;
            try {
                AudioRecord a = new AudioRecord(source, r, AudioFormat.CHANNEL_IN_MONO,
                        AudioFormat.ENCODING_PCM_16BIT, Math.max(min * 4, r));
                if (a.getState() == AudioRecord.STATE_INITIALIZED) {
                    rec = a;
                    rate = r;
                    break;
                }
                a.release();
            } catch (Exception e) {
                Log.w(TAG, "rate " + r + " failed", e);
            }
        }
        if (rec == null) {
            running = false;
            failPending("Could not open audio input. Is the audio permission allowed?");
            postStatus("Could not open audio input. Is microphone permission allowed?", false);
            return;
        }
        if (usb != null) rec.setPreferredDevice(usb);

        AfskDemodulator dm = new AfskDemodulator(rate, this::onFrameBytes);
        short[] buf = new short[rate / 20];   // 50 ms blocks
        try {
            rec.startRecording();
        } catch (Exception e) {
            running = false;
            rec.release();
            failPending("Audio start failed: " + e.getMessage());
            postStatus("Audio start failed: " + e.getMessage(), false);
            return;
        }
        demod = dm;

        String input;
        AudioDeviceInfo routed = Build.VERSION.SDK_INT >= 24 ? rec.getRoutedDevice() : null;
        if (routed != null && (routed.getType() == AudioDeviceInfo.TYPE_USB_DEVICE
                || routed.getType() == AudioDeviceInfo.TYPE_USB_HEADSET)) {
            input = "DigiRig (" + routed.getProductName() + ")";
        } else if (usb != null) {
            input = "USB audio requested, routed to " + (routed == null ? "?" : routed.getProductName());
        } else {
            input = "Phone mic (DigiRig not found)";
        }
        String src = source == MediaRecorder.AudioSource.UNPROCESSED ? "raw"
                : source == MediaRecorder.AudioSource.MIC ? "mic" : "voice";
        this.input = input;
        this.sampleRate = rate;
        tx.start();
        postStatus("Listening: " + input + ", " + rate + " Hz " + src, true);

        runPending();

        int levelTick = 0;
        int peak = 0;
        int clipped = 0;
        long zeroSince = -1;
        silent = false;
        while (running) {
            int n = rec.read(buf, 0, buf.length);
            if (n < 0) {
                postStatus("Audio read error " + n + " (DigiRig unplugged?)", false);
                break;
            }
            boolean allZero = true;
            for (int i = 0; i < n; i++) {
                int v = Math.abs(buf[i]);
                if (v > peak) peak = v;
                if (v >= 32000) clipped++;
                if (v != 0) allZero = false;
            }
            // Android hands an app exact digital silence when another app has taken the audio input.
            long now = SystemClock.elapsedRealtime();
            if (allZero && n > 0) {
                if (zeroSince < 0) zeroSince = now;
                if (!silent && now - zeroSince > 4000) {
                    silent = true;
                    notice("PocketPacket is getting no audio. Another app (recorder, APRSdroid, a call) has the input.", true);
                }
            } else {
                zeroSince = -1;
                silent = false;
            }
            recordBlock(buf, n);
            dm.process(buf, n);
            link.tick();
            runner.tick();
            aprs.tick();
            if (++levelTick >= 4) {        // ~5 updates per second
                final int pct = Math.min(100, peak * 100 / 32767);
                // a few full-scale samples are harmless; call it clipping when it's sustained
                final boolean clip = clipped > (buf.length * 4) / 200;
                main.post(() -> {
                    Listener l = listener;
                    if (l != null) l.onLevel(pct, clip);
                });
                levelTick = 0;
                peak = 0;
                clipped = 0;
            }
        }
        demod = null;
        if (recBuf != null) saveRecording();
        link.abort();
        tx.stop();
        try {
            rec.stop();
        } catch (Exception ignored) {
        }
        rec.release();
        running = false;
    }

    /** The radio didn't start (permission refused): forget the connect that was waiting for it. */
    public void cancelPending() {
        failPending("*** Not connecting - the radio couldn't start");
    }

    /** A connect that was waiting for the radio to start. */
    private void runPending() {
        TermSession.Target p;
        String pc;
        synchronized (pendingLock) {
            p = pending;
            pc = pendingCall;
            pending = null;
        }
        if (p != null) {
            String err = doConnect(p, pc);
            if (err != null) {
                session.add(err, TermSession.Kind.ERR);
                notifyTerminal();
            }
        }
    }

    /** Bluetooth TNC mode: the TNC does modem, PTT and channel access; we speak KISS. */
    private void runTnc(Context ctx) {
        String name = btName.isEmpty() ? btAddr : btName;
        if (btAddr.isEmpty()) {
            running = false;
            failPending("Pick your Bluetooth TNC first (RADIO 9)");
            postStatus("No Bluetooth TNC picked (RADIO 9)", false);
            return;
        }
        // An earlier connection may still be putting the radio back (up to 6 s): let it finish first
        for (int i = 0; i < 70 && btHeld.get() > 1 && running; i++) SystemClock.sleep(100);
        input = "Bluetooth TNC (connecting to " + name + ")";
        sampleRate = 0;
        final RadioTune tune = RadioTune.isUvPro(btName) ? RadioTune.get(ctx) : null;
        turn = RUN;
        postStatus("Connecting to Bluetooth TNC " + name + " ...", true);
        final boolean[] lost = {false};
        final BtTnc.Listener ears = new BtTnc.Listener() {
            @Override
            public void onFrame(byte[] ax25) {
                onFrameBytes(ax25);
            }

            @Override
            public void onClosed(String why) {
                lost[0] = true;
            }
        };
        final String at = btAddr;
        final boolean le = btLe;
        // A UV-Pro: one BLE connection for packet and tuning, if it can be had
        BtTnc.Result r = tune == null ? null : BtTnc.openBoth(ctx, at, ears, step -> postStatus(step, true));
        if (r != null && running) tnc = r.tnc;
        // puts the radio back before anything is sent, if a drop left it tuned
        if (tune != null && running) tune.beforeOpen(at);
        if (r == null && running) r = BtTnc.open(ctx, at, name, le, ears, step -> postStatus(step, true));
        if (r == null) r = new BtTnc.Result(null, "stopped");
        if (r.tnc == null || !running) {
            if (r.tnc != null) r.tnc.close();
            tnc = null;
            running = false;
            String why = r.error == null ? "stopped" : r.error;
            failPending(why);
            postStatus(why, false);
            return;
        }
        tnc = r.tnc;
        input = "Bluetooth TNC (" + name + ", " + r.tnc.kind() + ")";
        tncTiming(r.tnc);
        postStatus("Listening: " + input, true);
        if (tune != null) tune.onConnected();
        runPending();

        boolean aside = false;                           // we closed the link ourselves, for the control link
        while (running && (tnc.isOpen() || turn != RUN)) {
            if (turn == STEP_ASIDE) {
                tnc.close();
                aside = true;
                postStatus("Setting the radio's frequency ...", true);
                turn = ASIDE;
            }
            if (turn == ASIDE) {
                SystemClock.sleep(50);
                continue;
            }
            if (turn == COME_BACK) {
                BtTnc.Result b = null;
                for (int i = 0; i < 3 && running && (b == null || b.tnc == null); i++) {
                    SystemClock.sleep(i == 0 ? 600 : 1500);      // the radio needs a moment between links
                    b = BtTnc.open(ctx, at, name, le, ears, step -> postStatus(step, true));
                }
                if (b == null || b.tnc == null) {
                    lost[0] = true;
                    break;
                }
                tnc = b.tnc;
                tncTiming(b.tnc);
                aside = false;
                postStatus("Listening: " + input, true);
                turn = RUN;
            }
            link.tick();
            runner.tick();
            aprs.tick();
            try {
                Thread.sleep(50);
            } catch (InterruptedException e) {
                break;
            }
        }
        boolean dropped = lost[0] || !tnc.isOpen() && !aside;
        boolean wanted = running;                        // nobody asked it to stop
        link.abort();
        if (tune != null) {
            if (dropped) tune.onGone();
            else {
                if (tune.takesTurns()) tnc.close();
                closing = true;
                tune.beforeClose();                      // puts the radio back before anyone else gets it
                closing = false;
            }
        }
        tnc.close();
        tnc = null;
        if (thread == null || thread == Thread.currentThread()) running = false;     // not a newer connection's
        dropped &= wanted;
        if (dropped) {
            notice("The Bluetooth TNC disconnected", true);
            postStatus("Bluetooth TNC disconnected. Is it on and in range?", false);
        }
    }

    /** TNC timing, in KISS units of 10 ms. */
    private void tncTiming(BtTnc t) {
        t.write(Kiss.encodeParam(Kiss.TXDELAY, txDelayMs / 10));
        t.write(Kiss.encodeParam(Kiss.PERSIST, 63));
        t.write(Kiss.encodeParam(Kiss.SLOTTIME, 10));
        t.write(Kiss.encodeParam(Kiss.TXTAIL, Math.max(1, txTailMs / 10)));
    }

    private void failPending(String why) {
        synchronized (pendingLock) {
            if (pending == null) return;
            pending = null;
        }
        session.add(why, TermSession.Kind.ERR);
        notifyTerminal();
    }

    /** Our own transmission coming back through the DigiRig cable (crosstalk)? */
    private boolean isEcho(byte[] bytes) {
        Transmitter t = tx;
        long now = SystemClock.elapsedRealtime();
        if ((t != null && t.isTransmitting()) || now - txEndAt < 250) return true;   // the tail of our own audio
        // later: only an exact copy of something we sent (a real reply from the node is always different)
        long h = Arrays.hashCode(bytes) * 31L + bytes.length;
        synchronized (sentHash) {
            for (int i = 0; i < sentHash.length; i++) {
                if (sentHash[i] == h && now - sentAt[i] < 5000) return true;
            }
        }
        return false;
    }

    private void rememberSent(byte[] bytes) {
        long h = Arrays.hashCode(bytes) * 31L + bytes.length;
        synchronized (sentHash) {
            sentHash[sentIdx] = h;
            sentAt[sentIdx] = SystemClock.elapsedRealtime();
            sentIdx = (sentIdx + 1) % sentHash.length;
        }
    }

    private void onFrameBytes(byte[] bytes) {
        if (isEcho(bytes)) {
            echoes++;
            return;
        }
        Ax25Frame f = Ax25Frame.parse(bytes);
        if (f != null) {
            heard.heard(f, System.currentTimeMillis());
            saveHeard(false);
        }
        boolean ours = f != null && link.onFrame(f);
        if (!ours && f != null) aprs.onFrame(f);
        if (termMonitor && !ours && f != null) {
            session.add(f.header(), TermSession.Kind.MON);
            String text = f.infoText().trim();
            if (!text.isEmpty()) {
                for (String l : text.split("\n")) if (!l.trim().isEmpty()) session.add("  " + l, TermSession.Kind.MON);
            }
            String plain = aprsPlain(f);
            if (plain != null) session.add("  » " + plain, TermSession.Kind.MON);
            notifyTerminal();
        }
        logFrame(bytes, false);
    }

    /** APRS packets in plain English (null for anything else), for the monitor and packet log. */
    String aprsPlain(Ax25Frame f) {
        try {
            Aprs.Report r = Aprs.parse(f);
            if (r == null) return null;
            android.location.Location me = aprs.position();
            return Aprs.plain(r, me == null ? Double.NaN : me.getLatitude(), me == null ? Double.NaN : me.getLongitude());
        } catch (RuntimeException e) {
            return null;        // a malformed packet just shows raw
        }
    }

    private File heardFile() {
        return appCtx == null ? null : new File(appCtx.getFilesDir(), "heard.txt");
    }

    private synchronized void loadHeard() {
        if (heardLoaded || appCtx == null) return;
        heardLoaded = true;
        File f = heardFile();
        if (f == null || !f.exists()) return;
        try {
            byte[] b = java.nio.file.Files.readAllBytes(f.toPath());
            heard.load(new String(b, java.nio.charset.StandardCharsets.UTF_8), System.currentTimeMillis());
        } catch (IOException | RuntimeException ignored) {
            // start with an empty list
        }
    }

    /** Saves the HEARD list, at most once a minute unless forced. */
    void saveHeard(boolean force) {
        long now = System.currentTimeMillis();
        if (!force && now - heardSavedAt < 60_000L) return;
        heardSavedAt = now;
        File f = heardFile();
        if (f == null) return;
        final String text = heard.save(now);
        new Thread(() -> {
            try {
                File tmp = new File(f.getPath() + ".tmp");
                java.nio.file.Files.write(tmp.toPath(), text.getBytes(java.nio.charset.StandardCharsets.UTF_8));
                //noinspection ResultOfMethodCallIgnored
                tmp.renameTo(f);
            } catch (IOException | RuntimeException ignored) {
                // not worth bothering anyone about
            }
        }, "heard-save").start();
    }

    private void logFrame(byte[] bytes, boolean sent) {
        if (sent) rememberSent(bytes);
        Ax25Frame f = Ax25Frame.parse(bytes);
        StringBuilder hex = new StringBuilder();
        if (f == null) {
            for (byte b : bytes) hex.append(String.format(Locale.US, "%02X ", b & 0xFF));
        }
        String time = new SimpleDateFormat("HH:mm:ss", Locale.US).format(new Date());
        final Entry e = new Entry(time, f, hex.toString(), sent);
        synchronized (history) {
            if (!sent) frameCount++;
            history.add(e);
            if (history.size() > HISTORY) history.remove(0);
        }
        main.post(() -> {
            Listener l = listener;
            if (l != null) l.onFrame(e);
        });
    }

    private void recordBlock(short[] buf, int n) {
        short[] r = recBuf;
        if (r == null) return;
        int k = Math.min(n, r.length - recPos);
        System.arraycopy(buf, 0, r, recPos, k);
        recPos += k;
        if (recPos >= r.length) saveRecording();
    }

    /** Write the recording as a 16-bit mono WAV in Downloads (or the app's folder on old Android). */
    private void saveRecording() {
        final short[] r = recBuf;
        final int len = recPos;
        final int rate = sampleRate;
        recBuf = null;
        if (r == null || len == 0) return;
        new Thread(() -> {
            String name = "PocketPacket-" + new SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(new Date()) + ".wav";
            try {
                ByteBuffer b = ByteBuffer.allocate(44 + len * 2).order(ByteOrder.LITTLE_ENDIAN);
                b.put("RIFF".getBytes(StandardCharsets.US_ASCII)).putInt(36 + len * 2)
                        .put("WAVEfmt ".getBytes(StandardCharsets.US_ASCII)).putInt(16).putShort((short) 1)
                        .putShort((short) 1).putInt(rate).putInt(rate * 2).putShort((short) 2).putShort((short) 16)
                        .put("data".getBytes(StandardCharsets.US_ASCII)).putInt(len * 2);
                for (int i = 0; i < len; i++) b.putShort(r[i]);
                String where;
                if (Build.VERSION.SDK_INT >= 29) {
                    ContentValues v = new ContentValues();
                    v.put(MediaStore.MediaColumns.DISPLAY_NAME, name);
                    v.put(MediaStore.MediaColumns.MIME_TYPE, "audio/wav");
                    v.put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS);
                    Uri uri = appCtx.getContentResolver().insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, v);
                    if (uri == null) throw new IOException("couldn't create the file");
                    try (OutputStream o = appCtx.getContentResolver().openOutputStream(uri)) {
                        if (o == null) throw new IOException("couldn't open the file");
                        o.write(b.array());
                    }
                    where = "Downloads/" + name;
                } else {
                    File dir = appCtx.getExternalFilesDir(null);
                    File f = new File(dir, name);
                    try (FileOutputStream o = new FileOutputStream(f)) {
                        o.write(b.array());
                    }
                    where = f.getAbsolutePath();
                }
                notice("Saved " + (len / rate) + " s of audio: " + where, false);
            } catch (Exception e) {
                notice("Couldn't save the recording: " + e.getMessage(), true);
            }
        }, "PocketPacket-save").start();
    }

    private void postStatus(String s, boolean isRunning) {
        status = s;
        if (!isRunning) main.post(() -> aprs.updateGps(null, false));
        main.post(() -> {
            Listener l = listener;
            if (l != null) l.onStatus(s, isRunning);
        });
    }
}
