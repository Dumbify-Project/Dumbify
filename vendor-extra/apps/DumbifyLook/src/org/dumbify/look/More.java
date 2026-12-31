package org.dumbify.look;

import static org.dumbify.look.Parts.QUIET;
import static org.dumbify.look.Parts.WHITE;
import static org.dumbify.look.Parts.dp;
import static org.dumbify.look.Parts.mix;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PathMeasure;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;
import android.os.SystemClock;
import android.view.MotionEvent;
import android.view.View;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.LinearLayout;

import java.util.function.IntConsumer;
import java.util.function.IntFunction;

/** The smaller controls, after Glassparency: stepper, check, radio, progress, spinner, gauge, page dots, a group of buttons, and buds. */
public final class More {
    /** Less and more, one step at a time. Held, it goes on. */
    public static final class Stepper extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final int least, most;
        private final IntConsumer set;
        private final IntFunction<String> words;
        private final Spring left = new Spring(0, .004f, v -> invalidate()), right = new Spring(0, .004f, v -> invalidate());
        private final Jelly soft;
        private int now, way;
        private final Runnable again = this::again;

        /** @param words how a screen reader says a number */
        public Stepper(Context c, String name, int start, int least, int most, IntFunction<String> words, IntConsumer set) {
            super(c);
            now = start;
            this.least = least;
            this.most = most;
            this.set = set;
            this.words = words;
            Pane.onPage(this, 30, QUIET);
            soft = new Jelly(this, .02f, true, false);
            setContentDescription(name);
            setFocusable(true);
        }

        private boolean step(int by) {
            int to = Math.max(least, Math.min(most, now + by));
            if (to == now) return false;
            now = to;
            performHapticFeedback(android.view.HapticFeedbackConstants.SEGMENT_TICK);
            set.accept(now);
            invalidate();
            return true;
        }

        private void again() { if (way != 0 && step(way)) postDelayed(again, 90); }

        @Override protected void onMeasure(int w, int h) { setMeasuredDimension(dp(getContext(), 108), dp(getContext(), 40)); }

