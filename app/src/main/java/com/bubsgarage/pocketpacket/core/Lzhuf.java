package com.bubsgarage.pocketpacket.core;

import java.io.ByteArrayOutputStream;

/**
 * LZHUF compression as used by the FBB B2 / Winlink B2F protocol: a 2-byte CRC16 (XMODEM variant,
 * little endian), a 4-byte uncompressed size (little endian), then LZSS + adaptive Huffman data.
 *
 * Ported to Java from wl2k-go's lzhuf package (Martin Hebnes Pedersen LA5NTA, MIT), itself a port
 * of lzhuf.c from JNOS 2. lzhuf.c: LZSS by Haruhiko Okumura, adaptive Huffman coding by Haruyasu
 * Yoshizaki, edited by Kenji Rikitake; licence "Use, distribute, and modify this program freely".
 */
public final class Lzhuf {
    private static final int N = 2048;                     // ring buffer size
    private static final int F = 60;                       // lookahead buffer size
    private static final int THRESHOLD = 2;
    private static final int NIL = N;                      // leaf of tree
    private static final int N_CHAR = 256 - THRESHOLD + F; // kinds of characters
    private static final int T = N_CHAR * 2 - 1;           // size of table
    private static final int R = T - 1;                    // position of root
    private static final int MAX_FREQ = 0x8000;

    /** Raised when compressed data is damaged. */
    public static final class FormatException extends Exception {
        public FormatException(String m) {
            super(m);
        }
    }

    private Lzhuf() {}

    // ================================================================ shared state

    private static final class State {
        final int[] freq = new int[T + 1];
        final int[] prnt = new int[T + N_CHAR];
        final int[] son = new int[T];
        final int[] dad = new int[N + 1];
        final int[] lson = new int[N + 1];
        final int[] rson = new int[N + 257];
        final byte[] text = new byte[N + F - 1];
        int matchLength, matchPosition;

        State() {
            for (int i = 0; i < N_CHAR; i++) {
                freq[i] = 1;
                son[i] = i + T;
                prnt[i + T] = i;
            }
            for (int i = 0, j = N_CHAR; j <= R; i += 2, j++) {
                freq[j] = freq[i] + freq[i + 1];
                son[j] = i;
                prnt[i] = j;
                prnt[i + 1] = j;
            }
            freq[T] = 0xffff;
            prnt[R] = 0;
        }

        void initTree() {
            for (int i = N + 1; i <= N + 256; i++) rson[i] = NIL;
            for (int i = 0; i < N; i++) dad[i] = NIL;
        }

        int t(int i) {
            return text[i] & 0xff;
        }

        void deleteNode(int p) {
            if (dad[p] == NIL) return;
            int q;
            if (rson[p] == NIL) {
                q = lson[p];
            } else if (lson[p] == NIL) {
                q = rson[p];
            } else {
                q = lson[p];
                if (rson[q] != NIL) {
                    while (rson[q] != NIL) q = rson[q];
                    rson[dad[q]] = lson[q];
                    dad[lson[q]] = dad[q];
                    lson[q] = lson[p];
                    dad[lson[p]] = q;
                }
                rson[q] = rson[p];
                dad[rson[p]] = q;
            }
            dad[q] = dad[p];
            if (rson[dad[p]] == p) rson[dad[p]] = q;
            else lson[dad[p]] = q;
            dad[p] = NIL;
        }

        void insertNode(int r) {
            int i, cmp = 1;
            int p = N + 1 + t(r);
            rson[r] = NIL;
            lson[r] = NIL;
            matchLength = 0;
            for (; ; ) {
                if (cmp >= 0) {
                    if (rson[p] != NIL) {
                        p = rson[p];
                    } else {
                        rson[p] = r;
                        dad[r] = p;
                        return;
                    }
                } else {
                    if (lson[p] != NIL) {
                        p = lson[p];
                    } else {
                        lson[p] = r;
                        dad[r] = p;
                        return;
                    }
                }
                for (i = 1; i < F; i++) {
                    cmp = t(r + i) - t(p + i);
                    if (cmp != 0) break;
                }
                if (i > THRESHOLD) {
                    if (i > matchLength) {
                        matchPosition = ((r - p) & (N - 1)) - 1;
                        matchLength = i;
                        if (matchLength >= F) break;
                    }
                    if (i == matchLength) {
                        int c = ((r - p) & (N - 1)) - 1;
                        if (c < matchPosition) matchPosition = c;
                    }
                }
            }
            dad[r] = dad[p];
            lson[r] = lson[p];
            rson[r] = rson[p];
            dad[lson[p]] = r;
            dad[rson[p]] = r;
            if (rson[dad[p]] == p) rson[dad[p]] = r;
            else lson[dad[p]] = r;
            dad[p] = NIL;
        }

