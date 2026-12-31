package org.dumbify.look;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.drawable.Drawable;
import android.view.View;

/** The wallpaper as a page's own background, exactly where the launcher shows it, so that glass and what is behind it agree. */
public final class Backdrop extends Drawable {
    private final View view;
    private final Paint paint = new Paint();
    private final int[] at = new int[2];

    /** @return false when the wallpaper can't be read, as with one that moves. Then the window has to show and blur it itself */
    public static boolean on(View v) {
        Wall w = Wall.of(v.getContext());
        if (w == null) return false;
        v.setBackground(new Backdrop(v, w));
        return true;
    }

    private Backdrop(View v, Wall w) {
        view = v;
        paint.setShader(w.clear);
    }

    @Override public void draw(Canvas c) {
        view.getLocationOnScreen(at);
        c.save();
        c.translate(-at[0], -at[1]);
        c.drawRect(at[0], at[1], at[0] + getBounds().width(), at[1] + getBounds().height(), paint);
        c.restore();
    }

    @Override public void setAlpha(int a) { paint.setAlpha(a); invalidateSelf(); }
    @Override public void setColorFilter(ColorFilter f) { paint.setColorFilter(f); }
    @SuppressWarnings("deprecation") @Override public int getOpacity() { return PixelFormat.OPAQUE; }
}
