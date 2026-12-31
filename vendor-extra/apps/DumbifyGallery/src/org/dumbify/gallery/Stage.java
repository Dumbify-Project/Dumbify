package org.dumbify.gallery;

import static org.dumbify.look.Parts.dp;

import android.animation.ValueAnimator;
import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.ImageDecoder;
import android.graphics.drawable.Animatable;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.Bitmap;
import android.graphics.Paint;
import android.os.Handler;
import android.os.Looper;
import android.util.SparseArray;
import android.view.GestureDetector;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;
import android.view.View;

import org.dumbify.gallery.Shots.Shot;
import org.dumbify.look.Parts;

import java.io.IOException;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Pictures side by side. Swipe for the next, pinch or tap twice to come closer, pull down to leave. Only the one in view and its
 * two neighbours are in memory. Someone looking closely gets the picture again, sharper.
 */
@SuppressLint("ViewConstructor")
final class Stage extends View {
    interface Told { void at(int index); void tapped(); void leave(); void pulled(float far); }

    private static final int NEAR = 6;                                  // how close one can come
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService reader = Executors.newFixedThreadPool(2);
    private final SparseArray<Drawable> pictures = new SparseArray<>();
    private final Paint soft = new Paint(Paint.FILTER_BITMAP_FLAG);
    private final Told told;
    private final GestureDetector taps;
    private final ScaleGestureDetector pinch;
    private List<Shot> all;
    private int at, sharp = -1;
    private float close = 1, x, y, slide, pull;                          // how close and where, the way to the next one, and pulled down
    private int doing;                                                  // 0 nothing yet, 1 sliding, 2 pulling, 3 moving about
    private ValueAnimator run;
    private boolean dead;

    Stage(Context c, List<Shot> all, int at, Told told) {
        super(c);
        this.all = all;
        this.at = at;
        this.told = told;
        pinch = new ScaleGestureDetector(c, new ScaleGestureDetector.SimpleOnScaleGestureListener() {
            @Override public boolean onScale(ScaleGestureDetector d) {
                doing = 3;
                closer(Math.max(.7f, Math.min(NEAR, close * d.getScaleFactor())), d.getFocusX(), d.getFocusY());
                return true;
            }
        });
        taps = new GestureDetector(c, new GestureDetector.SimpleOnGestureListener() {
            @Override public boolean onDown(MotionEvent e) { return true; }
            @Override public boolean onSingleTapConfirmed(MotionEvent e) { told.tapped(); return true; }
            @Override public boolean onDoubleTap(MotionEvent e) {
                if (!still()) return true;
                float from = close, to = close > 1.1f ? 1 : 2.6f, fx = e.getX(), fy = e.getY();
                go(280, t -> closer(from + (to - from) * t, fx, fy), Stage.this::sharpen);
                return true;
            }
            @Override public boolean onScroll(MotionEvent a, MotionEvent b, float dx, float dy) {
                if (pinch.isInProgress()) return true;
                if (doing == 0) doing = close > 1.01f && !edge(dx) ? 3 : Math.abs(dx) > Math.abs(dy) ? 1 : dy < 0 && close <= 1.01f ? 2 : 0;
                switch (doing) {
                    case 1 -> { slide -= dx; if (at == 0 && slide > 0 || at == Stage.this.all.size() - 1 && slide < 0) slide += dx * .65f; }
                    case 2 -> { pull = Math.max(0, pull - dy); told.pulled(Math.min(1, pull / (getHeight() * .35f))); }
                    case 3 -> { x -= dx; y -= dy; hold(); }
                    default -> {}
                }
                invalidate();
                return true;
            }
            @Override public boolean onFling(MotionEvent a, MotionEvent b, float vx, float vy) {
                if (doing == 1) turn(vx < -dp(c, 260) ? 1 : vx > dp(c, 260) ? -1 : 0);
                else if (doing == 2 && vy > dp(c, 500)) told.leave();
                else if (doing == 3 && close > 1.01f && !pinch.isInProgress()) {
                    float fx = x, fy = y;
                    go(420, t -> { x = fx + vx * .16f * t; y = fy + vy * .16f * t; hold(); }, null);
                } else return false;
                doing = 0;
                return true;
            }
        });
        load();
    }

