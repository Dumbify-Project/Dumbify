package org.dumbify.contacts;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.ImageDecoder;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.util.LruCache;

import org.dumbify.look.Face;

import java.io.IOException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Fetches pictures in the background, and keeps the small ones. */
final class Faces {
    private static final LruCache<String, Bitmap> KEPT = new LruCache<>(300);
    private static final ExecutorService READERS = Executors.newFixedThreadPool(3);
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    static void show(Context c, Face f, String name, String picture) {
        f.name(name);
        f.setTag(picture);
        if (picture == null) return;
        Bitmap b = KEPT.get(picture);
        if (b != null) { f.picture(b, false); return; }
        READERS.execute(() -> {
            Bitmap got;
            try {
                got = read(c, Uri.parse(picture), 480);
            } catch (IOException | RuntimeException e) {
                return;                                 // the letters stay
            }
            KEPT.put(picture, got);
            MAIN.post(() -> { if (picture.equals(f.getTag())) f.picture(got, true); });           // the row may be someone else's by now
        });
    }

    /** No more than this many points on its shorter side. */
    static Bitmap read(Context c, Uri u, int most) throws IOException {
        return ImageDecoder.decodeBitmap(ImageDecoder.createSource(c.getContentResolver(), u), (d, info, s) -> {
            float by = most / (float) Math.min(info.getSize().getWidth(), info.getSize().getHeight());
            if (by < 1) d.setTargetSize(Math.round(info.getSize().getWidth() * by), Math.round(info.getSize().getHeight() * by));
            d.setAllocator(ImageDecoder.ALLOCATOR_SOFTWARE);
        });
    }

    private Faces() {}
}