        @Override public boolean onTouchEvent(MotionEvent e) {
            soft.touch(e);
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN -> {
                    way = e.getX() < getWidth() / 2f ? -1 : 1;
                    (way < 0 ? left : right).go(1, 1, 3000);
                    postDelayed(again, 420);
                }
                case MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    removeCallbacks(again);
                    if (e.getActionMasked() == MotionEvent.ACTION_UP && e.getEventTime() - e.getDownTime() < 420) step(way);
                    way = 0;
                    left.go(0, .6f, 300);
                    right.go(0, .6f, 300);
                }
                default -> {}
            }
            return true;
        }

        @Override protected void onDraw(Canvas c) {
            float w = getWidth(), h = getHeight(), mid = h / 2, s = dp(getContext(), 6.5f);
            for (int i = 0; i < 2; i++) {
                float v = Math.max(0, Math.min(1, (i == 0 ? left : right).at()));
                c.save();
                c.clipRect(i == 0 ? 0 : w / 2, 0, i == 0 ? w / 2 : w, h);
                paint.setStyle(Paint.Style.FILL);
                paint.setColor(Math.round(40 * v) << 24 | 0xFFFFFF);
                c.drawRoundRect(0, 0, w, h, mid, mid, paint);
                c.restore();
                float x = i == 0 ? w * .26f : w * .74f, big = s * (1 + .18f * v);
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeCap(Paint.Cap.ROUND);
                paint.setStrokeWidth(dp(getContext(), 2));
                paint.setColor(now == (i == 0 ? least : most) ? 0x55FFFFFF : WHITE);
                c.drawLine(x - big, mid, x + big, mid, paint);
                if (i == 1) c.drawLine(x, mid - big, x, mid + big, paint);
            }
            paint.setStrokeWidth(dp(getContext(), 1));
            paint.setColor(0x4DFFFFFF);
            c.drawLine(w / 2, h * .22f, w / 2, h * .78f, paint);
        }

        @Override public void onInitializeAccessibilityNodeInfo(AccessibilityNodeInfo i) {
            super.onInitializeAccessibilityNodeInfo(i);
            i.setClassName(android.widget.SeekBar.class.getName());
            i.setStateDescription(words.apply(now));
            i.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_FORWARD);
            i.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_BACKWARD);
        }

        @Override public boolean performAccessibilityAction(int a, android.os.Bundle b) {
            return a == AccessibilityNodeInfo.ACTION_SCROLL_FORWARD ? step(1) : a == AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD ? step(-1) : super.performAccessibilityAction(a, b);
        }
    }

    /** One of several to tick, or, as a radio, one of a few. It only shows: the row it lies in hears the tap. */
    public static final class Check extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path tick = new Path(), part = new Path();
        private final PathMeasure length = new PathMeasure();
        private final Spring at;
        private final boolean radio;

        public Check(Context c, boolean on, boolean radio) {
            super(c);
            this.radio = radio;
            at = new Spring(on ? 1 : 0, .003f, v -> invalidate());
            setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        }

        public void set(boolean on) { at.go(on ? 1 : 0, radio ? .45f : .6f, 380); }

        @Override protected void onMeasure(int w, int h) { setMeasuredDimension(dp(getContext(), 28), dp(getContext(), 28)); }

        @Override protected void onDraw(Canvas c) {
            float s = getWidth(), v = at.at(), on = Math.max(0, Math.min(1, v)), line = dp(getContext(), 1.5f);
            // It swells halfway, as it takes on its color.
            float grow = 1 + .12f * Math.max(0, 4 * v * (1 - v)) + (v > 1 ? v - 1 : 0), in = line, r = radio ? s / 2 : s * .34f;
            c.save();
            c.scale(grow, grow, s / 2, s / 2);
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(mix(0x24FFFFFF, Accent.main(), on));
            c.drawRoundRect(in, in, s - in, s - in, r, r, paint);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(line);
            paint.setColor(mix(0x8CFFFFFF, 0x59FFFFFF, on));
            c.drawRoundRect(in, in, s - in, s - in, r, r, paint);
            if (v > .01f && radio) {
                paint.setStyle(Paint.Style.FILL);
                paint.setColor(WHITE);
                c.drawCircle(s / 2, s / 2, s * .2f * Math.max(0, v), paint);
            } else if (v > .01f) {
                tick.reset();
                tick.moveTo(s * .29f, s * .52f);
                tick.lineTo(s * .44f, s * .67f);
                tick.lineTo(s * .72f, s * .36f);
                length.setPath(tick, false);
                part.reset();
                length.getSegment(0, length.getLength() * on, part, true);
                paint.setStrokeCap(Paint.Cap.ROUND);
                paint.setStrokeJoin(Paint.Join.ROUND);
                paint.setStrokeWidth(dp(getContext(), 2.6f));
                paint.setColor(WHITE);
                c.drawPath(part, paint);
            }
            c.restore();
        }
    }

    /** How far something is. When nobody knows, a drop runs back and forth, long when it is fast and squashed where it turns. */
    public static final class Progress extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Spring at = new Spring(0, .001f, v -> invalidate());
        private boolean unknown;

        public Progress(Context c) { super(c); }

        /** @param v from 0 to 1, or below 0 when nobody knows */
        public void show(float v) {
            unknown = v < 0;
            if (!unknown) at.go(Math.min(1, v), 1, 90);
            invalidate();
        }

        @Override protected void onMeasure(int w, int h) { setMeasuredDimension(MeasureSpec.getSize(w), dp(getContext(), 14)); }

        @Override protected void onDraw(Canvas c) {
            float w = getWidth(), mid = getHeight() / 2f, r = dp(getContext(), 3);
            paint.setColor(0x33FFFFFF);
            c.drawRoundRect(0, mid - r, w, mid + r, r, r, paint);
            paint.setColor(Accent.light());
            if (!unknown) {
                float v = Math.max(0, Math.min(1, at.at()));
                if (v > 0) c.drawRoundRect(0, mid - r, Math.max(2 * r, w * v), mid + r, r, r, paint);
                return;
            }
            double t = SystemClock.uptimeMillis() % 2200 / 2200.0 * 2 * Math.PI;
            float fast = (float) Math.abs(Math.sin(t)), len = w * (.10f + .22f * fast), high = r * (1.35f - .35f * fast), x = len / 2 + (w - len) * (float) (.5 - .5 * Math.cos(t));
            c.drawRoundRect(x - len / 2, mid - high, x + len / 2, mid + high, high, high, paint);
            if (isShown() && android.animation.ValueAnimator.areAnimatorsEnabled()) postInvalidateOnAnimation();
        }

        @Override public void onInitializeAccessibilityNodeInfo(AccessibilityNodeInfo i) {
            super.onInitializeAccessibilityNodeInfo(i);
            i.setClassName(android.widget.ProgressBar.class.getName());
            if (!unknown) i.setRangeInfo(new AccessibilityNodeInfo.RangeInfo(AccessibilityNodeInfo.RangeInfo.RANGE_TYPE_PERCENT, 0, 100, at.at() * 100));
        }
    }

    /** Wait a moment. Eight spokes, one brighter than the last. */
    public static final class Spinner extends View {
        private static final float[] LIGHT = {.9f, .7f, .52f, .38f};
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

        public Spinner(Context c) { super(c); paint.setStrokeCap(Paint.Cap.ROUND); }

        @Override protected void onMeasure(int w, int h) { setMeasuredDimension(dp(getContext(), 36), dp(getContext(), 36)); }

        @Override protected void onDraw(Canvas c) {
            float s = getWidth() / 2f;
            int head = (int) (SystemClock.uptimeMillis() / 100 % 8);
            paint.setStrokeWidth(s * .22f);
            for (int i = 0; i < 8; i++) {
                int behind = Math.floorMod(head - i, 8);
                paint.setColor(Math.round(255 * (behind < 4 ? LIGHT[behind] : .28f)) << 24 | 0xFFFFFF);
                double a = i * Math.PI / 4 - Math.PI / 2;
                float x = (float) Math.cos(a), y = (float) Math.sin(a);
                c.drawLine(s + x * s * .38f, s + y * s * .38f, s + x * s * .86f, s + y * s * .86f, paint);
            }
            if (isShown()) postInvalidateDelayed(100 - SystemClock.uptimeMillis() % 100);
        }
    }

    /** How full something is, as a ring with a word in the middle. */
    public static final class Gauge extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Spring at = new Spring(0, .001f, v -> invalidate());
        private String word = "";

        public Gauge(Context c) {
            super(c);
            paint.setTypeface(c.getResources().getFont(R.font.figtree));
            paint.setFontVariationSettings("'wght' 600");
            paint.setTextAlign(Paint.Align.CENTER);
        }

        public void show(float v, String word) {
            this.word = word;
            setContentDescription(word);
            at.go(Math.max(0, Math.min(1, v)), .7f, 60);
        }

        @Override protected void onMeasure(int w, int h) { setMeasuredDimension(dp(getContext(), 72), dp(getContext(), 72)); }

        @Override protected void onDraw(Canvas c) {
            float s = getWidth(), line = s * .076f, in = line;
            RectF ring = new RectF(in, in, s - in, s - in);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setStrokeWidth(line);
            paint.setColor(0x33FFFFFF);
            c.drawOval(ring, paint);
            paint.setColor(Accent.light());
            float v = Math.max(0, Math.min(1, at.at()));
            if (v > 0) c.drawArc(ring, -90, 360 * v, false, paint);
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(WHITE);
            paint.setTextSize(s * .21f);
            c.drawText(word, s / 2, s / 2 - (paint.ascent() + paint.descent()) / 2, paint);
        }
    }

    /** Which of a few pages this is. A tap beside the bright dot goes one page that way. */
    public static final class Dots extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Spring at;
        private final int count;
        private final IntConsumer pick;
        private int page;

        public Dots(Context c, int count, int page, IntConsumer pick) {
            super(c);
            this.count = count;
            this.page = page;
            this.pick = pick;
            at = new Spring(page, .002f, v -> invalidate());
            Pane.onPage(this, 30, QUIET);
            tell();
        }

        public void show(int page) { this.page = page; at.go(page, .62f, 260); tell(); }
        private void tell() { setContentDescription((page + 1) + " / " + count); }

        @Override protected void onMeasure(int w, int h) { setMeasuredDimension(dp(getContext(), 20 + 18 * count), dp(getContext(), 28)); }

        @Override public boolean onTouchEvent(MotionEvent e) {
            if (e.getActionMasked() == MotionEvent.ACTION_UP) {
                float here = getWidth() / 2f + (page - (count - 1) / 2f) * dp(getContext(), 18);
                int to = Math.max(0, Math.min(count - 1, page + (e.getX() < here ? -1 : 1)));
                if (to != page) { show(to); pick.accept(to); }
            }
            return true;
        }

        @Override protected void onDraw(Canvas c) {
            float pitch = dp(getContext(), 18), r = dp(getContext(), 4), mid = getHeight() / 2f, first = getWidth() / 2f - (count - 1) / 2f * pitch;
            paint.setColor(0x4DFFFFFF);
            for (int i = 0; i < count; i++) c.drawCircle(first + i * pitch, mid, r, paint);
            // Like a drop between two places: longest halfway.
            float x = first + at.at() * pitch, go = Math.min(1, Math.abs(at.speed()) / 9), w = r * (1 + 1.1f * go), h = r * (1 - .2f * go);
            paint.setColor(WHITE);
            c.drawRoundRect(x - w, mid - h, x + w, mid + h, h, h, paint);
        }
    }

    /** Buttons that belong together, on one piece of glass. */
    public static LinearLayout group(Context c, View... buttons) {
        LinearLayout row = new LinearLayout(c);
        Pane.on(row, 100, Accent::glass);
        for (View b : buttons) {
            b.setBackground(null);
            row.addView(b);
        }
        return row;
    }

    /** A round button that more buttons bud out of: up to three. They pull apart like drops, and melt back into it. */
    public static final class Buds extends View {
        public record Bud(int glyph, String name, Runnable run) {}
        private static final float SIZE = 54, STEP = 74;
        private final Bud[] buds;
        private final Lens lens;
        private final Drawable plus;
        private final Drawable[] signs;
        private final Spring out = new Spring(0, .002f, v -> invalidate()), press = new Spring(0, .004f, v -> invalidate());
        private boolean open;

        public Buds(Context c, String name, Bud... buds) {
            super(c);
            this.buds = buds;
            lens = new Lens(c.getResources().getDisplayMetrics().density);
            lens.small = .04f;
            plus = c.getDrawable(R.drawable.glyph_plus).mutate();
            signs = new Drawable[buds.length];
            for (int i = 0; i < buds.length; i++) signs[i] = c.getDrawable(buds[i].glyph()).mutate();
            setContentDescription(name);
            setClickable(true);
        }

        @Override protected void onMeasure(int w, int h) { setMeasuredDimension(dp(getContext(), SIZE + STEP * buds.length + 16), dp(getContext(), SIZE + 16)); }

        /** The first is the button itself. Closed, all of them are in the middle. */
        private float x(int i) { return getWidth() / 2f + (i - buds.length / 2f) * dp(getContext(), STEP) * out.at(); }

        public void open(boolean on) {
            open = on;
            out.go(on ? 1 : 0, .7f, 193);
        }

        @Override public boolean onTouchEvent(MotionEvent e) {
            if (e.getActionMasked() == MotionEvent.ACTION_DOWN) {
                float r = dp(getContext(), SIZE) / 2f + dp(getContext(), 8);
                boolean on = false;
                for (int i = 0; i <= (open ? buds.length : 0); i++) on |= Math.abs(e.getX() - x(i)) < r;
                if (!on) return false;
                Knob.room(this);
                press.go(1, 1, 3000);
            } else if (e.getActionMasked() == MotionEvent.ACTION_UP) {
                press.go(0, .45f, 420);
                if (open) for (int i = 1; i <= buds.length; i++) if (Math.abs(e.getX() - x(i)) < dp(getContext(), STEP) / 2f) { open(false); buds[i - 1].run().run(); return true; }
                performClick();
            } else if (e.getActionMasked() == MotionEvent.ACTION_CANCEL) press.go(0, .45f, 420);
            return true;
        }

        @Override public boolean performClick() { super.performClick(); open(!open); return true; }

        @Override protected void onDraw(Canvas c) {
            float mid = getHeight() / 2f, r = dp(getContext(), SIZE) / 2f * (1 - .06f * press.at()), s = Math.max(0, Math.min(1.08f, out.at()));
            RectF box = new RectF(x(0) - r, mid - r, x(0) + r, mid + r);
            for (int i = 0; i < buds.length; i++) lens.drop(i, x(i + 1), mid, s < .02f ? 0 : r * (float) Math.pow(s, .7));
            lens.tint = Accent.glass() & 0xFFFFFF | 0x47000000;
            lens.draw(c, box, r, 1, k -> Knob.behind(this, k));
            float half = dp(getContext(), 12), now = Math.min(1, s);
            c.save();
            c.rotate(45 * out.at(), x(0), mid);                            // the plus turns into a cross
            sign(c, plus, x(0), mid, half, 1);
            c.restore();
            for (int i = 0; i < buds.length; i++) sign(c, signs[i], x(i + 1), mid, half * now, now * now * now);
        }

        private static void sign(Canvas c, Drawable d, float x, float y, float half, float light) {
            d.setAlpha(Math.round(255 * light));
            d.setBounds(Math.round(x - half), Math.round(y - half), Math.round(x + half), Math.round(y + half));
            d.draw(c);
        }

        /** A screen reader gets the buds as actions of the one button. */
        @Override public void onInitializeAccessibilityNodeInfo(AccessibilityNodeInfo i) {
            super.onInitializeAccessibilityNodeInfo(i);
            i.setClassName(android.widget.Button.class.getName());
            for (int k = 0; k < buds.length; k++) i.addAction(new AccessibilityNodeInfo.AccessibilityAction(ACTIONS[k], buds[k].name()));
        }

        private static final int[] ACTIONS = {R.id.look_bud_1, R.id.look_bud_2, R.id.look_bud_3};

        @Override public boolean performAccessibilityAction(int a, android.os.Bundle b) {
            for (int k = 0; k < buds.length; k++) if (a == ACTIONS[k]) { buds[k].run().run(); return true; }
            return super.performAccessibilityAction(a, b);
        }
    }

    private More() {}
}
