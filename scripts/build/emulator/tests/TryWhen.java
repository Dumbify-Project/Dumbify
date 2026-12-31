package org.dumbify.reminders;

import java.time.LocalDate;
import java.time.LocalDateTime;

/** Days, times and repeating in plain words, on this computer: tests/when.sh */
public final class TryWhen {
    private static int bad;
    private static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 30, 10, 30);         // a Wednesday

    private static void is(String what, Object got, Object wanted) {
        if (String.valueOf(got).equals(String.valueOf(wanted))) System.out.println("ok       " + what);
        else { bad++; System.out.println("PROBLEM  " + what + ": got '" + got + "', wanted '" + wanted + "'"); }
    }

    /** Title | day time | repeating */
    private static void say(String s, String wanted) {
        When.Found f = When.in(s, NOW);
        When.Repeat r = f.repeat();
        is(s, f.title() + " | " + (f.day() == null ? "-" : f.day().toString().substring(5)) + (f.time() == null ? "" : " " + f.time()) + (r.kind() == When.Kind.NEVER ? "" : " | " + r.kind().name().toLowerCase() + " " + r.every() + (r.days() == 0 ? "" : ":" + r.days())), wanted);
    }

    private static void next(String what, When.Repeat r, String began, String after, String wanted) { is(what, r.next(LocalDate.parse(began), LocalDate.parse(after)), wanted); }

    public static void main(String[] args) {
        say("Call mom tomorrow at 5pm", "Call mom | 12-31 17:00");
        say("call mom at 5", "call mom | 12-30 17:00");
        say("stretch at 8", "stretch | 12-30 20:00");
        say("stretch tomorrow at 8", "stretch | 12-31 08:00");
        say("take out the trash tonight", "take out the trash | 12-30 20:00");
        say("trash tonight at 9", "trash | 12-30 21:00");
        say("Dentist Friday 9:30 am", "Dentist | 01-01 09:30");
        say("Dentist next friday at 14:15", "Dentist | 01-08 14:15");
        say("lunch on wed at noon", "lunch | 01-06 12:00");
        say("pay rent on the 1st", "pay rent | 01-01");
        say("pay rent on the 31st", "pay rent | 12-31");
        say("Anna's birthday March 5", "Anna's birthday | 03-05");
        say("taxes by 5pm on April 15th, 2027", "taxes | 04-15 17:00");
        say("ship it 3 January", "ship it | 01-03");
        say("check the oven in 20 minutes", "check the oven | 12-30 10:50");
        say("check in an hour", "check | 12-30 11:30");
        say("stretch in half an hour", "stretch | 12-30 11:00");
        say("renew passport in 3 months", "renew passport | 03-30");
        say("Remind me to water the plants every other day at 8", "water the plants | 12-31 08:00 | days 2");
        say("vitamins every morning", "vitamins | 12-31 09:00 | days 1");
        say("stand-up every weekday at 9:15", "stand-up | 12-31 09:15 | weeks 1:31");
        say("gym every Monday and Thursday at 7am", "gym | 12-31 07:00 | weeks 1:9");
        say("bins every other tuesday", "bins | 01-05 | weeks 2:2");
        say("review every 2 weeks on friday at 4pm", "review | 01-01 16:00 | weeks 2:16");
        say("rent every month on the 1st", "rent | 01-01 | months 1");
        say("backup weekly", "backup | 12-30 | weeks 1");
        say("fireworks tomorrow at midnight", "fireworks | 01-01 00:00");
        say("early run at 6:30", "early run | 12-31 06:30");
        // Words that only look like it
        say("buy 5 apples", "buy 5 apples | -");
        say("may the force be with you", "may the force be with you | -");
        say("buy sun cream", "buy sun cream | -");
        say("meet at home", "meet at home | -");
        say("read 1984", "read 1984 | -");
        say("Tomorrow", "Tomorrow | -");
        say("play the Friday song at the marching parade", "play the song at the marching parade | 01-01");
        say("call at 45pm", "call at 45pm | -");
        say("February 30 party", "February 30 party | -");
        say("", " | -");

        When.Repeat month = new When.Repeat(When.Kind.MONTHS, 1, 0), leap = new When.Repeat(When.Kind.YEARS, 1, 0), days = new When.Repeat(When.Kind.DAYS, 3, 0), two = new When.Repeat(When.Kind.WEEKS, 2, 9), week = new When.Repeat(When.Kind.WEEKS, 1, 0);
        next("the 31st, in a short month", month, "2026-01-31", "2026-02-01", "2026-02-28");
        next("is the 31st again after it", month, "2026-01-31", "2026-02-28", "2026-03-31");
        next("a birthday on a leap day", leap, "2024-02-29", "2026-05-01", "2027-02-28");
        next("comes back on that day", leap, "2024-02-29", "2027-02-28", "2028-02-29");
        next("every three days, long forgotten", days, "2026-01-01", "2026-12-30", "2027-01-02");
        next("every other week, the second day", two, "2026-12-28", "2026-12-28", "2026-12-31");
        next("and then it skips one", two, "2026-12-28", "2026-12-31", "2027-01-11");
        next("weekly, on the day it began", week, "2026-12-30", "2026-12-30", "2027-01-06");
        next("one that hasn't begun", month, "2027-03-05", "2026-12-30", "2027-03-05");
        System.exit(bad == 0 ? 0 : 1);
    }
}
