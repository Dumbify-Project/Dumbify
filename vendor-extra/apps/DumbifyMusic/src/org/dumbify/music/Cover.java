package org.dumbify.music;

import static org.dumbify.look.Parts.dp;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.drawable.Drawable;
import android.widget.FrameLayout;

import org.dumbify.look.Picture;

/** A cover: the picture, a note where there is none, and small bars over it while it is what plays. */
final class Cover extends FrameLayout {
    private final Picture picture;
    private Drawable sign;
    private final Bars bars;
    private final int usual;
    private boolean own;
    private float note;

    Cover(Context c, int corner, boolean round) {
        super(c);
        picture = new Picture(c, corner);
        addView(picture, new LayoutParams(-1, -1));
        bars = new Bars(c);
        addView(bars, new LayoutParams(-1, -1));
        usual = round ? R.drawable.glyph_person : R.drawable.glyph_music;
        sign = c.getDrawable(usual).mutate();
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
    }

    @Override protected void onMeasure(int w, int h) {
        int side = MeasureSpec.getSize(w);
        if (MeasureSpec.getMode(h) == MeasureSpec.EXACTLY) side = Math.min(side, MeasureSpec.getSize(h));
        int s = MeasureSpec.makeMeasureSpec(side, MeasureSpec.EXACTLY);
        super.onMeasure(s, s);
    }

    void clear() { note = 0; if (own) { own = false; sign = getContext().getDrawable(usual).mutate(); } picture.clear(""); invalidate(); }
    void none() { note = 1; picture.clear(""); invalidate(); }
    /** Something else in place of the note. */
    void sign(int glyph) { sign = getContext().getDrawable(glyph).mutate(); own = true; none(); }
    void show(Bitmap b, boolean softly) { note = 0; picture.show(b, softly); invalidate(); }
    /** @param here it is the one that is on. @param moving and it sounds */
    void playing(boolean here, boolean moving) { bars.show(here, moving); invalidate(); }

    @Override protected void dispatchDraw(android.graphics.Canvas c) {
        super.dispatchDraw(c);
        if (note == 0 || bars.up() > .5f) return;
        int s = Math.max(dp(getContext(), 20), Math.round(getWidth() * .34f)), x = (getWidth() - s) / 2;
        sign.setBounds(x, x, x + s, x + s);
        sign.setAlpha(170);
        sign.draw(c);
    }
}
