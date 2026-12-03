package com.bubsgarage.pocketpacket.core;

/** AX.25 / HDLC frame check sequence (CRC-16-CCITT, reflected, init 0xFFFF, final xor 0xFFFF). */
public final class Crc16 {
    private static final int[] TABLE = new int[256];

    static {
        for (int i = 0; i < 256; i++) {
            int crc = i;
            for (int b = 0; b < 8; b++) {
                crc = (crc & 1) != 0 ? (crc >>> 1) ^ 0x8408 : crc >>> 1;
            }
            TABLE[i] = crc;
        }
    }

    private Crc16() {}

    public static int compute(byte[] data, int off, int len) {
        int crc = 0xFFFF;
        for (int i = off; i < off + len; i++) {
            crc = (crc >>> 8) ^ TABLE[(crc ^ data[i]) & 0xFF];
        }
        return (~crc) & 0xFFFF;
    }

    /** True when the last two bytes of the frame are a valid FCS (low byte first) for the rest. */
    public static boolean check(byte[] frame, int len) {
        if (len < 3) return false;
        int fcs = compute(frame, 0, len - 2);
        return (frame[len - 2] & 0xFF) == (fcs & 0xFF) && (frame[len - 1] & 0xFF) == (fcs >>> 8);
    }
}
