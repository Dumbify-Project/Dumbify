package org.dumbify.clock;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.icu.text.MeasureFormat;
import android.icu.util.Measure;
import android.icu.util.MeasureUnit;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.Settings;
import android.text.format.DateFormat;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * Everything the clock remembers, and when it has to wake the phone. Used from the main thread only.
 *
 * Saved where Android can read it before the first unlock. Timers count in time since the phone started, so changing the clock
 * doesn't bend them. The time of day they end is kept too, for finding them again after a restart.
 */
final class Clock {
    static final long MINUTE = 60_000, SNOOZE = 10 * MINUTE;
    /** Later than this and it no longer rings. It says it was missed instead. */
    static final long LATE = 10 * MINUTE;

    static final class Alarm {
        int id, hour, minute, days;                 // days: Monday is 1, Tuesday 2, Wednesday 4. None: once
        boolean on;
        String label = "";
        long next, snooze;                          // when it rings next, and the end of a snooze. 0: none
    }

    static final class Timer {
        int id;
        String label = "";
        long length, end, left;                     // end: since the phone started. While paused end is 0 and left says what is left
        long left() { return end == 0 ? left : Math.max(0, end - SystemClock.elapsedRealtime()); }
    }

    private static Clock self;
    final List<Alarm> alarms = new ArrayList<>();
    final List<Timer> timers = new ArrayList<>();
    long watchFrom, watchKept;                      // running since, and what was counted before that
    long lastLength = 5 * MINUTE;
    /** The screen, while it shows. */
    Runnable watcher;

    private final Context app;
    private final SharedPreferences store;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Runnable due = this::look;
    private int ids;
    private long powerOn;                           // what the phone was last asked to switch itself on for

    static Clock of(Context c) {
        if (self == null) self = new Clock(c.getApplicationContext());
        return self;
    }

    private Clock(Context app) {
        this.app = app;
        store = app.createDeviceProtectedStorageContext().getSharedPreferences("clock", Context.MODE_PRIVATE);
        try {
            read(new JSONObject(store.getString("all", "{}")));
        } catch (JSONException e) {
            android.util.Log.e("DumbifyClock", "can't read what was saved", e);
        }
    }

    private void read(JSONObject o) throws JSONException {
        boolean same = o.optInt("boot", -1) == boot();
        long now = System.currentTimeMillis(), up = SystemClock.elapsedRealtime();
        ids = o.optInt("ids");
        lastLength = o.optLong("lastLength", lastLength);
        powerOn = o.optLong("powerOn");
        watchKept = o.optLong("watchKept");
        if (o.optLong("watchWall") > 0) watchFrom = same ? o.getLong("watchFrom") : up - Math.max(0, now - o.getLong("watchWall"));
        JSONArray a = o.optJSONArray("alarms"), t = o.optJSONArray("timers");
        for (int i = 0; a != null && i < a.length(); i++) {
            JSONObject x = a.getJSONObject(i);
            Alarm n = new Alarm();
            n.id = x.getInt("id"); n.hour = x.getInt("hour"); n.minute = x.getInt("minute"); n.days = x.getInt("days");
            n.on = x.getBoolean("on"); n.label = x.optString("label"); n.next = x.getLong("next"); n.snooze = x.getLong("snooze");
            alarms.add(n);
        }
        for (int i = 0; t != null && i < t.length(); i++) {
            JSONObject x = t.getJSONObject(i);
            Timer n = new Timer();
            n.id = x.getInt("id"); n.label = x.optString("label"); n.length = x.getLong("length"); n.left = x.getLong("left");
            if (x.getLong("wall") > 0) n.end = same ? x.getLong("end") : Math.max(1, up + x.getLong("wall") - now);
            timers.add(n);
        }
    }

    private int boot() { return Settings.Global.getInt(app.getContentResolver(), Settings.Global.BOOT_COUNT, 0); }

