package org.dumbify.reminders;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.temporal.ChronoUnit;
import java.time.temporal.TemporalAdjusters;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Finds the day, the time and the repeating in what someone types, in English: "water the plants every other day at 8". Understands few
 * things and leaves the rest alone. Knows nothing about Android: tests/when.sh tries it on a computer.
 */
final class When {
    enum Kind { NEVER, DAYS, WEEKS, MONTHS, YEARS }

    /** @param every each time, or every second... @param days for WEEKS: Monday is 1, Tuesday 2, Wednesday 4... 0 for the day it began on */
    record Repeat(Kind kind, int every, int days) {
        static final Repeat NEVER = new Repeat(Kind.NEVER, 1, 0);

        /** The first time after [after], counted from the day it began on. So the 31st stays the 31st after a short month. */
        LocalDate next(LocalDate began, LocalDate after) {
            int n = Math.max(1, every);
            if (kind == Kind.NEVER) return null;
            if (began.isAfter(after)) return kind == Kind.WEEKS && days != 0 ? week(began, began.minusDays(1), n) : began;
            return switch (kind) {
                case DAYS -> began.plusDays((ChronoUnit.DAYS.between(began, after) / n + 1) * n);
                case WEEKS -> week(began, after, n);
                case MONTHS -> { long k = ChronoUnit.MONTHS.between(began, after) / n * n; LocalDate d = began.plusMonths(k); while (!d.isAfter(after)) d = began.plusMonths(k += n); yield d; }
                default -> { long k = ChronoUnit.YEARS.between(began, after) / n * n; LocalDate d = began.plusYears(k); while (!d.isAfter(after)) d = began.plusYears(k += n); yield d; }
            };
        }

