package org.dumbify.look;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Shader;
import android.view.View;

/** Someone's face in a circle: their picture, or the first letters of their name. The picture fades in over the letters. */
public final class Face extends View {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG), letters = new Paint(Paint.ANTI_ALIAS_FLAG);
    private Bitmap picture;
    private String initials = "";
    private float shown;

    public Face(Context c) {
        super(c);
        letters.setTypeface(c.getResources().getFont(R.font.figtree));
        letters.setFontVariationSettings("'wght' 600");
        letters.setTextAlign(Paint.Align.CENTER);
        letters.setColor(Parts.WHITE);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
    }

    public Face name(String name) {
        StringBuilder s = new StringBuilder();
        for (String w : name.trim().split("\\s+")) if (!w.isEmpty() && Character.isLetter(w.codePointAt(0)) && s.codePointCount(0, s.length()) < 2) s.appendCodePoint(Character.toUpperCase(w.codePointAt(0)));
        initials = s.toString();
        picture = null;
        shown = 0;
        invalidate();
        return this;
    }

    /** @param softly fades it in. For one that had to be fetched first */
    public void picture(Bitmap b, boolean softly) {
        picture = b;
        shown = b == null ? 0 : softly ? 0 : 1;
        if (b != null && softly) {
            android.animation.ValueAnimator run = android.animation.ValueAnimator.ofFloat(0, 1).setDuration(260);
            run.addUpdateListener(a -> { if (picture == b) { shown = (float) a.getAnimatedValue(); invalidate(); } });
            run.start();
        }
        invalidate();
    }

    @Override protected void onDraw(Canvas c) {
        float w = getWidth(), h = getHeight(), r = Math.min(w, h) / 2;
        if (shown < 1) {
            paint.setShader(null);
            paint.setColor(0x2EFFFFFF);
            c.drawCircle(w / 2, h / 2, r, paint);
            letters.setTextSize(r * .78f);
            c.drawText(initials, w / 2, h / 2 - (letters.ascent() + letters.descent()) / 2, letters);
        }
        if (picture == null) return;
        BitmapShader s = new BitmapShader(picture, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
        Matrix m = new Matrix();
        float scale = Math.max(2 * r / picture.getWidth(), 2 * r / picture.getHeight());
        m.setScale(scale, scale);
        m.postTranslate(w / 2 - picture.getWidth() * scale / 2, h / 2 - picture.getHeight() * scale / 2);
        s.setLocalMatrix(m);
        paint.setShader(s);
        paint.setAlpha(Math.round(255 * shown));
        c.drawCircle(w / 2, h / 2, r, paint);
        paint.setAlpha(255);
    }
}
