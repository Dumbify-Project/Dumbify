package org.dumbify.look;

import static org.dumbify.look.Parts.dp;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Shader;
import android.view.View;

/** A square picture with round corners. It fades in when it arrives, and draws in with a ring when it is chosen. */
public final class Picture extends View {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG), words = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final int corner;
    private Bitmap picture;
    private String note = "";
    private float shown, chosen;
    private ValueAnimator run;

    public Picture(Context c, int corner) {
        super(c);
        this.corner = corner;
        words.setColor(Parts.WHITE);
        words.setTypeface(c.getResources().getFont(R.font.figtree));
        words.setFontVariationSettings("'wght' 600");
        words.setTextSize(dp(c, 13));
        words.setShadowLayer(dp(c, 4), 0, 0, 0xB3000000);
    }

    /** Empty glass until {@link #show}. @param note a few signs in the corner, as how long a video is */
    public void clear(String note) {
        this.note = note;
        picture = null;
        shown = 0;
        invalidate();
    }

    public void show(Bitmap b, boolean softly) {
        picture = b;
        shown = softly ? 0 : 1;
        if (softly) {
            ValueAnimator a = ValueAnimator.ofFloat(0, 1).setDuration(220);
            a.addUpdateListener(x -> { if (picture == b) { shown = (float) x.getAnimatedValue(); invalidate(); } });
            a.start();
        }
        invalidate();
    }

    /** @param softly not while the row is only being filled */
    public void choose(boolean on, boolean softly) {
        if (run != null) run.cancel();
        setSelected(on);
        if (!softly) { chosen = on ? 1 : 0; invalidate(); return; }
        run = ValueAnimator.ofFloat(chosen, on ? 1 : 0).setDuration(200);
        run.setInterpolator(Parts.EASE);
        run.addUpdateListener(a -> { chosen = (float) a.getAnimatedValue(); invalidate(); });
        run.start();
    }

    @Override protected void onMeasure(int w, int h) {
        int side = MeasureSpec.getSize(w);
        setMeasuredDimension(side, side);
    }

    @Override protected void onDraw(Canvas c) {
        float in = dp(getContext(), 7) * chosen, w = getWidth(), h = getHeight(), r = dp(getContext(), corner);
        if (shown < 1) {
            paint.setShader(null);
            paint.setColor(0x1FFFFFFF);
            c.drawRoundRect(in, in, w - in, h - in, r, r, paint);
        }
        if (picture != null) {
            BitmapShader s = new BitmapShader(picture, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
            float by = Math.max(w / picture.getWidth(), h / picture.getHeight());
            Matrix m = new Matrix();
            m.setScale(by, by);
            m.postTranslate((w - picture.getWidth() * by) / 2, (h - picture.getHeight() * by) / 2);
            s.setLocalMatrix(m);
            paint.setShader(s);
            paint.setAlpha(Math.round(255 * shown));
            c.drawRoundRect(in, in, w - in, h - in, r, r, paint);
            paint.setAlpha(255);
            paint.setShader(null);
        }
        if (!note.isEmpty()) c.drawText(note, w - in - words.measureText(note) - dp(getContext(), 8), h - in - dp(getContext(), 9), words);
        if (chosen > 0) {
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(dp(getContext(), 3));
            paint.setColor(Parts.mix(Accent.main() & 0xFFFFFF, Accent.main(), chosen));
            float o = dp(getContext(), 2);
            c.drawRoundRect(o, o, w - o, h - o, r + in - o, r + in - o, paint);
            paint.setStyle(Paint.Style.FILL);
        }
    }
}
