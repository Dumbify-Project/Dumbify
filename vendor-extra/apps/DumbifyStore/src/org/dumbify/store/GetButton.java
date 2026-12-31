package org.dumbify.store;

import static org.dumbify.look.Parts.dp;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.MotionEvent;
import android.view.View;

import org.dumbify.look.Accent;
import org.dumbify.look.Parts;
import org.dumbify.look.Spring;

/** Get, Open or Update. While something is on its way it draws together into a ring that fills, and a tap stops it. */
final class GetButton extends View {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Spring ring = new Spring(0, .003f, v -> invalidate()), part = new Spring(0, .002f, v -> invalidate()), main = new Spring(0, .004f, v -> invalidate());
    private final java.util.function.Consumer<MotionEvent> soft;
    private String word = "";
    private boolean unknown;

    GetButton(Context c, Runnable run) {
        super(c);
        soft = Parts.soft(this);
        paint.setTypeface(c.getResources().getFont(R.font.figtree));
        paint.setFontVariationSettings("'wght' 650");
        paint.setTextAlign(Paint.Align.CENTER);
        paint.setTextSize(android.util.TypedValue.applyDimension(android.util.TypedValue.COMPLEX_UNIT_SP, 15, c.getResources().getDisplayMetrics()));
        setOnClickListener(v -> run.run());
    }

    /** @param word what a tap does. @param accent it is the thing to do. @param got below 0: not on its way. Above 1: nobody knows how much */
    void show(String word, boolean accent, float got, String says) {
        boolean first = getContentDescription() == null;
        this.word = word;
        setContentDescription(says);
        unknown = got > 1;
        if (first) { ring.set(got >= 0 ? 1 : 0); main.set(accent ? 1 : 0); }
        else { ring.go(got >= 0 ? 1 : 0, .7f, 260); main.go(accent ? 1 : 0, 1, 200); }
        if (got < 0) part.set(0); else if (!unknown) part.go(got, 1, 120);
        invalidate();
    }

    @Override protected void onMeasure(int w, int h) { setMeasuredDimension(dp(getContext(), 82), dp(getContext(), 48)); }
    @Override public boolean onTouchEvent(MotionEvent e) { soft.accept(e); return super.onTouchEvent(e); }

    @Override protected void onDraw(Canvas c) {
        float r = dp(getContext(), 18), y = getHeight() / 2f, w = getWidth(), v = ring.at(), sure = Math.max(0, Math.min(1, v)), x = w / 2, half = Math.max(r, w / 2 + (r - w / 2) * v);
        // It keeps to the right, where the ring stays.
        x = w - half;
        paint.setStyle(Paint.Style.FILL);
        int quiet = 0x2EFFFFFF, strong = Accent.main();
        paint.setColor(Parts.mix(Parts.mix(quiet, strong, Math.max(0, Math.min(1, main.at()))), 0x1FFFFFFF, sure));
        c.drawRoundRect(x - half, y - r, x + half, y + r, r, r, paint);
        if (sure < 1) {
            paint.setColor(Math.round(255 * Math.max(0, 1 - 2 * sure)) << 24 | 0xFFFFFF);
            c.drawText(word, x, y - (paint.ascent() + paint.descent()) / 2, paint);
        }
        if (sure <= .02f) return;
        float line = dp(getContext(), 3), in = line / 2;
        RectF o = new RectF(x - r + in, y - r + in, x + r - in, y + r - in);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setStrokeWidth(line);
        paint.setColor(Accent.light() & 0xFFFFFF | Math.round(255 * sure) << 24);
        if (unknown) {
            float turn = android.os.SystemClock.uptimeMillis() % 1100 / 1100f * 360;
            c.drawArc(o, turn, 90, false, paint);
            if (isShown()) postInvalidateOnAnimation();
        } else c.drawArc(o, -90, 360 * Math.max(.02f, Math.min(1, part.at())), false, paint);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(Math.round(230 * sure) << 24 | 0xFFFFFF);
        float s = dp(getContext(), 4.5f) * sure;
        if (!unknown) c.drawRoundRect(x - s, y - s, x + s, y + s, s * .4f, s * .4f, paint);
    }

    @Override public void onInitializeAccessibilityNodeInfo(android.view.accessibility.AccessibilityNodeInfo i) {
        super.onInitializeAccessibilityNodeInfo(i);
        i.setClassName(android.widget.Button.class.getName());
    }
}
