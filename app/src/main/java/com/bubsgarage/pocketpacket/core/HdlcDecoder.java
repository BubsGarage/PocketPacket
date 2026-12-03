package com.bubsgarage.pocketpacket.core;

import java.util.Arrays;

/**
 * Turns the raw tone-level bits from the demodulator into AX.25 frames:
 * NRZI decoding, flag detection, bit unstuffing, FCS check.
 */
public final class HdlcDecoder {
    public interface FrameSink {
        /** Called with a frame that passed its FCS check (FCS bytes removed). */
        void onFrame(byte[] frame);
    }

    private static final int MIN_LEN = 17;   // 2 addresses + control + FCS
    private static final int MAX_LEN = 340;

    private final FrameSink sink;
    private final byte[] buf = new byte[MAX_LEN + 2];
    private int lastRaw;
    private int pattern;
    private int ones;
    private int bytes;
    private int cur;
    private int nbits;
    private boolean inFrame;

    // carrier detect: back-to-back flags (rare in noise) mean a real packet transmission
    private long bitCount;
    private long lastFlagAt = -1000;
    private boolean carrier;

    public HdlcDecoder(FrameSink sink) {
        this.sink = sink;
    }

    /** True while a packet transmission is being received (data carrier detect). */
    public boolean carrier() {
        return carrier;
    }

    public void onRawBit(int raw) {
        int bit = (raw == lastRaw) ? 1 : 0;   // NRZI: no change = 1, change = 0
        lastRaw = raw;
        bitCount++;
        if (carrier && bitCount - lastFlagAt > 8 * (MAX_LEN + 4)) carrier = false;
        pattern = ((pattern << 1) | bit) & 0xFF;

        if (pattern == 0x7E) {               // flag
            if (bitCount - lastFlagAt == 8) carrier = true;
            lastFlagAt = bitCount;
            // The partial byte holds the first 7 bits of this flag; whole bytes are the frame.
            if (inFrame && nbits == 7 && bytes >= MIN_LEN && Crc16.check(buf, bytes)) {
                sink.onFrame(Arrays.copyOf(buf, bytes - 2));
            }
            inFrame = true;
            bytes = 0;
            cur = 0;
            nbits = 0;
            ones = 0;
            return;
        }

        if (!inFrame) return;

        if (bit == 1) {
            ones++;
            if (ones >= 7) {                 // abort / idle
                inFrame = false;
                carrier = false;
                return;
            }
        } else {
            if (ones == 5) {                 // stuffed zero, drop it
                ones = 0;
                return;
            }
            ones = 0;
        }

        cur |= bit << nbits;
        nbits++;
        if (nbits == 8) {
            if (bytes >= buf.length) {
                inFrame = false;
                return;
            }
            buf[bytes++] = (byte) cur;
            cur = 0;
            nbits = 0;
        }
    }
}
