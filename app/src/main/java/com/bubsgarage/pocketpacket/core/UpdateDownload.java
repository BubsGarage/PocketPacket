package com.bubsgarage.pocketpacket.core;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Downloads an update APK from a GitHub release straight into the app's own storage, with
 * progress, so updating doesn't depend on the browser. Plain Java (no Android) so it can be
 * tested on a PC.
 *
 * The file is written as name.part and only renamed to its real name once every byte arrived,
 * so a half-finished download is never offered to the installer.
 */
public final class UpdateDownload {

    public interface Progress {
        /** total is -1 when the server doesn't say how big the file is. */
        void onProgress(long done, long total);
    }

    private UpdateDownload() {}

    /**
     * Downloads url to dest. Follows GitHub's redirect to its download server. Throws IOException
     * on network trouble, a bad HTTP status, a short download, or when cancel is set.
     */
    public static void download(String url, File dest, String userAgent, Progress progress, AtomicBoolean cancel)
            throws IOException {
        File part = new File(dest.getPath() + ".part");
        //noinspection ResultOfMethodCallIgnored
        part.delete();
        HttpURLConnection c = open(url, userAgent);
        try {
            int code = c.getResponseCode();
            if (code != 200) throw new IOException("GitHub answered HTTP " + code);
            long total = c.getContentLengthLong();
            long done = 0;
            byte[] buf = new byte[16384];
            try (InputStream in = c.getInputStream(); OutputStream out = new FileOutputStream(part)) {
                int n;
                long lastReport = 0;
                while ((n = in.read(buf)) > 0) {
                    if (cancel != null && cancel.get()) throw new IOException("cancelled");
                    out.write(buf, 0, n);
                    done += n;
                    long now = System.currentTimeMillis();
                    if (progress != null && now - lastReport >= 200) {
                        lastReport = now;
                        progress.onProgress(done, total);
                    }
                }
            }
            if (total > 0 && done != total) throw new IOException("download stopped early (" + done + " of " + total + " bytes)");
            if (done < 1024) throw new IOException("download was empty");
            if (progress != null) progress.onProgress(done, total);
            //noinspection ResultOfMethodCallIgnored
            dest.delete();
            if (!part.renameTo(dest)) throw new IOException("couldn't save the download");
        } catch (IOException e) {
            //noinspection ResultOfMethodCallIgnored
            part.delete();
            throw e;
        } finally {
            c.disconnect();
        }
    }

    /** Opens the URL, following up to 5 redirects by hand (also across http/https, which Java won't). */
    private static HttpURLConnection open(String url, String userAgent) throws IOException {
        String where = url;
        for (int hop = 0; hop < 6; hop++) {
            URL u = java.net.URI.create(where).toURL();
            HttpURLConnection c = (HttpURLConnection) u.openConnection();
            c.setInstanceFollowRedirects(false);
            c.setConnectTimeout(10000);
            c.setReadTimeout(20000);
            c.setRequestProperty("User-Agent", userAgent);
            c.setRequestProperty("Accept", "application/octet-stream");
            int code = c.getResponseCode();
            if (code == 301 || code == 302 || code == 303 || code == 307 || code == 308) {
                String next = c.getHeaderField("Location");
                c.disconnect();
                if (next == null || next.isEmpty()) throw new IOException("bad redirect from GitHub");
                try {
                    where = u.toURI().resolve(next).toString();
                } catch (java.net.URISyntaxException e) {
                    throw new IOException("bad redirect from GitHub");
                }
                if (!where.startsWith("https://")) throw new IOException("refusing a non-https download");
                continue;
            }
            return c;
        }
        throw new IOException("too many redirects");
    }

    /** "3.1 MB", "640 KB" */
    public static String size(long bytes) {
        if (bytes < 0) return "?";
        if (bytes < 1024 * 1024) return (bytes / 1024) + " KB";
        return String.format(java.util.Locale.US, "%.1f MB", bytes / 1048576.0);
    }
}
