package org.dumbify.system;

import static org.dumbify.look.Parts.dp;
import static org.dumbify.look.Parts.text;

import android.app.KeyguardManager;
import android.content.Context;
import android.content.Intent;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Shader;
import android.provider.Settings;
import android.text.format.DateFormat;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.VelocityTracker;
import android.view.View;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.dumbify.look.Accent;
import org.dumbify.look.GlassClock;
import org.dumbify.look.Parts;
import org.dumbify.look.Rings;
import org.dumbify.look.Wall;
import org.dumbify.moving.Moving;

import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * The lock screen: the time, as large as the screen allows, and very little else.
 *
 * It is only a picture over Android's own lock, which stays exactly as it is underneath. Swiping up takes the picture away and
 * asks Android to unlock, and Android alone checks the PIN or fingerprint. It is not an app in front of the lock on purpose:
 * Android then wants the PIN before it shows a call, an alarm or a timer. When one of those comes, the picture goes.
 */
final class LockScreen extends FrameLayout {
    private final Shade shade;
    private final WindowManager windows;
    private final WindowManager.LayoutParams at;
    private final GlassClock clock;
    private final TextView date, hint;
    private final LinearLayout page, waiting, foot;
    private final Rings rings;
    private final Paint wallpaper = new Paint(Paint.FILTER_BITMAP_FLAG);
    private boolean up, leaving;
    private Moving moving;
    private String scene = "";
    private long since;

    LockScreen(Shade c, WindowManager windows) {
        super(c);
        shade = c;
        this.windows = windows;
        at = Shade.layer(WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE, WindowManager.LayoutParams.MATCH_PARENT);
        at.setTitle("Dumbify lock");
        setWillNotDraw(false);
        rings = new Rings(c);
        addView(rings);
        page = new LinearLayout(c);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setGravity(Gravity.CENTER_HORIZONTAL);
        clock = new GlassClock(c);
        page.addView(clock, new LinearLayout.LayoutParams(-1, -2));
        date = text(c, "", 21, 0xE6FFFFFF, 500);
        date.setGravity(Gravity.CENTER);
        page.addView(date, new LinearLayout.LayoutParams(-1, -2));
        addView(page, new FrameLayout.LayoutParams(-1, -2, Gravity.CENTER));

        foot = new LinearLayout(c);
        foot.setOrientation(LinearLayout.VERTICAL);
        foot.setGravity(Gravity.CENTER_HORIZONTAL);
        waiting = new LinearLayout(c);
        waiting.setOrientation(LinearLayout.VERTICAL);
        foot.addView(waiting, new LinearLayout.LayoutParams(-1, -2));
        hint = text(c, c.getString(R.string.swipe_up), 14, 0x99FFFFFF, 500);
        hint.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams h = new LinearLayout.LayoutParams(-1, -2);
        h.topMargin = dp(c, 26);
        foot.addView(hint, h);
        int low = windows.getMaximumWindowMetrics().getWindowInsets().getInsetsIgnoringVisibility(WindowInsets.Type.navigationBars()).bottom;
        foot.setPadding(dp(c, 40), 0, dp(c, 40), dp(c, 34) + low);
        addView(foot, new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM));

