package com.bubsgarage.pocketpacket.core;

import java.io.ByteArrayOutputStream;

/**
 * Bell 202 AFSK modulator: frame -> FCS -> bit stuffing -> NRZI -> continuous-phase tones.
 * Feeds the DigiRig's audio output when transmitting.
 */
public final class AfskModulator {
    private final int sampleRate;
    private final double amplitude;
    private double phase;
    private double bitClock;
    private boolean markTone = true;

    private final double markGain;
    private final double spaceGain;

    public AfskModulator(int sampleRate, double amplitude) {
        this(sampleRate, amplitude, 0);
    }

    /** twistDb > 0 makes the mark tone louder than space (for testing radio audio tilt). */
    public AfskModulator(int sampleRate, double amplitude, double twistDb) {
        this.sampleRate = sampleRate;
        this.amplitude = amplitude;
        double g = Math.pow(10, twistDb / 40);   // split the twist between the two tones
        double norm = Math.max(g, 1 / g);
        this.markGain = g / norm;
        this.spaceGain = (1 / g) / norm;
    }

    /** Modulate one frame (without FCS) with the given lead-in and tail in milliseconds. */
    public short[] modulate(byte[] frame, int txDelayMs, int txTailMs) {
        return modulate(java.util.Collections.singletonList(frame), txDelayMs, txTailMs);
    }

    /**
     * Several frames in one transmission (one key-up): TXDELAY flags, then each frame
     * with its FCS and two flags between frames, then TXTAIL flags.
     */
    public short[] modulate(java.util.List<byte[]> frames, int txDelayMs, int txTailMs) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        int leadFlags = Math.max(1, txDelayMs * 1200 / 8 / 1000);
        int tailFlags = Math.max(1, txTailMs * 1200 / 8 / 1000);
        for (int i = 0; i < leadFlags; i++) writeByte(out, 0x7E, false);

        boolean first = true;
        for (byte[] frame : frames) {
            if (!first) {
                writeByte(out, 0x7E, false);
                writeByte(out, 0x7E, false);
            }
            first = false;
            int fcs = Crc16.compute(frame, 0, frame.length);
            int[] ones = {0};
            for (byte b : frame) writeStuffed(out, b & 0xFF, ones);
            writeStuffed(out, fcs & 0xFF, ones);
            writeStuffed(out, fcs >>> 8, ones);
        }

        for (int i = 0; i < tailFlags; i++) writeByte(out, 0x7E, false);
        byte[] raw = out.toByteArray();
        short[] pcm = new short[raw.length / 2];
        for (int i = 0; i < pcm.length; i++) {
            pcm[i] = (short) ((raw[2 * i] & 0xFF) | (raw[2 * i + 1] << 8));
        }
        return pcm;
    }

    private void writeByte(ByteArrayOutputStream out, int value, boolean stuff) {
        for (int i = 0; i < 8; i++) sendBit(out, (value >> i) & 1);
    }

    private void writeStuffed(ByteArrayOutputStream out, int value, int[] ones) {
        for (int i = 0; i < 8; i++) {
            int bit = (value >> i) & 1;
            sendBit(out, bit);
            if (bit == 1) {
                if (++ones[0] == 5) {
                    sendBit(out, 0);
                    ones[0] = 0;
                }
            } else {
                ones[0] = 0;
            }
        }
    }

    private void sendBit(ByteArrayOutputStream out, int bit) {
        if (bit == 0) markTone = !markTone;     // NRZI
        double freq = markTone ? 1200.0 : 2200.0;
        bitClock += sampleRate / 1200.0;
        while (bitClock >= 1.0) {
            bitClock -= 1.0;
            phase += 2 * Math.PI * freq / sampleRate;
            if (phase > 2 * Math.PI) phase -= 2 * Math.PI;
            double g = markTone ? markGain : spaceGain;
            short s = (short) Math.round(Math.sin(phase) * amplitude * g * 32767);
            out.write(s & 0xFF);
            out.write((s >> 8) & 0xFF);
        }
    }
}
