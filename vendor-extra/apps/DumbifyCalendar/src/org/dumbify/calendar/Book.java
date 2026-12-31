package org.dumbify.calendar;

import android.content.ContentProviderOperation;
import android.content.ContentResolver;
import android.content.ContentUris;
import android.content.ContentValues;
import android.content.Context;
import android.content.OperationApplicationException;
import android.database.Cursor;
import android.net.Uri;
import android.os.RemoteException;
import android.provider.CalendarContract;
import android.provider.CalendarContract.Calendars;
import android.provider.CalendarContract.Events;
import android.provider.CalendarContract.Instances;
import android.provider.CalendarContract.Reminders;

import java.time.DateTimeException;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/** Reads and writes Android's calendar storage. Never on the main thread. */
final class Book {
    /** One event on one day. A repeating event is many of these with the same id. */
    record Item(long id, String title, String place, boolean allDay, long begin, long end) {}

    record Cal(long id, String name) {}

    static final String[] RULES = {null, "DAILY", "WEEKLY", "MONTHLY", "YEARLY"};
    /** Minutes before. For events with a time, then for whole days, which count from midnight. */
    static final int[] BEFORE = {-1, 0, 10, 60, 1440}, BEFORE_DAY = {-1, 4 * 60, 15 * 60};
    /** Neither: whatever it had. */
    static final int OWN = -1;

    /** An event being looked at or changed. */
    static final class Draft {
        long id, calendar, begin;                       // id 0: new. begin: which one of a repeating event
        String title = "", place = "", notes = "";
        boolean allDay, writable = true, repeating;
        LocalDateTime start, end;                       // here. For whole days end is the last day itself
        int rule, reminder;                             // which of RULES and BEFORE, or OWN
        private String rrule, zone;                     // as they were
        private String account, name;                   // the calendar's own, needed to speak as whoever keeps it
        private boolean marked;
        private Draft was;

        boolean changed() {
            return was == null || !title.equals(was.title) || !place.equals(was.place) || !notes.equals(was.notes) || whenChanged() || reminder != was.reminder || calendar != was.calendar;
        }

        private boolean whenChanged() { return was == null || allDay != was.allDay || !start.equals(was.start) || !end.equals(was.end) || rule != was.rule; }

        /** A rule such as "every Tuesday and Thursday" can't be moved to another day by moving one of them. */
        boolean mayChangeAll() { return was == null || rule != OWN || start.toLocalDate().equals(was.start.toLocalDate()); }

        /** How often it repeats can only change for all of them. */
        boolean mustChangeAll() { return was != null && rule != was.rule; }

        /** Remembers how it is now, so that changes can be told apart. */
        Draft settled() {
            was = new Draft();
            was.title = title; was.place = place; was.notes = notes; was.allDay = allDay; was.start = start; was.end = end;
            was.rule = rule; was.reminder = reminder; was.calendar = calendar;
            return this;
        }
    }

    // ---- Reading

    /** Everything from one day to another, day by day. What lasts several days is on each of them. */
    static Map<LocalDate, List<Item>> between(Context c, LocalDate from, LocalDate to) {
        Map<LocalDate, List<Item>> days = new TreeMap<>();
        ZoneId here = ZoneId.systemDefault();
        // A day wider on each side: whole days are kept in another time zone.
        long a = from.minusDays(1).atStartOfDay(here).toInstant().toEpochMilli(), b = to.plusDays(2).atStartOfDay(here).toInstant().toEpochMilli();
        String[] want = {Instances.EVENT_ID, Instances.TITLE, Instances.EVENT_LOCATION, Instances.ALL_DAY, Instances.BEGIN, Instances.END};
        String only = Instances.VISIBLE + "=1 AND " + Instances.STATUS + " IS NOT " + Events.STATUS_CANCELED + " AND " + Instances.SELF_ATTENDEE_STATUS + " IS NOT " + CalendarContract.Attendees.ATTENDEE_STATUS_DECLINED;
        try (Cursor q = c.getContentResolver().query(Instances.CONTENT_URI.buildUpon().appendPath("" + a).appendPath("" + b).build(), want, only, null,
                Instances.ALL_DAY + " DESC, " + Instances.BEGIN + ", " + Instances.TITLE)) {
            while (q != null && q.moveToNext()) {
                Item i = new Item(q.getLong(0), text(q, 1), text(q, 2), q.getInt(3) == 1, q.getLong(4), q.getLong(5));
                LocalDate d = first(i), last = last(i);
                if (d.isBefore(from)) d = from;
                for (; !d.isAfter(last) && !d.isAfter(to); d = d.plusDays(1)) days.computeIfAbsent(d, k -> new ArrayList<>()).add(i);
            }
        }
        return days;
    }