        // For a screen reader, and for anyone who taps instead of swiping.
        setContentDescription(c.getString(R.string.unlock));
        setOnClickListener(v -> unlock());
        setOnTouchListener(new Swipe());
    }

    static boolean wanted(Context c) { return Settings.Secure.getInt(c.getContentResolver(), "dumbify_lock_screen", 1) == 1; }

    /** Over the lock, if there is one and nothing is ringing. While the screen is dark this is never seen to arrive. */
    void cover() {
        if (up && !leaving || !wanted(shade) || WaitingService.calling() || WaitingService.anythingRinging() || !shade.getSystemService(KeyguardManager.class).isKeyguardLocked()) return;
        remove();                                       // still on its way out from before
        up = true;
        leaving = false;
        since = android.os.SystemClock.uptimeMillis();
        Wall wall = Wall.of(shade, windows.getMaximumWindowMetrics().getBounds().width(), windows.getMaximumWindowMetrics().getBounds().height());
        wallpaper.setShader(wall == null ? null : wall.clear);
        wallpaper.setColor(Accent.deep(0xFF));
        clock.behind(null, null);
        move();
        setAlpha(1);
        showTime();
        showWaiting();
        try {
            windows.addView(this, at);
        } catch (WindowManager.BadTokenException e) {                   // Android has just let go of this service, and will start it again
            up = false;
            rest();
            return;
        }
        arrive();
    }

    /** The wallpaper the owner chose may be one that moves. Until its first picture is there, the one that stands still is. */
    private void move() {
        String s = Settings.Secure.getString(shade.getContentResolver(), "dumbify_wall");
        Moving.Scene want = Moving.find(s);
        if (want == null) { rest(); moving = null; scene = ""; return; }
        if (moving == null || !scene.equals(s)) { rest(); scene = s; moving = new Moving(shade, want, this::next); }
        awake(shade.getSystemService(android.os.PowerManager.class).isInteractive());
    }

    private boolean runs;
    private void rest() { if (moving != null && runs) moving.stop(); runs = false; }

    /** Only while the screen is on. */
    void awake(boolean on) {
        if (moving == null || on == runs) return;
        if (!on) rest(); else if (up) { runs = true; moving.start(); }
    }

    private void next() {
        if (!up || moving == null || moving.clear() == null) return;
        android.graphics.Rect all = windows.getMaximumWindowMetrics().getBounds();
        Shader a = placed(moving.clear(), all), b = placed(moving.hazy(), all);
        wallpaper.setShader(a);
        clock.behind(a, b);
        invalidate();
    }

    /** Exactly where the still one lies: without its margin, filling the screen from the left. */
    private static Shader placed(android.graphics.Bitmap p, android.graphics.Rect all) {
        BitmapShader s = new BitmapShader(p, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
        s.setFilterMode(BitmapShader.FILTER_MODE_LINEAR);
        int m = Moving.MARGIN;
        float by = Math.max(all.width() / (float) (Moving.WIDE - 2 * m), all.height() / (float) (Moving.HIGH - 2 * m));
        Matrix to = new Matrix();
        to.setScale(Moving.WIDE / (float) p.getWidth(), Moving.HIGH / (float) p.getHeight());
        to.postTranslate(-m, -m);
        to.postScale(by, by);
        s.setLocalMatrix(to);
        return s;
    }

    boolean covering() { return up; }

    /** For a moment after the lock comes back, the app underneath it reports itself too. That isn't something over the lock. */
    boolean settled() { return up && android.os.SystemClock.uptimeMillis() - since > 900; }

    /** Out of the way, with a quick fade. */
    void clear() {
        if (!up) return;
        leaving = true;
        rings.still();
        animate().alpha(0).setStartDelay(0).setDuration(200).setInterpolator(Parts.EASE).withEndAction(this::remove);
    }

    void remove() {
        if (!up) return;
        up = false;
        rest();
        animate().setListener(null).withEndAction(null).cancel();
        windows.removeViewImmediate(this);
    }

    /** The time grows out of the middle while rings spread from it, then everything rests. */
    void arrive() {
        if (!up) return;
        awake(shade.getSystemService(android.os.PowerManager.class).isInteractive());
        showTime();
        page.setTranslationY(-dp(shade, 34));
        page.setAlpha(0);
        page.setScaleX(.9f);
        page.setScaleY(.9f);
        page.animate().alpha(1).scaleX(1).scaleY(1).setStartDelay(0).setDuration(620).setInterpolator(Parts.EASE);
        foot.setTranslationY(dp(shade, 18));
        foot.setAlpha(0);
        foot.animate().alpha(1).translationY(0).setStartDelay(380).setDuration(520).setInterpolator(Parts.EASE);
        rings.spread();
    }

    void showTime() {
        clock.show(DateFormat.format(DateFormat.is24HourFormat(shade) ? "H:mm" : "h:mm", new Date()).toString());
        date.setText(DateFormat.format(DateFormat.getBestDateTimePattern(Locale.getDefault(), "EEEEdMMMM"), new Date()));
    }

    /** At most three, one quiet line each: who, never what. */
    void showWaiting() {
        boolean names = Settings.Secure.getInt(shade.getContentResolver(), "dumbify_lock_names", 1) == 1;
        List<android.service.notification.StatusBarNotification> all = names ? WaitingService.now() : List.of();
        waiting.removeAllViews();
        for (int i = 0; i < Math.min(3, all.size()); i++) {
            CharSequence who = i == 2 && all.size() > 3 ? shade.getString(R.string.more, all.size() - 2) : new Words(shade, all.get(i)).title;
            TextView t = text(shade, who, 15, 0xCCFFFFFF, 500);
            t.setGravity(Gravity.CENTER);
            t.setSingleLine();
            t.setEllipsize(android.text.TextUtils.TruncateAt.END);
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, -2);
            p.topMargin = dp(shade, 8);
            waiting.addView(t, p);
        }
    }

    private void unlock() {
        if (leaving) return;
        leaving = true;
        rings.still();
        shade.startActivity(new Intent(shade, UnlockActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_NO_ANIMATION));
        page.animate().alpha(0).translationY(-dp(shade, 150)).setStartDelay(0).setDuration(240).setInterpolator(Parts.EASE);
        foot.animate().alpha(0).setStartDelay(0).setDuration(160);
        animate().alpha(0).setStartDelay(90).setDuration(230).withEndAction(this::remove);
    }

    private void settle() {
        page.animate().alpha(1).translationY(-dp(shade, 34)).setStartDelay(0).setDuration(420).setInterpolator(Parts.EASE);
    }

    @Override protected void onDraw(Canvas c) {
        c.drawPaint(wallpaper);
        c.drawColor(Accent.deep(0x52));                        // dims the wallpaper a little, so the clock carries the screen
    }

    /** The clock follows the finger up. Far or fast enough, and Android is asked to unlock. */
    private final class Swipe implements View.OnTouchListener {
        private float from;
        private VelocityTracker speed;

        @Override public boolean onTouch(View v, MotionEvent e) {
            if (e.getActionMasked() == MotionEvent.ACTION_DOWN) {
                from = e.getRawY();
                speed = VelocityTracker.obtain();
                rings.drop(e.getX(), e.getY());
                if (moving != null) moving.stir();
            }
            if (speed == null) return false;
            speed.addMovement(e);
            float up = Math.max(0, from - e.getRawY()), far = v.getHeight() * .16f;
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_MOVE -> {
                    page.setTranslationY(-dp(shade, 34) - up * .45f);
                    page.setAlpha(1 - Math.min(up / (far * 2.4f), .85f));
                }
                case MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    speed.computeCurrentVelocity(1000);
                    boolean go = e.getActionMasked() == MotionEvent.ACTION_UP && (up > far || speed.getYVelocity() < -dp(shade, 900) && up > dp(shade, 24));
                    speed.recycle();
                    speed = null;
                    if (go) unlock(); else settle();
                }
                default -> {}
            }
            return true;
        }
    }
}
