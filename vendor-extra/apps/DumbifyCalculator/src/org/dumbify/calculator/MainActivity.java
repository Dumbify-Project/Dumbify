package org.dumbify.calculator;

import static org.dumbify.look.Parts.dp;
import static org.dumbify.look.Parts.text;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.os.Bundle;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.dumbify.look.Accent;
import org.dumbify.look.GlassActivity;
import org.dumbify.look.Keypad;
import org.dumbify.look.Parts;

import java.math.BigDecimal;
import java.text.DecimalFormatSymbols;
import java.util.Locale;

/** Adds, takes away, multiplies, divides and does percentages. The answer shows while you type. No history, no scientific keys. */
public final class MainActivity extends GlassActivity {
    private static final String SUM = "sum";
    private final Sum sum = new Sum();
    private TextView top, under;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        if (state != null) sum.restore(state.getStringArray(SUM));
        boolean flat = flat();
        scroll.setFillViewport(true);                       // the keys sit at the bottom, near the thumb
        if (!flat) title(R.string.calculator);
        LinearLayout all = new LinearLayout(this), show = new LinearLayout(this);
        all.setOrientation(flat ? LinearLayout.HORIZONTAL : LinearLayout.VERTICAL);
        all.setGravity(Gravity.CENTER_VERTICAL);
        all.setClipChildren(false);
        page.setClipChildren(false);
        show.setOrientation(LinearLayout.VERTICAL);
        show.setGravity(flat ? Gravity.TOP : Gravity.BOTTOM);
        top = line(60, 30, Parts.WHITE, 600, 2);
        under = line(28, 18, Parts.SOFT, 500, 1);
        show.addView(top);
        show.addView(under);
        top.setOnLongClickListener(v -> copy());
        top.setAccessibilityDelegate(new View.AccessibilityDelegate() {
            @Override public void onInitializeAccessibilityNodeInfo(View v, AccessibilityNodeInfo i) {
                super.onInitializeAccessibilityNodeInfo(v, i);
                i.addAction(new AccessibilityNodeInfo.AccessibilityAction(AccessibilityNodeInfo.ACTION_LONG_CLICK, getString(android.R.string.copy)));
            }
        });
        Keypad keys = keys();
        if (flat) {
            keys.small();
            top.setGravity(Gravity.END | Gravity.TOP);      // level with the first row of keys
            under.setGravity(Gravity.END | Gravity.TOP);
            all.addView(show, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1));
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1);
            p.leftMargin = dp(this, 28);
            all.addView(keys, p);
        } else {
            all.addView(show, new LinearLayout.LayoutParams(-1, 0, 1));
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, -2);
            p.topMargin = dp(this, 18);
            all.addView(keys, p);
        }
        page.addView(all, new LinearLayout.LayoutParams(-1, 0, 1));
        look(false);
        if (state == null) { rise(); rise(keys, 14); }
    }

    /** One after the other, quickly. */
    private void rise(Keypad keys, int step) {
        for (int i = 0; i < keys.getChildCount(); i++) {
            View v = keys.getChildAt(i);
            v.setAlpha(0);
            v.setTranslationY(dp(this, 18));
            v.animate().alpha(1).translationY(0).setStartDelay(90 + (long) step * i).setDuration(340).setInterpolator(Parts.EASE);
        }
    }

    @Override protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        out.putStringArray(SUM, sum.save());
    }

    private TextView line(int large, int small, int color, int weight, int lines) {
        TextView t = text(this, "", large, color, weight);
        t.setGravity(Gravity.END | Gravity.BOTTOM);
        t.setMaxLines(lines);
        t.setPadding(dp(this, 8), 0, dp(this, 8), 0);
        t.setAutoSizeTextTypeUniformWithConfiguration(small, large, 2, TypedValue.COMPLEX_UNIT_SP);
        t.setLayoutParams(new LinearLayout.LayoutParams(-1, dp(this, large * 1.5f)));
        return t;
    }

    private Keypad keys() {
        Keypad k = new Keypad(this, 4);
        Locale here = Locale.getDefault();
        DecimalFormatSymbols s = DecimalFormatSymbols.getInstance(here);
        k.key("C", getString(R.string.clear), Keypad.PALE, 1, () -> { sum.clear(); look(true); });
        k.sign(R.drawable.glyph_backspace, getString(R.string.back), Keypad.PALE, 1, () -> { sum.back(); look(false); });
        sign(k, '%', R.string.percent);
        sign(k, '÷', R.string.divide);
        int[] signs = {R.string.times, R.string.minus, R.string.plus};
        for (int row = 0; row < 3; row++) {
            for (int n = 7 - 3 * row; n < 10 - 3 * row; n++) digit(k, n, 1);
            sign(k, "×−+".charAt(row), signs[row]);
        }
        digit(k, 0, 2);
        k.key(String.valueOf(s.getDecimalSeparator()), getString(R.string.point), Keypad.GLASS, 1, () -> { sum.press('.'); look(false); });
        k.key("=", getString(R.string.equals), Accent.main(), 1, this::answer);
        return k;
    }

    private void digit(Keypad k, int n, int span) {
        k.key(String.format(Locale.getDefault(), "%d", n), null, Keypad.GLASS, span, () -> { sum.press((char) ('0' + n)); look(false); });
    }

    private void sign(Keypad k, char c, int name) {
        k.key(String.valueOf(c), getString(name), Keypad.PALE, 1, () -> { sum.press(c); look(false); });
    }

    /** The answer rises into the sum's place. */
    private void answer() {
        if (sum.empty() || sum.answered()) return;
        try {
            sum.equals();
        } catch (ArithmeticException e) {                   // it already says why
            under.animate().translationX(dp(this, 8)).setDuration(60).withEndAction(() -> under.animate().translationX(0).setDuration(320).setInterpolator(new android.view.animation.OvershootInterpolator(4)));
            return;
        }
        top.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);      // a screen reader says the answer, not every key
        look(false);
        top.setTranslationY(dp(this, 34));
        top.setAlpha(.3f);
        top.animate().translationY(0).alpha(1).setDuration(300).setInterpolator(Parts.EASE);
        top.postDelayed(() -> top.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_NONE), 600);
    }

    private void look(boolean softly) {
        String words = sum.empty() ? Sum.shown("0", Locale.getDefault()) : Sum.shown(sum.typed(), Locale.getDefault()), answer = "";
        try {
            BigDecimal v = sum.worthShowing() ? sum.value() : null;
            if (v != null) answer = Sum.shown(Sum.plain(v), Locale.getDefault());
        } catch (Sum.TooBig e) {
            answer = getString(R.string.too_big);
        } catch (ArithmeticException e) {
            answer = getString(R.string.impossible);
        }
        if (softly) Parts.say(top, words); else { top.animate().cancel(); top.setAlpha(1); top.setTranslationY(0); top.setText(words); }
        if (!answer.isEmpty()) under.setText(answer);
        under.animate().alpha(answer.isEmpty() ? 0 : 1).setDuration(160);
        under.setImportantForAccessibility(answer.isEmpty() ? View.IMPORTANT_FOR_ACCESSIBILITY_NO : View.IMPORTANT_FOR_ACCESSIBILITY_YES);
    }

    private boolean copy() {
        if (sum.empty()) return false;
        getSystemService(ClipboardManager.class).setPrimaryClip(ClipData.newPlainText(getString(R.string.calculator), top.getText()));
        return true;
    }
}
