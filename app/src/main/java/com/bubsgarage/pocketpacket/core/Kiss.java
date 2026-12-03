package com.bubsgarage.pocketpacket.core;

import java.io.ByteArrayOutputStream;

/**
 * KISS: the standard way to talk to a TNC (Mobilinkd, Kenwood TH-D74/D75, ESP32 TNCs,
 * Direwolf...). A frame on the wire is  FEND, port/command byte, data (escaped), FEND.
 * Frames carry AX.25 without the FCS; the TNC adds and checks it.
 */
public final class Kiss {
    public static final int FEND = 0xC0, FESC = 0xDB, TFEND = 0xDC, TFESC = 0xDD;

    // commands (low nibble of the type byte)
    public static final int DATA = 0x00, TXDELAY = 0x01, PERSIST = 0x02, SLOTTIME = 0x03,
            TXTAIL = 0x04, FULLDUPLEX = 0x05, SETHARDWARE = 0x06;

    private Kiss() {}

    /** A data frame for port 0. */
    public static byte[] encodeData(byte[] ax25) {
        return encode(0, DATA, ax25);
    }

    /** One-byte TNC parameter (TXDELAY in 10 ms units, PERSIST 0-255, SLOTTIME in 10 ms, TXTAIL in 10 ms). */
    public static byte[] encodeParam(int command, int value) {
        return encode(0, command, new byte[]{(byte) Math.max(0, Math.min(255, value))});
    }

    public static byte[] encode(int port, int command, byte[] data) {
        ByteArrayOutputStream out = new ByteArrayOutputStream(data.length + 8);
        out.write(FEND);
        writeEscaped(out, ((port & 0x0F) << 4) | (command & 0x0F));
        for (byte b : data) writeEscaped(out, b & 0xFF);
        out.write(FEND);
        return out.toByteArray();
    }

    private static void writeEscaped(ByteArrayOutputStream out, int b) {
        if (b == FEND) {
            out.write(FESC);
            out.write(TFEND);
        } else if (b == FESC) {
            out.write(FESC);
            out.write(TFESC);
        } else {
            out.write(b);
        }
    }

    /** Streaming decoder: feed bytes in any chunks (Bluetooth splits them anywhere). */
    public static final class Decoder {
        public interface Sink {
            /** A data frame from the TNC (AX.25, no FCS). */
            void onFrame(int port, byte[] ax25);
        }

        private static final int MAX = 1024;
        private final Sink sink;
        private final byte[] buf = new byte[MAX];
        private int len;
        private boolean inFrame, escape, overflow;

        public Decoder(Sink sink) {
            this.sink = sink;
        }

        public void feed(byte[] data, int off, int n) {
            for (int i = off; i < off + n; i++) feed(data[i] & 0xFF);
        }

        public void feed(int b) {
            if (b == FEND) {
                if (inFrame && len > 0 && !overflow) deliver();
                inFrame = true;
                len = 0;
                escape = false;
                overflow = false;
                return;
            }
            if (!inFrame) return;
            if (escape) {
                escape = false;
                if (b == TFEND) b = FEND;
                else if (b == TFESC) b = FESC;
                // anything else after FESC is a protocol error: keep the byte (what most TNCs do)
            } else if (b == FESC) {
                escape = true;
                return;
            }
            if (len < MAX) buf[len++] = (byte) b;
            else overflow = true;
        }

        private void deliver() {
            int type = buf[0] & 0xFF;
            if ((type & 0x0F) != DATA || len < 2) return;     // only data frames matter to us
            byte[] f = new byte[len - 1];
            System.arraycopy(buf, 1, f, 0, f.length);
            sink.onFrame(type >> 4, f);
        }
    }
}
