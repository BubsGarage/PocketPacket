package com.bubsgarage.pocketpacket;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.os.SystemClock;

import com.bubsgarage.pocketpacket.core.B2fSession;
import com.bubsgarage.pocketpacket.core.ByteStream;
import com.bubsgarage.pocketpacket.core.WlMailbox;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * Winlink: runs a B2F session with an RMS gateway over the radio (the AX.25 link) or with the
 * Winlink CMS over the internet (telnet), using the mailbox on the phone.
 */
public final class WinlinkEngine {
    public static final String UA_NAME = "PocketPacket";
    public static final String CMS_HOST = "server.winlink.org";
    public static final int CMS_PORT = 8772;
    public static final String CMS_PASSWORD = "CMSTelnet";    // the public telnet key, not your password
    public static final String EXTRA_INBOX = "wlInbox";
    private static final String CHANNEL = "winlink";

    public enum State { IDLE, CONNECTING, EXCHANGING, CLOSING }

    public interface Listener {
        void onWinlink();
    }

    static final class Line {
        final long t;
        final char kind;     // '>' sent, '<' received, '*' status, '!' error
        final String text;

        Line(char kind, String text) {
            this.t = System.currentTimeMillis();
            this.kind = kind;
            this.text = text;
        }
    }

    private static WinlinkEngine instance;

    static synchronized WinlinkEngine get(Context c) {
        if (instance == null) instance = new WinlinkEngine(c.getApplicationContext());
        return instance;
    }

    final WlMailbox mailbox;
    private final Context ctx;
    private final List<Line> log = new ArrayList<>();
    private volatile State state = State.IDLE;
    private volatile String status = "";
    private volatile boolean radio;
    private volatile String peer = "";
    private volatile Listener listener;
    private volatile Thread worker;
    private volatile Socket socket;
    private volatile ByteStream stream;
    private volatile boolean stopRequested;
    private volatile long lastRunAt;
    private volatile String lastResult = "";

    private final String version;

    private WinlinkEngine(Context c) {
        ctx = c;
        mailbox = new WlMailbox(new File(c.getFilesDir(), "winlink"));
        String v = "0";
        try {
            v = c.getPackageManager().getPackageInfo(c.getPackageName(), 0).versionName;
        } catch (Exception ignored) {
        }
        version = v == null ? "0" : v;
    }

    void setListener(Listener l) {
        listener = l;
    }

    State state() {
        return state;
    }

    boolean busy() {
        return state != State.IDLE;
    }

    boolean overRadio() {
        return radio;
    }

    String status() {
        return status;
    }

    String peer() {
        return peer;
    }

    String lastResult() {
        return lastResult;
    }

    long lastRunAt() {
        return lastRunAt;
    }

    synchronized List<Line> lines() {
        return new ArrayList<>(log);
    }

    synchronized void clearLog() {
        log.clear();
    }

    private void add(char kind, String text) {
        synchronized (this) {
            log.add(new Line(kind, text));
            while (log.size() > 1500) log.remove(0);
        }
        if (kind == '*' || kind == '!') status = text;
        changed();
    }

    private void changed() {
        Listener l = listener;
        if (l != null) l.onWinlink();
    }

    // ================================================================ settings

    static final class Settings {
        String call = "", password = "", locator = "", gateway = "";
        String[] via = new String[0];
    }

    // ================================================================ radio

    /** Connect to an RMS gateway over the radio. Returns an error or null. */
    String startRadio(Settings s) {
        if (busy()) return "A Winlink session is already running";
        String err = check(s);
        if (err != null) return err;
        if (s.gateway.isEmpty()) return "Set the gateway first (WINLINK 7), for example N0CALL-10";
        PacketMonitor m = PacketMonitor.get();
        if (!m.isRunning()) return "Start the monitor first (MONITOR 1)";
        if (!m.link().isIdle()) return "The radio link is busy (" + m.link().remote() + "). Disconnect the terminal first";
        stopRequested = false;
        radio = true;
        peer = s.gateway;
        final ByteStream in = new ByteStream();
        stream = in;
        state = State.CONNECTING;
        lastRunAt = System.currentTimeMillis();
        add('*', "Calling " + s.gateway + (s.via.length > 0 ? " via " + String.join(",", s.via) : "") + " as " + s.call + " ...");
        err = m.winlinkConnect(s.call, s.gateway, s.via, in, new PacketMonitor.WinlinkLink() {
            @Override
            public void up() {
                startSession(s, in, data -> {
                    if (!PacketMonitor.get().link().isConnected()) throw new IOException("the radio link is down");
                    PacketMonitor.get().link().send(data);
                }, 180_000);
            }

            @Override
            public void down(String why) {
                in.close(why);
                if (state == State.CONNECTING) finish(false, stopRequested ? "Stopped" : why, !stopRequested);
            }
        });
        if (err != null) {
            stream = null;
            state = State.IDLE;
            add('!', err);
            return err;
        }
        return null;
    }

