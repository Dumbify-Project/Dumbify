package org.dumbify.look;

import static org.dumbify.look.Parts.dp;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.view.View;

/** Slow rings on still water. They run for a few seconds and then stop, so a resting screen draws nothing. */
public final class Rings extends View {
    private static final float LIFE = 5200;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final float[][] drops = new float[6][];         // x, y, start
    private int next;

    public Rings(Context c) {
        super(c);
        paint.setStyle(Paint.Style.STROKE);
    }

    public void spread() {
        post(() -> {
            float x = getWidth() / 2f, y = getHeight() / 2f - dp(getContext(), 34);
            long now = android.os.SystemClock.uptimeMillis();
            for (int i = 0; i < 3; i++) add(x, y, now + i * 1500L);
        });
    }

    public void drop(float x, float y) {
        add(x, y, android.os.SystemClock.uptimeMillis());
    }

    public void still() {
        java.util.Arrays.fill(drops, null);
    }

    private void add(float x, float y, long start) {
        if (!android.animation.ValueAnimator.areAnimatorsEnabled()) return;
        drops[next++ % drops.length] = new float[] {x, y, start % 100000000L};
        invalidate();
    }

    @Override protected void onDraw(Canvas c) {
        float now = android.os.SystemClock.uptimeMillis() % 100000000L, reach = getHeight() * .62f;
        boolean busy = false;
        for (float[] d : drops) {
            if (d == null) continue;
            float t = (now - d[2]) / LIFE;
            if (t >= 1) continue;
            busy = true;
            if (t <= 0) continue;
            float r = reach * (1 - (1 - t) * (1 - t)) + 1, w = dp(getContext(), 26) + r * .09f;
            float a = (1 - t) * (1 - t) * Math.min(1, t * 9) * .24f;
            int light = Color.argb(a, .72f, .93f, .96f), dark = Color.argb(a * .8f, .01f, .1f, .14f);
            float in = Math.max(0, (r - w / 2) / (r + w / 2));
            paint.setShader(new RadialGradient(d[0], d[1], r + w / 2, new int[] {0, dark, light, 0},
                    new float[] {in, in + (1 - in) * .3f, in + (1 - in) * .62f, 1}, Shader.TileMode.CLAMP));
            paint.setStrokeWidth(w);
            c.drawCircle(d[0], d[1], r, paint);
        }
        if (busy) postInvalidateOnAnimation();
    }
}
