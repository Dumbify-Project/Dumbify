package org.dumbify.look;

import static org.dumbify.look.Parts.dp;

import android.content.Context;
import android.graphics.drawable.LayerDrawable;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

/** Round glass keys, like the dialer's and the PIN screen's. As large as the space allows, never smaller than a finger. */
public final class Keypad extends ViewGroup {
    /** The dialer's glass, a paler one for keys that do something, and teal for the one that finishes. */
    public static final int GLASS = 0x47082230, PALE = 0x33FFFFFF;      // GLASS takes the tint of the owner's colour
    private static final int LEAST = 48, MOST = 84;
    private final int columns;
    private final java.util.List<Integer> spans = new java.util.ArrayList<>();
    private int key, most = MOST, space = 9;

    public Keypad(Context c, int columns) {
        super(c);
        this.columns = columns;
        setClipChildren(false);
    }

    /** For a phone on its side: the size and spacing the dialer has there. */
    public Keypad small() {
        most = LEAST;
        space = 4;
        return this;
    }

    /** @param says for a screen reader. Null when the face says it all.
     *  @param span how many columns wide */
    public TextView key(String face, String says, int color, int span, Runnable run) {
        Context c = getContext();
        TextView t = Parts.text(c, face, 30, Parts.WHITE, 500);
        t.setGravity(Gravity.CENTER);
        t.setIncludeFontPadding(false);
        t.setLineSpacing(0, 1);
        if (says != null) t.setContentDescription(says);
        boolean ends = color == Accent.main();
        Pane.on(t, MOST / 2f, () -> ends ? Accent.main() & 0xFFFFFF | 0xE6000000 : color == GLASS ? Accent.glass() : color);
        Parts.press(t);
        t.setOnClickListener(v -> {
            v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
            run.run();
        });
        spans.add(span);
        addView(t);
        return t;
    }

    /** A key with a sign on it instead of words. */
    public TextView sign(int glyph, String says, int color, int span, Runnable run) {
        TextView t = key("", says, color, span, run);
        LayerDrawable d = new LayerDrawable(new android.graphics.drawable.Drawable[] {getContext().getDrawable(glyph)});
        d.setLayerGravity(0, Gravity.CENTER);
        d.setLayerSize(0, dp(getContext(), 28), dp(getContext(), 28));
        t.setForeground(d);
        return t;
    }

    private int rows() {
        int n = 0;
        for (int s : spans) n += s;
        return (n + columns - 1) / columns;
    }

    @Override protected void onMeasure(int w, int h) {
        int gap = dp(getContext(), space), rows = rows(), width = MeasureSpec.getSize(w);
        key = Math.min(dp(getContext(), most), (width - gap * (columns - 1)) / columns);
        if (MeasureSpec.getMode(h) != MeasureSpec.UNSPECIFIED) key = Math.min(key, (MeasureSpec.getSize(h) - gap * (rows - 1)) / rows);
        key = Math.max(key, dp(getContext(), LEAST));
        for (int i = 0; i < getChildCount(); i++) {
            TextView t = (TextView) getChildAt(i);
            boolean sign = t.length() == 1 && "+−×÷=".indexOf(t.getText().charAt(0)) >= 0;         // drawn small in this font
            t.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, key * (sign ? .56f : .4f));
            getChildAt(i).measure(MeasureSpec.makeMeasureSpec(wide(spans.get(i), across(width)), MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(key, MeasureSpec.EXACTLY));
        }
        setMeasuredDimension(width, key * rows + gap * (rows - 1));
    }

    /** From one key's left edge to the next. The keys spread to fill the width. */
    private float across(int width) { return columns == 1 ? 0 : (width - key) / (columns - 1f); }

    private int wide(int span, float across) { return Math.round(across * (span - 1)) + key; }

    @Override protected void onLayout(boolean changed, int l, int t, int r, int b) {
        int at = 0, gap = dp(getContext(), space);
        float across = across(r - l);
        for (int i = 0; i < getChildCount(); i++) {
            View v = getChildAt(i);
            int x = Math.round(at % columns * across), y = at / columns * (key + gap);
            v.layout(x, y, x + v.getMeasuredWidth(), y + key);
            at += spans.get(i);
        }
    }
}
