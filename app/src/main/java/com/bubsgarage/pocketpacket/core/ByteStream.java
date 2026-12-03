package com.bubsgarage.pocketpacket.core;

import java.io.EOFException;
import java.io.IOException;
import java.io.InterruptedIOException;

/**
 * Bytes arriving from a link (AX.25 or TCP), read by a protocol thread with a timeout.
 * feed() from the link side; close() means the link has gone (reads then end with EOF).
 */
public final class ByteStream {
    private byte[] buf = new byte[4096];
    private int head, size;
    private boolean closed;
    private String closeReason = "connection closed";

    public synchronized void feed(byte[] data) {
        feed(data, 0, data.length);
    }

    public synchronized void feed(byte[] data, int off, int len) {
        if (closed) return;
        if (size + len > buf.length) {
            byte[] nb = new byte[Math.max(buf.length * 2, size + len)];
            for (int i = 0; i < size; i++) nb[i] = buf[(head + i) % buf.length];
            buf = nb;
            head = 0;
        }
        for (int i = 0; i < len; i++) buf[(head + size + i) % buf.length] = data[off + i];
        size += len;
        notifyAll();
    }

    public synchronized void close(String reason) {
        if (closed) return;
        closed = true;
        if (reason != null) closeReason = reason;
        notifyAll();
    }

    public synchronized boolean isClosed() {
        return closed;
    }

    public synchronized int available() {
        return size;
    }

    /** Next byte without taking it. */
    public synchronized int peek(long timeoutMs) throws IOException {
        waitFor(timeoutMs);
        return buf[head] & 0xff;
    }

    public synchronized int read(long timeoutMs) throws IOException {
        waitFor(timeoutMs);
        int b = buf[head] & 0xff;
        head = (head + 1) % buf.length;
        size--;
        return b;
    }

    private void waitFor(long timeoutMs) throws IOException {
        long end = System.currentTimeMillis() + timeoutMs;
        while (size == 0) {
            if (closed) throw new EOFException(closeReason);
            long left = end - System.currentTimeMillis();
            if (left <= 0) throw new IOException("no answer for " + timeoutMs / 1000 + " s");
            try {
                wait(left);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new InterruptedIOException("stopped");
            }
        }
    }
}
