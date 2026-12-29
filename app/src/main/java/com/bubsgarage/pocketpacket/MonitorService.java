package com.bubsgarage.pocketpacket;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.IBinder;
import android.os.PowerManager;

/** Keeps the monitor running with the screen off (foreground service, microphone type). */
public class MonitorService extends Service {
    private static final String CHANNEL = "monitor";
    private static final int NOTIFY_ID = 1;
    private PowerManager.WakeLock wakeLock;

    public static void start(Context ctx) {
        Intent i = new Intent(ctx, MonitorService.class);
        ctx.startForegroundService(i);
    }

    public static void stop(Context ctx) {
        ctx.stopService(new Intent(ctx, MonitorService.class));
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        String cmd = CommanderLink.command(intent);
        if (cmd != null) command(cmd);
        else if (foreground()) run();
        return START_NOT_STICKY;
    }

    private Notification notification() {
        NotificationManager nm = getSystemService(NotificationManager.class);
        nm.createNotificationChannel(new NotificationChannel(CHANNEL, "Packet monitor",
                NotificationManager.IMPORTANCE_LOW));

        PendingIntent open = PendingIntent.getActivity(this, 0,
                new Intent(this, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
                PendingIntent.FLAG_IMMUTABLE);
        return new Notification.Builder(this, CHANNEL)
                .setSmallIcon(R.drawable.ic_stat_packet)
                .setContentTitle("PocketPacket")
                .setContentText((PacketMonitor.get().aprs.enabled ? "APRS: " : "") + (PacketMonitor.get().btMode() ? "Connected to the Bluetooth TNC" : "Monitoring packet"))
                .setContentIntent(open)
                .setOngoing(true)
                .build();
    }

    /** Become a foreground service. False when Android refused; the service is stopping then. */
    private boolean foreground() {
        Notification n = notification();
        if (Build.VERSION.SDK_INT >= 29) {
            // DigiRig: the phone listens through the audio input. Bluetooth TNC: a connected device.
            PacketMonitor pm = PacketMonitor.get();
            int type = pm.btMode() ? ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE
                    : ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE;
            // APRS beacons need GPS with the screen off
            if (pm.aprs.enabled && AprsEngine.locationPermitted(this)) type |= ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION;
            try {
                startForeground(NOTIFY_ID, n, type);
            } catch (Exception e) {
                // Android refused the service type (a permission missing): stop cleanly
                CommanderHost.note = "Android blocked it. Open PocketPacket";
                PacketMonitor.get().stop();
                quit();
                return false;
            }
        } else {
            startForeground(NOTIFY_ID, n);
        }
        return true;
    }

    private void run() {
        if (wakeLock == null) {
            PowerManager pm = getSystemService(PowerManager.class);
            wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "PocketPacket:monitor");
            wakeLock.acquire();
        }
        CommanderHost.note = null;
        RadioHandoff.setHolder(PacketMonitor.HANDOFF);
        PacketMonitor.get().start(this);
        CommanderLink.push(this);
        CommanderLink.watch(this);
    }

    /**
     * Stop when there's nothing to run. Android insists that a service started this way shows itself first, even
     * just to say no, and "short service" is the type that needs no permission.
     */
    private void quit() {
        quit(false);
    }

    private void quit(boolean shown) {
        try {
            if (shown) {
                // foreground() has just run: Android has what it wants
            } else if (Build.VERSION.SDK_INT >= 34) {
                startForeground(NOTIFY_ID, notification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_SHORT_SERVICE);
            } else if (Build.VERSION.SDK_INT >= 29) {
                startForeground(NOTIFY_ID, notification(), 0);
            } else {
                startForeground(NOTIFY_ID, notification());
            }
        } catch (Exception e) {
            android.util.Log.w("PocketPacket", "quit", e);
        }
        stopForeground(true);
        stopSelf();
        CommanderLink.push(this);
    }

    // ================================================================ PocketCommander's buttons

    private boolean claiming;          // main thread: getting the radio from another app
    private int claimNo;               // "off" while claiming makes the answer too late to matter

    private void command(String cmd) {
        RadioSetup.applyRadio(this);
        RadioSetup.applyAprs(this);
        CommanderHost.note = null;
        PacketMonitor m = PacketMonitor.get();
        String busy = PacketMonitor.HANDOFF.busy();
        switch (cmd) {
            case "on":
                if (!m.isRunning()) {
                    if (!claiming) turnOn();
                    return;
                }
                break;
            case "off":
                if (busy != null) {
                    CommanderHost.note = "Still " + busy;
                    break;
                }
                claimNo++;
                boolean up = m.isRunning() || claiming;      // already showing its notification
                claiming = false;
                CommanderHost.starting = false;
                if (!up || foreground()) quit(up);     // onDestroy stops the radio
                return;
            case "aprs":
            case "packet":
                if (busy != null) CommanderHost.note = "Still " + busy;
                else setMode(cmd.equals("aprs"));
                break;
            case "tuned":
                RadioSetup.hold(this, false);
                break;
            case "beacon":
                if (m.aprs.hold) CommanderHost.note = "Set the radio's frequency first";
                else CommanderHost.note = m.aprs.enabled ? m.aprs.beacon(true) : "Beacons need APRS mode";
                break;
            default:
                break;
        }
        if (m.isRunning() || claiming) {
            if (foreground()) CommanderLink.push(this);
        } else {
            quit();
        }
    }

    /** The app shows a frequency pop-up here. From the widget, beacons wait until the user says the radio is set. */
    private void setMode(boolean aprs) {
        if (aprs == RadioSetup.aprsMode(RadioSetup.prefs(this))) return;
        RadioSetup.hold(this, true);
        RadioSetup.prefs(this).edit().putString(MainActivity.KEY_MODE, aprs ? "aprs" : "packet").apply();
        RadioSetup.applyAprs(this);
    }

    private void turnOn() {
        String why = RadioSetup.cantStart(this);
        if (why != null) {
            CommanderHost.note = why;
            quit();
            return;
        }
        if (!foreground()) return;
        PacketMonitor m = PacketMonitor.get();
        if (!m.btMode()) {
            run();
            return;
        }
        claiming = true;
        CommanderHost.starting = true;
        final int no = ++claimNo;
        final String addr = RadioSetup.prefs(this).getString(MainActivity.KEY_BTADDR, "");
        final String name = RadioSetup.prefs(this).getString(MainActivity.KEY_BTNAME, "");
        CommanderLink.push(this);
        new Thread(() -> {
            String problem = RadioHandoff.claimQuietly(getApplicationContext(), addr, name);
            new android.os.Handler(android.os.Looper.getMainLooper()).post(() -> {
                if (no != claimNo) return;                   // turned off again meanwhile
                claiming = false;
                CommanderHost.starting = false;
                if (problem == null) {
                    run();
                } else {
                    CommanderHost.note = problem;
                    quit();
                }
            });
        }, "commander-claim").start();
    }

    /** Swiped away from recent apps: let go of the Bluetooth radio, unless the user wants it kept. */
    @Override
    public void onTaskRemoved(Intent rootIntent) {
        boolean keep = getSharedPreferences(MainActivity.PREFS, MODE_PRIVATE).getBoolean(MainActivity.KEY_BT_KEEP, false);
        if (PacketMonitor.get().btMode() && !keep) stopSelf();
        super.onTaskRemoved(rootIntent);
    }

    @Override
    public void onDestroy() {
        claimNo++;
        claiming = false;
        CommanderHost.starting = false;
        PacketMonitor.get().stop();
        if (wakeLock != null && wakeLock.isHeld()) wakeLock.release();
        wakeLock = null;
        CommanderLink.push(this);
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
