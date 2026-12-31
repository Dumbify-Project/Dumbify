package org.dumbify.calendar;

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
        return away == 0 ? c.getString(R.string.today) : away == 1 ? c.getString(R.string.tomorrow) : shortDay(d);
    }

    static String month(YearMonth m) { return as(m.getYear() == LocalDate.now().getYear() ? "LLLL" : "LLLLy").format(m.atDay(1)); }

    private Say() {}
}
