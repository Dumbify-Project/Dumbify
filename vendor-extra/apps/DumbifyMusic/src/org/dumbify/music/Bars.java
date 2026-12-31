package org.dumbify.music;

import static org.dumbify.look.Parts.dp;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.view.View;

import org.dumbify.look.Spring;

/** Three bars that dance while it sounds and lie still when it doesn't. Draws nothing at all when it isn't the one, and nothing twice while still. */
final class Bars extends View {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Spring in = new Spring(0, .004f, v -> invalidate()), life = new Spring(0, .004f, v -> invalidate());
    private boolean moving;

    Bars(Context c) { super(c); }

    float up() { return in.at(); }

    void show(boolean here, boolean moves) {
        moving = here && moves;
        in.go(here ? 1 : 0, 1, 320);
        life.go(moving ? 1 : 0, 1, 200);
        invalidate();
    }

    @Override protected void onDraw(Canvas c) {
        float up = Math.max(0, Math.min(1, in.at())), alive = Math.max(0, Math.min(1, life.at()));
        if (up <= .01f) return;
        float mid = getWidth() / 2f, r = Math.min(dp(getContext(), 17), getWidth() * .36f), w = r * .19f;
        paint.setColor(Math.round(up * 0x99) << 24 | 0x000A10);
        c.drawCircle(mid, mid, r, paint);
        paint.setColor(Math.round(up * 255) << 24 | 0xFFFFFF);
        double t = android.view.animation.AnimationUtils.currentAnimationTimeMillis() / 240.0;
        for (int i = 0; i < 3; i++) {
            float h = r * (.22f + .3f * alive * (1 + (float) Math.sin(t * (1 + i % 2 * .6) + i * 2.1))), x = mid + (i - 1) * w * 2.2f;
            c.drawRoundRect(x - w / 2, mid - h, x + w / 2, mid + h, w / 2, w / 2, paint);
        }
        if (moving && isShown() && android.animation.ValueAnimator.areAnimatorsEnabled()) postInvalidateOnAnimation();
    }
}
