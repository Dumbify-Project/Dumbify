package org.dumbify.look;

import static org.dumbify.look.Parts.dp;

import android.content.Context;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.text.NumberFormat;

/** A question, a dot for each digit, and round glass keys. For an app's own PIN: Android asks for the phone's itself. */
public final class PinPad extends LinearLayout {
    public interface Done { void with(String pin); }
    private final StringBuilder typed = new StringBuilder();
    private final TextView question, note;
    private final LinearLayout dots;
    private final int longest;
    private final Keypad keys;

    public PinPad(Context c, int shortest, int longest, Done done) {
        super(c);
        this.longest = longest;
        setOrientation(VERTICAL);
        setGravity(Gravity.CENTER_HORIZONTAL);
        question = Parts.text(c, "", 21, Parts.WHITE, 600);
        question.setGravity(Gravity.CENTER);
        question.setAccessibilityLiveRegion(ACCESSIBILITY_LIVE_REGION_POLITE);
        addView(question, new LayoutParams(-1, -2));
        dots = new LinearLayout(c);
        dots.setGravity(Gravity.CENTER);
        dots.setMinimumHeight(dp(c, 54));
        addView(dots, new LayoutParams(-1, -2));
        note = Parts.text(c, "", 15, Parts.SOFT, 500);
        note.setGravity(Gravity.CENTER);
        note.setMinLines(2);
        note.setAccessibilityLiveRegion(ACCESSIBILITY_LIVE_REGION_POLITE);
        addView(note, new LayoutParams(-1, -2));
        keys = new Keypad(c, 3);
        for (int i = 1; i <= 9; i++) digit(i);
        keys.sign(R.drawable.glyph_backspace, c.getString(R.string.look_delete), Keypad.PALE, 1, () -> {
            if (typed.length() == 0) return;
            typed.setLength(typed.length() - 1);
            Parts.unfold(dots);
            dots.removeViewAt(typed.length());
            says();
        });
        digit(0);
        keys.sign(R.drawable.glyph_check, c.getString(R.string.look_enter), Accent.main(), 1, () -> { if (typed.length() >= shortest) done.with(typed.toString()); else shake(); });
        LayoutParams p = new LayoutParams(dp(c, 284), -2);
        p.topMargin = dp(c, 14);
        addView(keys, p);
    }

    private void digit(int n) {
        keys.key(NumberFormat.getIntegerInstance().format(n), null, Keypad.GLASS, 1, () -> {
            if (typed.length() == longest) { shake(); return; }
            typed.append(n);
            View dot = new View(getContext());
            dot.setBackground(Parts.round(getContext(), Parts.WHITE, 7));
            LayoutParams p = new LayoutParams(dp(getContext(), 13), dp(getContext(), 13));
            p.leftMargin = p.rightMargin = dp(getContext(), 6);
            dots.addView(dot, p);
            dot.setScaleX(0);
            dot.setScaleY(0);
            dot.animate().scaleX(1).scaleY(1).setDuration(180).setInterpolator(Parts.EASE);
            says();
        });
    }

    private void says() { dots.setContentDescription(getContext().getString(R.string.look_digits, typed.length())); }

    public void ask(CharSequence what, CharSequence under) {
        Parts.say(question, what);
        Parts.say(note, under);
        empty();
    }

    public void note(CharSequence words) { Parts.say(note, words); }

    /** For a countdown, which changes too often to fade each time. */
    public void tick(CharSequence words) { note.animate().cancel(); note.setAlpha(1); note.setText(words); }

    public void empty() {
        typed.setLength(0);
        dots.removeAllViews();
        says();
    }

    /** No. */
    public void shake() {
        performHapticFeedback(android.view.HapticFeedbackConstants.REJECT);
        dots.animate().cancel();
        android.animation.ObjectAnimator.ofFloat(dots, "translationX", 0, dp(getContext(), 12), -dp(getContext(), 10), dp(getContext(), 6), -dp(getContext(), 3), 0).setDuration(380).start();
    }

    /** While it is being checked, or until another may be tried. */
    public void rest(boolean on) {
        keys.animate().alpha(on ? .4f : 1).setDuration(180);
        for (int i = 0; i < keys.getChildCount(); i++) keys.getChildAt(i).setEnabled(!on);
    }
}