    static LocalDate first(Item i) { return Instant.ofEpochMilli(i.begin).atZone(i.allDay ? ZoneOffset.UTC : ZoneId.systemDefault()).toLocalDate(); }

    /** The last day it touches. Ending at midnight doesn't touch the next. */
    static LocalDate last(Item i) { return Instant.ofEpochMilli(Math.max(i.begin, i.end - 1)).atZone(i.allDay ? ZoneOffset.UTC : ZoneId.systemDefault()).toLocalDate(); }

    private static String text(Cursor q, int at) { return q.isNull(at) ? "" : q.getString(at); }

    /** Calendars that events can be added to. */
    static List<Cal> calendars(Context c) {
        List<Cal> all = new ArrayList<>();
        try (Cursor q = c.getContentResolver().query(Calendars.CONTENT_URI, new String[] {Calendars._ID, Calendars.CALENDAR_DISPLAY_NAME},
                Calendars.VISIBLE + "=1 AND " + Calendars.CALENDAR_ACCESS_LEVEL + ">=" + Calendars.CAL_ACCESS_CONTRIBUTOR, null, Calendars.IS_PRIMARY + " DESC, " + Calendars._ID)) {
            while (q != null && q.moveToNext()) all.add(new Cal(q.getLong(0), text(q, 1)));
        }
        return all;
    }

    /** A calendar that stays on this phone, for when there is no other. */
    private static long own(Context c) {
        String name = "Dumbify";
        ContentValues v = new ContentValues();
        v.put(Calendars.ACCOUNT_NAME, name);
        v.put(Calendars.ACCOUNT_TYPE, CalendarContract.ACCOUNT_TYPE_LOCAL);
        v.put(Calendars.NAME, name);
        v.put(Calendars.CALENDAR_DISPLAY_NAME, c.getString(R.string.phone));
        v.put(Calendars.CALENDAR_COLOR, 0xFF2C94A6);
        v.put(Calendars.CALENDAR_ACCESS_LEVEL, Calendars.CAL_ACCESS_OWNER);
        v.put(Calendars.OWNER_ACCOUNT, name);
        v.put(Calendars.VISIBLE, 1);
        v.put(Calendars.SYNC_EVENTS, 1);
        Uri made = c.getContentResolver().insert(Calendars.CONTENT_URI.buildUpon().appendQueryParameter(CalendarContract.CALLER_IS_SYNCADAPTER, "true")
                .appendQueryParameter(Calendars.ACCOUNT_NAME, name).appendQueryParameter(Calendars.ACCOUNT_TYPE, CalendarContract.ACCOUNT_TYPE_LOCAL).build(), v);
        if (made == null) throw new IllegalStateException("no calendar");
        return ContentUris.parseId(made);
    }

    /** Null when it is gone. @param begin which one of a repeating event, or 0 for the next */
    static Draft open(Context c, long id, long begin) {
        ContentResolver r = c.getContentResolver();
        Draft d = new Draft();
        long length;
        String[] want = {Events.TITLE, Events.EVENT_LOCATION, Events.DESCRIPTION, Events.ALL_DAY, Events.DTSTART, Events.DTEND, Events.DURATION, Events.RRULE,
                Events.EVENT_TIMEZONE, Events.CALENDAR_ID, Events.CALENDAR_ACCESS_LEVEL, Events.RDATE, Events.ACCOUNT_TYPE, Events.ACCOUNT_NAME, Events._SYNC_ID};
        try (Cursor q = r.query(ContentUris.withAppendedId(Events.CONTENT_URI, id), want, Events.DELETED + "=0", null, null)) {
            if (q == null || !q.moveToFirst()) return null;
            d.id = id;
            d.title = text(q, 0); d.place = text(q, 1); d.notes = text(q, 2);
            d.allDay = q.getInt(3) == 1;
            d.rrule = q.isNull(7) || q.getString(7).isEmpty() ? null : q.getString(7);
            d.zone = q.getString(8);
            d.calendar = q.getLong(9);
            d.writable = q.getInt(10) >= Calendars.CAL_ACCESS_CONTRIBUTOR;
            d.repeating = d.rrule != null || !text(q, 11).isEmpty();
            d.account = text(q, 12);
            d.name = text(q, 13);
            d.marked = !text(q, 14).isEmpty();
            length = q.isNull(5) ? length(q.getString(6)) : q.getLong(5) - q.getLong(4);
            d.begin = !d.repeating ? q.getLong(4) : begin != 0 ? nearest(c, id, begin) : next(c, id, q.getLong(4));
        }
        ZoneId in = d.allDay ? ZoneOffset.UTC : ZoneId.systemDefault();
        d.start = LocalDateTime.ofInstant(Instant.ofEpochMilli(d.begin), in);
        d.end = LocalDateTime.ofInstant(Instant.ofEpochMilli(d.begin + Math.max(0, length)), in);
        if (d.allDay) d.end = d.end.isAfter(d.start) ? d.end.minusDays(1) : d.start;
        d.rule = d.repeating ? simple(d.rrule, d.start.toLocalDate()) : 0;
        List<Integer> minutes = new ArrayList<>();
        try (Cursor q = r.query(Reminders.CONTENT_URI, new String[] {Reminders.MINUTES}, Reminders.EVENT_ID + "=" + id, null, null)) {
            while (q != null && q.moveToNext()) minutes.add(q.getInt(0));
        }
        d.reminder = minutes.isEmpty() ? 0 : OWN;
        int[] known = d.allDay ? BEFORE_DAY : BEFORE;
        if (minutes.size() == 1) for (int i = 1; i < known.length; i++) if (known[i] == minutes.get(0)) d.reminder = i;
        return d.settled();
    }

