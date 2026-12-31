package org.dumbify.clock;

import static org.dumbify.look.Parts.dp;
import static org.dumbify.look.Parts.text;

import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.os.Bundle;
import android.provider.AlarmClock;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.format.DateFormat;
import android.text.style.RelativeSizeSpan;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.dumbify.look.Accent;
import org.dumbify.look.Day;
import org.dumbify.look.GlassActivity;
import org.dumbify.look.Parts;
import org.dumbify.look.Wheel;

import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.format.TextStyle;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/** Alarms, timers and a stopwatch. One page each, and nothing else: no world clock, no bedtime, no laps. */
public final class MainActivity extends GlassActivity {
    private static final String PAGE = "page";
    private Clock clock;
    private LinearLayout body;
    private int shown = -1;
    private boolean mine;                               // the change came from this screen, which already shows it
    private int openAlarm;
    private final List<Runnable> ticks = new ArrayList<>();
    private final Runnable tick = this::tick;

    static Intent intent(Context c, int page) {
        return new Intent(c, MainActivity.class).putExtra(PAGE, page).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
    }

    static PendingIntent open(Context c, int page) {
        return PendingIntent.getActivity(c, page, intent(c, page), PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
    }

    private int asked() {
        if (AlarmClock.ACTION_SHOW_TIMERS.equals(getIntent().getAction())) return 1;
        return Math.max(0, Math.min(2, getIntent().getIntExtra(PAGE, 0)));
    }

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        clock = Clock.of(this);
        title(R.string.clock);
        int first = state == null ? asked() : state.getInt(PAGE);
        tabs(first);
        body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setClipChildren(false);
        page.setClipChildren(false);
        page.addView(body, box(0, 4, 0));
        fill(first, state == null);
    }

    private void tabs(int at) {
        tabs(new int[] {R.drawable.glyph_alarm, R.drawable.glyph_timer, R.drawable.glyph_stopwatch}, new int[] {R.string.alarms, R.string.timer, R.string.stopwatch}, at, this::turn);
    }

