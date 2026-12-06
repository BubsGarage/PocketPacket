package com.bubsgarage.pocketpacket;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;

import java.io.File;
import java.io.FileNotFoundException;
import java.util.List;

/**
 * Lets Android's installer read a downloaded update APK, and nothing else.
 *
 * Serves read-only files from the app's cache/updates/ folder as
 * content://com.bubsgarage.pocketpacket.updates/PocketPacket-1.2.apk. It isn't exported:
 * the installer can only open a file the Update page grants it with FLAG_GRANT_READ_URI_PERMISSION.
 * (This does what AndroidX's FileProvider does, without adding a library to PocketPacket.)
 */
public final class UpdateProvider extends ContentProvider {

    public static final String MIME = "application/vnd.android.package-archive";

    /** The authority, from the manifest: applicationId + ".updates". */
    public static String authority(android.content.Context c) {
        return c.getPackageName() + ".updates";
    }

    /** The folder the Update page downloads into. */
    public static File dir(android.content.Context c) {
        return new File(c.getCacheDir(), "updates");
    }

    public static Uri uriFor(android.content.Context c, File f) {
        return new Uri.Builder().scheme("content").authority(authority(c)).appendPath(f.getName()).build();
    }

    @Override
    public boolean onCreate() {
        return true;
    }

    /** Only a plain file name directly inside cache/updates/, ending in .apk. */
    private File fileFor(Uri uri) throws FileNotFoundException {
        List<String> seg = uri.getPathSegments();
        if (getContext() == null || seg.size() != 1) throw new FileNotFoundException(String.valueOf(uri));
        String name = seg.get(0);
        if (name.contains("/") || name.contains("\\") || name.startsWith(".") || !name.endsWith(".apk")) {
            throw new FileNotFoundException(name);
        }
        File f = new File(dir(getContext()), name);
        if (!f.isFile()) throw new FileNotFoundException(name);
        return f;
    }

    @Override
    public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
        if (mode != null && !mode.equals("r")) throw new FileNotFoundException("read-only");
        return ParcelFileDescriptor.open(fileFor(uri), ParcelFileDescriptor.MODE_READ_ONLY);
    }

    @Override
    public String getType(Uri uri) {
        return MIME;
    }

    @Override
    public Cursor query(Uri uri, String[] projection, String selection, String[] selectionArgs, String sortOrder) {
        File f;
        try {
            f = fileFor(uri);
        } catch (FileNotFoundException e) {
            return null;
        }
        String[] cols = projection == null ? new String[]{OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE} : projection;
        MatrixCursor c = new MatrixCursor(cols, 1);
        Object[] row = new Object[cols.length];
        for (int i = 0; i < cols.length; i++) {
            if (OpenableColumns.DISPLAY_NAME.equals(cols[i])) row[i] = f.getName();
            else if (OpenableColumns.SIZE.equals(cols[i])) row[i] = f.length();
        }
        c.addRow(row);
        return c;
    }

    @Override
    public Uri insert(Uri uri, ContentValues values) {
        throw new UnsupportedOperationException("read-only");
    }

    @Override
    public int delete(Uri uri, String selection, String[] selectionArgs) {
        throw new UnsupportedOperationException("read-only");
    }

    @Override
    public int update(Uri uri, ContentValues values, String selection, String[] selectionArgs) {
        throw new UnsupportedOperationException("read-only");
    }
}
