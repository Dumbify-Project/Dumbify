package org.dumbify.look;

import android.app.WallpaperManager;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;

/** The wallpaper as glass sees it: once clear, once softly blurred. Made once and kept, so nothing is blurred while drawing. */
public final class Wall {
    private static final int SMALL = 8;
    private static Wall last;
    private final int width, height, id;
    public final BitmapShader clear, soft;

    /** For this screen, the way it is held now. */
    public static Wall of(Context c) {
        android.graphics.Rect all = c.getSystemService(android.view.WindowManager.class).getMaximumWindowMetrics().getBounds();
        return of(c, all.width(), all.height());
    }

    /** Null when the picture can't be read, as with a live wallpaper. Glass then falls back to plain frosting. */
    public static Wall of(Context c, int width, int height) {
        WallpaperManager m = c.getSystemService(WallpaperManager.class);
        int id = m.getWallpaperId(WallpaperManager.FLAG_SYSTEM);
        if (last != null && last.id == id && last.width == width && last.height == height) return last;
        try {
            Drawable d = m.getWallpaperInfo() == null ? m.getDrawable() : null;
            return last = d == null || d.getIntrinsicWidth() <= 0 ? null : new Wall(d, width, height, id);
        } catch (RuntimeException e) {
            return last = null;
        }
    }

    private Wall(Drawable d, int width, int height, int id) {
        this.width = width;
        this.height = height;
        this.id = id;
        // Fills the screen from the left, as Android places it.
        float scale = Math.max(width / (float) d.getIntrinsicWidth(), height / (float) d.getIntrinsicHeight());
        float fine = Math.min(1, 1 / scale);                            // no finer than the picture itself
        Bitmap big = Bitmap.createBitmap(Math.round(width * fine), Math.round(height * fine), Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(big);
        canvas.scale(fine, fine);
        d.setBounds(0, 0, Math.round(d.getIntrinsicWidth() * scale), Math.round(d.getIntrinsicHeight() * scale));
        d.draw(canvas);
        float dark = dim(light(big));
        if (dark > 0) canvas.drawColor(android.graphics.Color.argb(dark, 0, .04f, .06f));
        Bitmap small = Bitmap.createBitmap(width / SMALL, height / SMALL, Bitmap.Config.ARGB_8888);
        new Canvas(small).drawBitmap(big, null, new android.graphics.Rect(0, 0, small.getWidth(), small.getHeight()), new Paint(Paint.FILTER_BITMAP_FLAG));
        for (int i = 0; i < 3; i++) blur(small, 5);
        Bitmap kept = big.copy(Bitmap.Config.HARDWARE, false);           // on the graphics chip only, not twice in memory
        clear = shader(kept == null ? big : kept, 1 / fine);
        soft = shader(small, SMALL);
    }

    private static float light(Bitmap b) {
        Bitmap t = Bitmap.createScaledBitmap(b, 16, 30, true);
        float all = 0;
        for (int y = 0; y < 30; y++) for (int x = 0; x < 16; x++) all += android.graphics.Color.luminance(t.getPixel(x, y));
        return all / 480;
    }

    /** White words need a background no lighter than this. The launcher's own pictures already are, and are left alone. */
    private static float dim(float light) { return light <= .16f ? 0 : Math.max(0, Math.min(.7f, 1 - (float) Math.pow(.14f / light, 1 / 2.2))); }

    private static BitmapShader shader(Bitmap b, float scale) {
        BitmapShader s = new BitmapShader(b, Shader.TileMode.MIRROR, Shader.TileMode.MIRROR);
        Matrix m = new Matrix();
        m.setScale(scale, scale);
        s.setLocalMatrix(m);
        s.setFilterMode(BitmapShader.FILTER_MODE_LINEAR);
        return s;
    }

    /** A box blur along rows, then columns. Three of these look like a proper soft blur. */
    private static void blur(Bitmap b, int r) {
        int w = b.getWidth(), h = b.getHeight();
        int[] p = new int[w * h], q = new int[w * h];
        b.getPixels(p, 0, w, 0, 0, w, h);
        pass(p, q, w, h, r);
        pass(q, p, h, w, r);
        b.setPixels(p, 0, w, 0, 0, w, h);
    }

    /** Blurs rows and writes them out as columns. */
    private static void pass(int[] in, int[] out, int w, int h, int r) {
        int n = 2 * r + 1;
        for (int y = 0; y < h; y++) {
            int red = 0, green = 0, blue = 0;
            for (int x = -r; x <= r; x++) {
                int c = in[y * w + Math.min(Math.max(x, 0), w - 1)];
                red += c >> 16 & 255; green += c >> 8 & 255; blue += c & 255;
            }
            for (int x = 0; x < w; x++) {
                out[x * h + y] = 0xFF000000 | red / n << 16 | green / n << 8 | blue / n;
                int gone = in[y * w + Math.max(x - r, 0)], came = in[y * w + Math.min(x + r + 1, w - 1)];
                red += (came >> 16 & 255) - (gone >> 16 & 255); green += (came >> 8 & 255) - (gone >> 8 & 255); blue += (came & 255) - (gone & 255);
            }
        }
    }
}