        void reconst() {
            for (int i = 0, j = 0; i < T; i++) {
                if (son[i] >= T) {
                    freq[j] = (freq[i] + 1) / 2;
                    son[j] = son[i];
                    j++;
                }
            }
            for (int i = 0, j = N_CHAR; j < T; i += 2, j++) {
                int k = i + 1;
                freq[j] = freq[i] + freq[k];
                int first = freq[j];
                for (k = j; first < freq[k - 1]; ) k--;
                int last = j - k;
                System.arraycopy(freq, k, freq, k + 1, last);
                freq[k] = first;
                System.arraycopy(son, k, son, k + 1, last);
                son[k] = i;
            }
            for (int i = 0; i < T; i++) {
                int k = son[i];
                if (k >= T) {
                    prnt[k] = i;
                } else {
                    prnt[k + 1] = i;
                    prnt[k] = i;
                }
            }
        }

        void update(int c) {
            if (freq[R] == MAX_FREQ) reconst();
            c = prnt[c + T];
            for (; ; ) {
                freq[c]++;
                if (freq[c] <= freq[c + 1] || freq.length <= c + 2) {
                    if ((c = prnt[c]) == 0) break;
                    continue;
                }
                int l = c + 1, k = freq[c];
                while (k > freq[l + 1]) l++;
                freq[c] = freq[l];
                freq[l] = k;

                int i = son[c];
                prnt[i] = l;
                if (i < T) prnt[i + 1] = l;

                int j = son[l];
                son[l] = i;

                prnt[j] = c;
                if (j < T) prnt[j + 1] = c;
                son[c] = j;

                if ((c = prnt[l]) == 0) break;
            }
        }
    }

    // position tables
    private static final int[] P_CODE = {
            0x00, 0x20, 0x30, 0x40, 0x50, 0x58, 0x60, 0x68, 0x70, 0x78, 0x80, 0x88, 0x90, 0x94, 0x98, 0x9C,
            0xA0, 0xA4, 0xA8, 0xAC, 0xB0, 0xB4, 0xB8, 0xBC, 0xC0, 0xC2, 0xC4, 0xC6, 0xC8, 0xCA, 0xCC, 0xCE,
            0xD0, 0xD2, 0xD4, 0xD6, 0xD8, 0xDA, 0xDC, 0xDE, 0xE0, 0xE2, 0xE4, 0xE6, 0xE8, 0xEA, 0xEC, 0xEE,
            0xF0, 0xF1, 0xF2, 0xF3, 0xF4, 0xF5, 0xF6, 0xF7, 0xF8, 0xF9, 0xFA, 0xFB, 0xFC, 0xFD, 0xFE, 0xFF};
    private static final int[] P_LEN = {
            3, 4, 4, 4, 5, 5, 5, 5, 5, 5, 5, 5, 6, 6, 6, 6, 6, 6, 6, 6, 6, 6, 6, 6, 7, 7, 7, 7, 7, 7, 7, 7,
            7, 7, 7, 7, 7, 7, 7, 7, 7, 7, 7, 7, 7, 7, 7, 7, 8, 8, 8, 8, 8, 8, 8, 8, 8, 8, 8, 8, 8, 8, 8, 8};
    private static final int[] D_CODE = new int[256];
    private static final int[] D_LEN = new int[256];

    static {
        // the decode tables are the inverse of the encode tables
        for (int i = 0; i < 64; i++) {
            int len = P_LEN[i];
            int span = 1 << (8 - len);
            for (int k = 0; k < span; k++) {
                D_CODE[P_CODE[i] + k] = i;
                D_LEN[P_CODE[i] + k] = len;
            }
        }
    }

    // ================================================================ CRC (XMODEM CCITT, augmented)

    private static final int[] CRC_TAB = new int[256];

    static {
        for (int i = 0; i < 256; i++) {
            int c = i << 8;
            for (int b = 0; b < 8; b++) c = (c & 0x8000) != 0 ? (c << 1) ^ 0x1021 : c << 1;
            CRC_TAB[i] = c & 0xffff;
        }
    }

    private static int crcStep(int b, int sum) {
        return (((sum << 8) & 0xff00) ^ CRC_TAB[(sum >> 8) & 0xff] ^ (b & 0xff)) & 0xffff;
    }

    /** The checksum used in front of B2 compressed data (over the size header and data). */
    static int crc(byte[] p, int off, int len) {
        int sum = 0;
        for (int i = off; i < off + len; i++) sum = crcStep(p[i], sum);
        sum = crcStep(0, sum);
        return crcStep(0, sum);
    }

    // ================================================================ compress

    public static byte[] compress(byte[] data) {
        Enc e = new Enc();
        for (byte b : data) e.write(b);
        return e.close();
    }

    private static final class Enc {
        final State z = new State();
        final ByteArrayOutputStream buf = new ByteArrayOutputStream();
        int putbuf, putlen, len, r, s, lastMatchLength, fileSize;
        boolean preFilled;

        Enc() {
            z.initTree();
            r = N - F;
            for (int i = 0; i < r; i++) z.text[i] = ' ';
        }

        void write(byte c) {
            if (!preFilled) {                      // fill the lookahead buffer first
                z.text[r + len] = c;
                fileSize++;
                len++;
                z.insertNode(r - len);
                lastMatchLength = 1;
                preFilled = len == F;
                return;
            }
            advance(c, true);
            fileSize++;
        }

