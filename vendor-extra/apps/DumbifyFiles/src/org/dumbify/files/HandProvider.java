package org.dumbify.files;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;
import android.webkit.MimeTypeMap;

import java.io.File;
import java.io.FileNotFoundException;
import java.util.Locale;

/** Hands one file to one other app, when the owner opens or shares it. Others can ask for nothing. */
public final class HandProvider extends ContentProvider {
    static Uri uri(File f) { return new Uri.Builder().scheme("content").authority("org.dumbify.files.hand").path(f.getPath()).build(); }

    static String type(Context c, String name) {
        int dot = name.lastIndexOf('.');
        String t = dot < 0 ? null : MimeTypeMap.getSingleton().getMimeTypeFromExtension(name.substring(dot + 1).toLowerCase(Locale.ROOT));
        return t == null ? "application/octet-stream" : t;
    }

    @Override public boolean onCreate() { return true; }

    @Override public ParcelFileDescriptor openFile(Uri u, String mode) throws FileNotFoundException {
        File f = file(u);
        if (!f.isFile()) throw new FileNotFoundException();
        return ParcelFileDescriptor.open(f, ParcelFileDescriptor.parseMode(mode));
    }

    /** Only from the shared storage, whatever the address says. */
    private static File file(Uri u) throws FileNotFoundException {
        try {
            File f = new File(String.valueOf(u.getPath())).getCanonicalFile();
            if (!f.getPath().startsWith("/storage/")) throw new FileNotFoundException();
            return f;
        } catch (java.io.IOException e) {
            throw new FileNotFoundException();
        }
    }

    @Override public String getType(Uri u) { return type(getContext(), String.valueOf(u.getLastPathSegment())); }

    @Override public Cursor query(Uri u, String[] what, String where, String[] with, String order) {
        String[] all = what == null ? new String[] {OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE} : what;
        MatrixCursor c = new MatrixCursor(all);
        try {
            File f = file(u);
            Object[] row = new Object[all.length];
            for (int i = 0; i < all.length; i++) row[i] = OpenableColumns.DISPLAY_NAME.equals(all[i]) ? f.getName() : OpenableColumns.SIZE.equals(all[i]) ? f.length() : null;
            c.addRow(row);
        } catch (FileNotFoundException e) {
            return c;
        }
        return c;
    }

    @Override public Uri insert(Uri u, ContentValues v) { throw new UnsupportedOperationException(); }
    @Override public int update(Uri u, ContentValues v, String where, String[] with) { throw new UnsupportedOperationException(); }
    @Override public int delete(Uri u, String where, String[] with) { throw new UnsupportedOperationException(); }
}
