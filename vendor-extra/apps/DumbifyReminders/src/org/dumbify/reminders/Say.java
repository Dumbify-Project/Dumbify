package org.dumbify.reminders;

import android.content.Context;
import android.text.format.DateFormat;

import java.time.LocalDate;
import java.time.LocalTime;
import java.time.YearMonth;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

/** Dates and times in the way this phone writes them. */
final class Say {
    private static DateTimeFormatter as(String parts) { return DateTimeFormatter.ofPattern(DateFormat.getBestDateTimePattern(Locale.getDefault(), parts), Locale.getDefault()); }

    static String time(Context c, LocalTime t) { return as(DateFormat.is24HourFormat(c) ? "Hm" : "hma").format(t); }

    /** Tuesday 29 December, with the year when it isn't this one. */
    static String day(LocalDate d) { return as(d.getYear() == LocalDate.now().getYear() ? "EEEEdMMMM" : "EEEEdMMMMy").format(d); }

    static String shortDay(LocalDate d) { return as(d.getYear() == LocalDate.now().getYear() ? "EEEdMMM" : "dMMMy").format(d); }

    static String near(Context c, LocalDate d) {
        long away = d.toEpochDay() - LocalDate.now().toEpochDay();
        return away == -1 ? c.getString(R.string.yesterday) : away == 0 ? c.getString(R.string.today) : away == 1 ? c.getString(R.string.tomorrow) : shortDay(d);
    }

    static String month(YearMonth m) { return as(m.getYear() == LocalDate.now().getYear() ? "LLLL" : "LLLLy").format(m.atDay(1)); }

    /** "Every 2 weeks: Mon, Thu". Empty when it doesn't repeat. */
    static String repeat(Context c, When.Repeat r) {
        if (r.kind() == When.Kind.NEVER) return "";
        int n = Math.max(1, r.every()), unit = switch (r.kind()) { case DAYS -> R.plurals.every_day; case WEEKS -> R.plurals.every_week; case MONTHS -> R.plurals.every_month; default -> R.plurals.every_year; };
        if (r.kind() == When.Kind.WEEKS && n == 1 && r.days() == 31) return c.getString(R.string.weekdays);
        StringBuilder on = new StringBuilder();
        if (r.kind() == When.Kind.WEEKS) for (java.time.DayOfWeek d : java.time.DayOfWeek.values()) if ((r.days() & When.bit(d)) != 0) on.append(on.length() > 0 ? ", " : "").append(d.getDisplayName(java.time.format.TextStyle.SHORT, Locale.getDefault()));
        String every = c.getResources().getQuantityString(unit, n, n);
        return on.length() == 0 ? every : every + ": " + on;
    }

    /** Its day, and its time if it has one. */
    static String when(Context c, LocalDate d, LocalTime t) { return d == null ? "" : t == null ? near(c, d) : near(c, d) + ", " + time(c, t); }

    private Say() {}
}
