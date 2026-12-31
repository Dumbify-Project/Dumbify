package org.dumbify.look;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Shader;
import android.graphics.drawable.GradientDrawable;
import android.view.MotionEvent;
import android.view.View;
import android.view.animation.PathInterpolator;
import android.widget.LinearLayout;
import android.widget.TextView;

/** The few pieces the screen is made of. Each one answers touch and moves between its states, never jumps. */
public final class Parts {
    public static final PathInterpolator EASE = new PathInterpolator(.2f, 0f, 0f, 1f);
    public static final int WHITE = 0xFFFFFFFF, SOFT = 0xB8FFFFFF, QUIET = 0x24FFFFFF;

    public static int dp(Context c, float v) {
        return Math.round(v * c.getResources().getDisplayMetrics().density);
    }

    public static int mix(int a, int b, float t) {
        int out = 0;
        for (int s = 0; s < 32; s += 8) out |= Math.round((a >>> s & 255) + ((b >>> s & 255) - (a >>> s & 255)) * t) << s;
        return out;
    }

    public static TextView text(Context c, CharSequence words, float sp, int color, int weight) {
        TextView t = new TextView(c);
        dress(t, words, sp, color, weight);
        return t;
    }

    private static void dress(TextView t, CharSequence words, float sp, int color, int weight) {
        t.setText(words);
        t.setTextSize(sp);
        t.setTextColor(color);
        t.setTypeface(t.getResources().getFont(R.font.figtree));
        t.setFontVariationSettings("'wght' " + weight);
        t.setLineSpacing(0, 1.12f);
    }

    /** A small heading in the lighter shade of the owner's colour. */
    public static TextView heading(Context c, CharSequence words) {
        TextView t = text(c, words, 15, WHITE, 600);
        t.setAccessibilityHeading(true);
        Accent.wear(t, () -> t.setTextColor(Accent.light()));
        return t;
    }

    /** Whether these are other words than it says, or is just about to say. Two changes in quick succession must end with the second. */
    private static boolean news(TextView t, CharSequence words) {
        boolean turning = t.getTag(R.id.look_words) instanceof CharSequence next && !next.toString().contentEquals(t.getText()) && t.getAlpha() < 1;
        String now = turning ? t.getTag(R.id.look_words).toString() : t.getText().toString();
        t.setTag(R.id.look_words, words);
        return !words.toString().contentEquals(now);
    }

    /** Changes words with a short cross-fade. */
    public static void say(TextView t, CharSequence words) {
        if (!news(t, words)) return;
        t.animate().alpha(0).setDuration(110).withEndAction(() -> {
            t.setText((CharSequence) t.getTag(R.id.look_words));
            t.animate().alpha(1).setDuration(190);
        });
    }

    /** A button with its sign over the words, for three or four side by side. */
    public static TextView action(Context c, int glyph, CharSequence words, int color, Runnable run) {
        TextView t = pill(c, words, color, run);
        t.setTextSize(14);
        t.setMinHeight(dp(c, 66));
        t.setPadding(dp(c, 4), dp(c, 10), dp(c, 4), dp(c, 8));
        t.setSingleLine();
        android.graphics.drawable.Drawable d = c.getDrawable(glyph);
        d.setBounds(0, 0, dp(c, 24), dp(c, 24));
        t.setCompoundDrawables(null, d, null, null);
        t.setCompoundDrawablePadding(dp(c, 3));
        return t;
    }

    /** The same glass for a view of its own kind. */
    public static void glaze(View v) { Pane.on(v, 30, Accent::glass); }

    /** A sheet of glass, to put things on. */
    public static LinearLayout glass(Context c) {
        LinearLayout panel = new LinearLayout(c);
        panel.setOrientation(LinearLayout.VERTICAL);
        glaze(panel);
        return panel;
    }

