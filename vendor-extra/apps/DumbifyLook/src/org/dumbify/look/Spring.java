package org.dumbify.look;

import android.animation.ValueAnimator;
import android.view.Choreographer;

import java.util.function.DoubleConsumer;

/**
 * A value on a spring, with the same two numbers as the launcher's: how much it wobbles (1 not at all) and how stiff it is.
 * It keeps its speed when it is sent somewhere else, which is what makes things feel soft rather than timed.
 */
public final class Spring implements Choreographer.FrameCallback {
    private final DoubleConsumer tell;
    private float at, speed, to, wobble = 1, stiff = 400;
    private final float rest;
    private long last;
    private boolean moving;

    /** @param rest close enough to stop, in whatever this value counts */
    public Spring(float start, float rest, DoubleConsumer tell) {
        at = to = start;
        this.rest = rest;
        this.tell = tell;
    }

    public float at() { return at; }
    public float speed() { return speed; }

    public void set(float v) {
        at = to = v;
        speed = 0;
        tell.accept(at);
    }

    public Spring go(float target, float wobble, float stiff) {
        to = target;
        this.wobble = wobble;
        this.stiff = stiff;
        if (!ValueAnimator.areAnimatorsEnabled()) { set(target); return this; }          // the owner turned animations off
        if (!moving) {
            moving = true;
            last = 0;
            Choreographer.getInstance().postFrameCallback(this);
        }
        return this;
    }

    @Override public void doFrame(long now) {
        float left = last == 0 ? .008f : Math.min(.05f, (now - last) / 1e9f);
        last = now;
        double damp = 2 * wobble * Math.sqrt(stiff);
        for (; left > 0; left -= .002f) {                                // small steps, so that a slow frame can't throw it off
            float t = Math.min(.002f, left);
            speed += (float) (((to - at) * stiff - speed * damp) * t);
            at += speed * t;
        }
        if (Math.abs(to - at) < rest && Math.abs(speed) < rest * 20) {
            moving = false;
            at = to;
            speed = 0;
        }
        tell.accept(at);
        if (moving) Choreographer.getInstance().postFrameCallback(this);
    }
}
