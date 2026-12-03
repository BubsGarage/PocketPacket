package com.bubsgarage.pocketpacket;

import android.content.Context;
import android.media.AudioAttributes;
import android.media.AudioDeviceInfo;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioTrack;
import android.os.SystemClock;
import android.util.Log;

import com.bubsgarage.pocketpacket.core.AfskModulator;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

/**
 * Sends queued frames: waits for a clear channel (p-persistent CSMA, like a TNC),
 * keys PTT on the DigiRig, plays the AFSK tones out of the DigiRig's audio, unkeys.
 * Frames queued close together go out in one key-up.
 */
final class Transmitter {
    private static final String TAG = "PocketPacket";
    private static final int RATE = 48000;
    private static final int MAX_FRAMES_PER_TX = 7;
    private static final long MAX_TX_MS = 15_000;     // never hold PTT longer than this
    private static final long OUTPUT_LATENCY_MS = 60; // USB audio buffer: sound leaves a little after "played"

    interface Hooks {
        /** Is someone else transmitting right now? */
        boolean channelBusy();
        void onTx(boolean on);
        void onTxError(String message);
        /** Where Android actually sent the audio: device name, and whether it's the USB (DigiRig) output. */
        void onTxRoute(String device, boolean usb);
    }

    // settings (TNC names)
    volatile int txDelayMs = 300;
    volatile int txTailMs = 40;
    volatile int persist = 63;        // 0-255: chance of going when the channel is clear
    volatile int slotMs = 100;
    volatile int levelPercent = 50;   // audio level into the radio's mic input
    volatile boolean useRts = true;   // false = rely on the radio's VOX

    private final Context ctx;
    private final Hooks hooks;
    private final UsbPtt ptt = new UsbPtt();
    private final LinkedBlockingQueue<byte[]> queue = new LinkedBlockingQueue<>();
    private final Random rnd = new Random();
    private Thread thread;
    private volatile boolean running;
    private volatile boolean transmitting;

    Transmitter(Context ctx, Hooks hooks) {
        this.ctx = ctx.getApplicationContext();
        this.hooks = hooks;
    }

    synchronized void start() {
        if (running) return;
        running = true;
        thread = new Thread(this::loop, "PocketPacket-tx");
        thread.start();
    }

    synchronized void stop() {
        running = false;
        if (thread != null) thread.interrupt();
        thread = null;
        queue.clear();
        ptt.close();
        transmitting = false;
    }

    void send(byte[] frame) {
        queue.add(frame);
    }

    boolean isTransmitting() {
        return transmitting;
    }

    int queued() {
        return queue.size();
    }

    /** Opens PTT now so problems show up before connecting. Returns an error or null. */
    String preparePtt() {
        if (!useRts) return null;
        return ptt.open(ctx);
    }

    private void loop() {
        while (running) {
            try {
                byte[] first = queue.poll(500, TimeUnit.MILLISECONDS);
                if (first == null) continue;
                List<byte[]> batch = new ArrayList<>();
                batch.add(first);
                waitForClearChannel();
                queue.drainTo(batch, MAX_FRAMES_PER_TX - batch.size());
                transmit(batch);
            } catch (InterruptedException e) {
                return;
            } catch (Exception e) {
                Log.e(TAG, "transmit failed", e);
                hooks.onTxError("Transmit failed: " + e.getMessage());
            }
        }
    }

    /** p-persistent CSMA: wait for no carrier, then go with probability (persist+1)/256 each slot. */
    private void waitForClearChannel() throws InterruptedException {
        long giveUp = SystemClock.elapsedRealtime() + 60_000;
        while (running) {
            while (hooks.channelBusy() && SystemClock.elapsedRealtime() < giveUp) Thread.sleep(20);
            Thread.sleep(slotMs);
            if (!hooks.channelBusy() && rnd.nextInt(256) <= persist) return;
            if (SystemClock.elapsedRealtime() >= giveUp) return;   // a stuck carrier shouldn't block us forever
        }
    }

    private void transmit(List<byte[]> frames) throws InterruptedException {
        AfskModulator mod = new AfskModulator(RATE, Math.max(0.05, Math.min(1.0, levelPercent / 100.0)));
        short[] pcm = mod.modulate(frames, txDelayMs, txTailMs);
        long durMs = pcm.length * 1000L / RATE;
        if (durMs > MAX_TX_MS) {
            hooks.onTxError("Transmission too long (" + durMs + " ms), not sent");
            return;
        }

        if (useRts) {
            String err = ptt.open(ctx);
            if (err != null) {
                hooks.onTxError(err);
                return;
            }
        }

        AudioTrack track = new AudioTrack.Builder()
                .setAudioAttributes(new AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                        .build())
                .setAudioFormat(new AudioFormat.Builder()
                        .setSampleRate(RATE)
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                        .build())
                .setTransferMode(AudioTrack.MODE_STATIC)
                .setBufferSizeInBytes(pcm.length * 2)
                .build();
        AudioDeviceInfo usb = findUsbOutput();
        if (usb != null) track.setPreferredDevice(usb);
        track.write(pcm, 0, pcm.length);

        transmitting = true;
        hooks.onTx(true);
        try {
            if (useRts) ptt.set(true);
            Thread.sleep(20);                 // let the relay / radio switch over
            track.play();
            long start = SystemClock.elapsedRealtime();
            AudioDeviceInfo out = track.getRoutedDevice();
            boolean outUsb = out != null && (out.getType() == AudioDeviceInfo.TYPE_USB_DEVICE
                    || out.getType() == AudioDeviceInfo.TYPE_USB_HEADSET);
            hooks.onTxRoute(out == null ? "unknown" : String.valueOf(out.getProductName()), outUsb);
            // Unkey from the transmission's real length. Android's playback position on USB audio
            // can report late (or stop just short), which held PTT up to a second too long.
            long end = start + durMs + OUTPUT_LATENCY_MS;
            while (SystemClock.elapsedRealtime() < end) {
                if (track.getPlaybackHeadPosition() >= pcm.length
                        && SystemClock.elapsedRealtime() >= start + durMs) break;
                Thread.sleep(5);
            }
        } finally {
            if (useRts) ptt.set(false);
            try {
                track.stop();
            } catch (Exception ignored) {
            }
            track.release();
            transmitting = false;
            hooks.onTx(false);
        }
    }

    private AudioDeviceInfo findUsbOutput() {
        AudioManager am = (AudioManager) ctx.getSystemService(Context.AUDIO_SERVICE);
        for (AudioDeviceInfo d : am.getDevices(AudioManager.GET_DEVICES_OUTPUTS)) {
            int t = d.getType();
            if (t == AudioDeviceInfo.TYPE_USB_DEVICE || t == AudioDeviceInfo.TYPE_USB_HEADSET) return d;
        }
        return null;
    }
}
