package org.dumbify.notes;

import static org.dumbify.look.Parts.dp;

import android.annotation.SuppressLint;
import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.text.Editable;
import android.text.InputType;
import android.text.Spanned;
import android.text.TextPaint;
import android.text.TextWatcher;
import android.text.style.CharacterStyle;
import android.text.style.LeadingMarginSpan;
import android.text.style.MetricAffectingSpan;
import android.text.style.ReplacementSpan;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.widget.EditText;

import org.dumbify.look.Accent;
import org.dumbify.look.Parts;

import java.util.ArrayList;
import java.util.List;

/** Where a note is written. The first line is larger, and the signs from {@link Lines} show as boxes to tick and as dots. */
final class Paper extends EditText {
    /** Ours, so that they can be told from the keyboard's. */
    private interface Ours {}
    private record Was(String text, int at) {}

    private final Runnable changed;
    private final List<Was> before = new ArrayList<>(), after = new ArrayList<>();
    private boolean busy, taking;
    private int from, less, more;
    private float downX, downY;
    private long typed;
    private Was now = new Was("", 0);

    Paper(Context c, Runnable changed) {
        super(c);
        this.changed = changed;
        setBackground(null);
        setPadding(0, 0, 0, 0);
        setTextColor(Parts.WHITE);
        setHintTextColor(0x80FFFFFF);
        setTextSize(17.5f);
        setLineSpacing(dp(c, 3), 1.1f);
        setTypeface(c.getResources().getFont(org.dumbify.look.R.font.figtree));
        setFontVariationSettings("'wght' 470");
        setGravity(android.view.Gravity.TOP);
        setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES | InputType.TYPE_TEXT_FLAG_AUTO_CORRECT);
        setImeOptions(android.view.inputmethod.EditorInfo.IME_FLAG_NO_FULLSCREEN | android.view.inputmethod.EditorInfo.IME_FLAG_NO_EXTRACT_UI);
        Accent.wear(this, () -> {
            setHighlightColor(Accent.main() & 0xFFFFFF | 0x66000000);
            if (getTextCursorDrawable() != null) getTextCursorDrawable().mutate().setTint(Accent.light());
        });
        addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int n) {}
            @Override public void onTextChanged(CharSequence s, int a, int b, int n) { from = a; less = b; more = n; }
            @Override public void afterTextChanged(Editable s) { if (!busy) typed(s); }
        });
    }

    String words() { return getText().toString(); }

    /** Another text altogether, with nothing to undo. */
    void set(String words) {
        busy = true;
        setText(words);
        busy = false;
        dress(0, length());
        now = new Was(words, 0);
        before.clear();
        after.clear();
    }

    private void typed(Editable s) {
        busy = true;
        int a = from, z = from + more;
        if (more == 1 && less == 0 && s.charAt(a) == '\n') {
            char c = Lines.next(s, a + 1);
            if (c == Lines.ENDS) { s.delete(a - 1, a + 1); z = a = Math.max(0, a - 1); }           // return on an empty one: the list is over
            else if (c != 0) { s.insert(a + 1, String.valueOf(c)); z++; }
        }
        dress(a, Math.min(z, s.length()));
        busy = false;
        remember(more > 1 && less == 0 || less > 1 && more == 0 || more == 1 && s.length() > a && a >= 0 && a < s.length() && Character.isWhitespace(s.charAt(a)));
        changed.run();
    }

    // ---- Undo

    /** @param step whether what is there now is a good place to come back to. Letters typed in one go belong together */
    private void remember(boolean step) {
        long t = System.currentTimeMillis();
        if (step || t - typed > 1200 || before.isEmpty()) { before.add(now); if (before.size() > 300) before.remove(0); }
        typed = t;
        after.clear();
        now = new Was(words(), Math.max(0, getSelectionEnd()));
    }

    boolean canUndo() { return !before.isEmpty(); }
    boolean canRedo() { return !after.isEmpty(); }
    void undo() { step(before, after); }
    void redo() { step(after, before); }

    private void step(List<Was> out, List<Was> in) {
        if (out.isEmpty()) return;
        in.add(new Was(words(), Math.max(0, getSelectionEnd())));
        Was w = out.remove(out.size() - 1);
        now = w;
        typed = 0;
        replace(w.text(), w.at(), w.at());
        changed.run();
    }

    /** Only what is different is touched, so the page doesn't jump. */
    private void replace(String to, int a, int b) {
        String is = words();
        int f = 0, e = 0;
        while (f < is.length() && f < to.length() && is.charAt(f) == to.charAt(f)) f++;
        while (e < is.length() - f && e < to.length() - f && is.charAt(is.length() - 1 - e) == to.charAt(to.length() - 1 - e)) e++;
        busy = true;
        getText().replace(f, is.length() - e, to.substring(f, to.length() - e));
        dress(f, to.length() - e);
        busy = false;
        setSelection(Math.min(a, length()), Math.min(b, length()));
    }

    // ---- Lists

    void turn(char kind) {
        Lines.Edit e = Lines.turn(words(), Math.max(0, Math.min(getSelectionStart(), getSelectionEnd())), Math.max(0, Math.max(getSelectionStart(), getSelectionEnd())), kind);
        replace(e.text(), e.from(), e.to());
        remember(true);
        changed.run();
    }

    private void flip(int at) {
        int a = Math.max(0, getSelectionStart()), b = Math.max(0, getSelectionEnd());
        performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK);
        replace(Lines.flip(words(), at), a, b);
        for (Sign s : getText().getSpans(at, at + 1, Sign.class)) s.turn();
        remember(true);
        changed.run();
    }

    /** The line whose box is under the finger, or -1. */
    private int box(float x, float y) {
        if (getLayout() == null) return -1;
        float in = x - getTotalPaddingLeft() + getScrollX();
        if (in < -dp(getContext(), 14) || in > wide() + dp(getContext(), 6)) return -1;
        float down = y - getTotalPaddingTop() + getScrollY();
        if (down < 0 || down > getLayout().getHeight()) return -1;
        int a = getLayout().getLineStart(getLayout().getLineForVertical((int) down));
        if (a > 0 && getText().charAt(a - 1) != '\n') return -1;                    // the rest of a long line
        char c = Lines.of(getText(), a);
        return c == Lines.OPEN || c == Lines.DONE ? a : -1;
    }

    /** Ticking a box isn't writing: no cursor, no keyboard. */
    @SuppressLint("ClickableViewAccessibility")
    @Override public boolean onTouchEvent(MotionEvent e) {
        if (e.getActionMasked() == MotionEvent.ACTION_DOWN) { downX = e.getX(); downY = e.getY(); taking = box(downX, downY) >= 0; }
        if (!taking) return super.onTouchEvent(e);
        int slop = android.view.ViewConfiguration.get(getContext()).getScaledTouchSlop();
        if (e.getActionMasked() == MotionEvent.ACTION_UP && Math.hypot(e.getX() - downX, e.getY() - downY) < slop) { int a = box(downX, downY); if (a >= 0) flip(a); }
        return true;
    }

    // ---- How it looks

    private int wide() { return Math.round(getTextSize() * 1.9f); }

    /** Puts our looks on every line from [a] to [b], and on the first, which may have become another. */
    private void dress(int a, int b) {
        Editable s = getText();
        line(s, 0, Lines.end(s, 0));
        int at = Lines.start(s, Math.min(a, s.length()));
        while (at <= Math.min(b, s.length())) {
            int e = Lines.end(s, at);
            if (at > 0) line(s, at, e);
            at = e + 1;
        }
    }

    private void line(Editable s, int a, int e) {
        for (Ours o : s.getSpans(a, e, Ours.class)) if (s.getSpanStart(o) >= a || s.getSpanEnd(o) > a) s.removeSpan(o);
        if (a >= e) return;
        char c = s.charAt(a);
        if (!Lines.mark(c)) { if (a == 0) s.setSpan(new Big(), a, e, Spanned.SPAN_EXCLUSIVE_INCLUSIVE); return; }
        s.setSpan(new Sign(c), a, a + 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        s.setSpan(new Hang(wide(), dp(getContext(), 7)), a, e, Spanned.SPAN_EXCLUSIVE_INCLUSIVE);
        if (c == Lines.DONE && e > a + 1) s.setSpan(new Gone(), a + 1, e, Spanned.SPAN_EXCLUSIVE_INCLUSIVE);
    }

    private static final class Big extends MetricAffectingSpan implements Ours {
        private void put(TextPaint p) { p.setTextSize(p.getTextSize() * 1.42f); p.setFontVariationSettings("'wght' 660"); }
        @Override public void updateMeasureState(TextPaint p) { put(p); }
        @Override public void updateDrawState(TextPaint p) { put(p); }
    }

    /** The rest of a long line starts below its first word. And enough room between two boxes for a thumb. */
    private static final class Hang extends LeadingMarginSpan.Standard implements Ours, android.text.style.LineHeightSpan, android.text.style.UpdateLayout {
        private final int room;
        private boolean raised;
        Hang(int w, int room) { super(0, w); this.room = room; }
        @Override public void chooseHeight(CharSequence s, int a, int b, int spanstartv, int lineHeight, Paint.FontMetricsInt m) {
            Spanned in = (Spanned) s;
            // What is added for the first of its lines is still there for the second.
            if (a == in.getSpanStart(this)) { m.ascent -= room; m.top -= room; raised = true; }
            else if (raised) { m.ascent += room; m.top += room; raised = false; }
            if (b >= in.getSpanEnd(this)) { m.descent += room; m.bottom += room; }
        }
    }

    private static final class Gone extends CharacterStyle implements Ours, android.text.style.UpdateAppearance {
        @Override public void updateDrawState(TextPaint p) { p.setColor(0x80FFFFFF); p.setStrikeThruText(true); }
    }

    /** A box, a ticked box or a dot, in place of the character for it. */
    private final class Sign extends ReplacementSpan implements Ours {
        private final char kind;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path tick = new Path();
        private float on = 1;

        Sign(char kind) { this.kind = kind; paint.setStrokeCap(Paint.Cap.ROUND); paint.setStrokeJoin(Paint.Join.ROUND); }

        /** It has just been made into the other one. */
        void turn() {
            ValueAnimator v = ValueAnimator.ofFloat(0, 1).setDuration(260);
            v.setInterpolator(new android.view.animation.OvershootInterpolator(2.2f));
            v.addUpdateListener(x -> {
                on = (float) x.getAnimatedValue();
                Editable s = getText();
                int a = s.getSpanStart(this);
                if (a >= 0) s.setSpan(this, a, a + 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);          // an editor keeps a drawing of each paragraph until it is told
            });
            v.start();
        }

        @Override public int getSize(Paint p, CharSequence s, int a, int b, Paint.FontMetricsInt m) {
            if (m != null) p.getFontMetricsInt(m);
            return wide();
        }

        @Override public void draw(Canvas c, CharSequence s, int a, int b, float x, int top, int y, int bottom, Paint p) {
            float size = getTextSize(), mid = y - size * .34f;
            if (kind == Lines.DOT) { paint.setStyle(Paint.Style.FILL); paint.setColor(Accent.light()); c.drawCircle(x + size * .62f, mid, size * .15f, paint); return; }
            float r = size * .58f, cx = x + r + dp(getContext(), 1), full = kind == Lines.DONE ? on : 1 - on;
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(dp(getContext(), 1.75f));
            paint.setColor(0xB3FFFFFF);
            c.drawCircle(cx, mid, r, paint);
            if (full <= .01f) return;
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(Accent.main());
            c.drawCircle(cx, mid, (r + dp(getContext(), 1)) * Math.min(1.12f, full), paint);
            float f = Math.min(1, full);
            tick.rewind();
            tick.moveTo(cx - r * .42f * f, mid + r * .04f * f);
            tick.lineTo(cx - r * .1f * f, mid + r * .36f * f);
            tick.lineTo(cx + r * .46f * f, mid - r * .34f * f);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(dp(getContext(), 2.2f));
            paint.setColor(Parts.WHITE);
            c.drawPath(tick, paint);
        }
    }
}
