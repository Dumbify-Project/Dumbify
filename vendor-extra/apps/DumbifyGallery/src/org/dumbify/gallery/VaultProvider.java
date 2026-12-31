package org.dumbify.gallery;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.database.Cursor;
import android.net.Uri;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.ParcelFileDescriptor;
import android.os.ProxyFileDescriptorCallback;
import android.os.storage.StorageManager;
import android.system.ErrnoException;
import android.system.OsConstants;

import java.io.FileNotFoundException;
import java.io.IOException;
import java.security.GeneralSecurityException;

/**
 * Lets Android's picture and video code read from the open vault. What it asks for is decrypted in memory, piece by piece; nothing
 * decrypted is written anywhere. Not exported: other apps can't ask, and when the vault is locked neither can this one.
 */
public final class VaultProvider extends ContentProvider {
    private Handler reader;

    @Override public boolean onCreate() { return true; }

    @Override public ParcelFileDescriptor openFile(Uri u, String mode) throws FileNotFoundException {
        if (!"r".equals(mode)) throw new FileNotFoundException();
        synchronized (this) {
            if (reader == null) {
                HandlerThread t = new HandlerThread("vault");
                t.start();
                reader = new Handler(t.getLooper());
            }
        }
        try {
            Sealed s = Vault.read(getContext(), String.valueOf(u.getLastPathSegment()));
            return getContext().getSystemService(StorageManager.class).openProxyFileDescriptor(ParcelFileDescriptor.MODE_READ_ONLY, new ProxyFileDescriptorCallback() {
                @Override public long onGetSize() { return s.length; }
                @Override public int onRead(long from, int size, byte[] to) throws ErrnoException {
                    try {
                        return s.read(from, to, 0, size);
                    } catch (IOException | GeneralSecurityException e) {
                        throw new ErrnoException("read", OsConstants.EIO);
                    }
                }
                @Override public void onRelease() { try { s.close(); } catch (IOException e) { android.util.Log.w("DumbifyGallery", "not closed", e); } }
            }, reader);
        } catch (IOException e) {
            throw (FileNotFoundException) new FileNotFoundException().initCause(e);
        }
    }

    @Override public String getType(Uri u) { return Vault.type(getContext(), String.valueOf(u.getLastPathSegment())); }
    @Override public Cursor query(Uri u, String[] what, String where, String[] with, String order) { return null; }
    @Override public Uri insert(Uri u, ContentValues v) { throw new UnsupportedOperationException(); }
    @Override public int update(Uri u, ContentValues v, String where, String[] with) { throw new UnsupportedOperationException(); }
    @Override public int delete(Uri u, String where, String[] with) { throw new UnsupportedOperationException(); }
}