    // ================================================================ internet

    /** Connect to the Winlink CMS over the internet (telnet). */
    String startInternet(Settings s) {
        if (busy()) return "A Winlink session is already running";
        String err = check(s);
        if (err != null) return err;
        stopRequested = false;
        radio = false;
        peer = "CMS";
        final ByteStream in = new ByteStream();
        stream = in;
        state = State.CONNECTING;
        lastRunAt = System.currentTimeMillis();
        add('*', "Connecting to " + CMS_HOST + " over the internet ...");
        Thread t = new Thread(() -> {
            Socket sock = new Socket();
            socket = sock;
            try {
                sock.connect(new InetSocketAddress(CMS_HOST, CMS_PORT), 20_000);
                sock.setSoTimeout(0);
                final InputStream is = sock.getInputStream();
                final OutputStream os = sock.getOutputStream();
                Thread reader = new Thread(() -> {
                    byte[] b = new byte[4096];
                    try {
                        int n;
                        while ((n = is.read(b)) > 0) in.feed(b, 0, n);
                        in.close("the CMS closed the connection");
                    } catch (IOException e) {
                        in.close("connection lost (" + e.getMessage() + ")");
                    }
                }, "wl-reader");
                reader.start();
                // telnet login: "Callsign :" then "Password :"
                StringBuilder sb = new StringBuilder();
                long end = SystemClock.elapsedRealtime() + 30_000;
                boolean done = false;
                while (!done) {
                    int c = in.read(Math.max(1, end - SystemClock.elapsedRealtime()));
                    if (c == '\r' || c == '\n') {
                        sb.setLength(0);
                        continue;
                    }
                    sb.append((char) c);
                    String l = sb.toString().trim().toLowerCase(Locale.US);
                    if (l.startsWith("callsign") && l.endsWith(":")) {
                        os.write((s.call + "\r").getBytes(StandardCharsets.ISO_8859_1));
                        os.flush();
                        sb.setLength(0);
                    } else if (l.startsWith("password") && l.endsWith(":")) {
                        os.write((CMS_PASSWORD + "\r").getBytes(StandardCharsets.ISO_8859_1));
                        os.flush();
                        done = true;
                    }
                }
                runSession(s, in, data -> {
                    os.write(data);
                    os.flush();
                }, 120_000);
            } catch (IOException e) {
                finish(false, stopRequested ? "Stopped" : "Couldn't reach the CMS: " + e.getMessage(), true);
            } finally {
                try {
                    sock.close();
                } catch (IOException ignored) {
                }
                socket = null;
            }
        }, "wl-telnet");
        worker = t;
        t.start();
        return null;
    }

    private String check(Settings s) {
        if (s.call.isEmpty()) return "Set your Winlink call sign first (WINLINK 8)";
        if (s.password.isEmpty()) return "Set your Winlink password first (WINLINK 8)";
        return null;
    }

    // ================================================================ the session

    interface Out {
        void write(byte[] data) throws IOException;
    }

    /** Radio: the link is up; run the session on its own thread. */
    private void startSession(Settings s, ByteStream in, Out out, long timeout) {
        Thread t = new Thread(() -> runSession(s, in, out, timeout), "wl-session");
        worker = t;
        t.start();
    }