    /** Another app may be a little off about when it was. Changing one that doesn't exist would leave the real one standing beside it. */
    private static long nearest(Context c, long id, long begin) {
        long best = begin, off = Long.MAX_VALUE;
        try (Cursor q = c.getContentResolver().query(Instances.CONTENT_URI.buildUpon().appendPath("" + (begin - 43200000)).appendPath("" + (begin + 43200000)).build(),
                new String[] {Instances.BEGIN}, Instances.EVENT_ID + "=" + id, null, null)) {
            while (q != null && q.moveToNext()) if (Math.abs(q.getLong(0) - begin) < off) { best = q.getLong(0); off = Math.abs(best - begin); }
        }
        return best;
    }

    /** The next time a repeating event comes round, or the first if there is none in the coming year. */
    private static long next(Context c, long id, long first) {
        long now = System.currentTimeMillis();
        try (Cursor q = c.getContentResolver().query(Instances.CONTENT_URI.buildUpon().appendPath("" + now).appendPath("" + (now + 400L * 86400000)).build(),
                new String[] {Instances.BEGIN}, Instances.EVENT_ID + "=" + id, null, Instances.BEGIN)) {
            return q != null && q.moveToFirst() ? q.getLong(0) : first;
        }
    }

    /** How long, from "P3600S", "PT1H" or "P1D". Calendars write it in more than one way. */
    static long length(String s) {
        if (s == null) return 0;
        long all = 0, n = 0;
        for (char ch : s.toCharArray()) {
            if (Character.isDigit(ch)) { n = n * 10 + ch - '0'; continue; }
            all += n * switch (ch) { case 'W' -> 604800; case 'D' -> 86400; case 'H' -> 3600; case 'M' -> 60; case 'S' -> 1; default -> 0; };
            n = 0;
        }
        return all * 1000;
    }

    /** Which of RULES this is, if it says nothing more than that. */
    static int simple(String rrule, LocalDate start) {
        if (rrule == null) return OWN;
        String freq = "", rest = "";
        for (String p : rrule.split(";")) {
            if (p.startsWith("FREQ=")) freq = p.substring(5);
            else if (!p.startsWith("WKST=") && !p.equals("INTERVAL=1")) rest += p + ";";
        }
        String day = start.getDayOfWeek().name().substring(0, 2);
        boolean plain = rest.isEmpty() || freq.equals("WEEKLY") && rest.equals("BYDAY=" + day + ";") || freq.equals("MONTHLY") && rest.equals("BYMONTHDAY=" + start.getDayOfMonth() + ";");
        if (plain) for (int i = 1; i < RULES.length; i++) if (RULES[i].equals(freq)) return i;
        return OWN;
    }

    // ---- Writing