    public static GradientDrawable round(Context c, int color, int corner) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(dp(c, corner));
        return d;
    }

    /** Words with a small sign before them, centered together. Too narrow for both, it keeps the words. */
    public static final class Signed extends TextView {
        private android.graphics.drawable.Drawable sign;
        private int side;
        private boolean fits;

        Signed(Context c) { super(c); }

        /** @param glyph 0 for none */
        public void sign(int glyph) {
            sign = glyph == 0 ? null : getContext().getDrawable(glyph).mutate();
            requestLayout();
            invalidate();
        }

        @Override public void setPadding(int l, int t, int r, int b) {
            side = l;
            super.setPadding(l, t, r, b);
        }

        @Override protected void onMeasure(int w, int h) {
            int room = dp(getContext(), 28);
            fits = sign != null && (MeasureSpec.getMode(w) == MeasureSpec.UNSPECIFIED || getPaint().measureText(getText().toString()) + 2 * side + room <= MeasureSpec.getSize(w));
            super.setPadding(side + (fits ? room : 0), getPaddingTop(), side, getPaddingBottom());
            super.onMeasure(w, h);
        }

        @Override protected void onDraw(Canvas c) {
            super.onDraw(c);
            if (!fits || getLayout() == null) return;
            int size = dp(getContext(), 20), x = Math.round(getPaddingLeft() + getLayout().getLineLeft(0)) - dp(getContext(), 28), y = (getHeight() - size) / 2;
            sign.setBounds(x, y, x + size, y + size);
            sign.setTint(getCurrentTextColor());
            sign.draw(c);
        }
    }

    /** Changes the sign and the words of a button together. */
    public static void say(TextView t, int glyph, CharSequence words) {
        if (!news(t, words)) return;
        t.animate().alpha(0).setDuration(110).withEndAction(() -> {
            if (t instanceof Signed s) s.sign(glyph);
            t.setText((CharSequence) t.getTag(R.id.look_words));
            t.animate().alpha(1).setDuration(190);
        });
    }

    /** A sign on its own. @param dp how large */
    public static android.widget.ImageView glyph(Context c, int glyph, int dp) {
        android.widget.ImageView v = new android.widget.ImageView(c);
        v.setImageResource(glyph);
        v.setLayoutParams(new LinearLayout.LayoutParams(dp(c, dp), dp(c, dp)));
        return v;
    }

    /** A round glass button that is only a sign. @param says what it does, for a screen reader and for a long press */
    public static android.widget.ImageView button(Context c, int glyph, CharSequence says, Runnable run) {
        android.widget.ImageView v = glyph(c, glyph, 52);
        v.setScaleType(android.widget.ImageView.ScaleType.CENTER);
        Pane.on(v, 100, Accent::glass);                                 // round, whatever its size
        v.setContentDescription(says);
        v.setTooltipText(says);
        v.setOnClickListener(x -> run.run());
        press(v);
        return v;
    }

    /** The owner's color in glass for the main one, clear glass for the rest, and any other color as it is. */
    private static void dressed(View v, int color, float corner) {
        if (color == Accent.main()) Pane.on(v, corner, () -> Accent.main() & 0xFFFFFF | 0xE6000000);
        else if (color == QUIET || color == Accent.glass()) Pane.onPage(v, corner, QUIET);
        else v.setBackground(round(v.getContext(), color, Math.round(corner)));
    }

    /** Another sign on the same button, with a small turn of its size. */
    public static void change(android.widget.ImageView v, int glyph, CharSequence says) {
        if (says.toString().contentEquals(String.valueOf(v.getContentDescription()))) return;
        v.setContentDescription(says);
        v.setTooltipText(says);
        v.animate().scaleX(.6f).scaleY(.6f).alpha(0).setDuration(110).withEndAction(() -> {
            v.setImageResource(glyph);
            v.animate().scaleX(1).scaleY(1).alpha(1).setDuration(240).setInterpolator(EASE);
        });
    }

    /** A button. {@link Accent#main} for the one thing most people came for, {@link #QUIET} for the rest. */
    public static TextView pill(Context c, CharSequence words, int color, Runnable run) { return pill(c, 0, words, color, run); }

    public static TextView pill(Context c, int glyph, CharSequence words, int color, Runnable run) {
        Signed t = new Signed(c);
        dress(t, words, 17, WHITE, 600);
        t.sign(glyph);
        t.setGravity(android.view.Gravity.CENTER);
        t.setMinHeight(dp(c, 60));
        t.setPadding(dp(c, 14), dp(c, 8), dp(c, 14), dp(c, 8));
        dressed(t, color, 30);
        t.setOnClickListener(v -> run.run());
        press(t);
        return t;
    }

    /** @param glyph what belongs in it, at its start */
    public static android.widget.EditText field(Context c, int glyph, int hint, CharSequence words, int kind) {
        android.widget.EditText e = field(c, hint, words, kind);
        android.graphics.drawable.Drawable d = c.getDrawable(glyph).mutate();
        d.setBounds(0, 0, dp(c, 22), dp(c, 22));
        d.setAlpha(0xB8);
        e.setCompoundDrawables(d, null, null, null);
        e.setCompoundDrawablePadding(dp(c, 12));
        return e;
    }

    /** A line to type in, or several. */
    public static android.widget.EditText field(Context c, int hint, CharSequence words, int kind) {
        android.widget.EditText e = new Field(c);
        e.setHint(hint);
        e.setText(words);
        e.setTextSize(16);
        e.setTextColor(WHITE);
        e.setHintTextColor(0x99FFFFFF);
        e.setTypeface(c.getResources().getFont(R.font.figtree));
        e.setFontVariationSettings("'wght' 500");
        e.setInputType(kind);
        Accent.wear(e, () -> {
            if (e instanceof Field f) f.light();
            e.setHighlightColor(Accent.main() & 0xFFFFFF | 0x66000000);
            if (e.getTextCursorDrawable() != null) e.getTextCursorDrawable().mutate().setTint(Accent.light());
        });
        e.setPadding(dp(c, 16), dp(c, 13), dp(c, 16), dp(c, 13));
        return e;
    }

    /** Its rim lights up while someone types in it, and a line of its own can be emptied at once. */
    private static final class Field extends android.widget.EditText {
        private final GradientDrawable box;
        private final android.graphics.drawable.Drawable empty;
        private final Spring rim = new Spring(0, .004f, v -> light()), cross = new Spring(0, .004f, v -> invalidate());
        private boolean clearing;

        Field(Context c) {
            super(c);
            box = round(c, 0x33000000, 18);
            setBackground(box);
            empty = c.getDrawable(R.drawable.glyph_close).mutate();
        }

        private void light() {
            float r = Math.max(0, Math.min(1, rim.at()));
            box.setStroke(dp(getContext(), 1.5f), mix(0x1FFFFFFF, Accent.light() & 0xFFFFFF | 0xCC000000, r));
        }

        private boolean single() { return (getInputType() & android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE) == 0; }
        private void cross() { if (cross != null) cross.go(isFocused() && single() && length() > 0 ? 1 : 0, .6f, 420); }

        /** On its side, a keyboard would otherwise cover the whole screen with a black text box of its own. */
        @Override public android.view.inputmethod.InputConnection onCreateInputConnection(android.view.inputmethod.EditorInfo e) {
            android.view.inputmethod.InputConnection c = super.onCreateInputConnection(e);
            e.imeOptions |= android.view.inputmethod.EditorInfo.IME_FLAG_NO_FULLSCREEN | android.view.inputmethod.EditorInfo.IME_FLAG_NO_EXTRACT_UI;
            return c;
        }

        @Override protected void onAttachedToWindow() { super.onAttachedToWindow(); light(); }
        @Override protected void onFocusChanged(boolean on, int way, android.graphics.Rect from) { super.onFocusChanged(on, way, from); rim.go(on ? 1 : 0, .8f, 300); cross(); }
        @Override protected void onTextChanged(CharSequence s, int at, int before, int count) { super.onTextChanged(s, at, before, count); cross(); }

        @Override public boolean onTouchEvent(MotionEvent e) {
            boolean over = cross.at() > .5f && e.getX() > getWidth() - dp(getContext(), 46);
            if (e.getActionMasked() == MotionEvent.ACTION_DOWN && over) { clearing = true; return true; }
            if (!clearing) return super.onTouchEvent(e);
            if (e.getActionMasked() == MotionEvent.ACTION_UP) { clearing = false; if (over) getText().clear(); }
            if (e.getActionMasked() == MotionEvent.ACTION_CANCEL) clearing = false;
            return true;
        }

        @Override protected void onDraw(Canvas c) {
            float v = cross.at();
            c.save();
            // Long words end before it.
            if (v > .01f) c.clipRect(getScrollX(), 0, getScrollX() + getWidth() - dp(getContext(), 42) * Math.min(1, v), getHeight());
            super.onDraw(c);
            c.restore();
            if (v < .01f) return;
            float s = dp(getContext(), 9) * v, x = getScrollX() + getWidth() - dp(getContext(), 24), y = getScrollY() + getHeight() / 2f;
            empty.setAlpha(Math.round(184 * Math.min(1, v)));
            empty.setBounds(Math.round(x - s), Math.round(y - s), Math.round(x + s), Math.round(y + s));
            empty.draw(c);
        }
    }

    /** Makes a screen reader call this a switch, and say whether it is on. */
    public static void asSwitch(View v, java.util.function.BooleanSupplier on) {
        v.setAccessibilityDelegate(new View.AccessibilityDelegate() {
            @Override public void onInitializeAccessibilityNodeInfo(View view, android.view.accessibility.AccessibilityNodeInfo info) {
                super.onInitializeAccessibilityNodeInfo(view, info);
                info.setClassName(android.widget.Switch.class.getName());
                info.setCheckable(true);
                info.setChecked(on.getAsBoolean() ? android.view.accessibility.AccessibilityNodeInfo.CHECKED_STATE_TRUE : android.view.accessibility.AccessibilityNodeInfo.CHECKED_STATE_FALSE);
            }
        });
    }

    /** Opens or closes part of a page smoothly. Change what is visible right after calling this. */
    public static void unfold(android.view.ViewGroup page) {
        android.transition.TransitionManager.beginDelayedTransition(page, new android.transition.AutoTransition()
                .setOrdering(android.transition.TransitionSet.ORDERING_TOGETHER).setDuration(300).setInterpolator(EASE)
                .excludeChildren(android.widget.ListView.class, true));          // a list reuses its rows, and would lose one
    }

    /** Gives way under the finger and springs back. What has a shape of its own also leans and stretches after it: see {@link Jelly}. */
    public static void press(View v) {
        Jelly[] soft = {null};
        v.setOnTouchListener((view, e) -> {
            if (soft[0] == null) {                                       // by now it is known what it looks like
                boolean body = view.getBackground() != null || view instanceof Picture;
                soft[0] = new Jelly(view, body ? .05f : .04f, body);
            }
            soft[0].touch(e);
            return false;
        });
    }

    /** The same for a control that draws its own shape and watches its own touches: hand them on to what this returns. */
    public static java.util.function.Consumer<MotionEvent> soft(View v) { return new Jelly(v, .05f, true, false)::touch; }

    /**
     * On and off. The knob can be tapped or pulled across, and the color follows it. It switches whatever row it lies in: that is what
     * hears the click, so a tap on the row does the same.
     */
    public static final class Toggle extends View {
        private static final float KNOB = 36.5f, HIGH = 24, EDGE = 2;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Knob knob = new Knob(this, 1.6f, 1.6f, .25f, this::track);
        private boolean on, moved, sideways;
        private float from, start, fromY;

        public Toggle(Context c, boolean on) {
            super(c);
            this.on = on;
            setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        }

        private float side(boolean right) { float in = dp(getContext(), EDGE + KNOB / 2); return right ? getWidth() - in : in; }

        public void set(boolean on) {
            this.on = on;
            if (getWidth() > 0 && !knob.held()) { Knob.room(this); knob.letGo(side(on)); }
        }

        @Override protected void onMeasure(int w, int h) { setMeasuredDimension(dp(getContext(), 63), dp(getContext(), 32)); }
        @Override protected void onSizeChanged(int w, int h, int ow, int oh) { knob.put(side(on)); }

        @Override public boolean onTouchEvent(MotionEvent e) {
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN -> {
                    if (row() == null) return false;
                    Knob.room(this);
                    from = e.getX();
                    fromY = e.getY();
                    start = knob.at();
                    moved = sideways = false;
                    knob.hold(start);
                }
                case MotionEvent.ACTION_MOVE -> {
                    float dx = e.getX() - from;
                    if (Math.abs(dx) > dp(getContext(), 4)) moved = true;
                    if (!sideways && moved && Math.abs(dx) > Math.abs(e.getY() - fromY)) { sideways = true; getParent().requestDisallowInterceptTouchEvent(true); }
                    if (moved) knob.hold(Knob.band(this, start + dx, side(false), side(true)));
                }
                case MotionEvent.ACTION_UP -> {
                    boolean to = moved ? knob.at() > getWidth() / 2f : !on;
                    knob.letGo(side(to));
                    if (to != on) {
                        performHapticFeedback(to ? android.view.HapticFeedbackConstants.TOGGLE_ON : android.view.HapticFeedbackConstants.TOGGLE_OFF);
                        View row = row();
                        if (row != null) row.performClick();
                    }
                    knob.letGo(side(on));                                  // what the row made of it counts
                }
                case MotionEvent.ACTION_CANCEL -> knob.letGo(side(on));
                default -> {}
            }
            return true;
        }

        private View row() {
            for (android.view.ViewParent p = getParent(); p instanceof View v; p = v.getParent()) if (v.hasOnClickListeners()) return v;
            return null;
        }

        @Override protected void onDraw(Canvas c) { knob.draw(c, dp(getContext(), KNOB), dp(getContext(), HIGH)); }

        private void track(Canvas c, boolean inside) {
            float x = Math.max(0, Math.min(1, (knob.at() - side(false)) / (side(true) - side(false)))), r = dp(getContext(), 14), mid = getHeight() / 2f;
            paint.setColor(mix(0x33FFFFFF, Accent.main(), x));
            c.drawRoundRect(0, mid - r, getWidth(), mid + r, r, r, paint);
            if (!inside || knob.lift() >= 1) return;
            paint.setColor(Math.round(255 * (1 - knob.lift())) << 24 | 0xFFFFFF);
            c.drawRect(-getWidth(), -getHeight(), 2 * getWidth(), 2 * getHeight(), paint);
        }
    }

    /**
     * A thin line with a glass knob, for a place in something: a song, a video. {@link Slider} is for how much of something.
     * With two knobs it is a range.
     */
    public static final class Line extends View {
        public interface Set { void at(float from, float to); }
        private static final float KNOB = 36, HIGH = 24;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Knob[] knobs;
        private final float[] at;
        private final Set set;
        private Runnable done = () -> {};
        private Knob mine;
        private int which;
        private float from, start, fromY;
        private boolean ours;

        public Line(Context c, String name, float start, java.util.function.Consumer<Float> set) { this(c, name, new float[] {start}, (a, b) -> set.accept(b)); }

        /** @param start one place, or two for a range, from 0 to 1. @param set hears both ends; with one knob the first is always 0 */
        public Line(Context c, String name, float[] start, Set set) {
            super(c);
            at = start.clone();
            this.set = set;
            knobs = new Knob[at.length];
            for (int i = 0; i < at.length; i++) {
                int k = i;
                knobs[i] = new Knob(this, 1.58f, 1.58f, 0, (canvas, in) -> { if (in) inside(canvas, k); });
            }
            setContentDescription(name);
            setFocusable(true);
        }

        /** Runs when a finger lets go. */
        public Line done(Runnable r) { done = r; return this; }

        /** Moves by itself, as with a song that plays. Not while a finger is on it. */
        public void show(float v) {
            if (mine != null) return;
            at[at.length - 1] = Math.max(0, Math.min(1, v));
            if (getWidth() > 0) knobs[at.length - 1].put(x(at[at.length - 1]));
        }

        private float half() { return dp(getContext(), KNOB) / 2f; }
        private float x(float v) { return half() + v * (getWidth() - 2 * half()); }

        @Override protected void onMeasure(int w, int h) { setMeasuredDimension(MeasureSpec.getSize(w), dp(getContext(), 48)); }
        @Override protected void onSizeChanged(int w, int h, int ow, int oh) { for (int i = 0; i < at.length; i++) knobs[i].put(x(at[i])); }

        private void to(float px) {
            float v = Math.max(0, Math.min(1, (px - half()) / Math.max(1, getWidth() - 2 * half())));
            if (at.length == 2) v = which == 0 ? Math.min(v, at[1]) : Math.max(v, at[0]);
            at[which] = v;
            mine.hold(Knob.band(this, px, x(which == 1 ? at[0] : 0), x(which == 0 && at.length == 2 ? at[1] : 1)));
            set.at(at.length == 2 ? at[0] : 0, at[at.length - 1]);
        }

        @Override public boolean onTouchEvent(MotionEvent e) {
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN -> {
                    Knob.room(this);
                    from = e.getX();
                    fromY = e.getY();
                    which = at.length == 1 || Math.abs(from - knobs[0].at()) < Math.abs(from - knobs[1].at()) || from < knobs[0].at() ? 0 : 1;
                    mine = knobs[which];
                    // Taken where it is, or it comes to the finger.
                    start = Math.abs(from - mine.at()) <= half() ? mine.at() : from;
                    ours = false;
                    mine.hold(start);
                }
                case MotionEvent.ACTION_MOVE -> {
                    if (mine == null) return false;
                    float dx = e.getX() - from;
                    if (!ours && Math.abs(dx) > dp(getContext(), 4) && Math.abs(dx) > Math.abs(e.getY() - fromY)) { ours = true; getParent().requestDisallowInterceptTouchEvent(true); }
                    if (ours) to(start + dx);
                }
                case MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    if (mine == null) return false;
                    if (!ours && e.getActionMasked() == MotionEvent.ACTION_UP) to(start);
                    mine.letGo(x(at[which]));
                    mine = null;
                    done.run();
                }
                default -> {}
            }
            return true;
        }

        private void line(Canvas c) {
            float mid = getHeight() / 2f, r = dp(getContext(), 3), a = at.length == 2 ? knobs[0].at() : 0, b = knobs[at.length - 1].at();
            paint.setColor(0x33FFFFFF);
            c.drawRoundRect(0, mid - r, getWidth(), mid + r, r, r, paint);
            paint.setColor(Accent.light());
            c.drawRoundRect(Math.max(0, a), mid - r, Math.min(getWidth(), Math.max(a + 2 * r, b)), mid + r, r, r, paint);
        }

        private void inside(Canvas c, int k) {
            line(c);
            paint.setColor(Math.round(255 * (1 - knobs[k].lift())) << 24 | 0xFFFFFF);
            c.drawRect(-getWidth(), -getHeight(), 2 * getWidth(), 2 * getHeight(), paint);
        }

        @Override protected void onDraw(Canvas c) {
            line(c);
            for (Knob k : knobs) k.draw(c, dp(getContext(), KNOB), dp(getContext(), HIGH));
        }

        @Override public void onInitializeAccessibilityNodeInfo(android.view.accessibility.AccessibilityNodeInfo i) {
            super.onInitializeAccessibilityNodeInfo(i);
            i.setClassName(android.widget.SeekBar.class.getName());
            i.setRangeInfo(new android.view.accessibility.AccessibilityNodeInfo.RangeInfo(android.view.accessibility.AccessibilityNodeInfo.RangeInfo.RANGE_TYPE_PERCENT, 0, 100, at[at.length - 1] * 100));
            i.addAction(android.view.accessibility.AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_FORWARD);
            i.addAction(android.view.accessibility.AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_BACKWARD);
        }

        @Override public boolean performAccessibilityAction(int action, android.os.Bundle b) {
            int way = action == android.view.accessibility.AccessibilityNodeInfo.ACTION_SCROLL_FORWARD ? 1 : action == android.view.accessibility.AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD ? -1 : 0;
            if (way == 0) return super.performAccessibilityAction(action, b);
            which = at.length - 1;
            mine = knobs[which];
            to(x(Math.max(0, Math.min(1, at[which] + way * .05f))));
            mine.letGo(x(at[which]));
            mine = null;
            done.run();
            return true;
        }
    }

    /**
     * The launcher's slider: a thick bar of glass that fills with light, with its sign inside. Lying down, or standing up for a few
     * side by side. It leans with the finger, and past either end it stretches after it.
     */
    public static final class Slider extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final java.util.function.Consumer<Float> set;
        private final android.graphics.drawable.Drawable sign;
        private final boolean stands;
        private final Spring drawn;
        private final Jelly soft;
        private float level, lastX, lastY, startX, startY;
        private boolean ours;

        public Slider(Context c, String name, float start, java.util.function.Consumer<Float> set) { this(c, 0, name, start, false, set); }

        public Slider(Context c, int glyph, String name, float start, boolean stands, java.util.function.Consumer<Float> set) {
            super(c);
            this.set = set;
            this.stands = stands;
            sign = glyph == 0 ? null : c.getDrawable(glyph).mutate();
            level = start;
            drawn = new Spring(start, .001f, v -> invalidate());
            Pane.onPage(this, 44, 0x2EFFFFFF);
            setClipToOutline(true);
            soft = new Jelly(this, 0, true).lean(.38f);
            setContentDescription(name);
            setFocusable(true);
        }

        /** Moves by itself, as with a video that plays. Not while a finger is on it. */
        public void show(float v) {
            if (isPressed()) return;
            level = Math.max(0, Math.min(1, v));
            drawn.set(level);
        }

        private void to(float v) {
            level = Math.max(0, Math.min(1, v));
            set.accept(level);
            drawn.go(level, .8f, 900);
        }

        @Override protected void onMeasure(int w, int h) {
            setMeasuredDimension(MeasureSpec.getSize(w), stands ? MeasureSpec.getMode(h) == MeasureSpec.EXACTLY ? MeasureSpec.getSize(h) : dp(getContext(), 176) : dp(getContext(), 56));
        }

        private float where(MotionEvent e) { return stands ? 1 - e.getY() / getHeight() : e.getX() / getWidth(); }

        @Override public boolean onTouchEvent(MotionEvent e) {
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN -> {
                    soft.room();
                    startX = lastX = e.getX();
                    startY = lastY = e.getY();
                    ours = false;
                    setPressed(true);
                }
                case MotionEvent.ACTION_MOVE -> {
                    float dx = e.getX() - startX, dy = e.getY() - startY, along = Math.abs(stands ? dy : dx), across = Math.abs(stands ? dx : dy);
                    if (!ours && along > dp(getContext(), 6) && along > across) { ours = true; getParent().requestDisallowInterceptTouchEvent(true); }
                    if (!ours) return true;                              // the page may still want to scroll
                    to(where(e));
                    float end = stands ? getHeight() : getWidth(), at = stands ? e.getY() : e.getX(), past = at < 0 ? at : at > end ? at - end : 0;
                    float move = past + (at - (stands ? lastY : lastX)) * 1.6f;
                    soft.follow(stands ? 0 : move, stands ? move : 0, 30);
                    lastX = e.getX();
                    lastY = e.getY();
                }
                case MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    if (!ours && e.getActionMasked() == MotionEvent.ACTION_UP) to(where(e));
                    setPressed(false);
                    soft.letGo();
                }
                default -> {}
            }
            return true;
        }

        @Override protected void onDraw(Canvas c) {
            float w = getWidth(), h = getHeight(), v = Math.max(0, Math.min(1, drawn.at()));
            // Light standing in glass: brighter toward its edge, with a thin shine on it. What lies behind still shows a little.
            float end = stands ? h * (1 - v) : w * v, line = dp(getContext(), 1.5f), deep = dp(getContext(), 26);
            paint.setColor(0xC2E9F4F4);
            if (stands) c.drawRect(0, end, w, h, paint); else c.drawRect(0, 0, end, h, paint);
            if (v > .01f && v < .995f) {
                paint.setShader(stands ? new LinearGradient(0, end, 0, end + deep, 0x73FFFFFF, 0x00FFFFFF, Shader.TileMode.CLAMP) : new LinearGradient(end, 0, end - deep, 0, 0x73FFFFFF, 0x00FFFFFF, Shader.TileMode.CLAMP));
                if (stands) c.drawRect(0, end, w, end + deep, paint); else c.drawRect(end - deep, 0, end, h, paint);
                paint.setShader(null);
                paint.setColor(0xE6FFFFFF);
                if (stands) c.drawRect(0, end, w, end + line, paint); else c.drawRect(end - line, 0, end, h, paint);
            }
            if (sign == null) return;
            int s = dp(getContext(), stands ? 28 : 24), x = stands ? Math.round((w - s) / 2) : dp(getContext(), 20), y = stands ? Math.round(h) - dp(getContext(), 26) - s : Math.round((h - s) / 2);
            sign.setBounds(x, y, x + s, y + s);
            // Dark where it lies on the light, white where it doesn't.
            for (int i = 0; i < 2; i++) {
                c.save();
                if (stands) c.clipRect(0, i == 0 ? 0 : h * (1 - v), w, i == 0 ? h * (1 - v) : h); else c.clipRect(i == 0 ? w * v : 0, 0, i == 0 ? w : w * v, h);
                sign.setTint(i == 0 ? WHITE : Accent.ink());
                sign.draw(c);
                c.restore();
            }
        }

        @Override public void onInitializeAccessibilityNodeInfo(android.view.accessibility.AccessibilityNodeInfo i) {
            super.onInitializeAccessibilityNodeInfo(i);
            i.setClassName(android.widget.SeekBar.class.getName());
            i.setRangeInfo(new android.view.accessibility.AccessibilityNodeInfo.RangeInfo(android.view.accessibility.AccessibilityNodeInfo.RangeInfo.RANGE_TYPE_PERCENT, 0, 100, level * 100));
            i.addAction(android.view.accessibility.AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_FORWARD);
            i.addAction(android.view.accessibility.AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_BACKWARD);
        }

        @Override public boolean performAccessibilityAction(int action, android.os.Bundle b) {
            if (action == android.view.accessibility.AccessibilityNodeInfo.ACTION_SCROLL_FORWARD) { to(level + .1f); return true; }
            if (action == android.view.accessibility.AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD) { to(level - .1f); return true; }
            return super.performAccessibilityAction(action, b);
        }
    }

    /** The launcher's switch in Controls: a pane of glass with a round sign that lights up when it is on. */
    public static final class Tile extends LinearLayout {
        private final Paint disc = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final TextView state;
        private final View face;
        private final int yes, no;
        private float lit;
        private boolean on;
        private ValueAnimator run;

        public Tile(Context c, int glyph, int name, int yes, int no, boolean start, java.util.function.Consumer<Boolean> flip) {
            super(c);
            on = start;
            lit = start ? 1 : 0;
            this.yes = yes;
            this.no = no;
            glaze(this);
            setGravity(android.view.Gravity.CENTER_VERTICAL);
            setMinimumHeight(dp(c, 84));
            setPadding(dp(c, 14), 0, dp(c, 10), 0);
            android.graphics.drawable.Drawable sign = c.getDrawable(glyph).mutate();
            face = new View(c) {
                @Override protected void onDraw(Canvas canvas) {
                    disc.setColor(mix(0x2EFFFFFF, WHITE, lit));
                    canvas.drawCircle(getWidth() / 2f, getHeight() / 2f, getWidth() / 2f, disc);
                    int in = dp(c, 12);
                    sign.setBounds(in, in, getWidth() - in, getHeight() - in);
                    sign.setTint(mix(WHITE, Accent.ink(), lit));
                    sign.draw(canvas);
                }
            };
            addView(face, new LayoutParams(dp(c, 48), dp(c, 48)));
            LinearLayout words = new LinearLayout(c);
            words.setOrientation(VERTICAL);
            TextView n = text(c, c.getString(name), 16, WHITE, 600);
            n.setMaxLines(1);
            n.setAutoSizeTextTypeUniformWithConfiguration(11, 16, 1, android.util.TypedValue.COMPLEX_UNIT_SP);
            words.addView(n, new LayoutParams(-1, dp(c, 24)));
            state = text(c, c.getString(on ? yes : no), 14, WHITE, 500);
            words.addView(state);
            LayoutParams p = new LayoutParams(0, LayoutParams.WRAP_CONTENT, 1);
            p.leftMargin = dp(c, 11);
            addView(words, p);
            asSwitch(this, () -> on);
            press(this);
            setOnClickListener(v -> {
                show(!on);
                performHapticFeedback(on ? android.view.HapticFeedbackConstants.TOGGLE_ON : android.view.HapticFeedbackConstants.TOGGLE_OFF);
                flip.accept(on);
            });
        }

        /** What the phone says, if that is something else than what was pressed. */
        public void show(boolean to) {
            if (to == on) return;
            on = to;
            say(state, getContext().getString(on ? yes : no));
            if (run != null) run.cancel();
            run = ValueAnimator.ofFloat(lit, on ? 1 : 0).setDuration(260);
            run.addUpdateListener(a -> { lit = (float) a.getAnimatedValue(); face.invalidate(); });
            run.start();
        }
    }

    /** One choice out of a few. The highlight springs to the one you pick, stretching on the way, and the whole bar gives with the finger. */
    public static final class Choice extends LinearLayout {
        public interface Pick { void at(int index); }
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG), ink = new Paint();
        private final Knob knob = new Knob(this, 1.17f, 1.42f, .10f, this::bar);
        private final boolean stands;
        private final Pick pick;
        private int picked, near;
        private boolean inside, pressed, sideways;
        private float fromX, fromY;
        private Jelly soft;

        public Choice(Context c, int[] names, int picked, Pick pick) { this(c, null, names, picked, pick); }

        /** @param glyphs a sign over each name, or null. @param picked -1: none of them */
        public Choice(Context c, int[] glyphs, int[] names, int picked, Pick pick) { this(c, glyphs, names, picked, false, pick); }

        /** @param stands one above the other, for the side of a wide screen */
        public Choice(Context c, int[] glyphs, int[] names, int picked, boolean stands, Pick pick) {
            super(c);
            this.stands = stands;
            knob.stands(stands);
            if (stands) setOrientation(VERTICAL);
            this.pick = pick;
            this.picked = picked;
            setWillNotDraw(false);
            Pane.onPage(this, 30, QUIET);
            setClipChildren(false);
            for (int i = 0; i < names.length; i++) {
                int index = i;
                TextView t = text(c, c.getString(names[i]), 13.5f, WHITE, 550);
                t.setGravity(android.view.Gravity.CENTER);
                t.setSingleLine();
                if (glyphs != null) {
                    android.graphics.drawable.Drawable d = c.getDrawable(glyphs[i]);
                    d.setBounds(0, 0, dp(c, 22), dp(c, 22));
                    t.setCompoundDrawables(null, d, null, null);
                    t.setCompoundDrawablePadding(dp(c, 2));
                    t.setTextSize(12.5f);
                    t.setPadding(0, dp(c, 8), 0, 0);
                }
                t.setMinHeight(dp(c, 48));
                t.setSelected(i == picked);
                t.setOnClickListener(v -> choose(index));                  // from a screen reader or keyboard: fingers go through onTouchEvent
                addView(t, stands ? new LayoutParams(-1, dp(c, glyphs == null ? 48 : 64)) : new LayoutParams(0, dp(c, glyphs == null ? 48 : 60), 1));
            }
        }

        /** Only the signs, in the middle. The names stay for a screen reader. */
        public Choice signs() {
            for (int i = 0; i < getChildCount(); i++) if (getChildAt(i) instanceof TextView t) {
                t.setContentDescription(t.getText());
                t.setText("");
                t.setPadding(0, dp(getContext(), 15), 0, 0);
                t.getCompoundDrawables()[1].setBounds(0, 0, dp(getContext(), 24), dp(getContext(), 24));
                t.getLayoutParams().height = dp(getContext(), 54);
            }
            return this;
        }

        private int length() { return stands ? getHeight() : getWidth(); }
        private float middle(int i) { return (i + .5f) * length() / getChildCount(); }

        private void choose(int index) {
            picked = index;
            for (int k = 0; k < getChildCount(); k++) getChildAt(k).setSelected(k == index);
            knob.letGo(middle(index));
            pick.at(index);
        }

        @Override protected void onSizeChanged(int w, int h, int ow, int oh) {
            super.onSizeChanged(w, h, ow, oh);
            if (picked >= 0 && !pressed) knob.put(middle(picked));
            if (!stands && getChildCount() > 0) post(this::fit);
        }

        /** With large text the longest name may not fit its place. Then all of them get smaller together, rather than one losing its end. */
        private void fit() {
            float room = getWidth() / (float) getChildCount() - dp(getContext(), 12), widest = 0;
            for (int i = 0; i < getChildCount(); i++) if (getChildAt(i) instanceof TextView t) widest = Math.max(widest, t.getPaint().measureText(t.getText().toString()));
            if (widest <= room || room <= 0) return;
            for (int i = 0; i < getChildCount(); i++) if (getChildAt(i) instanceof TextView t) t.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, t.getTextSize() * room / widest);
        }

        @Override public boolean onInterceptTouchEvent(MotionEvent e) { return true; }

        @Override public boolean onTouchEvent(MotionEvent e) {
            if (e.getActionMasked() == MotionEvent.ACTION_DOWN) {
                if (!getChildAt(0).isEnabled()) return false;
                setClipToOutline(false);                                   // the lens is larger than the bar
                Knob.room(this);
                if (soft == null) soft = new Jelly(this, -.018f, true).lean(.12f);
                pressed = true;
                sideways = false;
                fromX = e.getX();
                fromY = e.getY();
                near = picked;
            }
            if (!pressed) return false;
            soft.touch(e);
            // Past the first or last page it follows ever less.
            float x = stands ? e.getY() : e.getX(), began = stands ? fromY : fromX, across = Math.abs(stands ? e.getX() - fromX : e.getY() - fromY);
            float to = Knob.band(this, x, middle(0), middle(getChildCount() - 1));
            int over = Math.max(0, Math.min(getChildCount() - 1, (int) (to * getChildCount() / length())));
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE -> {
                    if (!sideways && Math.abs(x - began) > dp(getContext(), 8) && Math.abs(x - began) > across) {
                        sideways = true;
                        getParent().requestDisallowInterceptTouchEvent(true);
                    }
                    if (over != near && e.getActionMasked() == MotionEvent.ACTION_MOVE) performHapticFeedback(android.view.HapticFeedbackConstants.SEGMENT_TICK);
                    near = over;
                    knob.hold(to);
                }
                case MotionEvent.ACTION_UP -> { pressed = false; choose(over); }
                case MotionEvent.ACTION_CANCEL -> { pressed = false; if (picked >= 0) knob.letGo(middle(picked)); else knob.put(Float.NaN); }
                default -> {}
            }
            return true;
        }

        @Override public void draw(Canvas c) {
            float n = Math.max(1, getChildCount()), gap = 2 * dp(getContext(), 4);
            knob.draw(c, stands ? getWidth() - gap : getWidth() / n - gap, stands ? getHeight() / n - gap : getHeight() - gap);
        }

        /** All of it, as seen past the knob or inside it. */
        private void bar(Canvas c, boolean in) {
            inside = in;
            super.draw(c);
            inside = false;
        }

        @Override protected void onDraw(Canvas c) {
            if (!inside) return;
            paint.setColor(Math.round(255 * (.20f - .14f * knob.lift())) << 24 | 0xFFFFFF);
            float r = Math.min(getHeight() / 2f, dp(getContext(), 30));
            c.drawRoundRect(0, 0, getWidth(), getHeight(), r, r, paint);
        }

        /** The accent is exactly where the knob is, even halfway across a sign. */
        @Override protected void dispatchDraw(Canvas c) {
            if (!inside) { super.dispatchDraw(c); return; }
            ink.setColorFilter(new android.graphics.PorterDuffColorFilter(Accent.light(), android.graphics.PorterDuff.Mode.SRC_IN));
            int saved = c.saveLayer(null, ink);
            super.dispatchDraw(c);
            c.restoreToCount(saved);
        }
    }

    private Parts() {}
}
