package org.dumbify.gallery;

import android.content.ContentResolver;
import android.content.ContentUris;
import android.content.ContentValues;
import android.content.Context;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.media.ExifInterface;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.MediaStore;
import android.provider.MediaStore.Files.FileColumns;
import android.util.LruCache;
import android.util.Size;

import org.dumbify.look.Picture;

import java.io.IOException;
import java.io.InputStream;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.LinkedBlockingDeque;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/** Pictures and videos, as Android's media storage knows them. */
final class Shots {
    record Shot(Uri uri, boolean video, String type, long taken, long length, long album, String albumName) {
        LocalDateTime when() { return LocalDateTime.ofInstant(Instant.ofEpochMilli(taken), ZoneId.systemDefault()); }
    }

    /** What the viewer goes through. Too long to hand over in an intent. */
    static List<Shot> shown = List.of();

    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final LruCache<Uri, Bitmap> KEPT = new LruCache<>((int) (Runtime.getRuntime().maxMemory() / 5)) {
        @Override protected int sizeOf(Uri u, Bitmap b) { return b.getByteCount(); }
    };
    /** Last asked, first fetched: that is what is on the screen now. */
    private static final ExecutorService READERS = new ThreadPoolExecutor(4, 4, 20, TimeUnit.SECONDS, new LinkedBlockingDeque<>() {
        @Override public boolean offer(Runnable r) { return offerFirst(r); }
    });

    /** Newest first. Never on the main thread. */
    static List<Shot> all(Context c, boolean trashed) {
        List<Shot> all = new ArrayList<>();
        Bundle how = new Bundle();
        how.putString(ContentResolver.QUERY_ARG_SQL_SELECTION, FileColumns.MEDIA_TYPE + " IN (" + FileColumns.MEDIA_TYPE_IMAGE + "," + FileColumns.MEDIA_TYPE_VIDEO + ")");
        how.putInt(MediaStore.QUERY_ARG_MATCH_TRASHED, trashed ? MediaStore.MATCH_ONLY : MediaStore.MATCH_EXCLUDE);
        String[] want = {FileColumns._ID, FileColumns.MEDIA_TYPE, FileColumns.MIME_TYPE, MediaStore.MediaColumns.DATE_TAKEN, FileColumns.DATE_MODIFIED, MediaStore.MediaColumns.DURATION, MediaStore.MediaColumns.BUCKET_ID, MediaStore.MediaColumns.BUCKET_DISPLAY_NAME};
        SharedPreferences dates = c.getSharedPreferences("dates", Context.MODE_PRIVATE);
        SharedPreferences.Editor learnt = dates.edit();
        try (Cursor q = c.getContentResolver().query(MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL), want, how, null)) {
            while (q != null && q.moveToNext()) {
                boolean video = q.getInt(1) == FileColumns.MEDIA_TYPE_VIDEO;
                Uri in = video ? MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL) : MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL);
                Uri u = ContentUris.withAppendedId(in, q.getLong(0));
                long changed = q.getLong(4) * 1000, taken = q.getLong(3);
                if (taken <= 0) {
                    String known = q.getLong(0) + "/" + changed;
                    taken = dates.getLong(known, 0);
                    if (taken == 0) learnt.putLong(known, taken = video ? changed : written(c, u, changed));
                }
                all.add(new Shot(u, video, q.getString(2), taken, q.getLong(5), q.getLong(6), q.isNull(7) ? "" : q.getString(7)));
            }
        }
        learnt.apply();
        all.sort(Comparator.comparingLong(Shot::taken).reversed());
        return all;
    }

    /**
     * The date in the picture itself. Android leaves it out when the camera didn't say which time zone it was in, and pictures copied
     * from an old phone would then all be from today. Looked up once for each.
     */
    private static long written(Context c, Uri u, long otherwise) {
        try (InputStream in = c.getContentResolver().openInputStream(u)) {
            if (in == null) return otherwise;
            ExifInterface x = new ExifInterface(in);
            String d = x.getAttribute(ExifInterface.TAG_DATETIME_ORIGINAL);
            if (d == null) d = x.getAttribute(ExifInterface.TAG_DATETIME);
            return d == null ? otherwise : LocalDateTime.parse(d.trim(), DateTimeFormatter.ofPattern("yyyy:MM:dd HH:mm:ss")).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli();
        } catch (IOException | RuntimeException e) {
            return otherwise;                                           // no date, or not one
        }
    }

    /** The small picture, from Android's own store of them. */
    static void show(Context c, Picture p, Shot s) {
        Bitmap b = KEPT.get(s.uri);
        p.setTag(s.uri);
        p.clear(s.video ? length(s.length) : "");
        if (b != null) { p.show(b, false); return; }
        READERS.execute(() -> {
            if (!s.uri.equals(p.getTag())) return;                      // already scrolled past
            Bitmap got;
            try {
                got = small(c, s, 384);
            } catch (IOException | RuntimeException e) {
                return;                                                 // empty glass
            }
            if (Vault.ours(s.uri) && !Vault.isOpen()) return;
            KEPT.put(s.uri, got);
            MAIN.post(() -> { if (s.uri.equals(p.getTag())) p.show(got, true); });
        });
    }

    /** The vault has closed: nothing of it stays in memory. */
    static void forget() {
        for (Uri u : KEPT.snapshot().keySet()) if (Vault.ours(u)) KEPT.remove(u);
        if (!shown.isEmpty() && Vault.ours(shown.get(0).uri)) shown = List.of();
    }

    /** From Android's store of small pictures, or the vault's. */
    static Bitmap small(Context c, Shot s, int side) throws IOException {
        return Vault.ours(s.uri) ? Vault.small(c, s.uri) : c.getContentResolver().loadThumbnail(s.uri, new Size(side, side), null);
    }

    static Bitmap kept(Uri u) { return KEPT.get(u); }

    static String length(long ms) {
        long s = Math.round(ms / 1000.0);
        java.util.Locale l = java.util.Locale.getDefault();
        return s >= 3600 ? String.format(l, "%d:%02d:%02d", s / 3600, s / 60 % 60, s % 60) : String.format(l, "%d:%02d", s / 60, s % 60);
    }

    /** Into Trash, or out of it. Android empties it after 30 days. @return how many it worked for */
    static int trash(Context c, List<Shot> some, boolean in) {
        ContentValues v = new ContentValues();
        v.put(MediaStore.MediaColumns.IS_TRASHED, in ? 1 : 0);
        int n = 0;
        for (Shot s : some) {
            try {
                Bundle how = new Bundle();
                how.putInt(MediaStore.QUERY_ARG_MATCH_TRASHED, MediaStore.MATCH_INCLUDE);
                n += c.getContentResolver().update(s.uri, v, how) > 0 ? 1 : 0;
            } catch (SecurityException e) {
                android.util.Log.w("DumbifyGallery", "not allowed to", e);
            }
        }
        return n;
    }

    static int delete(Context c, List<Shot> some) {
        int n = 0;
        for (Shot s : some) {
            try {
                Bundle how = new Bundle();
                how.putInt(MediaStore.QUERY_ARG_MATCH_TRASHED, MediaStore.MATCH_INCLUDE);
                n += c.getContentResolver().delete(s.uri, how) > 0 ? 1 : 0;
            } catch (SecurityException e) {
                android.util.Log.w("DumbifyGallery", "not allowed to", e);
            }
        }
        return n;
    }

    private Shots() {}
}
