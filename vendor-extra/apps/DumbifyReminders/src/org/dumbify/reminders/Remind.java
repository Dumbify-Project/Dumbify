package org.dumbify.reminders;

import android.app.AlarmManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.graphics.drawable.Icon;
import android.net.Uri;
import android.service.notification.StatusBarNotification;

import org.dumbify.look.Accent;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Says what is due, to the minute, and sets the clock for whatever comes next. */
public final class Remind extends BroadcastReceiver {
    static final String DONE = "done", HOUR = "hour", TOMORROW = "tomorrow", AWAY = "away";
    private static final String CHANNEL = "reminders", DUE = "due";

    @Override public void onReceive(Context c, Intent i) {
        long id = i.getLongExtra("id", 0);
        Book.Item it = Book.find(c, id);
        switch (String.valueOf(i.getAction())) {
            case DONE -> Book.done(c, id);
            case HOUR -> { if (it != null) Book.put(c, it.later(System.currentTimeMillis() + 3_600_000)); }
            case TOMORROW -> { if (it != null) Book.put(c, it.later(tomorrow(it))); }
            case AWAY -> { if (it != null) Book.told(c, List.of(it.later() != 0 ? it : it.said(false))); }                // slid aside: it stays in the list, late
            case Intent.ACTION_BOOT_COMPLETED -> look(c, true);
            default -> look(c, false);
        }
    }

    /** At its own time of day. */
    static long tomorrow(Book.Item i) { return LocalDate.now().plusDays(1).atTime(i.time() == null ? Book.MORNING : i.time()).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli(); }

    private static PendingIntent ask(Context c, String what, long id) {
        // The address only makes each of them another one for Android.
        return PendingIntent.getBroadcast(c, 0, new Intent(what, Uri.parse("reminder:" + id), c, Remind.class).putExtra("id", id).addFlags(Intent.FLAG_RECEIVER_FOREGROUND), PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
    }

    /** @param again after a restart, what was up is put up once more */
    static void look(Context c, boolean again) {
        NotificationManager m = c.getSystemService(NotificationManager.class);
        NotificationChannel ch = new NotificationChannel(CHANNEL, c.getString(R.string.reminders), NotificationManager.IMPORTANCE_HIGH);
        m.createNotificationChannel(ch);
        long now = System.currentTimeMillis(), next = Long.MAX_VALUE;
        List<Book.Item> told = new ArrayList<>();
        Set<String> up = new HashSet<>();
        for (Book.Item i : Book.all(c)) {
            long at = i.rings();
            if (at != 0 && at > now + 500) next = Math.min(next, at);
            boolean due = at != 0 && at <= now + 500;
            if (due) told.add(i.said(true));
            if (due || i.shows() && i.done() == 0) up.add(String.valueOf(i.id()));
            if (due || again && i.shows() && i.done() == 0) m.notify(String.valueOf(i.id()), 1, notice(c, i));
        }
        for (StatusBarNotification n : m.getActiveNotifications()) if (n.getTag() != null && !up.contains(n.getTag())) m.cancel(n.getTag(), n.getId());
        AlarmManager a = c.getSystemService(AlarmManager.class);
        PendingIntent p = PendingIntent.getBroadcast(c, 0, new Intent(DUE, null, c, Remind.class).addFlags(Intent.FLAG_RECEIVER_FOREGROUND), PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        if (next == Long.MAX_VALUE) a.cancel(p); else a.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next, p);
        if (!told.isEmpty()) Book.told(c, told);
    }

    private static Notification notice(Context c, Book.Item i) {
        Accent.load(c);
        LocalDateTime due = i.due();
        String when = i.time() == null ? Say.near(c, i.day()) : i.day().equals(LocalDate.now()) ? Say.time(c, i.time()) : Say.near(c, i.day()) + ", " + Say.time(c, i.time());
        PendingIntent open = PendingIntent.getActivity(c, 0, new Intent(c, EditActivity.class).setData(Uri.parse("reminder:" + i.id())).putExtra(EditActivity.ID, i.id()).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        return new Notification.Builder(c, CHANNEL).setSmallIcon(R.drawable.ic_small).setColor(Accent.main()).setContentTitle(i.title()).setContentText(i.note().isEmpty() ? when : when + "  ·  " + i.note().replace('\n', ' '))
                .setWhen(due.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()).setShowWhen(false)
                // The launcher keeps ordinary notices for the digest. The owner asked for this one at this minute, so it counts as an alarm.
                .setCategory(Notification.CATEGORY_ALARM).setContentIntent(open).setDeleteIntent(ask(c, AWAY, i.id()))
                .addAction(button(c, R.string.done_it, DONE, i.id())).addAction(button(c, R.string.in_hour, HOUR, i.id())).addAction(button(c, R.string.tomorrow, TOMORROW, i.id())).build();
    }

    private static Notification.Action button(Context c, int name, String what, long id) { return new Notification.Action.Builder((Icon) null, c.getString(name), ask(c, what, id)).build(); }
}
