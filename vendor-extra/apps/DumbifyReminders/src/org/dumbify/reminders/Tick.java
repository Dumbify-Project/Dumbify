package org.dumbify.reminders;

import static org.dumbify.look.Parts.dp;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.view.HapticFeedbackConstants;
import android.view.View;

import org.dumbify.look.Accent;
import org.dumbify.look.Parts;
import org.dumbify.look.Spring;

/** The circle in front of a reminder. Fills with a little too much joy. */
final class Tick extends View {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path tick = new Path();
    private final Spring on = new Spring(0, .004f, v -> invalidate());
    private boolean is;

    Tick(Context c) {
        super(c);
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setStrokeJoin(Paint.Join.ROUND);
        setFocusable(true);
    }

    boolean is() { return is; }

    void set(boolean to, boolean softly) {
        if (to == is && softly) return;
        is = to;
        setStateDescription(getContext().getString(to ? R.string.done : R.string.open));
        if (softly) { performHapticFeedback(to ? HapticFeedbackConstants.CONFIRM : HapticFeedbackConstants.CONTEXT_CLICK); on.go(to ? 1 : 0, to ? .42f : 1, 420); } else on.set(to ? 1 : 0);
    }

    @Override protected void onDraw(Canvas c) {
        float x = getWidth() / 2f, y = getHeight() / 2f, r = dp(getContext(), 12), full = on.at(), f = Math.max(0, Math.min(1, full));
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(dp(getContext(), 1.9f));
        paint.setColor(0xB3FFFFFF);
        c.drawCircle(x, y, r, paint);
        if (full <= .01f) return;
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(Accent.main());
        c.drawCircle(x, y, (r + dp(getContext(), 1)) * full, paint);
        tick.rewind();
        tick.moveTo(x - r * .42f * f, y + r * .04f * f);
        tick.lineTo(x - r * .1f * f, y + r * .36f * f);
        tick.lineTo(x + r * .46f * f, y - r * .34f * f);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(dp(getContext(), 2.4f));
        paint.setColor(Parts.WHITE);
        c.drawPath(tick, paint);
    }
}
