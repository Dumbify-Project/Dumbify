package org.dumbify.music;

import android.content.ContentUris;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;
import android.media.MediaMetadataRetriever;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.provider.MediaStore.Audio;
import android.util.LruCache;
import android.util.Size;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

/** Covers, from the files themselves. */
final class Art {
    static final int SMALL = 160, LARGE = 900;
    private static final Bitmap NONE = Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888);
    private static final LruCache<String, Bitmap> kept = new LruCache<>(48 << 20) { @Override protected int sizeOf(String k, Bitmap b) { return b.getByteCount(); } };
    private static final ExecutorService readers = Executors.newFixedThreadPool(3);
    private static final Handler main = new Handler(Looper.getMainLooper());

    private static String key(Song s, int side) { return (s.id() == 0 ? s.uri() : "a" + s.albumId()) + "@" + side; }

    /** Its cover, or null. Not from the main thread. */
    static Bitmap of(Context c, Song s, int side) {
        String key = key(s, side);
        Bitmap b = kept.get(key);
        if (b == null) kept.put(key, b = read(c, s, side));
        return b == NONE ? null : b;
    }

    private static Bitmap read(Context c, Song s, int side) {
        for (Uri from : s.id() == 0 ? List.<Uri>of() : List.of(ContentUris.withAppendedId(Audio.Albums.EXTERNAL_CONTENT_URI, s.albumId()), s.uri())) {
            try {
                return c.getContentResolver().loadThumbnail(from, new Size(side, side), null);
            } catch (java.io.IOException | RuntimeException e) { /* it has none: then the next place */ }
        }
        if (s.id() != 0) return NONE;
        try (MediaMetadataRetriever m = new MediaMetadataRetriever()) {
            m.setDataSource(c, s.uri());
            byte[] in = m.getEmbeddedPicture();
            if (in == null) return NONE;
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inJustDecodeBounds = true;
            BitmapFactory.decodeByteArray(in, 0, in.length, o);
            o.inSampleSize = Math.max(1, Integer.highestOneBit(Math.max(1, Math.min(o.outWidth, o.outHeight) / side)));
            o.inJustDecodeBounds = false;
            Bitmap b = BitmapFactory.decodeByteArray(in, 0, in.length, o);
            return b == null ? NONE : b;
        } catch (java.io.IOException | RuntimeException e) {
            return NONE;
        }
    }

    /** Puts it into a view that may be showing something else by the time it is there. */
    static void into(Cover v, Song s, int side) { into(v, s == null ? List.of() : List.of(s), side); }

    /** One cover, or four in a square for a list of songs from several albums. */
    static void into(Cover v, List<Song> of, int side) {
        List<Song> four = new ArrayList<>();
        for (Song s : of) {
            if (four.stream().noneMatch(f -> key(f, 0).equals(key(s, 0)))) four.add(s);
            if (four.size() == 4) break;
        }
        List<Song> some = four.size() == 4 ? four : four.isEmpty() ? four : four.subList(0, 1);
        String key = some.stream().map(s -> key(s, side)).reduce("", String::concat);
        if (key.equals(v.getTag())) return;
        v.setTag(key);
        v.clear();
        if (some.isEmpty()) { v.none(); return; }
        Bitmap known = kept.get(key);
        if (known != null) { if (known == NONE) v.none(); else v.show(known, false); return; }
        Context app = v.getContext().getApplicationContext();
        readers.execute(() -> {
            if (!key.equals(v.getTag())) return;                      // scrolled past already
            Bitmap b = some.size() == 1 ? of(app, some.get(0), side) : square(app, some, side);
            if (some.size() > 1) kept.put(key, b == null ? NONE : b);
            main.post(() -> { if (!key.equals(v.getTag())) return; if (b == null) v.none(); else v.show(b, true); });
        });
    }

    private static Bitmap square(Context c, List<Song> four, int side) {
        Bitmap out = Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888);
        Canvas to = new Canvas(out);
        to.drawColor(0x1FFFFFFF);
        Paint p = new Paint(Paint.FILTER_BITMAP_FLAG);
        boolean any = false;
        for (int i = 0; i < 4; i++) {
            Bitmap b = of(c, four.get(i), side);
            if (b == null) continue;
            any = true;
            if (b.getConfig() == Bitmap.Config.HARDWARE) b = b.copy(Bitmap.Config.ARGB_8888, false);
            int x = i % 2 * side / 2, y = i / 2 * side / 2, s = Math.min(b.getWidth(), b.getHeight()), l = (b.getWidth() - s) / 2, t = (b.getHeight() - s) / 2;
            to.drawBitmap(b, new Rect(l, t, l + s, t + s), new Rect(x, y, x + side / 2, y + side / 2), p);
        }
        return any ? out : null;
    }

    static void fetch(Context c, Song s, int side, Consumer<Bitmap> then) {
        Context app = c.getApplicationContext();
        readers.execute(() -> { Bitmap b = of(app, s, side); main.post(() -> then.accept(b)); });
    }


    private Art() {}
}