    private void runSession(Settings s, ByteStream in, Out out, long timeout) {
        state = State.EXCHANGING;
        add('*', "Connected to " + peer + ". Exchanging mail ...");
        mailbox.newSession();
        B2fSession session = new B2fSession(s.call, radio ? s.gateway : "WL2K", s.locator, UA_NAME,
                version, s.password, in, new B2fSession.Io() {
            @Override
            public void write(byte[] data) throws IOException {
                out.write(data);
            }

            @Override
            public void trace(String line, boolean o) {
                add(o ? '>' : '<', line);
            }

            @Override
            public void status(String text) {
                add('*', text);
            }
        }, mailbox);
        session.timeoutMs = timeout;
        try {
            B2fSession.Result r = session.run();
            StringBuilder msg = new StringBuilder("Done: ");
            msg.append(r.sent.size()).append(" sent, ").append(r.received.size()).append(" received");
            if (!r.pending.isEmpty()) msg.append(", ").append(r.pending.size()).append(" still waiting at the CMS");
            for (String p : r.pending) add('*', "Waiting: " + p);
            closeLink(in);
            finish(true, msg.toString(), false);
            if (!r.received.isEmpty()) notifyMail(r.received.size());
        } catch (B2fSession.RemoteError e) {
            closeLink(in);
            finish(false, (e.isLoginFailure() ? "Login failed: " : "Gateway said: ") + e.getMessage(), true);
        } catch (IOException e) {
            closeLink(in);
            finish(false, stopRequested ? "Stopped" : "Stopped early: " + e.getMessage(), true);
        }
    }

    /** Let what we sent get through, give the gateway a moment to hang up, then hang up ourselves. */
    private void closeLink(ByteStream in) {
        state = State.CLOSING;
        changed();
        if (radio) {
            PacketMonitor m = PacketMonitor.get();
            long end = SystemClock.elapsedRealtime() + 60_000;
            while (m.link().isConnected() && (m.link().unacked() > 0 || m.link().queuedBytes() > 0)
                    && SystemClock.elapsedRealtime() < end && !stopRequested) {
                SystemClock.sleep(200);
            }
            end = SystemClock.elapsedRealtime() + 10_000;
            while (m.link().isConnected() && SystemClock.elapsedRealtime() < end && !stopRequested) {
                SystemClock.sleep(200);
            }
            if (!m.link().isIdle()) m.disconnect();
            m.winlinkDone();
        } else {
            Socket sock = socket;
            if (sock != null) {
                try {
                    sock.close();
                } catch (IOException ignored) {
                }
            }
        }
        in.close(null);
    }

    private void finish(boolean ok, String text, boolean error) {
        if (radio && state == State.CONNECTING) PacketMonitor.get().winlinkDone();
        lastResult = text;
        stream = null;
        worker = null;
        state = State.IDLE;
        add(error ? '!' : '*', text);
        saveLog();
    }

    /** Stop now: hang up the link or socket. */
    void stop() {
        if (!busy()) return;
        stopRequested = true;
        add('*', "Stopping ...");
        ByteStream s = stream;
        if (s != null) s.close("stopped");
        if (radio) {
            PacketMonitor m = PacketMonitor.get();
            if (!m.link().isIdle()) m.disconnect();
        } else {
            Socket sock = socket;
            if (sock != null) {
                try {
                    sock.close();
                } catch (IOException ignored) {
                }
            }
        }
    }

    private void saveLog() {
        try {
            File f = new File(new File(ctx.getFilesDir(), "winlink"), "last-session.txt");
            SimpleDateFormat t = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US);
            StringBuilder sb = new StringBuilder();
            for (Line l : lines()) sb.append(t.format(new Date(l.t))).append(' ').append(l.kind).append(' ').append(l.text).append('\n');
            try (FileOutputStream o = new FileOutputStream(f)) {
                o.write(sb.toString().getBytes(StandardCharsets.UTF_8));
            }
        } catch (IOException ignored) {
        }
    }

    private void notifyMail(int n) {
        try {
            NotificationManager nm = ctx.getSystemService(NotificationManager.class);
            nm.createNotificationChannel(new NotificationChannel(CHANNEL, "Winlink mail", NotificationManager.IMPORTANCE_DEFAULT));
            PendingIntent open = PendingIntent.getActivity(ctx, 77,
                    new Intent(ctx, MainActivity.class).putExtra(EXTRA_INBOX, true).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
                    PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
            Notification note = new Notification.Builder(ctx, CHANNEL)
                    .setSmallIcon(R.drawable.ic_stat_packet)
                    .setContentTitle("Winlink: " + n + " new message" + (n == 1 ? "" : "s"))
                    .setContentText("Tap to open the inbox")
                    .setContentIntent(open)
                    .setAutoCancel(true)
                    .build();
            nm.notify(2000, note);
        } catch (Exception ignored) {
        }
    }
}