        void advance(byte c, boolean has) {
            if (has) {
                z.text[s] = c;
                if (s < F - 1) z.text[s + N] = c;
                len++;
            }
            z.insertNode(r);
            lastMatchLength--;
            if (lastMatchLength == 0) encode();
            z.deleteNode(s);
            s = (s + 1) & (N - 1);
            r = (r + 1) & (N - 1);
            len--;
        }

        void encode() {
            if (len == 0) return;
            if (z.matchLength > len) z.matchLength = len;
            if (z.matchLength <= THRESHOLD) {
                z.matchLength = 1;
                encodeChar(z.t(r));
            } else {
                encodeChar(255 - THRESHOLD + z.matchLength);
                encodePosition(z.matchPosition);
            }
            lastMatchLength = z.matchLength;
        }

        void encodeChar(int c) {
            int i = 0, j = 0;
            int k = z.prnt[c + T];
            for (; ; ) {
                i >>>= 1;
                j++;
                if ((k & 1) != 0) i += 0x8000;
                if ((k = z.prnt[k]) == R) break;
            }
            putCode(j, i);
            z.update(c);
        }

        void encodePosition(int c) {
            int i = c >> 6;
            putCode(P_LEN[i], P_CODE[i] << 8);
            putCode(6, (c & 0x3f) << 10);
        }

        void putCode(int l, int c) {
            putbuf |= c >>> putlen;
            putbuf &= 0xffff;
            putlen += l;
            if (putlen < 8) return;
            buf.write((putbuf >> 8) & 0xff);
            putlen -= 8;
            if (putlen >= 8) {
                buf.write(putbuf & 0xff);
                putlen -= 8;
                putbuf = (c << (l - putlen)) & 0xffff;
            } else {
                putbuf = (putbuf << 8) & 0xffff;
            }
        }

        byte[] close() {
            while (len > 0) advance((byte) 0, false);
            encode();
            if (putlen != 0) buf.write((putbuf >> 8) & 0xff);
            byte[] body = buf.toByteArray();
            byte[] out = new byte[6 + body.length];
            out[2] = (byte) fileSize;
            out[3] = (byte) (fileSize >> 8);
            out[4] = (byte) (fileSize >> 16);
            out[5] = (byte) (fileSize >> 24);
            System.arraycopy(body, 0, out, 6, body.length);
            int sum = crc(out, 2, out.length - 2);
            out[0] = (byte) sum;
            out[1] = (byte) (sum >> 8);
            return out;
        }
    }

    // ================================================================ decompress

    public static byte[] decompress(byte[] in) throws FormatException {
        if (in.length < 6) throw new FormatException("compressed data too short");
        int want = (in[0] & 0xff) | (in[1] & 0xff) << 8;
        if (crc(in, 2, in.length - 2) != want) throw new FormatException("checksum error");
        long size = (in[2] & 0xffL) | (in[3] & 0xffL) << 8 | (in[4] & 0xffL) << 16 | (in[5] & 0xffL) << 24;
        if (size > 16 * 1024 * 1024) throw new FormatException("message too large");
        Dec d = new Dec(in, 6);
        byte[] out = new byte[(int) size];
        State z = d.z;
        int r = N - F, pos = 0;
        for (int i = 0; i < N - F; i++) z.text[i] = ' ';
        while (pos < size) {
            int c = d.decodeChar();
            if (c < 256) {
                out[pos++] = (byte) c;
                z.text[r] = (byte) c;
                r = (r + 1) & (N - 1);
            } else {
                int i = (r - d.decodePosition() - 1) & (N - 1);
                int j = c - 255 + THRESHOLD;
                for (int k = 0; k < j && pos < size; k++) {
                    byte b = z.text[(i + k) & (N - 1)];
                    out[pos++] = b;
                    z.text[r] = b;
                    r = (r + 1) & (N - 1);
                }
            }
        }
        return out;
    }

    private static final class Dec {
        final State z = new State();
        final byte[] in;
        int p;
        long bits;
        int nbits;

        Dec(byte[] in, int off) {
            this.in = in;
            this.p = off;
        }

        int read(int n) throws FormatException {
            while (n > nbits) {
                if (p >= in.length) throw new FormatException("compressed data ends early");
                bits = (bits << 8) | (in[p++] & 0xff);
                nbits += 8;
            }
            int v = (int) ((bits >>> (nbits - n)) & ((1L << n) - 1));
            nbits -= n;
            return v;
        }

        int decodeChar() throws FormatException {
            int c = z.son[R];
            while (c < T) {
                c += read(1);
                c = z.son[c];
            }
            c -= T;
            z.update(c);
            return c;
        }

        int decodePosition() throws FormatException {
            int i = read(8);
            int c = D_CODE[i] << 6;
            int j = D_LEN[i];
            for (j -= 2; j > 0; j--) i = (i << 1) + read(1);
            return c | (i & 0x3f);
        }
    }
}