    int at() { return at; }
    float pull() { return pull; }

    void set(List<Shot> now, int index) {
        all = now;
        pictures.clear();
        sharp = -1;
        at = Math.max(0, Math.min(now.size() - 1, index));
        close = 1;
        x = y = slide = 0;
        load();
        setAlpha(0);
        animate().alpha(1).setDuration(240);
        invalidate();
    }

    void end() {
        dead = true;
        reader.shutdownNow();
    }

    /** A gif or an animated webp moves. Another sort of picture has no reason to. */
    boolean still() { return !all.get(at).video(); }

    // ---- Fetching

    private void load() {
        for (int i = pictures.size() - 1; i >= 0; i--) if (Math.abs(pictures.keyAt(i) - at) > 1) pictures.removeAt(i);
        for (int i : new int[] {at, at + 1, at - 1}) if (i >= 0 && i < all.size() && pictures.get(i) == null) {
            Shot s = all.get(i);
            Bitmap small = Shots.kept(s.uri());
            if (small != null) pictures.put(i, new BitmapDrawable(getResources(), small));          // something at once, the real one in a moment
            fetch(i, s, Math.max(getResources().getDisplayMetrics().heightPixels, getResources().getDisplayMetrics().widthPixels));
        }
    }

    private void fetch(int i, Shot s, int longest) {
        reader.execute(() -> {
            Drawable got;
            try {
                got = s.video() ? new BitmapDrawable(getResources(), Shots.small(getContext(), s, 1080))
                        : ImageDecoder.decodeDrawable(ImageDecoder.createSource(getContext().getContentResolver(), s.uri()), (d, info, src) -> {
                            float by = longest / (float) Math.max(info.getSize().getWidth(), info.getSize().getHeight());
                            if (by < 1) d.setTargetSize(Math.max(1, Math.round(info.getSize().getWidth() * by)), Math.max(1, Math.round(info.getSize().getHeight() * by)));
                        });
            } catch (IOException | RuntimeException | OutOfMemoryError e) {
                android.util.Log.w("DumbifyGallery", "can't show " + s.uri(), e);
                return;                                                 // the small one stays
            }
            main.post(() -> {
                if (dead || i >= all.size() || all.get(i) != s || Math.abs(i - at) > 1) return;
                pictures.put(i, got);
                got.setCallback(this);
                if (got instanceof Animatable a && i == at) a.start();
                invalidate();
            });
        });
    }

    private void sharpen() {
        if (close < 1.6f || sharp == at || all.get(at).video()) return;
        sharp = at;
        fetch(at, all.get(at), 4096);
    }

    @Override protected boolean verifyDrawable(Drawable d) { return true; }

    // ---- Moving

    private interface Step { void at(float t); }

    private void go(int ms, Step s, Runnable then) {
        if (run != null) run.cancel();
        run = ValueAnimator.ofFloat(0, 1).setDuration(ms);
        run.setInterpolator(Parts.EASE);
        boolean[] stopped = {false};
        run.addUpdateListener(a -> { s.at((float) a.getAnimatedValue()); invalidate(); });
        run.addListener(new android.animation.AnimatorListenerAdapter() {
            @Override public void onAnimationCancel(android.animation.Animator a) { stopped[0] = true; }
            @Override public void onAnimationEnd(android.animation.Animator a) { if (!stopped[0] && then != null) then.run(); }
        });
        run.start();
    }

    /** Comes closer to a point, which stays under the finger. */
    private void closer(float to, float fx, float fy) {
        float by = to / close, cx = getWidth() / 2f, cy = getHeight() / 2f;
        x = (x + cx - fx) * by + fx - cx;
        y = (y + cy - fy) * by + fy - cy;
        close = to;
        hold();
        invalidate();
    }

