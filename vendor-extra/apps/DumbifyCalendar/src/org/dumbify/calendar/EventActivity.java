package org.dumbify.calendar;

import static org.dumbify.look.Parts.dp;
import static org.dumbify.look.Parts.text;

import android.Manifest;
import android.content.ContentUris;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.CalendarContract;
import android.provider.CalendarContract.Events;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.window.OnBackInvokedCallback;
import android.window.OnBackInvokedDispatcher;

import org.dumbify.look.Accent;
import org.dumbify.look.GlassActivity;
import org.dumbify.look.MonthView;
import org.dumbify.look.Parts;
import org.dumbify.look.Wheel;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.function.Consumer;

/** One event: to read, change, delete or make. */
public final class EventActivity extends GlassActivity {
    private static final int INPUT = InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES | InputType.TYPE_TEXT_FLAG_AUTO_CORRECT;
    private final Handler main = new Handler(Looper.getMainLooper());
    private Book.Draft it;
    private List<Book.Cal> calendars = List.of();
    private LinearLayout when, reminders;
    private View open;                                  // the month or the wheels, unfolded
    private String openName = "";
    private boolean busy;
    private final OnBackInvokedCallback back = this::leaving;
    private boolean guarded;

    static Intent open(Context c, long id, long begin) {
        return new Intent(Intent.ACTION_VIEW, ContentUris.withAppendedId(Events.CONTENT_URI, id), c, EventActivity.class).putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, begin);
    }

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        overrideActivityTransition(OVERRIDE_TRANSITION_CLOSE, org.dumbify.look.R.anim.page_over, org.dumbify.look.R.anim.page_back);
        if (checkSelfPermission(Manifest.permission.WRITE_CALENDAR) != PackageManager.PERMISSION_GRANTED) {
            startActivity(new Intent(this, MainActivity.class));                 // which asks for it
            finish();
            return;
        }
        Intent i = getIntent();
        long id = 0, begin = i.getLongExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, 0);
        try {
            if (i.getData() != null && !Intent.ACTION_INSERT.equals(i.getAction())) id = ContentUris.parseId(i.getData());
        } catch (NumberFormatException | UnsupportedOperationException e) {
            id = 0;                                     // "a new event", said in the old way
        }
        long which = id;
        new Thread(() -> {
            List<Book.Cal> cals = Book.calendars(this);
            Book.Draft d = which > 0 ? Book.open(this, which, begin) : fresh(i, begin, cals);
            main.post(() -> { if (!isDestroyed()) build(d, cals); });
        }).start();
    }

    /** A new one, with whatever another app already filled in. */
    private Book.Draft fresh(Intent i, long begin, List<Book.Cal> cals) {
        Book.Draft d = new Book.Draft();
        d.allDay = i.getBooleanExtra(CalendarContract.EXTRA_EVENT_ALL_DAY, false);
        ZoneId in = d.allDay ? ZoneOffset.UTC : ZoneId.systemDefault();
        d.start = begin == 0 ? LocalDate.now().atTime(LocalTime.now().getHour(), 0).plusHours(1) : LocalDateTime.ofInstant(Instant.ofEpochMilli(begin), in);
        long end = i.getLongExtra(CalendarContract.EXTRA_EVENT_END_TIME, 0);
        d.end = end <= begin || begin == 0 ? d.allDay ? d.start : d.start.plusHours(1) : LocalDateTime.ofInstant(Instant.ofEpochMilli(d.allDay ? end - 1 : end), in);
        d.title = said(i, Events.TITLE);
        d.place = said(i, Events.EVENT_LOCATION);
        d.notes = said(i, Events.DESCRIPTION);
        d.rule = Math.max(0, Book.simple(i.getStringExtra(Events.RRULE), d.start.toLocalDate()));
        d.reminder = d.allDay ? 1 : 2;
        d.calendar = cals.isEmpty() ? 0 : cals.get(0).id();
        return d.settled();
    }

    private static String said(Intent i, String what) { String s = i.getStringExtra(what); return s == null ? "" : s; }

    private void build(Book.Draft d, List<Book.Cal> cals) {
        it = d;
        calendars = cals;
        title(d != null && d.id == 0 ? R.string.new_event : R.string.event);
        if (d == null) { note(page, R.string.gone); rise(); return; }
        if (!d.writable) { read(); rise(); return; }

        LinearLayout a = panel();
        LinearLayout.LayoutParams p = box(14, 14, 14);
        EditText what = field(R.drawable.glyph_edit, R.string.what, it.title, INPUT, s -> it.title = s);
        what.setTextSize(20);
        a.addView(what, p);
        p = box(14, 10, 14);
        p.bottomMargin = dp(this, 14);
        a.addView(field(R.drawable.glyph_location, R.string.where, it.place, INPUT, s -> it.place = s), p);

        when = panel();
        times();

        LinearLayout b = panel();
        if (it.rule == Book.OWN) note(b, R.string.own_repeat);
        choice(b, R.drawable.glyph_repeat, R.string.repeats, 0, new int[] {R.string.never, R.string.daily, R.string.weekly, R.string.monthly, R.string.yearly}, it.rule, i -> { it.rule = i; touched(); });
        reminders = panel();
        reminders();

        LinearLayout c = panel();
        if (it.id == 0 && calendars.size() > 1) {
            LinearLayout row = row(c, R.drawable.glyph_calendar, R.string.in_calendar, calendars.get(0).name(), arrow());
            row.setOnClickListener(v -> {               // one after the other: nobody has many
                int at = 0;
                for (int i = 0; i < calendars.size(); i++) if (calendars.get(i).id() == it.calendar) at = i;
                Book.Cal next = calendars.get((at + 1) % calendars.size());
                it.calendar = next.id();
                Parts.say(row.findViewById(android.R.id.summary), next.name());
                touched();
            });
        }
        p = box(14, 14, 14);
        p.bottomMargin = dp(this, 14);
        EditText notes = field(R.drawable.glyph_notes, R.string.notes, it.notes, INPUT | InputType.TYPE_TEXT_FLAG_MULTI_LINE, s -> it.notes = s);
        notes.setMaxLines(8);
        c.addView(notes, p);

        buttons();
        rise();
        if (it.id == 0 && it.title.isEmpty()) {
            what.requestFocus();
            what.postDelayed(() -> getSystemService(android.view.inputmethod.InputMethodManager.class).showSoftInput(what, 0), 350);
        }
        touched();
    }

    private void note(LinearLayout into, int words) { into.addView(text(this, getString(words), 15, Parts.SOFT, 500), box(20, 16, 20)); }

    /** A calendar that belongs to someone else. */
    private void read() {
        LinearLayout a = panel();
        a.setPadding(dp(this, 20), dp(this, 6), dp(this, 20), dp(this, 20));
        a.addView(text(this, it.title.isEmpty() ? getString(R.string.untitled) : it.title, 24, Parts.WHITE, 600), box(0, 12, 0));
        String days = it.start.toLocalDate().equals(it.end.toLocalDate()) ? Say.day(it.start.toLocalDate()) : Say.day(it.start.toLocalDate()) + " – " + Say.day(it.end.toLocalDate());
        a.addView(text(this, it.allDay ? days : days + ", " + Say.time(this, it.start.toLocalTime()) + " – " + Say.time(this, it.end.toLocalTime()), 16, Parts.WHITE, 500), box(0, 10, 0));
        if (!it.place.isEmpty()) a.addView(text(this, it.place, 16, Parts.WHITE, 500), box(0, 10, 0));
        if (!it.notes.isEmpty()) a.addView(text(this, it.notes, 15, Parts.SOFT, 450), box(0, 10, 0));
        note(page, R.string.read_only);
    }

    private EditText field(int glyph, int hint, String words, int kind, Consumer<String> set) {
        EditText e = Parts.field(this, glyph, hint, words, kind);
        e.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) {}
            @Override public void afterTextChanged(Editable s) { set.accept(s.toString()); touched(); }
        });
        return e;
    }

    // ---- When

    private void times() {
        when.removeAllViews();
        open = null;
        openName = "";
        flip(when, R.string.all_day, it.allDay, on -> {
            it.allDay = on;
            if (!on && !it.end.isAfter(it.start)) it.end = it.start.plusHours(1);
            it.reminder = on ? 1 : 2;
            touched();
            when.postDelayed(() -> { Parts.unfold(page); times(); reminders(); }, 240);       // after the switch has slid over
        });
        line(when);
        moment(R.string.starts, true);
        line(when);
        moment(R.string.ends, false);
    }

    /** "Starts", with the date and the time as two buttons. Each unfolds what sets it, right below. */
    private void moment(int name, boolean start) {
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(this, 20), dp(this, 10), dp(this, 14), dp(this, 10));
        row.addView(text(this, getString(name), 18, Parts.WHITE, 550), new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        LocalDateTime at = start ? it.start : it.end;
        TextView date = small(Say.shortDay(at.toLocalDate())), time = small(Say.time(this, at.toLocalTime()));
        date.setTag(start ? "start day" : "end day");
        time.setTag(start ? "start time" : "end time");
        row.addView(date);
        if (!it.allDay) row.addView(time);
        when.addView(row);
        date.setOnClickListener(v -> unfold(row, (String) date.getTag(), () -> {
            MonthView[] m = {null};
            LinearLayout both = new LinearLayout(this);
            both.setOrientation(LinearLayout.VERTICAL);
            TextView month = Parts.heading(this, Say.month(java.time.YearMonth.from(at(start))));
            month.setGravity(Gravity.CENTER);
            both.addView(month, box(0, 6, 0));
            m[0] = new MonthView(this, at(start).toLocalDate(), d -> move(start, at(start).with(d)), to -> Parts.say(month, Say.month(to)));
            both.addView(m[0], box(0, 6, 0));
            return both;
        }));
        time.setOnClickListener(v -> unfold(row, (String) time.getTag(), () -> Wheel.Row.time(this, at(start).getHour(), at(start).getMinute(), (h, min) -> move(start, at(start).toLocalDate().atTime(h, min)))));
    }

    private LocalDateTime at(boolean start) { return start ? it.start : it.end; }

    private TextView small(String words) {
        TextView t = Parts.pill(this, words, Parts.QUIET, () -> {});
        t.setTextSize(15);
        t.setMinHeight(dp(this, 48));
        t.setSingleLine();
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        p.leftMargin = dp(this, 8);
        t.setLayoutParams(p);
        return t;
    }

    private void unfold(View under, String name, java.util.function.Supplier<View> make) {
        getSystemService(android.view.inputmethod.InputMethodManager.class).hideSoftInputFromWindow(page.getWindowToken(), 0);
        page.clearFocus();
        Parts.unfold(page);
        boolean same = name.equals(openName);
        if (open != null) when.removeView(open);
        open = null;
        openName = "";
        if (same) return;
        openName = name;
        open = make.get();
        LinearLayout.LayoutParams p = box(14, 0, 14);
        p.bottomMargin = dp(this, 14);
        when.addView(open, when.indexOfChild(under) + 1, p);
    }

    /** Moving the start takes the end along. An end before the start isn't possible, so then the start gives way. */
    private void move(boolean start, LocalDateTime to) {
        Duration long_ = Duration.between(it.start, it.end);
        if (start) { it.start = to; it.end = to.plus(long_); }
        else {
            it.end = to;
            if (to.isBefore(it.start)) it.start = it.allDay ? to : to.minus(long_.isZero() ? Duration.ofHours(1) : long_);
        }
        say("start day", Say.shortDay(it.start.toLocalDate()));
        say("start time", Say.time(this, it.start.toLocalTime()));
        say("end day", Say.shortDay(it.end.toLocalDate()));
        say("end time", Say.time(this, it.end.toLocalTime()));
        touched();
    }

    private void say(String tag, String words) {
        TextView t = when.findViewWithTag(tag);
        if (t != null) t.setText(words);
    }

    private void reminders() {
        reminders.removeAllViews();
        if (it.reminder == Book.OWN) note(reminders, R.string.own_reminder);
        choice(reminders, R.drawable.glyph_bell, R.string.reminder, 0, it.allDay ? new int[] {R.string.no_reminder, R.string.evening_before, R.string.morning_before}
                : new int[] {R.string.no_reminder, R.string.at_start, R.string.ten_minutes, R.string.one_hour, R.string.one_day}, it.reminder, i -> { it.reminder = i; touched(); });
    }

    // ---- Leaving, saving, deleting

    /** Going back asks first, but only once there is something to lose. */
    private void touched() {
        boolean want = it.changed();
        if (want == guarded) return;
        guarded = want;
        if (want) getOnBackInvokedDispatcher().registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT, back);
        else getOnBackInvokedDispatcher().unregisterOnBackInvokedCallback(back);
    }

    private void leaving() { question(R.string.leave, pill(R.string.throw_away, Parts.QUIET, this::finish), pill(R.string.save, Accent.main(), this::save)); }

    private void buttons() {
        TextView save = pill(R.string.save, Accent.main(), this::save);
        if (it.id == 0) pin(save); else pin(pair(pill(R.string.delete, Parts.QUIET, this::delete), save));
    }

    private TextView pill(int name, int color, Runnable run) {
        int glyph = name == R.string.save ? R.drawable.glyph_check : name == R.string.delete ? R.drawable.glyph_trash : name == R.string.throw_away ? R.drawable.glyph_close : 0;
        return Parts.pill(this, glyph, getString(name), color, run);
    }

    private LinearLayout pair(TextView a, TextView b) {
        LinearLayout row = new LinearLayout(this);
        row.addView(a, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1);
        p.leftMargin = dp(this, 10);
        row.addView(b, p);
        return row;
    }

    /** Asks in the place of the buttons, where the thumb already is. */
    private void question(int words, TextView... answers) {
        getSystemService(android.view.inputmethod.InputMethodManager.class).hideSoftInputFromWindow(page.getWindowToken(), 0);
        page.clearFocus();
        Parts.unfold((ViewGroup) foot.getParent());
        TextView t = text(this, getString(words), 17, Parts.WHITE, 550);
        t.setGravity(Gravity.CENTER);
        t.setPadding(0, dp(this, 6), 0, dp(this, 4));
        View first = answers.length == 1 ? answers[0] : pair(answers[0], answers[1]);
        if (answers.length == 3) pin(t, first, answers[2]); else pin(t, first);
        t.sendAccessibilityEvent(android.view.accessibility.AccessibilityEvent.TYPE_VIEW_FOCUSED);
    }

    private void save() {
        if (!it.changed() && it.id != 0) { finish(); return; }
        if (!it.repeating || it.mustChangeAll()) { write(true); return; }
        TextView one = pill(R.string.only_this, Accent.main(), () -> write(false)), all = pill(R.string.all_of_them, Parts.QUIET, () -> write(true));
        if (it.mayChangeAll()) question(R.string.save_which, one, all); else question(R.string.save_which, one);
    }

    private void delete() {
        TextView keep = pill(R.string.keep, Parts.QUIET, () -> { Parts.unfold((ViewGroup) foot.getParent()); buttons(); });
        if (it.repeating) question(R.string.delete_which, pill(R.string.only_this, Accent.main(), () -> remove(false)), pill(R.string.all_of_them, Parts.QUIET, () -> remove(true)), keep);
        else question(R.string.delete_sure, keep, pill(R.string.delete, Accent.main(), () -> remove(true)));
    }

    private void write(boolean all) { work(() -> { Book.save(this, it, all); return null; }); }

    private void remove(boolean all) { work(() -> { Book.delete(this, it, all); return null; }); }

    private void work(java.util.concurrent.Callable<Void> what) {
        if (busy) return;
        busy = true;
        new Thread(() -> {
            boolean done = false;
            try {
                what.call();
                sendBroadcast(new Intent(this, Remind.class));     // a reminder may be due, or no longer true
                done = true;
            } catch (Exception e) {
                android.util.Log.e("DumbifyCalendar", "not saved", e);
            }
            boolean well = done;
            main.post(() -> {
                busy = false;
                if (well) finish(); else question(R.string.not_saved, pill(R.string.throw_away, Parts.QUIET, this::finish), pill(R.string.save, Accent.main(), this::save));
            });
        }).start();
    }
}
