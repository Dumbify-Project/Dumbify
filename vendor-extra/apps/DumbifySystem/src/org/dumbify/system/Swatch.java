package org.dumbify.system;

import static org.dumbify.look.Parts.dp;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.view.View;

import org.dumbify.look.Parts;

/** A colour to choose. The chosen one draws in a little and gets a ring. */
final class Swatch extends View {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final int colour;
    private float at;

    Swatch(Context c, int colour, boolean on) {
        super(c);
        this.colour = colour;
        at = on ? 1 : 0;
        setSelected(on);
    }

    void set(boolean on) {
        if (on == isSelected()) return;
        setSelected(on);
        ValueAnimator run = ValueAnimator.ofFloat(at, on ? 1 : 0).setDuration(280);
        run.setInterpolator(Parts.EASE);
        run.addUpdateListener(a -> { at = (float) a.getAnimatedValue(); invalidate(); });
        run.start();
    }

    @Override protected void onDraw(Canvas c) {
        float x = getWidth() / 2f, y = getHeight() / 2f, r = Math.min(getWidth(), getHeight()) / 2f - dp(getContext(), 6);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(colour);
        c.drawCircle(x, y, r * (1 - .2f * at), paint);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(dp(getContext(), 2));
        paint.setColor(Parts.mix(0x33FFFFFF, Parts.WHITE, at));
        c.drawCircle(x, y, r - dp(getContext(), 1) * at, paint);
    }
}
