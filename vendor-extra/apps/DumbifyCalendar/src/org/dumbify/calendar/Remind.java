package org.dumbify.calendar;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.ContentUris;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.database.Cursor;
import android.provider.CalendarContract.CalendarAlerts;
import android.service.notification.StatusBarNotification;

import org.dumbify.look.Accent;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.HashSet;
import java.util.Set;

/** Shows reminders when Android's calendar storage says they are due, and takes them down when the event is gone. */
public final class Remind extends BroadcastReceiver {
    private static final String CHANNEL = "reminders", READ = "read";

    @Override public void onReceive(Context c, Intent i) {
        PendingResult later = goAsync();
        new Thread(() -> {
            try {
                if (READ.equals(i.getAction())) state(c, i.getLongExtra("id", 0), CalendarAlerts.STATE_DISMISSED);
                else look(c, Intent.ACTION_BOOT_COMPLETED.equals(i.getAction()));
            } catch (SecurityException e) {
                android.util.Log.w("DumbifyCalendar", "not allowed to read the calendar", e);
            } finally {
                later.finish();
            }
        }).start();
    }

    private static void state(Context c, long id, int state) {
        ContentValues v = new ContentValues();
        v.put(CalendarAlerts.STATE, state);
        c.getContentResolver().update(ContentUris.withAppendedId(CalendarAlerts.CONTENT_URI, id), v, null, null);
    }

    /** @param again after a restart, what was showing is shown once more */
    private static synchronized void look(Context c, boolean again) {
        NotificationManager m = c.getSystemService(NotificationManager.class);
        Accent.load(c);
        m.createNotificationChannel(new NotificationChannel(CHANNEL, c.getString(R.string.reminders), NotificationManager.IMPORTANCE_HIGH));
        long now = System.currentTimeMillis();
        Set<Integer> live = new HashSet<>();
        String[] want = {CalendarAlerts._ID, CalendarAlerts.EVENT_ID, CalendarAlerts.TITLE, CalendarAlerts.EVENT_LOCATION, CalendarAlerts.ALL_DAY, CalendarAlerts.BEGIN, CalendarAlerts.END, CalendarAlerts.STATE};
        try (Cursor q = c.getContentResolver().query(CalendarAlerts.CONTENT_URI, want, CalendarAlerts.STATE + "!=" + CalendarAlerts.STATE_DISMISSED + " AND " + CalendarAlerts.ALARM_TIME + "<=" + (now + 1000), null, null)) {
            while (q != null && q.moveToNext()) {
                long id = q.getLong(0), begin = q.getLong(5), end = q.getLong(6);
                boolean allDay = q.getInt(4) == 1, fresh = q.getInt(7) == CalendarAlerts.STATE_SCHEDULED;
                ZonedDateTime at = Instant.ofEpochMilli(begin).atZone(allDay ? ZoneOffset.UTC : ZoneId.systemDefault());
                boolean over = allDay ? Instant.ofEpochMilli(end).atZone(ZoneOffset.UTC).toLocalDate().compareTo(LocalDate.now()) <= 0 : Math.max(end, begin + 900_000) < now;
                if (over) { if (fresh) state(c, id, CalendarAlerts.STATE_DISMISSED); continue; }        // the phone was off all through it
                live.add((int) id);
                if (!fresh && !again) continue;
                String near = Say.near(c, at.toLocalDate()), when = allDay ? near : at.toLocalDate().equals(LocalDate.now()) ? Say.time(c, at.toLocalTime()) : near + ", " + Say.time(c, at.toLocalTime());
                String title = q.isNull(2) || q.getString(2).isEmpty() ? c.getString(R.string.untitled) : q.getString(2), place = q.isNull(3) ? "" : q.getString(3);
                m.notify((int) id, new Notification.Builder(c, CHANNEL).setSmallIcon(R.drawable.ic_small).setColor(Accent.main()).setContentTitle(title)
                        .setContentText(place.isEmpty() ? when : when + ", " + place).setWhen(begin).setShowWhen(false).setAutoCancel(true)
                        // The launcher keeps ordinary notes for the digest. The owner asked for this one at this minute, so it counts as an alarm.
                        .setCategory(Notification.CATEGORY_ALARM)
                        .setContentIntent(PendingIntent.getActivity(c, (int) id, EventActivity.open(c, q.getLong(1), begin).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT))
                        .setDeleteIntent(PendingIntent.getBroadcast(c, (int) id, new Intent(READ, null, c, Remind.class).putExtra("id", id), PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT))
                        .build());
                if (fresh) state(c, id, CalendarAlerts.STATE_FIRED);
            }
        }
        for (StatusBarNotification n : m.getActiveNotifications()) if (!live.contains(n.getId())) m.cancel(n.getId());
    }
}