    private void save() {
        long shift = System.currentTimeMillis() - SystemClock.elapsedRealtime();
        try {
            JSONArray a = new JSONArray(), t = new JSONArray();
            for (Alarm x : alarms) a.put(new JSONObject().put("id", x.id).put("hour", x.hour).put("minute", x.minute).put("days", x.days)
                    .put("on", x.on).put("label", x.label).put("next", x.next).put("snooze", x.snooze));
            for (Timer x : timers) t.put(new JSONObject().put("id", x.id).put("label", x.label).put("length", x.length).put("left", x.left)
                    .put("end", x.end).put("wall", x.end == 0 ? 0 : x.end + shift));
            // commit, not apply: an alarm must be on disk before anyone puts the phone down
            store.edit().putString("all", new JSONObject().put("boot", boot()).put("ids", ids).put("lastLength", lastLength).put("powerOn", powerOn)
                    .put("watchKept", watchKept).put("watchFrom", watchFrom).put("watchWall", watchFrom == 0 ? 0 : watchFrom + shift)
                    .put("alarms", a).put("timers", t).toString()).commit();
        } catch (JSONException e) {
            throw new IllegalStateException(e);     // only for numbers JSON can't write, and there are none
        }
    }

    // ---- When

    /** The next time this alarm is due after now. Days and clock changes are Android's calendar's business, not arithmetic. */
    static long next(Alarm a, long now, ZoneId zone) {
        ZonedDateTime from = Instant.ofEpochMilli(now).atZone(zone);
        for (int d = 0; d <= 8; d++) {
            LocalDate day = from.toLocalDate().plusDays(d);
            ZonedDateTime t = day.atTime(a.hour, a.minute).atZone(zone);
            if (t.toInstant().toEpochMilli() > now && (a.days == 0 || (a.days >> day.getDayOfWeek().getValue() - 1 & 1) == 1)) return t.toInstant().toEpochMilli();
        }
        throw new IllegalStateException("no day fits " + a.days);
    }

    /** What rings first, or 0. */
    long soonest() {
        long first = Long.MAX_VALUE;
        for (Alarm a : alarms) {
            if (a.snooze > 0) first = Math.min(first, a.snooze);
            if (a.on) first = Math.min(first, a.next);
        }
        return first == Long.MAX_VALUE ? 0 : first;
    }

    /** Rings whatever is due. */
    void look() {
        long now = System.currentTimeMillis(), up = SystemClock.elapsedRealtime();
        List<Ring.What> due = new ArrayList<>();
        for (Alarm a : alarms) {
            long at = a.snooze > 0 && a.snooze <= now ? a.snooze : a.on && a.next <= now ? a.next : 0;
            if (at == 0) continue;
            a.snooze = 0;
            if (a.on && a.next <= now) {
                if (a.days == 0) a.on = false;
                else a.next = next(a, now, ZoneId.systemDefault());
            }
            due.add(new Ring.What(true, a.id, a.label, at, 0));
        }
        for (Timer t : List.copyOf(timers)) if (t.end > 0 && t.end <= up) {
            timers.remove(t);
            due.add(new Ring.What(false, t.id, t.label, now - (up - t.end), t.length));
        }
        changed();                                  // saved first: a repeating alarm must be set again whatever happens next
        for (Ring.What w : due) if (now - w.at() < LATE) Ring.start(app, w); else Notes.missed(app, w);
    }

    /** The clock or the time zone was changed. What was just about to ring still rings. */
    void moved() {
        look();
        for (Alarm a : alarms) if (a.on) a.next = next(a, System.currentTimeMillis(), ZoneId.systemDefault());
        changed();
    }

