package org.dumbify.look;

import static org.dumbify.look.Parts.dp;

import android.animation.ValueAnimator;
import android.graphics.Canvas;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;
import android.view.Choreographer;
import android.view.View;
import android.view.ViewParent;

import java.util.ArrayList;
import java.util.List;

/**
 * The knob of a tab bar, a switch or a slider. Touched, it lifts off as a drop of clear glass, larger than what it lies in, follows the
 * finger, stretches with its speed, and bends what is under it. Let go, it flies to where it belongs and settles back. The numbers for
 * the movement come from Glassparency. The launcher has the same one (Knob.kt). Keep the two alike.
 */
final class Knob implements Choreographer.FrameCallback {
    /** Draws the control's own things: once as they are, once the way they look inside the knob. */
    interface Bar { void draw(Canvas c, boolean inside); }

    private final View view;
    private final Bar bar;
    private final Lens lens;
    private final Path path = new Path();
    private final RectF box = new RectF();
    private final float one, wider, taller;
    private float at = Float.NaN, speed, lift, hold, to;
    private long last;
    private boolean moving, held, stands;

    /** @param wider how much wider, and @param taller how much taller it is while held */
    Knob(View view, float wider, float taller, float small, Bar bar) {
        this.view = view;
        this.bar = bar;
        this.wider = wider;
        this.taller = taller;
        one = view.getResources().getDisplayMetrics().density;
        lens = new Lens(one);
        lens.small = small;
    }

    /** It travels up and down instead of sideways. */
    Knob stands(boolean on) { stands = on; return this; }

    boolean there() { return !Float.isNaN(at); }
    boolean held() { return held; }
    float at() { return at; }
    float lift() { return lift; }

    /** Straight there, without a move. @param x its middle, in the control's pixels */
    void put(float x) { at = to = x; speed = lift = hold = 0; view.invalidate(); }

    void hold(float x) { held = true; go(x); }
    void letGo(float x) { held = false; go(x); }

    private void go(float x) {
        to = x;
        if (!there()) at = x;
        if (!ValueAnimator.areAnimatorsEnabled()) { at = x; speed = 0; lift = hold = 0; view.invalidate(); return; }
        if (moving) return;
        moving = true;
        last = 0;
        Choreographer.getInstance().postFrameCallback(this);
    }

    @Override public void doFrame(long now) {
        float dt = last == 0 ? .008f : Math.min(.05f, (now - last) / 1e9f), stiff = held ? 900 : 260;
        last = now;
        double damp = 2 * (held ? .9 : .62) * Math.sqrt(stiff);
        for (float left = dt; left > 0; left -= .002f) {
            float t = Math.min(.002f, left);
            speed += (float) (((to - at) * stiff - speed * damp) * t);
            at += speed * t;
        }
        boolean up = held || Math.abs(at - to) > dp(view.getContext(), 4);     // it stays glass until it has nearly landed
        lift += ((up ? 1 : 0) - lift) * (1 - (float) Math.exp(-dt / (up ? .05f : .09f)));
        hold += ((held ? 1 : 0) - hold) * (1 - (float) Math.exp(-dt / .07f));
        if (!held && Math.abs(at - to) < .3f && Math.abs(speed) < 6 && lift < .004f && hold < .004f) {
            at = to;
            speed = lift = hold = 0;
            moving = false;
        }
        view.invalidate();
        if (moving && view.isAttachedToWindow()) Choreographer.getInstance().postFrameCallback(this);
        else if (moving) { moving = held = false; put(to); }
    }

    /** @param w how wide and @param h how tall it is at rest, in pixels */
    void draw(Canvas c, float w, float h) {
        if (!there() || !c.isHardwareAccelerated()) { bar.draw(c, false); return; }
        float grow = Math.min(.55f, Math.abs(speed) / one * .0009f * (.4f + .6f * lift) * .1f), s = 1 + .1f * lift, thin = 1 / (float) Math.sqrt(1 + grow);
        w *= s * (1 + (wider / 1.1f - 1) * hold) * (stands ? thin : 1 + grow);
        h *= s * (1 + (taller / 1.1f - 1) * hold) * (stands ? 1 + grow : thin);
        float x = stands ? view.getWidth() / 2f : at, y = stands ? at : view.getHeight() / 2f;
        box.set(x - w / 2, y - h / 2, x + w / 2, y + h / 2);
        float r = Math.min(w, h) / 2;
        path.reset();
        path.addRoundRect(box, r, r, Path.Direction.CW);
        c.save();
        c.clipOutPath(path);
        bar.draw(c, false);
        c.restore();
        if (lift < .004f) {
            c.save();
            c.clipPath(path);
            bar.draw(c, true);
            c.restore();
        } else lens.draw(c, box, r, lift, k -> { behind(view, k); bar.draw(k, true); });
    }

    /** Where it is, for a control with two of them. */
    RectF box() { return box; }

    /** What a control lies on, so that a lens bends that too. With a photo or the camera behind it there is nothing to redraw. */
    static void behind(View view, Canvas c) {
        List<View> up = new ArrayList<>();
        for (ViewParent p = view.getParent(); p instanceof View v; p = v.getParent()) {
            if (v.getTag(R.id.look_picture) != null) return;
            up.add(0, v);
        }
        int[] me = new int[2], it = new int[2];
        view.getLocationInWindow(me);
        for (View v : up) {
            Drawable d = v.getBackground();
            if (d == null || !d.isVisible()) continue;
            v.getLocationInWindow(it);
            c.save();
            c.translate(it[0] - me[0], it[1] - me[1]);
            d.draw(c);
            c.restore();
        }
    }

    /** Lets a control draw a little outside itself, up to the page or list, which has a margin for that. */
    static void room(View v) {
        for (ViewParent p = v.getParent(); p instanceof android.view.ViewGroup g && !(g instanceof android.widget.ScrollView) && !(g instanceof android.widget.ListView); p = g.getParent()) {
            g.setClipChildren(false);
            g.setClipToPadding(false);
        }
    }

    /** Past either end it follows ever less. */
    static float band(View v, float x, float lo, float hi) {
        float far = dp(v.getContext(), 18), slack = dp(v.getContext(), 40);
        return x < lo ? lo - far * (float) Math.tanh((lo - x) / slack) : x > hi ? hi + far * (float) Math.tanh((x - hi) / slack) : x;
    }
}
