package com.bubsgarage.pocketpacket.core;

import java.util.Arrays;

/**
 * Bell 202 AFSK demodulator (1200 baud, mark 1200 Hz, space 2200 Hz).
 *
 * Mark and space tones are measured with windowed correlators. Several "slicers"
 * run in parallel, each with its own mark/space balance and its own clock recovery
 * and HDLC decoder, so audio that is tilted (handheld de-emphasis, flat vs.
 * pre-emphasized speaker audio) still decodes. Duplicate frames are dropped.
 */
public final class AfskDemodulator {
    private static final double MARK = 1200.0;
    private static final double SPACE = 2200.0;
    private static final double BAUD = 1200.0;

    /** Mark/space balance per slicer; 1.0 is the AGC-normalized slicer. */
    private static final double[] SLICER_GAINS = {1.0, 0.5, 0.71, 1.41, 2.0};

    private final HdlcDecoder.FrameSink sink;
    private final int len;
    private final double[] delay;
    private final double[] mCos, mSin, sCos, sSin;
    private int pos;

    // AGC for the normalized slicer
    private double mPeak, mValley, sPeak, sValley;
    private final double attack, decay;

    private final Slicer[] slicers;

    // pre-filter: 4th-order high-pass at 700 Hz + 2nd-order low-pass at 2900 Hz
    private final Biquad hp1, hp2, lp1;

    /** RBJ cookbook biquad (direct form I). */
    static final class Biquad {
        private final double b0, b1, b2, a1, a2;
        private double x1, x2, y1, y2;

        Biquad(boolean highPass, double fc, double q, int fs) {
            double w = 2 * Math.PI * fc / fs, cw = Math.cos(w), al = Math.sin(w) / (2 * q);
            double a0 = 1 + al;
            if (highPass) {
                b0 = (1 + cw) / 2 / a0; b1 = -(1 + cw) / a0; b2 = (1 + cw) / 2 / a0;
            } else {
                b0 = (1 - cw) / 2 / a0; b1 = (1 - cw) / a0; b2 = (1 - cw) / 2 / a0;
            }
            a1 = -2 * cw / a0;
            a2 = (1 - al) / a0;
        }

        double step(double x) {
            double y = b0 * x + b1 * x1 + b2 * x2 - a1 * y1 - a2 * y2;
            x2 = x1; x1 = x; y2 = y1; y1 = y;
            return y;
        }
    }

    // de-duplication
    private final int[] recentCrc = new int[16];
    private final long[] recentTime = new long[16];
    private int recentIdx;
    private long sampleCount;
    private final long dedupeSamples;

    private int frames;

    public AfskDemodulator(int sampleRate, HdlcDecoder.FrameSink sink) {
        this.sink = sink;
        // Butterworth 4th order = two 2nd-order sections with Q 0.541 and 1.307
        hp1 = new Biquad(true, 700, 0.5412, sampleRate);
        hp2 = new Biquad(true, 700, 1.3066, sampleRate);
        lp1 = new Biquad(false, 2900, 0.7071, sampleRate);
        // Correlator window: flat, exactly 1 ms. Mark and space are 1000 Hz apart, so a 1 ms
        // window puts a null of each filter right on the other tone (no cross-talk), which
        // keeps tilted (de-emphasized / pre-emphasized) audio decodable.
        len = (int) Math.round(sampleRate / (SPACE - MARK));
        delay = new double[len * 2];
        mCos = new double[len];
        mSin = new double[len];
        sCos = new double[len];
        sSin = new double[len];
        for (int k = 0; k < len; k++) {
            double w = 1.0;
            double t = (double) k / sampleRate;
            mCos[k] = w * Math.cos(2 * Math.PI * MARK * t);
            mSin[k] = w * Math.sin(2 * Math.PI * MARK * t);
            sCos[k] = w * Math.cos(2 * Math.PI * SPACE * t);
            sSin[k] = w * Math.sin(2 * Math.PI * SPACE * t);
        }
        attack = 0.70;
        decay = 4.0 / sampleRate;          // ~0.25 s time constant
        dedupeSamples = sampleRate;        // 1 second

        slicers = new Slicer[SLICER_GAINS.length];
        int step = (int) Math.round(Math.pow(2, 32) * BAUD / sampleRate);
        for (int i = 0; i < slicers.length; i++) {
            slicers[i] = new Slicer(step, SLICER_GAINS[i], i == 0);
        }
    }

