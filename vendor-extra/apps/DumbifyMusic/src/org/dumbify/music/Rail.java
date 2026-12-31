package org.dumbify.music;

import static org.dumbify.look.Parts.dp;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;

import org.dumbify.look.Accent;
import org.dumbify.look.Parts;
import org.dumbify.look.R;
import org.dumbify.look.Spring;

import java.util.List;
import java.util.function.IntConsumer;

/** The letters at the edge of a long list. Slide along them to get there. A screen reader has the headings instead. */
final class Rail extends View {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final IntConsumer pick;
    private final Spring hold = new Spring(0, .004f, v -> invalidate());
    private List<String> letters = List.of();
    private float finger;
    private int at = -1;

    /** @param pick hears which letter, counted from the first */
    Rail(Context c, IntConsumer pick) {
        super(c);
        this.pick = pick;
        paint.setTypeface(c.getResources().getFont(R.font.figtree));
        paint.setFontVariationSettings("'wght' 650");
        paint.setTextAlign(Paint.Align.CENTER);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
    }

    void show(List<String> all) {
        letters = all;
        animate().alpha(all.isEmpty() ? 0 : 1).setDuration(200);
        setEnabled(!all.isEmpty());
        invalidate();
    }

    private float step() { return Math.min(dp(getContext(), 19), (getHeight() - dp(getContext(), 24)) / (float) Math.max(1, letters.size())); }
    private float top() { return (getHeight() - step() * letters.size()) / 2; }

    @SuppressLint("ClickableViewAccessibility")
    @Override public boolean onTouchEvent(MotionEvent e) {
        if (letters.isEmpty()) return false;
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE -> {
                if (e.getActionMasked() == MotionEvent.ACTION_DOWN) {
                    if (e.getX() < getWidth() - dp(getContext(), 34) || e.getY() < top() || e.getY() > getHeight() - top()) return false;
                    getParent().requestDisallowInterceptTouchEvent(true);
                    hold.go(1, .6f, 420);
                }
                finger = e.getY();
                int now = Math.max(0, Math.min(letters.size() - 1, (int) ((finger - top()) / step())));
                if (now != at) { at = now; performHapticFeedback(HapticFeedbackConstants.SEGMENT_FREQUENT_TICK); pick.accept(now); }
                invalidate();
            }
            default -> { at = -1; hold.go(0, 1, 320); }
        }
        return true;
    }

    @Override protected void onDraw(Canvas c) {
        float s = step(), x = getWidth() - dp(getContext(), 13), up = Math.max(0, hold.at());
        // More letters than there is room for: every other one, but all can be reached.
        int every = Math.max(1, (int) Math.ceil(dp(getContext(), 12) / s));
        for (int i = 0; i < letters.size(); i += every) {
            float y = top() + s * (i + .5f), near = up * Math.max(0, 1 - Math.abs(y - finger) / dp(getContext(), 60));
            paint.setTextSize(dp(getContext(), 11 + 5 * near));
            paint.setColor(Parts.mix(0xB3FFFFFF, Accent.light(), near));
            c.drawText(letters.get(i), x - dp(getContext(), 16) * near, y + paint.getTextSize() * .36f, paint);
        }
        if (up <= .01f || at < 0 && up < .05f) return;
        float r = dp(getContext(), 30) * Math.min(1.1f, up), bx = x - dp(getContext(), 78), by = Math.max(r, Math.min(getHeight() - r, finger));
        paint.setColor(Accent.main());
        c.drawCircle(bx, by, r, paint);
        paint.setColor(Parts.WHITE);
        paint.setTextSize(dp(getContext(), 28) * Math.min(1, up));
        if (at >= 0) c.drawText(letters.get(at), bx, by + paint.getTextSize() * .36f, paint);
    }
}