    /** @param all every one of a repeating event, not only this one */
    static void save(Context c, Draft d, boolean all) throws RemoteException, OperationApplicationException {
        ArrayList<ContentProviderOperation> todo = new ArrayList<>();
        ContentValues v = new ContentValues();
        v.put(Events.TITLE, d.title);
        v.put(Events.EVENT_LOCATION, d.place);
        v.put(Events.DESCRIPTION, d.notes);
        if (d.id == 0) {
            if (d.calendar == 0) d.calendar = own(c);
            v.put(Events.CALENDAR_ID, d.calendar);
            when(v, d, start(d), d.rule > 0 ? "FREQ=" + RULES[d.rule] : null);
            todo.add(ContentProviderOperation.newInsert(Events.CONTENT_URI).withValues(v).build());
            if (minutes(d) >= 0) todo.add(ContentProviderOperation.newInsert(Reminders.CONTENT_URI).withValues(reminder(d)).withValueBackReference(Reminders.EVENT_ID, 0).build());
            c.getContentResolver().applyBatch(CalendarContract.AUTHORITY, todo);
            return;
        }
        if (d.repeating && !all) {
            mark(c, d);
            v.put(Events.ORIGINAL_INSTANCE_TIME, d.begin);
            v.put(Events.DTSTART, start(d));
            v.put(Events.EVENT_TIMEZONE, d.allDay ? "UTC" : ZoneId.systemDefault().getId());
            v.put(Events.ALL_DAY, d.allDay ? 1 : 0);
            v.put(Events.DURATION, duration(d));                                        // the storage works out the end itself, and refuses to be told
            Uri made = c.getContentResolver().insert(ContentUris.withAppendedId(Events.CONTENT_EXCEPTION_URI, d.id), v);
            if (made == null) throw new OperationApplicationException("refused");
            if (d.reminder != d.was.reminder) remind(todo, d, ContentUris.parseId(made));
        } else {
            long to = d.repeating && d.rule != 0 ? moved(c, d) : start(d);
            if (d.repeating && d.whenChanged()) exceptions(c, d, todo, to);
            if (d.whenChanged()) when(v, d, to, d.rule == OWN ? d.rrule : d.rule > 0 ? "FREQ=" + RULES[d.rule] : null);
            todo.add(ContentProviderOperation.newUpdate(ContentUris.withAppendedId(Events.CONTENT_URI, d.id)).withValues(v).withExpectedCount(1).build());
            if (d.reminder != d.was.reminder) remind(todo, d, d.id);
        }
        if (!todo.isEmpty()) c.getContentResolver().applyBatch(CalendarContract.AUTHORITY, todo);
    }

    /**
     * Android's storage loses sight of a whole series once one of it is changed, unless the series carries the mark a sync service
     * gives it. Events that only live on this phone never get one, so they get ours.
     */
    private static void mark(Context c, Draft d) {
        if (d.marked || !here(d)) return;
        ContentValues v = new ContentValues();
        v.put(Events._SYNC_ID, "dumbify-" + java.util.UUID.randomUUID());
        c.getContentResolver().update(keeper(d, ContentUris.withAppendedId(Events.CONTENT_URI, d.id)), v, null, null);
        d.marked = true;
    }

    private static boolean here(Draft d) { return CalendarContract.ACCOUNT_TYPE_LOCAL.equals(d.account); }

    /** Speaks as the calendar's keeper. Only for calendars that have no other: those of this phone. */
    private static Uri keeper(Draft d, Uri u) {
        return u.buildUpon().appendQueryParameter(CalendarContract.CALLER_IS_SYNCADAPTER, "true").appendQueryParameter(Calendars.ACCOUNT_NAME, d.name).appendQueryParameter(Calendars.ACCOUNT_TYPE, d.account).build();
    }

    /** Single ones that were changed or deleted are remembered by the time they would have had. When the series moves, so must those, or they come back. */
    private static void exceptions(Context c, Draft d, List<ContentProviderOperation> todo, long to) {
        ZoneId z = zone(d);
        long first = first(c, d);
        Duration by = Duration.between(LocalDateTime.ofInstant(Instant.ofEpochMilli(first), z), LocalDateTime.ofInstant(Instant.ofEpochMilli(to), z));
        if (by.isZero()) return;
        try (Cursor q = c.getContentResolver().query(Events.CONTENT_URI, new String[] {Events._ID, Events.ORIGINAL_INSTANCE_TIME}, Events.ORIGINAL_ID + "=" + d.id, null, null)) {
            while (q != null && q.moveToNext()) {
                Uri u = ContentUris.withAppendedId(Events.CONTENT_URI, q.getLong(0));
                long at = LocalDateTime.ofInstant(Instant.ofEpochMilli(q.getLong(1)), z).plus(by).atZone(z).toInstant().toEpochMilli();
                todo.add(ContentProviderOperation.newUpdate(here(d) ? keeper(d, u) : u).withValue(Events.ORIGINAL_INSTANCE_TIME, at).build());
            }
        }
    }

