package org.dumbify.camera;

import static org.dumbify.look.Parts.dp;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.view.MotionEvent;
import android.view.View;

import org.dumbify.look.Accent;
import org.dumbify.look.Parts;

/** The one large button. White for a photo, the owner's color for a video, a square while it records. A ring runs out from it, like a drop. */
final class Shutter extends View {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private float film, rolling, ring = 1, sunk;

    Shutter(Context c) {
        super(c);
        setClickable(true);
        setFocusable(true);
        java.util.function.Consumer<MotionEvent> soft = Parts.soft(this);
        setOnTouchListener((v, e) -> {
            soft.accept(e);
            if (e.getActionMasked() == MotionEvent.ACTION_DOWN) to(sunk, 1, 90, x -> sunk = x);
            if (e.getActionMasked() == MotionEvent.ACTION_UP || e.getActionMasked() == MotionEvent.ACTION_CANCEL) to(sunk, 0, 260, x -> sunk = x);
            return false;
        });
    }

    private interface Set { void at(float x); }

    private void to(float from, float to, int ms, Set set) {
        ValueAnimator a = ValueAnimator.ofFloat(from, to).setDuration(ms);
        a.setInterpolator(Parts.EASE);
        a.addUpdateListener(x -> { set.at((float) x.getAnimatedValue()); invalidate(); });
        a.start();
    }

    void film(boolean on) { to(film, on ? 1 : 0, 320, x -> film = x); }
    void rolling(boolean on) { to(rolling, on ? 1 : 0, 320, x -> rolling = x); }
    void drop() { to(0, 1, 700, x -> ring = x); }

    @Override protected void onMeasure(int w, int h) { setMeasuredDimension(dp(getContext(), 104), dp(getContext(), 92)); }

    @Override protected void onDraw(Canvas c) {
        float x = getWidth() / 2f, y = getHeight() / 2f, r = dp(getContext(), 38), line = dp(getContext(), 3);
        paint.setStyle(Paint.Style.STROKE);
        if (ring < 1) {
            paint.setStrokeWidth(line * (1 - ring));
            paint.setColor(Math.round(200 * (1 - ring)) << 24 | 0xFFFFFF);
            c.drawCircle(x, y, r + dp(getContext(), 14) * ring, paint);
        }
        paint.setStrokeWidth(line);
        paint.setColor(0xE6FFFFFF);
        c.drawCircle(x, y, r, paint);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(Parts.mix(Parts.WHITE, Accent.main(), film));
        float in = (r - line * 2.2f) * (1 - .1f * sunk) * (1 - .52f * rolling), corner = in * (1 - .7f * rolling);
        c.drawRoundRect(x - in, y - in, x + in, y + in, corner, corner, paint);
    }
}
