package org.dumbify.clock;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.graphics.drawable.Icon;
import android.os.SystemClock;
import android.service.notification.StatusBarNotification;
import android.text.TextUtils;

import org.dumbify.look.Accent;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** What the clock says outside its own screens. Dumbify's panel shows these with live time and buttons. */
final class Notes {
    static final int RINGING = 1;
    private static final String RING = "ring", RUN = "run", MISSED = "missed";

    private static NotificationManager manager(Context c) {
        NotificationManager m = c.getSystemService(NotificationManager.class);
        NotificationChannel ring = new NotificationChannel(RING, c.getString(R.string.channel_ring), NotificationManager.IMPORTANCE_HIGH);
        ring.setSound(null, null);                  // Ring makes the sound
        ring.setBypassDnd(true);
        ring.setLockscreenVisibility(Notification.VISIBILITY_PUBLIC);
        NotificationChannel run = new NotificationChannel(RUN, c.getString(R.string.channel_run), NotificationManager.IMPORTANCE_LOW);
        run.setShowBadge(false);
        m.createNotificationChannels(List.of(ring, run, new NotificationChannel(MISSED, c.getString(R.string.channel_missed), NotificationManager.IMPORTANCE_DEFAULT)));
        return m;
    }

    private static Notification.Builder make(Context c, String channel, CharSequence title, CharSequence text, int page) {
        Accent.load(c);
        return new Notification.Builder(c, channel).setSmallIcon(R.drawable.ic_small).setContentTitle(title).setContentText(text)
                .setContentIntent(MainActivity.open(c, page)).setOnlyAlertOnce(true).setColor(Accent.main());
    }

    private static Notification.Action button(Context c, int name, String what, int id) {
        return new Notification.Action.Builder((Icon) null, c.getString(name), Wake.ask(c, what, id)).build();
    }

    static String name(Context c, Ring.What w) {
        return !TextUtils.isEmpty(w.label()) ? w.label() : c.getString(w.alarm() ? R.string.alarm : R.string.timer);
    }

    static Notification ringing(Context c, Ring.What w) {
        PendingIntent full = PendingIntent.getActivity(c, 0, new Intent(c, RingActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_NO_USER_ACTION),
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        Notification.Builder b = make(c, RING, name(c, w), w.alarm() ? Clock.time(c, w.at()) : c.getString(R.string.time_up, Clock.words(w.length())), 0)
                .setCategory(Notification.CATEGORY_ALARM).setFullScreenIntent(full, true).setContentIntent(full).setOngoing(true)
                .setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE);
        b.addAction(w.alarm() ? button(c, R.string.snooze_short, Wake.LATER, w.id()) : button(c, R.string.more_time, Wake.LATER, w.id()));
        return b.addAction(button(c, R.string.stop, Wake.STOP, w.id())).build();
    }

    static void missed(Context c, Ring.What w) {
        manager(c).notify(MISSED, w.id(), make(c, MISSED, c.getString(w.alarm() ? R.string.missed : R.string.missed_timer),
                TextUtils.isEmpty(w.label()) ? Clock.time(c, w.at()) : Clock.time(c, w.at()) + ", " + w.label(), w.alarm() ? 0 : 1).setAutoCancel(true).build());
    }

    static void channels(Context c) { manager(c); }

    /** Running timers, the stopwatch and snoozed alarms: puts up what there is and takes down what is over. */
    static void update(Context c, Clock clock) {
        NotificationManager m = manager(c);
        long now = System.currentTimeMillis(), up = SystemClock.elapsedRealtime();
        Set<Integer> live = new HashSet<>();
        for (Clock.Timer t : clock.timers) {
            boolean runs = t.end > 0;
            Notification.Builder b = make(c, RUN, TextUtils.isEmpty(t.label) ? c.getString(R.string.timer) : t.label,
                    runs ? Clock.words(t.length) : c.getString(R.string.paused, Clock.digits(t.left(), true)), 1).setOngoing(true);
            if (runs) b.setWhen(now + t.end - up).setShowWhen(true).setUsesChronometer(true).setChronometerCountDown(true);
            m.notify(RUN, t.id, b.addAction(button(c, runs ? R.string.pause : R.string.resume, Wake.PAUSE, t.id)).addAction(button(c, R.string.cancel, Wake.CANCEL, t.id)).build());
            live.add(t.id);
        }
        for (Clock.Alarm a : clock.alarms) if (a.snooze > 0) {
            m.notify(RUN, a.id, make(c, RUN, TextUtils.isEmpty(a.label) ? c.getString(R.string.alarm) : a.label, c.getString(R.string.snoozed, Clock.time(c, a.snooze)), 0)
                    .setOngoing(true).addAction(button(c, R.string.stop, Wake.UNSNOOZE, a.id)).build());
            live.add(a.id);
        }
        if (clock.watch() > 0 || clock.watchFrom > 0) {
            boolean runs = clock.watchFrom > 0;
            Notification.Builder b = make(c, RUN, c.getString(R.string.stopwatch), runs ? null : c.getString(R.string.paused_at, Clock.digits(clock.watch(), false)), 2).setOngoing(true);
            if (runs) b.setWhen(now - clock.watch()).setShowWhen(true).setUsesChronometer(true);
            m.notify(RUN, 0, b.addAction(button(c, runs ? R.string.pause : R.string.resume, Wake.WATCH_PAUSE, 0)).addAction(button(c, R.string.reset, Wake.WATCH_RESET, 0)).build());
            live.add(0);                            // alarms and timers count from 1
        }
        for (StatusBarNotification n : m.getActiveNotifications()) if (RUN.equals(n.getTag()) && !live.contains(n.getId())) m.cancel(RUN, n.getId());
    }

    private Notes() {}
}
