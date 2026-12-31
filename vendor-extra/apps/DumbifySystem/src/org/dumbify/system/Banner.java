package org.dumbify.system;

import static org.dumbify.look.Parts.dp;

import android.content.Context;
import android.service.notification.StatusBarNotification;
import android.view.MotionEvent;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.LinearLayout;

import org.dumbify.look.Accent;
import org.dumbify.look.Parts;

/** One banner at a time. It slips down from the bar, waits five seconds and goes back. Flick it up to send it away sooner.
 * A ringing call or alarm stays until it is answered, declined or stops. */
final class Banner extends FrameLayout {
    private final WindowManager windows;
    private final WindowManager.LayoutParams at;
    private final Runnable timeout = this::leave;
    private float from;
    private boolean lifting, up, ringing;
    private StatusBarNotification shown;
    private String key = "";

    Banner(Context c, WindowManager windows) {
        super(c);
        this.windows = windows;
        at = Shade.layer(WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL, ViewGroup.LayoutParams.WRAP_CONTENT);
        setPadding(dp(c, 12), dp(c, 34), dp(c, 12), dp(c, 12));
        setClipToPadding(false);
    }

    /** Something is ringing, so nothing else may take its place. */
    boolean busy() { return up && ringing; }

    /**
     * Shows something newer from the same app. Texts that were held come back all at once, and in any order. An old one must not
     * slip under a finger that is about to answer the newest.
     */
    boolean newer(StatusBarNotification n) {
        return up && shown != null && !key.equals(n.getKey()) && shown.getPackageName().equals(n.getPackageName()) && WaitingService.said(shown) > WaitingService.said(n);
    }

    /** The notification went away: the caller hung up, or it was read elsewhere. */
    void gone(String which) {
        if (up && key.equals(which)) leave();
    }

    void show(StatusBarNotification n) {
        if (up && ringing && key.equals(n.getKey())) return;                   // the phone app updates its call every second
        key = n.getKey();
        shown = n;
        ringing = WaitingService.ringing(n);
        removeCallbacks(timeout);
        removeAllViews();
        LinearLayout glass = Parts.glass(getContext());
        glass.addView(new NoticeRow(getContext(), n, this::leave, this::leave, (row, a) -> Shade.reply(row.key())));
        addView(glass);
        animate().cancel();
        if (!up) {
            up = true;
            setTranslationY(-dp(getContext(), 130));
            setAlpha(0);
            windows.addView(this, at);
        }
        animate().translationY(0).alpha(1).setDuration(460).setInterpolator(Parts.EASE).withEndAction(null);
        if (!ringing) postDelayed(timeout, 5000);
    }

    void leave() {
        removeCallbacks(timeout);
        if (!up) return;
        ringing = false;
        animate().translationY(-dp(getContext(), 130)).alpha(0).setDuration(260).setInterpolator(Parts.EASE).withEndAction(() -> { if (up) { up = false; windows.removeView(this); } });
    }

    @Override public boolean onInterceptTouchEvent(MotionEvent e) {
        if (e.getActionMasked() == MotionEvent.ACTION_DOWN) { from = e.getRawY(); lifting = false; }
        if (e.getActionMasked() == MotionEvent.ACTION_MOVE && from - e.getRawY() > dp(getContext(), 8)) lifting = true;
        return lifting;
    }

    @Override public boolean onTouchEvent(MotionEvent e) {
        if (!lifting) return false;
        float up = Math.min(e.getRawY() - from, 0);
        if (e.getActionMasked() == MotionEvent.ACTION_MOVE) setTranslationY(up);
        else if (up < -dp(getContext(), 26)) leave();
        else animate().translationY(0).setDuration(260).setInterpolator(Parts.EASE);
        return true;
    }
}