    private static void remind(List<ContentProviderOperation> todo, Draft d, long id) {
        todo.add(ContentProviderOperation.newDelete(Reminders.CONTENT_URI).withSelection(Reminders.EVENT_ID + "=" + id, null).build());
        if (minutes(d) >= 0) todo.add(ContentProviderOperation.newInsert(Reminders.CONTENT_URI).withValues(reminder(d)).withValue(Reminders.EVENT_ID, id).build());
    }

    private static int minutes(Draft d) { return d.reminder == OWN ? -1 : (d.allDay ? BEFORE_DAY : BEFORE)[d.reminder]; }

    private static ContentValues reminder(Draft d) {
        ContentValues v = new ContentValues();
        v.put(Reminders.MINUTES, minutes(d));
        v.put(Reminders.METHOD, Reminders.METHOD_ALERT);
        return v;
    }

    private static long start(Draft d) { return (d.allDay ? d.start.toLocalDate().atStartOfDay(ZoneOffset.UTC) : d.start.atZone(ZoneId.systemDefault())).toInstant().toEpochMilli(); }

    private static String duration(Draft d) {
        return d.allDay ? "P" + (ChronoUnit.DAYS.between(d.start.toLocalDate(), d.end.toLocalDate()) + 1) + "D"
                : "P" + Math.max(0, Duration.between(d.start.atZone(ZoneId.systemDefault()), d.end.atZone(ZoneId.systemDefault())).getSeconds()) + "S";
    }

    /** An event that repeats has a length. One that doesn't has an end. The storage wants exactly one of the two. */
    private static void when(ContentValues v, Draft d, long start, String rrule) {
        v.put(Events.DTSTART, start);
        v.put(Events.ALL_DAY, d.allDay ? 1 : 0);
        v.put(Events.EVENT_TIMEZONE, d.allDay ? "UTC" : d.zone != null && d.repeating && !d.was.allDay ? d.zone : ZoneId.systemDefault().getId());
        v.put(Events.RRULE, rrule);
        if (rrule != null || d.repeating && d.rule == OWN) {
            v.put(Events.DURATION, duration(d));
            v.putNull(Events.DTEND);
        } else {
            v.put(Events.DTEND, start + length(duration(d)));
            v.putNull(Events.DURATION);
        }
    }

    /** Where the first of them now starts: moved as far as this one was. By the clock on the wall, so winter time doesn't shift it. */
    private static long moved(Context c, Draft d) {
        long first = first(c, d);
        ZoneId then = zone(d), now = ZoneOffset.UTC;
        if (!d.allDay) now = d.was.allDay ? ZoneId.systemDefault() : then;
        LocalDateTime old = LocalDateTime.ofInstant(Instant.ofEpochMilli(d.begin), then), wanted = LocalDateTime.ofInstant(Instant.ofEpochMilli(start(d)), now);
        return LocalDateTime.ofInstant(Instant.ofEpochMilli(first), then).plus(Duration.between(old, wanted)).atZone(now).toInstant().toEpochMilli();
    }

    private static long first(Context c, Draft d) {
        try (Cursor q = c.getContentResolver().query(ContentUris.withAppendedId(Events.CONTENT_URI, d.id), new String[] {Events.DTSTART}, null, null, null)) {
            return q != null && q.moveToFirst() ? q.getLong(0) : d.begin;
        }
    }

    /** The time zone it was made in. */
    private static ZoneId zone(Draft d) {
        try {
            return d.was.allDay ? ZoneOffset.UTC : d.zone == null ? ZoneId.systemDefault() : ZoneId.of(d.zone);
        } catch (DateTimeException e) {
            return ZoneId.systemDefault();                                              // a time zone nobody knows
        }
    }

    static void delete(Context c, Draft d, boolean all) {
        ContentResolver r = c.getContentResolver();
        if (all || !d.repeating) {
            r.delete(ContentUris.withAppendedId(Events.CONTENT_URI, d.id), null, null);
            // What a sync service has seen is only hidden until that service agrees. On this phone's own calendar nobody ever would.
            if (here(d)) r.delete(keeper(d, Events.CONTENT_URI), Events._ID + "=" + d.id, null);
            return;
        }
        mark(c, d);
        ContentValues v = new ContentValues();
        v.put(Events.ORIGINAL_INSTANCE_TIME, d.begin);
        v.put(Events.STATUS, Events.STATUS_CANCELED);
        r.insert(ContentUris.withAppendedId(Events.CONTENT_EXCEPTION_URI, d.id), v);
    }

    private Book() {}
}
