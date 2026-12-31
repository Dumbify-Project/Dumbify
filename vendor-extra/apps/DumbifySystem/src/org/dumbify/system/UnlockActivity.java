package org.dumbify.system;

import android.app.Activity;
import android.app.KeyguardManager;
import android.os.Bundle;

/** Nothing to see: only an activity may ask Android to unlock. It asks, and goes. */
public final class UnlockActivity extends Activity {
    private boolean asked;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        setShowWhenLocked(true);
    }

    /** Asked any earlier, before this window has the focus, Android says "cancelled" at once. */
    @Override public void onWindowFocusChanged(boolean here) {
        super.onWindowFocusChanged(here);
        KeyguardManager lock = getSystemService(KeyguardManager.class);
        if (!here) return;
        if (asked || !lock.isKeyguardLocked()) { done(lock.isKeyguardLocked()); return; }      // the PIN pad was closed again
        asked = true;
        lock.requestDismissKeyguard(this, new KeyguardManager.KeyguardDismissCallback() {
            @Override public void onDismissSucceeded() { done(false); }
            @Override public void onDismissCancelled() { done(true); }
            @Override public void onDismissError() { done(true); }
        });
    }

    private void done(boolean stillLocked) {
        if (isFinishing()) return;
        finishAndRemoveTask();
        if (stillLocked) Shade.lockAgain();
    }
}