    @Override protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        out.putInt(PAGE, shown);
    }

    @Override protected void onNewIntent(Intent i) {
        super.onNewIntent(i);
        setIntent(i);
        if (Intent.ACTION_MAIN.equals(i.getAction())) return;           // from the home screen: stay where it was
        openAlarm = 0;
        if (asked() != shown) { tabs(asked()); turn(asked()); }
    }

    @Override protected void onResume() {
        super.onResume();
        clock.watcher = () -> { if (!mine) fill(shown, false); };
        fill(shown, false);
    }

    @Override protected void onPause() {
        super.onPause();
        clock.watcher = null;
        body.removeCallbacks(tick);
    }

    /** What the owner does here, without the page being built again under the finger. */
    private void change(Runnable r) {
        mine = true;
        r.run();
        mine = false;
    }

    private void turn(int to) {
        if (to == shown) return;
        int way = to > shown ? 1 : -1;
        openAlarm = 0;
        body.animate().alpha(0).translationX(-way * dp(this, 40)).setDuration(130).setInterpolator(Parts.EASE).withEndAction(() -> {
            fill(to, false);
            scroll.scrollTo(0, 0);
            body.setTranslationX(way * dp(this, 40));
            body.animate().alpha(1).translationX(0).setDuration(320).setInterpolator(Parts.EASE).withEndAction(null);
        });
        shown = to;
    }

    private void fill(int which, boolean first) {
        shown = which;
        ticks.clear();
        body.removeAllViews();
        switch (which) {
            case 0 -> alarms();
            case 1 -> timers();
            default -> stopwatch();
        }
        if (first) rise(body);
        tick();
    }

    private void tick() {
        for (Runnable r : ticks) r.run();
        body.removeCallbacks(tick);
        if (!ticks.isEmpty()) body.postDelayed(tick, shown == 2 && clock.watchFrom > 0 ? 40 : 200);
    }

    private LinearLayout sheet() {
        LinearLayout g = Parts.glass(this);
        body.addView(g, box(0, 14, 0));
        return g;
    }

    /** Buttons side by side, all the same width. */
    private LinearLayout buttons(TextView... all) {
        LinearLayout row = new LinearLayout(this);
        for (int i = 0; i < all.length; i++) {
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1);
            if (i > 0) p.leftMargin = dp(this, 10);
            row.addView(all[i], p);
        }
        return row;
    }

    // ---- Alarms

    private void alarms() {
        TextView when = text(this, "", 16, Parts.SOFT, 500);
        body.addView(when, box(10, 16, 10));
        ticks.add(() -> {
            long soon = clock.soonest(), left = soon - System.currentTimeMillis();
            String s = clock.alarms.isEmpty() ? getString(R.string.none) : soon == 0 ? getString(R.string.all_off)
                    : getString(R.string.rings_in, Clock.words(Math.max(Clock.MINUTE, (left + Clock.MINUTE - 1) / Clock.MINUTE * Clock.MINUTE)));
            if (!s.contentEquals(when.getText())) { if (when.length() == 0) when.setText(s); else if (when.getAlpha() == 1) Parts.say(when, s); }
        });
        List<Clock.Alarm> all = new ArrayList<>(clock.alarms);
        all.sort(Comparator.comparingInt(a -> a.hour * 60 + a.minute));
        for (Clock.Alarm a : all) alarm(a);
        TextView add = Parts.pill(this, R.drawable.glyph_plus, getString(R.string.add), Accent.main(), () -> {
            LocalTime t = LocalTime.now().plusHours(1);
            openAlarm = -1;
            Clock.Alarm[] made = {null};
            Parts.unfold(page);
            change(() -> made[0] = clock.add(t.getHour(), 0, 0, ""));
            openAlarm = made[0].id;
            fill(0, false);
        });
        body.addView(add, box(0, 18, 0));
    }

    private CharSequence face(Clock.Alarm a) {
        String s = DateFormat.getTimeFormat(this).format(new java.util.Date(LocalDate.now().atTime(a.hour, a.minute).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()));
        SpannableString t = new SpannableString(s);
        int start = 0, end = s.length();
        while (start < end && !Character.isDigit(s.charAt(start))) start++;
        while (end > start && !Character.isDigit(s.charAt(end - 1))) end--;
        if (start > 0) t.setSpan(new RelativeSizeSpan(.45f), 0, start, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        if (end < s.length()) t.setSpan(new RelativeSizeSpan(.45f), end, s.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        return t;
    }

    private String under(Clock.Alarm a) {
        String when;
        if (a.snooze > 0) when = getString(R.string.snoozed, Clock.time(this, a.snooze));
        else if (a.days == 0) when = !a.on ? getString(R.string.once)
                : getString(Instant.ofEpochMilli(a.next).atZone(ZoneId.systemDefault()).toLocalDate().equals(LocalDate.now()) ? R.string.today : R.string.tomorrow);
        else if (a.days == 127) when = getString(R.string.every_day);
        else if (a.days == 31) when = getString(R.string.weekdays);
        else if (a.days == 96) when = getString(R.string.weekends);
        else {
            List<String> names = new ArrayList<>();
            for (DayOfWeek d : DayOfWeek.values()) if ((a.days >> d.getValue() - 1 & 1) == 1) names.add(d.getDisplayName(TextStyle.SHORT, Locale.getDefault()));
            when = String.join(", ", names);
        }
        return a.label.isEmpty() ? when : a.label + ", " + when;
    }

    private void alarm(Clock.Alarm a) {
        LinearLayout sheet = sheet(), row = new LinearLayout(this), words = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(this, 20), dp(this, 12), dp(this, 6), dp(this, 14));
        words.setOrientation(LinearLayout.VERTICAL);
        TextView time = text(this, face(a), 44, Parts.WHITE, 600), quiet = text(this, under(a), 15, Parts.SOFT, 500);
        time.setLineSpacing(0, 1);
        words.addView(time);
        words.addView(quiet);
        words.setAlpha(a.on || a.snooze > 0 ? 1 : .5f);
        row.addView(words, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        Parts.Toggle toggle = new Parts.Toggle(this, a.on || a.snooze > 0);
        FrameLayout flip = new FrameLayout(this);        // a finger needs more room than the switch itself
        flip.setPadding(dp(this, 14), dp(this, 16), dp(this, 14), dp(this, 16));
        flip.addView(toggle);
        flip.setContentDescription(time.getText());
        Parts.asSwitch(flip, () -> a.on || a.snooze > 0);
        row.addView(flip);
        sheet.addView(row);
        Runnable say = () -> {
            time.setText(face(a));
            quiet.setText(under(a));
            flip.setContentDescription(time.getText());
            words.animate().alpha(a.on ? 1 : .5f).setDuration(260);
            toggle.set(a.on);
            tick();
        };
        flip.setOnClickListener(v -> { change(() -> clock.set(a, !(a.on || a.snooze > 0))); say.run(); });

        LinearLayout[] editor = {null};
        row.setOnClickListener(v -> {
            Parts.unfold(page);
            boolean open = editor[0] == null || editor[0].getVisibility() == View.GONE;
            if (editor[0] == null) sheet.addView(editor[0] = editor(a, sheet, say, row::performClick));
            editor[0].setVisibility(open ? View.VISIBLE : View.GONE);
            openAlarm = open ? a.id : 0;
        });
        if (openAlarm == a.id) {
            sheet.addView(editor[0] = editor(a, sheet, say, row::performClick));
            sheet.post(() -> scroll.requestChildFocus(sheet, sheet));
        }
    }

    private LinearLayout editor(Clock.Alarm a, View sheet, Runnable say, Runnable close) {
        LinearLayout e = new LinearLayout(this);
        e.setOrientation(LinearLayout.VERTICAL);
        e.setPadding(dp(this, 14), 0, dp(this, 14), dp(this, 14));
        Runnable moved = () -> { change(() -> clock.set(a, true)); say.run(); };
        e.addView(Wheel.Row.time(this, a.hour, a.minute, (h, m) -> { a.hour = h; a.minute = m; moved.run(); }));

        LinearLayout week = new LinearLayout(this);
        int first = java.time.temporal.WeekFields.of(Locale.getDefault()).getFirstDayOfWeek().getValue() - 1;
        for (int k = 0; k < 7; k++) {
            int bit = 1 << (first + k) % 7;
            DayOfWeek d = DayOfWeek.of((first + k) % 7 + 1);
            Day day = new Day(this, d.getDisplayName(TextStyle.NARROW_STANDALONE, Locale.getDefault()), (a.days & bit) != 0, true);
            day.setContentDescription(d.getDisplayName(TextStyle.FULL, Locale.getDefault()));
            Parts.asSwitch(day, () -> (a.days & bit) != 0);
            day.setOnClickListener(v -> { a.days ^= bit; day.set((a.days & bit) != 0); moved.run(); });
            week.addView(day, new LinearLayout.LayoutParams(0, dp(this, 48), 1));
        }
        e.addView(week, box(0, 12, 0));
        e.addView(buttons(
                Parts.pill(this, R.drawable.glyph_trash, getString(R.string.delete), Parts.QUIET, () -> { openAlarm = 0; Parts.unfold(page); change(() -> clock.remove(a)); body.removeView(sheet); tick(); }),
                Parts.pill(this, R.drawable.glyph_check, getString(R.string.done), Accent.main(), close)), box(0, 14, 0));
        return e;
    }

    private static String number(int i) { return String.format(Locale.getDefault(), "%d", i); }
    private static String two(int i) { return String.format(Locale.getDefault(), "%02d", i); }

    // ---- Timers

    private void timers() {
        for (Clock.Timer t : List.copyOf(clock.timers)) timer(t);
        LinearLayout sheet = sheet();
        int[] hms = {(int) (clock.lastLength / 3600_000), (int) (clock.lastLength / 60_000 % 60), (int) (clock.lastLength / 1000 % 60)};
        TextView[] start = {null};
        Runnable moved = () -> start[0].animate().alpha(hms[0] + hms[1] + hms[2] > 0 ? 1 : .4f).setDuration(180);
        LinearLayout names = new LinearLayout(this);
        int[] units = {R.string.hours, R.string.minutes, R.string.seconds};
        Wheel.Row wheels = new Wheel.Row(this);
        for (int k = 0; k < 3; k++) {
            int u = k;
            TextView n = text(this, getString(units[k]), 14, Parts.SOFT, 500);
            n.setGravity(Gravity.CENTER);
            n.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            names.addView(n, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
            wheels.wheel(new Wheel(this, getString(units[k]), k == 0 ? 24 : 60, hms[k], i -> k0(u, i), i -> { hms[u] = i; moved.run(); }));
        }
        sheet.addView(names, box(14, 18, 14));
        sheet.addView(wheels, box(14, 0, 14));
        start[0] = Parts.pill(this, R.drawable.glyph_play, getString(R.string.start), Accent.main(), () -> {
            long length = (hms[0] * 3600L + hms[1] * 60L + hms[2]) * 1000;
            if (length == 0) return;
            clock.lastLength = length;
            Parts.unfold(page);
            clock.start(length, "");
            scroll.smoothScrollTo(0, 0);
        });
        LinearLayout.LayoutParams p = box(14, 10, 14);
        p.bottomMargin = dp(this, 14);
        sheet.addView(start[0], p);
    }

    private static String k0(int unit, int i) { return unit == 0 ? number(i) : two(i); }

    private void timer(Clock.Timer t) {
        LinearLayout sheet = sheet();
        TextView name = text(this, t.label.isEmpty() ? Clock.words(t.length) : t.label, 15, Parts.SOFT, 500), left = digits(60);
        name.setGravity(Gravity.CENTER);
        sheet.addView(name, box(20, 18, 20));
        sheet.addView(left, box(20, 0, 20));
        Line line = new Line(this);
        LinearLayout.LayoutParams p = box(20, 4, 20);
        p.height = dp(this, 5);
        sheet.addView(line, p);
        TextView[] pause = {null};
        pause[0] = Parts.pill(this, t.end > 0 ? R.drawable.glyph_pause : R.drawable.glyph_play, getString(t.end > 0 ? R.string.pause : R.string.resume), Accent.main(), () -> {
            change(() -> clock.pause(t));
            Parts.say(pause[0], t.end > 0 ? R.drawable.glyph_pause : R.drawable.glyph_play, getString(t.end > 0 ? R.string.pause : R.string.resume));
        });
        LinearLayout.LayoutParams q = box(14, 18, 14);
        q.bottomMargin = dp(this, 14);
        sheet.addView(buttons(Parts.pill(this, R.drawable.glyph_close, getString(R.string.cancel), Parts.QUIET, () -> { Parts.unfold(page); change(() -> clock.remove(t)); body.removeView(sheet); }), pause[0]), q);
        ticks.add(() -> {
            left.setText(Clock.digits(t.left(), true));
            line.to(t.left() / (float) t.length);
        });
    }

    /** How much is left, as a line that shortens. */
    private static final class Line extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private float at = 1;
        Line(Context c) { super(c); }
        void to(float v) { at = Math.min(1, v); invalidate(); }
        @Override protected void onDraw(Canvas c) {
            float h = getHeight();
            paint.setColor(Parts.QUIET);
            c.drawRoundRect(0, 0, getWidth(), h, h / 2, h / 2, paint);
            paint.setColor(Accent.main());
            c.drawRoundRect(0, 0, h + (getWidth() - h) * at, h, h / 2, h / 2, paint);
        }
    }

    private TextView digits(float size) {
        TextView t = text(this, "", size, Parts.WHITE, 600);
        t.setGravity(Gravity.CENTER);
        t.setFontFeatureSettings("tnum");
        t.setSingleLine();
        t.setAutoSizeTextTypeUniformWithConfiguration(24, Math.round(size), 1, android.util.TypedValue.COMPLEX_UNIT_SP);
        t.setMinHeight(dp(this, size * 1.3f));
        t.setMaxHeight(dp(this, size * 1.3f));
        return t;
    }

    // ---- Stopwatch

    private void stopwatch() {
        LinearLayout sheet = sheet();
        TextView time = digits(76);
        sheet.addView(time, box(16, 44, 16));
        TextView[] go = {null};
        java.util.function.Supplier<String> word = () -> getString(clock.watchFrom > 0 ? R.string.pause : clock.watch() > 0 ? R.string.resume : R.string.start);
        java.util.function.Supplier<Integer> sign = () -> clock.watchFrom > 0 ? R.drawable.glyph_pause : R.drawable.glyph_play;
        TextView reset = Parts.pill(this, R.drawable.glyph_refresh, getString(R.string.reset), Parts.QUIET, () -> { change(clock::watchReset); Parts.say(go[0], sign.get(), word.get()); tick(); });
        go[0] = Parts.pill(this, sign.get(), word.get(), Accent.main(), () -> { change(clock::watchPause); Parts.say(go[0], sign.get(), word.get()); tick(); });
        LinearLayout.LayoutParams p = box(14, 44, 14);
        p.bottomMargin = dp(this, 14);
        sheet.addView(buttons(reset, go[0]), p);
        ticks.add(() -> {
            long w = clock.watch();
            time.setText(Clock.digits(w, false) + new java.text.DecimalFormatSymbols(Locale.getDefault()).getDecimalSeparator() + number((int) (w / 100 % 10)));
        });
    }
}