    /** Data carrier detect: some slicer is in the middle of a packet transmission. */
    public boolean dcd() {
        for (Slicer s : slicers) if (s.hdlc.carrier()) return true;
        return false;
    }

    public int framesDecoded() {
        return frames;
    }

    /** Feed one block of 16-bit PCM samples. */
    public void process(short[] pcm, int count) {
        for (int i = 0; i < count; i++) {
            processSample(pcm[i] / 32768.0);
        }
    }

    public void processSample(double x) {
        sampleCount++;
        // Band-pass to the packet tones first. Handhelds put out strong low-frequency rumble
        // (squelch opening, audio amp settling) and hiss; unfiltered, the rumble swamps the tones.
        x = lp1.step(hp2.step(hp1.step(x)));
        // Delay line stored twice so the window is always contiguous.
        delay[pos] = x;
        delay[pos + len] = x;
        pos++;
        if (pos == len) pos = 0;

        double mi = 0, mq = 0, si = 0, sq = 0;
        int base = pos;  // oldest sample
        for (int k = 0; k < len; k++) {
            double v = delay[base + k];
            mi += v * mCos[k];
            mq += v * mSin[k];
            si += v * sCos[k];
            sq += v * sSin[k];
        }
        double m = Math.sqrt(mi * mi + mq * mq);
        double s = Math.sqrt(si * si + sq * sq);

        mPeak = track(mPeak, m, true);
        mValley = track(mValley, m, false);
        sPeak = track(sPeak, s, true);
        sValley = track(sValley, s, false);

        double mn = (mPeak - mValley) > 1e-9 ? (m - mValley) / (mPeak - mValley) : 0;
        double sn = (sPeak - sValley) > 1e-9 ? (s - sValley) / (sPeak - sValley) : 0;

        for (Slicer sl : slicers) {
            double d = sl.normalized ? (mn - sn) : (m * sl.gain - s / sl.gain);
            sl.sample(d);
        }
    }

    private double track(double level, double x, boolean peak) {
        boolean toward = peak ? x > level : x < level;
        return level + (x - level) * (toward ? attack : decay);
    }

    private void deliver(byte[] frame) {
        int crc = Crc16.compute(frame, 0, frame.length) ^ (frame.length << 16);
        for (int i = 0; i < recentCrc.length; i++) {
            if (recentCrc[i] == crc && sampleCount - recentTime[i] < dedupeSamples) return;
        }
        recentCrc[recentIdx] = crc;
        recentTime[recentIdx] = sampleCount;
        recentIdx = (recentIdx + 1) % recentCrc.length;
        frames++;
        sink.onFrame(frame);
    }

    /** Clock recovery (digital PLL) + HDLC decoder for one mark/space balance. */
    private final class Slicer {
        final int step;
        final double gain;
        final boolean normalized;
        final HdlcDecoder hdlc;
        int pll;
        boolean last;

        Slicer(int step, double gain, boolean normalized) {
            this.step = step;
            this.gain = gain;
            this.normalized = normalized;
            this.hdlc = new HdlcDecoder(AfskDemodulator.this::deliver);
        }

        void sample(double d) {
            boolean bit = d > 0;
            int prev = pll;
            pll += step;
            if (prev > 0 && pll < 0) {           // overflow = middle of a bit
                hdlc.onRawBit(bit ? 1 : 0);
            }
            if (bit != last) {                   // tone change: pull clock toward it
                pll = (int) (pll * 0.72);
                last = bit;
            }
        }
    }

    @Override
    public String toString() {
        return "AfskDemodulator(len=" + len + ", slicers=" + Arrays.toString(SLICER_GAINS) + ")";
    }
}
