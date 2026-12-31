package org.dumbify.look;

import static org.dumbify.look.Parts.dp;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.view.Gravity;
import android.widget.TextView;

/** A letter or a number in a circle that fills when it is chosen. For days of the week and days of the month. */
public final class Day extends TextView {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final boolean faint;
    private float at;
    private boolean ring, dot;
    private ValueAnimator run;

    /** @param faint shows a pale circle while it isn't chosen */
    public Day(Context c, String words, boolean on, boolean faint) {
        super(c);
        this.faint = faint;
        setText(words);
        setTextSize(faint ? 15 : 17);
        setTextColor(Parts.WHITE);
        setTypeface(c.getResources().getFont(R.font.figtree));
        setFontVariationSettings("'wght' " + (faint ? 600 : 550));
        setGravity(Gravity.CENTER);
        setIncludeFontPadding(false);
        at = on ? 1 : 0;
    }

    /** A ring around today. */
    public void ring(boolean on) { ring = on; invalidate(); }

    /** A dot under a day that has something in it. */
    public void dot(boolean on) { dot = on; invalidate(); }

    public void set(boolean on) {
        if (run != null) run.cancel();
        run = ValueAnimator.ofFloat(at, on ? 1 : 0).setDuration(260);
        run.setInterpolator(Parts.EASE);
        run.addUpdateListener(a -> { at = (float) a.getAnimatedValue(); invalidate(); });
        run.start();
    }

    @Override protected void onDraw(Canvas c) {
        float x = getWidth() / 2f, y = getHeight() / 2f, r = Math.min(getWidth(), getHeight()) / 2f - dp(getContext(), 3);
        paint.setStyle(Paint.Style.FILL);
        if (faint) { paint.setColor(Parts.QUIET); c.drawCircle(x, y, r, paint); }
        if (at > 0) { paint.setColor(Parts.mix(Accent.main() & 0xFFFFFF, Accent.main(), at)); c.drawCircle(x, y, r * (.6f + .4f * at), paint); }
        if (ring) {
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(dp(getContext(), 1.5f));
            paint.setColor(0x8CFFFFFF);
            c.drawCircle(x, y, r, paint);
            paint.setStyle(Paint.Style.FILL);
        }
        if (dot) { paint.setColor(Parts.mix(Accent.light(), Parts.WHITE, at)); c.drawCircle(x, y + r * .64f, dp(getContext(), 2.2f), paint); }
        super.onDraw(c);
    }
}