    private float fit(Drawable d) { return Math.min(getWidth() / (float) d.getIntrinsicWidth(), getHeight() / (float) d.getIntrinsicHeight()); }

    /** How far it can be moved before its edge comes into view. */
    private float room(boolean wide) {
        Drawable d = pictures.get(at);
        if (d == null || getWidth() == 0) return 0;
        float f = fit(d) * close;
        return Math.max(0, wide ? (d.getIntrinsicWidth() * f - getWidth()) / 2 : (d.getIntrinsicHeight() * f - getHeight()) / 2);
    }

    private void hold() {
        x = Math.max(-room(true), Math.min(room(true), x));
        y = Math.max(-room(false), Math.min(room(false), y));
    }

    private boolean edge(float dx) { return dx > 0 ? x <= -room(true) + 1 : x >= room(true) - 1; }

    void turn(int by) {
        int to = Math.max(0, Math.min(all.size() - 1, at + by));
        float w = getWidth() + dp(getContext(), 24), from = slide, end = (at - to) * w;
        go(300, t -> slide = from + (end - from) * t, () -> {
            if (to == at) return;
            if (pictures.get(at) instanceof Animatable a) a.stop();
            at = to;
            slide = x = y = 0;
            close = 1;
            sharp = -1;
            load();
            if (pictures.get(at) instanceof Animatable a) a.start();
            told.at(at);
            invalidate();
        });
    }

    @Override @SuppressLint("ClickableViewAccessibility")
    public boolean onTouchEvent(MotionEvent e) {
        if (e.getActionMasked() == MotionEvent.ACTION_DOWN && run != null && run.isRunning()) run.end();
        if (still()) pinch.onTouchEvent(e);
        boolean flung = taps.onTouchEvent(e);
        if (e.getActionMasked() == MotionEvent.ACTION_UP || e.getActionMasked() == MotionEvent.ACTION_CANCEL) {
            if (!flung || doing != 0) rest();
            doing = 0;
        }
        return true;
    }

    /** Where it comes to rest when the finger goes. */
    private void rest() {
        if (doing == 1) turn(slide < -getWidth() * .4f ? 1 : slide > getWidth() * .4f ? -1 : 0);
        else if (doing == 2) {
            if (pull > getHeight() * .18f) { told.leave(); return; }
            float from = pull;
            go(260, t -> { pull = from * (1 - t); told.pulled(Math.min(1, pull / (getHeight() * .35f))); }, null);
        } else if (close < 1) {
            float from = close;
            go(240, t -> closer(from + (1 - from) * t, getWidth() / 2f, getHeight() / 2f), null);
        } else sharpen();
    }

    @Override protected void onSizeChanged(int w, int h, int ow, int oh) { close = 1; x = y = slide = 0; }

    @Override protected void onDraw(Canvas c) {
        float w = getWidth() + dp(getContext(), 24);
        for (int i = at - 1; i <= at + 1; i++) {
            Drawable d = pictures.get(i);
            float left = (i - at) * w + slide;
            if (d == null || d.getIntrinsicWidth() <= 0 || Math.abs(left) >= w) continue;
            boolean mine = i == at;
            float f = fit(d) * (mine ? close * (1 - .3f * Math.min(1, pull / getHeight())) : 1);
            c.save();
            c.translate(getWidth() / 2f + left + (mine ? x : 0), getHeight() / 2f + (mine ? y + pull : 0));
            c.scale(f, f);
            int dw = d.getIntrinsicWidth(), dh = d.getIntrinsicHeight();
            d.setBounds(-dw / 2, -dh / 2, dw - dw / 2, dh - dh / 2);
            if (d instanceof BitmapDrawable b) c.drawBitmap(b.getBitmap(), null, d.getBounds(), soft); else d.draw(c);
            c.restore();
        }
    }
}
