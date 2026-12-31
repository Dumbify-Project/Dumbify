package org.dumbify.camera;

import static org.dumbify.look.Parts.dp;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.view.View;

import org.dumbify.look.Accent;
import org.dumbify.look.Parts;

/** What is drawn over the picture: the grid, a ring where it is asked to be sharp, and the blink of a photo. */
final class Over extends View {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private float grid, x, y, ring = 1, blink;
    private boolean found;

    Over(Context c) { super(c); }

    private interface Set { void at(float v); }

    private void go(float from, float to, int ms, Set s) {
        ValueAnimator a = ValueAnimator.ofFloat(from, to).setDuration(ms);
        a.setInterpolator(Parts.EASE);
        a.addUpdateListener(v -> { s.at((float) v.getAnimatedValue()); invalidate(); });
        a.start();
    }

    void grid(boolean on, boolean softly) { if (softly) go(grid, on ? 1 : 0, 260, v -> grid = v); else grid = on ? 1 : 0; }
    void blink() { go(1, 0, 260, v -> blink = v); }
    void focus(float x, float y) { this.x = x; this.y = y; found = false; go(0, 1, 1300, v -> ring = v); }
    void focused() { found = true; }

    @Override protected void onDraw(Canvas c) {
        float w = getWidth(), h = getHeight(), one = dp(getContext(), 1);
        if (grid > 0) {
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(Math.round(90 * grid) << 24 | 0xFFFFFF);
            for (int i = 1; i < 3; i++) {
                c.drawRect(w * i / 3 - one / 2, 0, w * i / 3 + one / 2, h * grid, paint);
                c.drawRect(0, h * i / 3 - one / 2, w * grid, h * i / 3 + one / 2, paint);
            }
        }
        if (ring < 1) {
            float in = Math.min(1, ring * 5), out = Math.min(1, (1 - ring) * 4);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(one * 2);
            paint.setColor((found ? Accent.light() : Parts.WHITE) & 0xFFFFFF | Math.round(235 * out) << 24);
            c.drawCircle(x, y, dp(getContext(), 46) - dp(getContext(), 14) * in, paint);
        }
        if (blink > 0) c.drawColor(Math.round(255 * blink) << 24);
    }
}
