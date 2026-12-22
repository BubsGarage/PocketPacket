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
        NotificationManager nm = getSystemService(NotificationManager.class);
        nm.createNotificationChannel(new NotificationChannel(CHANNEL, "Packet monitor",
                NotificationManager.IMPORTANCE_LOW));

        PendingIntent open = PendingIntent.getActivity(this, 0,
                new Intent(this, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
                PendingIntent.FLAG_IMMUTABLE);
        Notification n = new Notification.Builder(this, CHANNEL)
                .setSmallIcon(R.drawable.ic_stat_packet)
                .setContentTitle("PocketPacket")
                .setContentText((PacketMonitor.get().aprs.enabled ? "APRS: " : "") + (PacketMonitor.get().btMode() ? "Connected to the Bluetooth TNC" : "Monitoring packet"))
                .setContentIntent(open)
                .setOngoing(true)
                .build();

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
                PacketMonitor.get().stop();
                stopSelf();
                return START_NOT_STICKY;
            }
        } else {
            startForeground(NOTIFY_ID, n);
        }

        if (wakeLock == null) {
            PowerManager pm = getSystemService(PowerManager.class);
            wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "PocketPacket:monitor");
            wakeLock.acquire();
        }
        RadioHandoff.setHolder(PacketMonitor.HANDOFF);
        PacketMonitor.get().start(this);
        return START_NOT_STICKY;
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
        PacketMonitor.get().stop();
        if (wakeLock != null && wakeLock.isHeld()) wakeLock.release();
        wakeLock = null;
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
