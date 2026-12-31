package org.dumbify.system;

import static org.dumbify.look.Parts.dp;

import android.accessibilityservice.AccessibilityService;
import android.app.KeyguardManager;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.PixelFormat;
import android.provider.Settings;
import android.service.notification.StatusBarNotification;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityEvent;

import org.dumbify.look.Accent;
import org.dumbify.look.Parts;

/**
 * Dumbify's own status bar, banners and lock screen, in place of Android's. Pulling the bar down opens the launcher's Controls page,
 * which also lists what is waiting, so there is one such page and not two.
 *
 * It is an accessibility service only because that is the layer Android allows above its own bar. Android tells it when another
 * window opens, so that it can get out of the way of a call or the camera. It can't read the screen: res/xml/shade.xml.
 */
public final class Shade extends AccessibilityService {
    static final String SETTING = "dumbify_shade";
    private static Shade self;

    private final android.os.Handler main = new android.os.Handler(android.os.Looper.getMainLooper());
    private WindowManager windows;
    private StatusLine line;
    private Banner banner;
    private View lookout;
    private LockScreen lock;
    private final java.util.Set<String> rang = new java.util.HashSet<>();

    @SuppressWarnings("deprecation")
    private final BroadcastReceiver system = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) {
            switch (i.getAction()) {
                case Intent.ACTION_BATTERY_CHANGED -> { if (line != null) line.look(); }
                case Intent.ACTION_USER_PRESENT -> lock.clear();
                case Intent.ACTION_SCREEN_ON -> lock.arrive();
                case Intent.ACTION_SCREEN_OFF -> {
                    lock.remove();
                    // Android locks a moment after the screen goes dark. Look twice: with a slow lock the first may be too early.
                    main.postDelayed(lock::cover, 250);
                    main.postDelayed(lock::cover, 900);
                }
                default -> {
                    if (line != null) line.look();
                    lock.showTime();
                }
            }
        }
    };

    /** The wallpaper or the owner's choice of colour changed. */
    private final android.app.WallpaperManager.OnColorsChangedListener wallpaper = (colours, which) -> { recolour(); Tint.android(this); };
    private final android.database.ContentObserver choice = new android.database.ContentObserver(main) {
        @Override public void onChange(boolean self) { main.removeCallbacks(recolour); main.postDelayed(recolour, 700); }       // after the page has flowed over
    };
    private final Runnable recolour = this::recolour;

    private void recolour() {
        Accent.load(this);
        lock.invalidate();
    }

    static boolean barWanted(Context c) { return Settings.Secure.getInt(c.getContentResolver(), SETTING, 1) == 1; }

    /** Both parts are on unless the owner turned them off in Settings. Android's own are back the moment they are off. */
    static void apply(Context c) {
        boolean ready = Settings.Secure.getInt(c.getContentResolver(), "user_setup_complete", 0) == 1, bar = ready && barWanted(c), on = bar || ready && LockScreen.wanted(c);
        String me = new ComponentName(c, Shade.class).flattenToString(), key = "enabled_accessibility_services";
        String now = Settings.Secure.getString(c.getContentResolver(), key);
        java.util.LinkedHashSet<String> all = new java.util.LinkedHashSet<>();
        if (now != null) for (String s : now.split(":")) if (!s.isEmpty() && !s.equals(me)) all.add(s);
        if (on) all.add(me);
        Settings.Secure.putString(c.getContentResolver(), key, String.join(":", all));
        Settings.Secure.putInt(c.getContentResolver(), "accessibility_enabled", all.isEmpty() ? 0 : 1);
        // Banners are ours while the bar is.
        Settings.Global.putInt(c.getContentResolver(), "heads_up_notifications_enabled", bar ? 0 : 1);
        if (!bar) Privileged.hideAndroidsBar(c, false);
        if (self == null || !on) return;
        if (bar && self.line == null) self.raise();
        if (!bar && self.line != null) self.lower();
    }

    /** Unlocking was cancelled. */
    static void lockAgain() {
        if (self != null) self.main.postDelayed(self.lock::cover, 150);
    }

    static void posted(StatusBarNotification n) {
        if (self == null) return;
        // What the launcher holds back is gone again within moments. Wait for that before showing anything.
        // A ringing call or alarm is never held, so it doesn't wait.
        if (WaitingService.ringing(n)) {
            self.rang.add(n.getKey());
            self.lock.clear();                          // Android shows it in full over its own lock
        }
        self.main.postDelayed(() -> { if (self != null && self.line != null) self.arrived(n); }, WaitingService.ringing(n) ? 0 : 450);
    }

    static void gone(StatusBarNotification n) {
        if (self == null) return;
        if (self.line != null) self.banner.gone(n.getKey());
        if (self.rang.remove(n.getKey())) self.main.postDelayed(self.lock::cover, 1200);       // still locked: back to the clock
    }

    /** The same call, no longer ringing. */
    static void answered(StatusBarNotification n) {
        if (self != null && self.line != null && self.banner.busy()) self.banner.gone(n.getKey());
    }

    static void changed() {
        if (self == null) return;
        if (self.lock.covering()) self.lock.showWaiting();
        if (self.line == null) return;
        self.line.look();
    }

    /** Opens Controls with the keyboard up, ready to answer this one. */
    static void reply(String key) { if (self != null) self.controls(key); }

    /** The launcher's page, over whatever is open. If the owner switched that app off, Android's own panel is let out again instead. */
    private void controls(String answer) {
        Intent i = new Intent("org.dumbify.action.CONTROLS").setPackage("org.dumbify.launcher").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_NO_ANIMATION);
        if (answer != null) i.putExtra("answer", answer);
        try {
            startActivity(i);
        } catch (android.content.ActivityNotFoundException | SecurityException e) {
            Privileged.hideAndroidsBar(this, false);
            main.postDelayed(() -> { performGlobalAction(GLOBAL_ACTION_NOTIFICATIONS); main.postDelayed(() -> { if (line != null) Privileged.hideAndroidsBar(this, true); }, 20_000); }, 200);
        }
    }

    @Override protected void onServiceConnected() {
        self = this;
        windows = getSystemService(WindowManager.class);
        lock = new LockScreen(this, windows);
        IntentFilter f = new IntentFilter(Intent.ACTION_TIME_TICK);
        for (String s : new String[] {Intent.ACTION_TIME_CHANGED, Intent.ACTION_TIMEZONE_CHANGED, Intent.ACTION_BATTERY_CHANGED,
                Intent.ACTION_SCREEN_OFF, Intent.ACTION_SCREEN_ON, Intent.ACTION_USER_PRESENT}) f.addAction(s);
        registerReceiver(system, f, RECEIVER_EXPORTED);
        Accent.load(this);
        getSystemService(android.app.WallpaperManager.class).addOnColorsChangedListener(wallpaper, main);
        getContentResolver().registerContentObserver(Settings.Secure.getUriFor(Accent.SETTING), false, choice);
        Tint.android(this);
        if (barWanted(this)) raise();
        lock.cover();                                   // the phone starts locked
    }

    /** Puts up the bar and the banners. */
    private void raise() {
        line = new StatusLine(this);
        line.setOnTouchListener(new Pull());
        windows.addView(line, layer(WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL, line.tall()));
        // Windows above Android's bar aren't told when an app hides it. This clear sliver sits below it, so it is.
        // It has to come from the app, not this service, whose windows all go above the bar.
        Context below = getApplicationContext().createWindowContext(getSystemService(android.hardware.display.DisplayManager.class).getDisplay(android.view.Display.DEFAULT_DISPLAY),
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY, null);
        lookout = new View(below) {
            @Override public android.view.WindowInsets onApplyWindowInsets(android.view.WindowInsets i) {
                line.show(i.isVisible(android.view.WindowInsets.Type.statusBars()));
                return i;
            }
        };
        WindowManager.LayoutParams sliver = new WindowManager.LayoutParams(1, WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE, PixelFormat.TRANSLUCENT);
        sliver.gravity = Gravity.TOP | Gravity.LEFT;
        sliver.setTitle("Dumbify lookout");
        try {
            below.getSystemService(WindowManager.class).addView(lookout, sliver);
        } catch (WindowManager.BadTokenException e) {   // not allowed to draw over apps: the bar just stays up
            lookout = null;
        }
        Privileged.drawOverApps(this);
        banner = new Banner(this, windows);
        Privileged.hideAndroidsBar(this, true);
    }

    /** Takes them down again, and gives Android's bar back. */
    private void lower() {
        Privileged.hideAndroidsBar(this, false);
        banner.leave();
        if (lookout != null) lookout.getContext().getSystemService(WindowManager.class).removeView(lookout);
        windows.removeView(line);
        line = null;
    }

    @Override public boolean onUnbind(Intent i) {
        self = null;
        main.removeCallbacksAndMessages(null);
        unregisterReceiver(system);
        getSystemService(android.app.WallpaperManager.class).removeOnColorsChangedListener(wallpaper);
        getContentResolver().unregisterContentObserver(choice);
        lock.remove();
        if (line != null) lower();
        return false;
    }

    @Override public void onConfigurationChanged(android.content.res.Configuration c) {
        super.onConfigurationChanged(c);
        if (line == null) return;
        WindowManager.LayoutParams p = (WindowManager.LayoutParams) line.getLayoutParams();
        p.height = line.tall();
        windows.updateViewLayout(line, p);
    }

    static WindowManager.LayoutParams layer(int flags, int height) {
        WindowManager.LayoutParams p = new WindowManager.LayoutParams(WindowManager.LayoutParams.MATCH_PARENT, height,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                flags | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS, PixelFormat.TRANSLUCENT);
        p.gravity = Gravity.TOP;
        p.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS;
        p.setFitInsetsTypes(0);
        p.setTitle("Dumbify");
        return p;
    }

    private void arrived(StatusBarNotification n) {
        boolean locked = getSystemService(KeyguardManager.class).isKeyguardLocked();
        if (locked || !WaitingService.interrupts(n)) return;
        if (!WaitingService.ringing(n) && banner.busy()) return;
        if (banner.newer(n)) return;
        banner.show(n);
    }

    /** Pull down from the bar. */
    private final class Pull implements View.OnTouchListener {
        private float from;
        private boolean done;

        @Override public boolean onTouch(View v, MotionEvent e) {
            // Nothing opens in front of the lock: the page shows who has written.
            if (e.getActionMasked() == MotionEvent.ACTION_DOWN) { from = e.getRawY(); done = getSystemService(KeyguardManager.class).isKeyguardLocked(); }
            else if (!done && e.getActionMasked() != MotionEvent.ACTION_UP && e.getRawY() - from > dp(Shade.this, 10)) {
                // Also when the touch is canceled: Android's recent apps watch every finger, and take a downward one for themselves early on.
                done = true;
                v.performHapticFeedback(android.view.HapticFeedbackConstants.GESTURE_START);
                controls(null);
            }
            return true;
        }
    }

    /** Another window opened. If it is over the lock (a call, an alarm, the camera), the clock must not cover it. */
    @Override public void onAccessibilityEvent(AccessibilityEvent e) {
        CharSequence who = e.getPackageName();
        if (lock.settled() && who != null && !who.toString().equals(getPackageName()) && !who.toString().equals("com.android.systemui")) lock.clear();
    }
    @Override public void onInterrupt() {}
}
