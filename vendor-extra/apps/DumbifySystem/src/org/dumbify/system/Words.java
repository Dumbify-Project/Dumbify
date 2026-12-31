package org.dumbify.system;

import android.app.Notification;
import android.content.Context;
import android.content.pm.PackageManager;
import android.os.Bundle;
import android.os.SystemClock;
import android.service.notification.StatusBarNotification;
import android.text.TextUtils;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Chronometer;
import android.widget.FrameLayout;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

/** What a notification says, in our own words and shape. Some apps, clocks above all, draw their own layout instead of saying it. */
final class Words {
    final CharSequence title, body;
    /** A running clock, if it has one: when it started or ends, in elapsedRealtime. */
    final long base;
    final boolean ticking, down;

    Words(Context c, StatusBarNotification n) {
        Notification it = n.getNotification();
        CharSequence t = it.extras.getCharSequence(Notification.EXTRA_TITLE), b = it.extras.getCharSequence(Notification.EXTRA_TEXT);
        boolean runs = it.extras.getBoolean(Notification.EXTRA_SHOW_CHRONOMETER), falls = it.extras.getBoolean(Notification.EXTRA_CHRONOMETER_COUNT_DOWN);
        long at = SystemClock.elapsedRealtime() + it.when - System.currentTimeMillis();
        // Android 17's clocks and counters send their numbers as data: "Timer", ends at such a time.
        List<Bundle> metrics = it.extras.getParcelableArrayList("android.metrics", Bundle.class);
        if (TextUtils.isEmpty(b) && metrics != null && !metrics.isEmpty()) {
            t = metrics.get(0).getCharSequence("label");
            Bundle v = metrics.get(0).getBundle("value");
            if (v != null && v.containsKey("zeroTime")) {
                runs = true;
                falls = v.getBoolean("countDown");
                at = SystemClock.elapsedRealtime() + v.getLong("zeroTime") - System.currentTimeMillis();
            } else if (v != null && v.containsKey("zeroElapsedRealtime")) {
                runs = true;
                falls = v.getBoolean("countDown");
                at = v.getLong("zeroElapsedRealtime");
            } else if (v != null && v.containsKey("pausedDuration")) {
                b = c.getString(R.string.paused, android.text.format.DateUtils.formatElapsedTime(Math.abs(v.getLong("pausedDuration")) / 1000));
            }
        } else if (TextUtils.isEmpty(b) && own(it) != null) {
            List<CharSequence> said = new ArrayList<>();
            try {
                Chronometer clock = read(own(it).apply(c.createPackageContext(n.getPackageName(), 0), new FrameLayout(c)), said);
                if (clock != null) { runs = true; falls = clock.isCountDown(); at = clock.getBase(); }
            } catch (PackageManager.NameNotFoundException | RuntimeException e) {
                said.clear();                           // its layout can't be drawn here: the app's name will have to do
            }
            if (!said.isEmpty()) t = said.get(0);
            if (said.size() > 1) b = said.get(1);
        }
        if (TextUtils.isEmpty(t)) {
            android.content.pm.ApplicationInfo app = it.extras.getParcelable("android.appInfo", android.content.pm.ApplicationInfo.class);
            t = app == null ? n.getPackageName() : c.getPackageManager().getApplicationLabel(app);
        }
        title = t;
        body = b;
        ticking = runs;
        down = falls;
        base = at;
    }

    @SuppressWarnings("deprecation")                    // still how apps hand over their own layout
    private static android.widget.RemoteViews own(Notification n) {
        return n.contentView != null ? n.contentView : n.bigContentView != null ? n.bigContentView : n.headsUpContentView;
    }

    private static Chronometer read(View v, List<CharSequence> said) {
        if (v.getVisibility() != View.VISIBLE) return null;
        if (v instanceof Chronometer clock) return clock;
        if (v instanceof TextView t) { if (!TextUtils.isEmpty(t.getText())) said.add(t.getText().toString()); return null; }
        Chronometer found = null;
        if (v instanceof ViewGroup g) for (int i = 0; i < g.getChildCount(); i++) { Chronometer x = read(g.getChildAt(i), said); if (x != null) found = x; }
        return found;
    }
}