    /** Saves, sets the wake-ups and tells everyone who shows any of it. */
    void changed() {
        long soon = soonest(), first = Long.MAX_VALUE;
        AlarmManager m = app.getSystemService(AlarmManager.class);
        PendingIntent alarm = Wake.ask(app, Wake.DUE, 0), timer = Wake.ask(app, Wake.DUE, 1);
        if (soon == 0) m.cancel(alarm);
        else m.setAlarmClock(new AlarmManager.AlarmClockInfo(soon, MainActivity.open(app, 0)), alarm);
        for (Timer t : timers) if (t.end > 0) first = Math.min(first, t.end);
        if (first == Long.MAX_VALUE) m.cancel(timer);
        else m.setExactAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, first, timer);
        // Android wakes nobody sooner than five seconds after being asked. This close, the clock counts by itself as well.
        long left = Math.min(soon == 0 ? Long.MAX_VALUE : soon - System.currentTimeMillis(), first == Long.MAX_VALUE ? first : first - SystemClock.elapsedRealtime());
        main.removeCallbacks(due);
        if (left < 6000) main.postDelayed(due, Math.max(0, left));
        powerOn(soon);
        save();
        Notes.update(app, this);
        if (watcher != null) watcher.run();
    }

    /** Qualcomm's phones can switch themselves on for an alarm. On others nobody is listening. */
    private void powerOn(long at) {
        if (at == powerOn) return;
        String to = "com.qualcomm.qti.poweroffalarm", what = "org.codeaurora.poweroffalarm.action.";
        if (powerOn > 0) app.sendBroadcast(new Intent(what + "CANCEL_ALARM").addFlags(Intent.FLAG_RECEIVER_FOREGROUND).setPackage(to).putExtra("time", powerOn));
        if (at > 0) app.sendBroadcast(new Intent(what + "SET_ALARM").addFlags(Intent.FLAG_RECEIVER_FOREGROUND).setPackage(to).putExtra("time", at));
        powerOn = at;
    }

    // ---- What people do with it

    Alarm add(int hour, int minute, int days, String label) {
        Alarm a = null;
        for (Alarm x : alarms) if (x.hour == hour && x.minute == minute && x.days == days && x.label.equals(label)) a = x;
        if (a == null) {
            a = new Alarm();
            a.id = ++ids;
            a.hour = hour; a.minute = minute; a.days = days; a.label = label;
            alarms.add(a);
        }
        set(a, true);
        return a;
    }

    void set(Alarm a, boolean on) {
        a.on = on;
        a.snooze = 0;
        if (on) a.next = next(a, System.currentTimeMillis(), ZoneId.systemDefault());
        changed();
    }

    void remove(Alarm a) {
        alarms.remove(a);
        changed();
    }

    Alarm alarm(int id) {
        for (Alarm a : alarms) if (a.id == id) return a;
        return null;
    }

    void snooze(int id) {
        Alarm a = alarm(id);
        if (a == null) return;
        a.snooze = System.currentTimeMillis() + SNOOZE;
        changed();
    }

    void start(long length, String label) {
        Timer t = new Timer();
        t.id = ++ids;
        t.label = label;
        t.length = length;
        t.end = SystemClock.elapsedRealtime() + length;
        timers.add(t);
        changed();
    }

    Timer timer(int id) {
        for (Timer t : timers) if (t.id == id) return t;
        return null;
    }

    void pause(Timer t) {
        if (t.end > 0) { t.left = t.left(); t.end = 0; }
        else t.end = SystemClock.elapsedRealtime() + t.left;
        changed();
    }

    void remove(Timer t) {
        timers.remove(t);
        changed();
    }

    long watch() { return watchKept + (watchFrom == 0 ? 0 : SystemClock.elapsedRealtime() - watchFrom); }

    void watchPause() {
        if (watchFrom > 0) { watchKept = watch(); watchFrom = 0; }
        else watchFrom = SystemClock.elapsedRealtime();
        changed();
    }

    void watchReset() {
        watchFrom = watchKept = 0;
        changed();
    }

    // ---- In words

    static String time(Context c, long at) { return DateFormat.getTimeFormat(c).format(new Date(at)); }

    /** 1:05:09, or 5:09. A countdown shows the second it is in, so it ends at 0:00 and not before. */
    static String digits(long ms, boolean down) {
        long s = (ms + (down ? 999 : 0)) / 1000;
        return s >= 3600 ? String.format(Locale.getDefault(), "%d:%02d:%02d", s / 3600, s / 60 % 60, s % 60) : String.format(Locale.getDefault(), "%d:%02d", s / 60, s % 60);
    }

    /** 7 hours, 20 minutes. */
    static String words(long ms) {
        long s = ms / 1000;
        List<Measure> m = new ArrayList<>();
        if (s >= 86400) m.add(new Measure(s / 86400, MeasureUnit.DAY));
        if (s / 3600 % 24 > 0) m.add(new Measure(s / 3600 % 24, MeasureUnit.HOUR));
        if (s / 60 % 60 > 0 && s < 86400) m.add(new Measure(s / 60 % 60, MeasureUnit.MINUTE));
        if (s % 60 > 0 && s < 3600 || m.isEmpty()) m.add(new Measure(s % 60, MeasureUnit.SECOND));
        return MeasureFormat.getInstance(Locale.getDefault(), MeasureFormat.FormatWidth.WIDE).formatMeasures(m.toArray(new Measure[0]));
    }
}