        private LocalDate week(LocalDate began, LocalDate after, int n) {
            int on = days == 0 ? bit(began.getDayOfWeek()) : days;
            LocalDate first = began.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)), d = after.plusDays(1);
            for (int i = 0; i < 7 * n + 7; i++, d = d.plusDays(1)) if (!d.isBefore(began) && (on & bit(d.getDayOfWeek())) != 0 && ChronoUnit.WEEKS.between(first, d) % n == 0) return d;
            return null;
        }
    }

    static int bit(DayOfWeek d) { return 1 << d.getValue() - 1; }

    /** @param title what is left of the words. @param day null for none. @param time null for the whole day */
    record Found(String title, LocalDate day, LocalTime time, Repeat repeat) {
        boolean any() { return day != null; }
    }

    private static final String DAYS = "monday|tuesday|wednesday|thursday|friday|saturday|sunday", SHORT = "mon|tues?|wed|thu(?:rs?)?|fri|sat|sun",
            MONTHS = "jan(?:uary)?|feb(?:ruary)?|mar(?:ch)?|apr(?:il)?|may|june?|july?|aug(?:ust)?|sep(?:t(?:ember)?)?|oct(?:ober)?|nov(?:ember)?|dec(?:ember)?",
            COUNT = "a|an|one|two|three|four|five|six|seven|eight|nine|ten|\\d{1,3}", ANY = "(?:" + DAYS + "|" + SHORT + ")s?";

    private String left;
    private Matcher m;

    /** Finds it, and cuts it out. */
    private boolean cut(String what) {
        m = Pattern.compile("(?<![\\p{L}\\p{N}])(?:" + what + ")(?![\\p{L}\\p{N}])", Pattern.CASE_INSENSITIVE).matcher(left);
        if (!m.find()) return false;
        left = left.substring(0, m.start()) + " " + left.substring(m.end());
        return true;
    }

    private static int number(String s) {
        int i = java.util.List.of("one", "two", "three", "four", "five", "six", "seven", "eight", "nine", "ten").indexOf(s.toLowerCase(Locale.ROOT));
        return i >= 0 ? i + 1 : Character.isDigit(s.charAt(0)) ? Integer.parseInt(s) : 1;
    }

    private static DayOfWeek weekday(String s) {
        String t = s.toLowerCase(Locale.ROOT);
        for (DayOfWeek d : DayOfWeek.values()) if (t.startsWith(d.name().toLowerCase(Locale.ROOT).substring(0, 3))) return d;
        return DayOfWeek.MONDAY;
    }

    private static int month(String s) { return java.util.List.of("jan", "feb", "mar", "apr", "may", "jun", "jul", "aug", "sep", "oct", "nov", "dec").indexOf(s.toLowerCase(Locale.ROOT).substring(0, 3)) + 1; }

    static Found in(String said, LocalDateTime now) {
        try {
            Found f = new When().find(said, now);
            return f.title().isEmpty() ? new Found(said.strip(), null, null, Repeat.NEVER) : f;          // "Tomorrow" alone is a name, not a time
        } catch (java.time.DateTimeException | ArithmeticException e) {
            return new Found(said.strip(), null, null, Repeat.NEVER);
        }
    }

    private Found find(String said, LocalDateTime now) {
        left = " " + said + " ";
        LocalDate today = now.toLocalDate(), day = null;
        LocalTime time = null;
        Repeat repeat = Repeat.NEVER;

        // ---- How often
        if (cut("every\\s+(other|second|third|" + COUNT + ")?\\s*(day|week|month|year)s?(?:\\s+on\\s+(" + ANY + "(?:(?:\\s*,\\s*|\\s+and\\s+|\\s*,\\s*and\\s+)" + ANY + ")*))?")) {
            String n = m.group(1) == null ? "one" : m.group(1).toLowerCase(Locale.ROOT);
            int every = n.equals("other") || n.equals("second") ? 2 : n.equals("third") ? 3 : number(n);
            Kind k = switch (m.group(2).toLowerCase(Locale.ROOT)) { case "day" -> Kind.DAYS; case "week" -> Kind.WEEKS; case "month" -> Kind.MONTHS; default -> Kind.YEARS; };
            repeat = new Repeat(k, Math.max(1, every), k == Kind.WEEKS && m.group(3) != null ? some(m.group(3)) : 0);
        } else if (cut("(?:every\\s+|on\\s+)?weekdays?") && m.group().toLowerCase(Locale.ROOT).matches("every.*|.*days")) repeat = new Repeat(Kind.WEEKS, 1, 31);
        else if (cut("(?:every\\s+|on\\s+)weekends?")) repeat = new Repeat(Kind.WEEKS, 1, 96);
        else if (cut("every\\s+(other\\s+|second\\s+)?(" + ANY + "(?:(?:\\s*,\\s*|\\s+and\\s+|\\s*,\\s*and\\s+)" + ANY + ")*)")) repeat = new Repeat(Kind.WEEKS, m.group(1) == null ? 1 : 2, some(m.group(2)));
        else if (cut("every\\s+(morning|afternoon|evening|night)")) { repeat = new Repeat(Kind.DAYS, 1, 0); time = part(m.group(1)); }
        else if (cut("daily|weekly|monthly|yearly")) repeat = new Repeat(switch (m.group().strip().toLowerCase(Locale.ROOT)) { case "daily" -> Kind.DAYS; case "weekly" -> Kind.WEEKS; case "monthly" -> Kind.MONTHS; default -> Kind.YEARS; }, 1, 0);

        // ---- From now
        if (cut("in\\s+half\\s+an\\s+hour")) { LocalDateTime t = now.plusMinutes(30); return done(t.toLocalDate(), t.toLocalTime(), repeat); }
        if (cut("in\\s+(" + COUNT + ")\\s*(min(?:ute)?s?|h(?:ou)?rs?)")) {
            int n = number(m.group(1));
            LocalDateTime t = m.group(2).toLowerCase(Locale.ROOT).startsWith("m") ? now.plusMinutes(n) : now.plusHours(n);
            return done(t.toLocalDate(), t.toLocalTime(), repeat);
        }
        if (cut("in\\s+(" + COUNT + ")\\s+(day|week|month|year)s?")) {
            int n = number(m.group(1));
            day = switch (m.group(2).toLowerCase(Locale.ROOT)) { case "day" -> today.plusDays(n); case "week" -> today.plusWeeks(n); case "month" -> today.plusMonths(n); default -> today.plusYears(n); };
        }

        // ---- Which day
        if (day == null) {
            if (cut("the\\s+day\\s+after\\s+tomorrow|day\\s+after\\s+tomorrow")) day = today.plusDays(2);
            else if (cut("(?:on\\s+)?(tomorrow|tmrw|today)(?:\\s+(morning|afternoon|evening|night))?")) { day = m.group(1).equalsIgnoreCase("today") ? today : today.plusDays(1); if (m.group(2) != null) time = part(m.group(2)); }
            else if (cut("tonight")) { day = today; time = part("night"); }
            else if (cut("this\\s+(morning|afternoon|evening)")) { day = today; time = part(m.group(1)); }
            else if (cut("next\\s+(week|month|year)")) day = switch (m.group(1).toLowerCase(Locale.ROOT)) { case "week" -> today.plusWeeks(1); case "month" -> today.plusMonths(1); default -> today.plusYears(1); };
            else if (cut("(?:on\\s+)?(next\\s+)(" + DAYS + "|" + SHORT + ")") || cut("()(?:on\\s+|this\\s+)(" + DAYS + "|" + SHORT + ")") || cut("()(" + DAYS + ")")) {
                day = today.with(TemporalAdjusters.next(weekday(m.group(2))));
                // "Next Friday", said on a Wednesday, is the one in the week after.
                if (!m.group(1).isEmpty() && day.isBefore(today.with(TemporalAdjusters.next(DayOfWeek.MONDAY)))) day = day.plusWeeks(1);
                if (cut("(morning|afternoon|evening|night)")) time = part(m.group(1));
            }
            else if (cut("(?:on\\s+)?(" + MONTHS + ")\\.?\\s+(\\d{1,2})(?:st|nd|rd|th)?(?:,?\\s+(20\\d\\d))?")) day = date(today, month(m.group(1)), Integer.parseInt(m.group(2)), m.group(3));
            else if (cut("(?:on\\s+)?(?:the\\s+)?(\\d{1,2})(?:st|nd|rd|th)?\\s+(?:of\\s+)?(" + MONTHS + ")(?:,?\\s+(20\\d\\d))?")) day = date(today, month(m.group(2)), Integer.parseInt(m.group(1)), m.group(3));
            else if (cut("on\\s+(\\d{1,2})/(\\d{1,2})(?:/(20\\d\\d))?")) day = date(today, Integer.parseInt(m.group(1)), Integer.parseInt(m.group(2)), m.group(3));
            else if (cut("on\\s+the\\s+(\\d{1,2})(?:st|nd|rd|th)")) {
                int d = Integer.parseInt(m.group(1));
                day = today.withDayOfMonth(1);
                while (d > day.lengthOfMonth() || day.withDayOfMonth(d).isBefore(today)) day = day.plusMonths(1);
                day = day.withDayOfMonth(d);
            }
        }

        // ---- What time
        if (cut("(?:(?:at|by|@)\\s*)?(\\d{1,2})(?:[:.](\\d\\d))?\\s*(a\\.?m|p\\.?m)\\.?")) {
            int h = Integer.parseInt(m.group(1));
            if (h < 1 || h > 12) throw new java.time.DateTimeException("no such hour");
            time = LocalTime.of(h % 12 + (Character.toLowerCase(m.group(3).charAt(0)) == 'p' ? 12 : 0), m.group(2) == null ? 0 : Integer.parseInt(m.group(2)));
        } else if (cut("(?:(?:at|by|@)\\s*)?([01]?\\d|2[0-3]):([0-5]\\d)")) time = LocalTime.of(Integer.parseInt(m.group(1)), Integer.parseInt(m.group(2)));
        else if (cut("(?:at\\s+|by\\s+)?(noon|midday)")) time = LocalTime.NOON;
        else if (cut("(?:at|by)\\s+midnight")) { time = LocalTime.MIDNIGHT; day = (day == null ? today : day).plusDays(1); }       // the one that ends that day
        else if (cut("(?:at|@)\\s*(\\d|1\\d|2[0-3])(?:\\s+o'?clock)?(?!\\s*(?:%|[:./]\\s*\\d))")) {
            int h = Integer.parseInt(m.group(1));
            // Nobody means 5 in the morning without saying so. 8 is the morning, unless that is over or it was "tonight".
            boolean late = time != null && time.getHour() >= 14, past = (day == null || day.equals(today)) && repeat.kind() == Kind.NEVER && h < 12 && !LocalTime.of(h, 0).isAfter(now.toLocalTime());
            if (h >= 1 && h < 7 || h < 12 && h > 0 && (late || past)) h += 12;
            time = LocalTime.of(h, 0);
        }

        // ---- What wasn't said
        if (repeat.kind() != Kind.NEVER && day == null) {
            LocalDate from = time != null && !time.isAfter(now.toLocalTime()) ? today.plusDays(1) : today;
            day = repeat.kind() == Kind.WEEKS && repeat.days() != 0 ? new Repeat(Kind.WEEKS, 1, repeat.days()).next(from, from.minusDays(1)) : from;
        }
        if (time != null && day == null) day = time.isAfter(now.toLocalTime()) ? today : today.plusDays(1);
        return done(day, time, repeat);
    }

    private Found done(LocalDate day, LocalTime time, Repeat r) {
        String t = left.replaceAll("\\s+", " ").replaceAll("\\s+([,.!?])", "$1").strip().replaceAll("^[,;:.\\-–]+\\s*|\\s*[,;:\\-–]+$", "").strip();
        if (day != null) t = t.replaceAll("(?i)^remind\\s+me\\s+(?:to\\s+|about\\s+)?", "");
        return new Found(t, day, time == null ? null : time.truncatedTo(ChronoUnit.MINUTES), r);
    }

    private static LocalDate date(LocalDate today, int month, int day, String year) {
        LocalDate d = LocalDate.of(year == null ? today.getYear() : Integer.parseInt(year), month, day);
        return year == null && d.isBefore(today) ? d.plusYears(1) : d;
    }

    private static LocalTime part(String of) { return switch (of.toLowerCase(Locale.ROOT)) { case "morning" -> LocalTime.of(9, 0); case "afternoon" -> LocalTime.of(14, 0); case "evening" -> LocalTime.of(19, 0); default -> LocalTime.of(20, 0); }; }

    private static int some(String days) {
        int on = 0;
        Matcher d = Pattern.compile("(?:" + DAYS + "|" + SHORT + ")", Pattern.CASE_INSENSITIVE).matcher(days);
        while (d.find()) on |= bit(weekday(d.group()));
        return on;
    }

    private When() {}
}
