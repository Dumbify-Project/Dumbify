package org.dumbify.look;

import static org.dumbify.look.Parts.dp;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.os.Bundle;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.VelocityTracker;
import android.view.View;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.animation.DecelerateInterpolator;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.function.IntConsumer;
import java.util.function.IntFunction;

/** Numbers on a wheel. Drag, flick, or tap the one above or below. It always comes to rest on a number, with a small tick for each. */
public final class Wheel extends View {
    private static final int STEP = 48;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final int count;
    private final boolean round;
    private final IntFunction<String> says;
    private final IntConsumer set;
    private float at, fromY, fromAt;
    private int told;
    private boolean moved;
    private VelocityTracker speed;
    private ValueAnimator run;

    /** @param set hears about every number that passes the middle */
    public Wheel(Context c, String name, int count, int start, IntFunction<String> says, IntConsumer set) {
        super(c);
        this.count = count;
        this.says = says;
        this.set = set;
        round = count > 2;
        at = told = start;
        paint.setTypeface(c.getResources().getFont(R.font.figtree));
        paint.setFontVariationSettings("'wght' 600");
        paint.setFontFeatureSettings("tnum");
        paint.setTextAlign(Paint.Align.CENTER);
        setContentDescription(name);
        setFocusable(true);
    }

    @Override protected void onMeasure(int w, int h) { setMeasuredDimension(MeasureSpec.getSize(w), dp(getContext(), STEP * 3)); }

    private void to(float v) {
        at = round ? v : Math.max(-.3f, Math.min(count - .7f, v));
        int now = Math.floorMod(Math.round(at), count);
        if (now != told) {
            told = now;
            performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
            set.accept(now);
        }
        invalidate();
    }

    private void rest(float target, int ms) {
        int end = round ? Math.round(target) : Math.max(0, Math.min(count - 1, Math.round(target)));
        if (run != null) run.cancel();
        run = ValueAnimator.ofFloat(at, end).setDuration(ms);
        run.setInterpolator(new DecelerateInterpolator(1.8f));
        run.addUpdateListener(a -> to((float) a.getAnimatedValue()));
        run.start();
    }

    @Override public boolean onTouchEvent(MotionEvent e) {
        float step = dp(getContext(), STEP);
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN -> {
                getParent().requestDisallowInterceptTouchEvent(true);          // the page must not scroll away under it
                if (run != null) run.cancel();
                fromY = e.getY();
                fromAt = at;
                moved = false;
                speed = VelocityTracker.obtain();
                speed.addMovement(e);
            }
            case MotionEvent.ACTION_MOVE -> {
                speed.addMovement(e);
                if (Math.abs(e.getY() - fromY) > dp(getContext(), 5)) moved = true;
                if (moved) to(fromAt - (e.getY() - fromY) / step);
            }
            case MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                speed.computeCurrentVelocity(1000);
                float v = -speed.getYVelocity() / step;
                speed.recycle();
                if (!moved) rest(fromAt + (e.getY() < step ? -1 : e.getY() > step * 2 ? 1 : 0), 260);
                else rest(at + Math.max(-count, Math.min(count, v * .22f)), Math.round(Math.min(950, 260 + Math.abs(v) * 22)));
            }
            default -> {}
        }
        return true;
    }

    @Override protected void onDraw(Canvas c) {
        float step = dp(getContext(), STEP), mid = getHeight() / 2f;
        for (int i = (int) Math.floor(at) - 1; i <= Math.floor(at) + 2; i++) {
            if (!round && (i < 0 || i >= count)) continue;
            float d = i - at, away = Math.min(Math.abs(d), 1.6f);
            paint.setTextSize(dp(getContext(), 34) * (1 - .24f * Math.min(away, 1)));
            paint.setColor(Parts.WHITE);
            paint.setAlpha(Math.round(255 * Math.max(0, 1 - away * .66f)));
            c.drawText(says.apply(Math.floorMod(i, count)), getWidth() / 2f, mid + d * step - (paint.ascent() + paint.descent()) / 2, paint);
        }
    }

    @Override public void onInitializeAccessibilityNodeInfo(AccessibilityNodeInfo i) {
        super.onInitializeAccessibilityNodeInfo(i);
        i.setClassName(android.widget.NumberPicker.class.getName());
        i.setText(says.apply(told));
        i.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_FORWARD);
        i.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_BACKWARD);
    }

    @Override public boolean performAccessibilityAction(int action, Bundle b) {
        if (action == AccessibilityNodeInfo.ACTION_SCROLL_FORWARD) { rest(Math.round(at) + 1, 200); return true; }
        if (action == AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD) { rest(Math.round(at) - 1, 200); return true; }
        return super.performAccessibilityAction(action, b);
    }

    /** Wheels side by side, with a band of light behind the numbers that count. */
    public static final class Row extends LinearLayout {
        private final Paint band = new Paint(Paint.ANTI_ALIAS_FLAG);

        public Row(Context c) {
            super(c);
            setGravity(Gravity.CENTER);
            setWillNotDraw(false);
            band.setColor(0x1FFFFFFF);
        }

        /** Wheels for a time of day, in the way this phone writes it. Tells the hour (0 to 23) and the minute each time either moves. */
        public static Row time(Context c, int hour, int minute, java.util.function.BiConsumer<Integer, Integer> set) {
            int[] at = {hour, minute};
            Runnable tell = () -> set.accept(at[0], at[1]);
            Row r = new Row(c);
            String h = c.getString(R.string.look_hour);
            if (android.text.format.DateFormat.is24HourFormat(c)) r.wheel(new Wheel(c, h, 24, hour, i -> number("%02d", i), i -> { at[0] = i; tell.run(); }));
            else r.wheel(new Wheel(c, h, 12, hour % 12, i -> number("%d", i == 0 ? 12 : i), i -> { at[0] = at[0] / 12 * 12 + i; tell.run(); }));
            r.colon().wheel(new Wheel(c, c.getString(R.string.look_minute), 60, minute, i -> number("%02d", i), i -> { at[1] = i; tell.run(); }));
            if (!android.text.format.DateFormat.is24HourFormat(c)) {
                java.time.format.DateTimeFormatter half = java.time.format.DateTimeFormatter.ofPattern("a", java.util.Locale.getDefault());
                r.wheel(new Wheel(c, c.getString(R.string.look_half), 2, hour / 12, i -> half.format(java.time.LocalTime.of(i * 12, 0)), i -> { at[0] = at[0] % 12 + i * 12; tell.run(); }));
            }
            return r;
        }

        private static String number(String how, int i) { return String.format(java.util.Locale.getDefault(), how, i); }

        public Row wheel(Wheel w) {
            addView(w, new LayoutParams(0, LayoutParams.WRAP_CONTENT, 1));
            return this;
        }

        public Row colon() {
            TextView t = Parts.text(getContext(), ":", 30, Parts.SOFT, 600);
            t.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
            addView(t);
            return this;
        }

        @Override protected void onDraw(Canvas c) {
            float h = dp(getContext(), STEP), y = (getHeight() - h) / 2;
            c.drawRoundRect(0, y, getWidth(), y + h, h / 2, h / 2, band);
        }
    }
}
