package org.dumbify.look;

import static org.dumbify.look.Parts.dp;

import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Outline;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.LayerDrawable;
import android.view.MotionEvent;
import android.view.View;

/**
 * Something soft, as in the launcher (Jelly.kt): it sinks when pressed, leans and stretches toward the finger, thins as it does,
 * lights up in its own shape, and wobbles back when let go.
 */
public final class Jelly {
    private final View view;
    private final float sink;
    private final boolean body;
    private final Glow glow;
    private final Spring x, y, down;
    private float fromX, fromY, lean = .3f;

    /** @param body it is a shape of its own, such as a button. What is only a row of words sinks and dims, but doesn't stretch */
    Jelly(View v, float sink, boolean body) { this(v, sink, body, body); }

    /** @param lights whether it lights up in its shape. Not for what draws a shape smaller than itself */
    Jelly(View v, float sink, boolean body, boolean lights) {
        view = v;
        this.sink = sink;
        this.body = body;
        x = new Spring(0, .3f, a -> shape());
        y = new Spring(0, .3f, a -> shape());
        down = new Spring(0, .004f, a -> shape());
        glow = lights ? new Glow() : null;
        if (lights) v.setForeground(v.getForeground() == null ? glow : new LayerDrawable(new Drawable[] {v.getForeground(), glow}));
    }

    Jelly lean(float much) { lean = much; return this; }

    /** Watches a view's touches without taking them from it. */
    void touch(MotionEvent e) {
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN -> { room(); fromX = e.getRawX(); fromY = e.getRawY(); down.go(1, 1, 3000); }
            case MotionEvent.ACTION_MOVE -> { if (body) follow(e.getRawX() - fromX, e.getRawY() - fromY, 20); }
            case MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> letGo();
            default -> {}
        }
    }

    /** Lets it reach a little outside what holds it, up to the page or list, which has a margin for that. */
    void room() {
        if (!body) return;
        for (android.view.ViewParent p = view.getParent(); p instanceof android.view.ViewGroup g && !(g instanceof android.widget.ScrollView) && !(g instanceof android.widget.ListView); p = g.getParent()) {
            g.setClipChildren(false);
            g.setClipToPadding(false);
        }
    }

    /** The further you pull, the harder it gets, and it never goes past the limit, in dp. */
    void follow(float dx, float dy, float limit) {
        float far = (float) Math.hypot(dx, dy), most = dp(view.getContext(), limit), by = far < 1 ? 0 : most / (far + most);
        x.go(dx * by, .75f, 1400);
        y.go(dy * by, .75f, 1400);
    }

    void letGo() {
        x.go(0, .34f, 340);
        y.go(0, .34f, 340);
        down.go(0, .45f, 420);
    }

    /** Growth is in pixels, not percent, so a wide button stretches as much as a small one. */
    private void shape() {
        float w = view.getWidth(), h = view.getHeight(), px = x.at(), py = y.at(), p = down.at();
        if (w <= 0 || h <= 0) return;
        float less = 1 - sink * p;
        view.setScaleX(less * (1 + (Math.abs(px) * .55f - Math.abs(py) * .22f) / w));
        view.setScaleY(less * (1 + (Math.abs(py) * .55f - Math.abs(px) * .22f) / h));
        if (body) {
            view.setTranslationX(px * lean);
            view.setTranslationY(py * lean);
            if (glow != null) glow.light(p);
        } else view.setAlpha(1 - .3f * Math.max(0, Math.min(1, p)));
    }

    /** Light in the shape of the thing being pressed. */
    private static final class Glow extends Drawable {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Outline outline = new Outline();
        private int light;

        void light(float p) {
            int to = Math.round(255 * .16f * Math.max(0, Math.min(1, p)));
            if (to != light) { light = to; invalidateSelf(); }
        }

        @Override public void draw(Canvas c) {
            if (light == 0) return;
            paint.setColor(light << 24 | 0xFFFFFF);
            float r = Math.min(getBounds().width(), getBounds().height()) / 2f;
            if (getCallback() instanceof View v && v.getBackground() != null) {
                v.getBackground().getOutline(outline);
                if (outline.getRadius() >= 0) r = Math.min(r, outline.getRadius());
            }
            c.drawRoundRect(getBounds().left, getBounds().top, getBounds().right, getBounds().bottom, r, r, paint);
        }

        @Override public void setAlpha(int a) {}
        @Override public void setColorFilter(ColorFilter f) {}
        @SuppressWarnings("deprecation") @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    }
}
