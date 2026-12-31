package org.dumbify.reminders;

import static org.dumbify.look.Parts.dp;
import static org.dumbify.look.Parts.text;

import android.content.Intent;
import android.os.Bundle;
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
import org.dumbify.look.Over;
import org.dumbify.look.Parts;
import org.dumbify.look.Wheel;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.YearMonth;
import java.time.format.TextStyle;
import java.time.temporal.WeekFields;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/** One reminder, with everything about it. Also makes one of what another app shares. */
public final class EditActivity extends GlassActivity {
    static final String ID = "id";
    private static final int WORDS = InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES | InputType.TYPE_TEXT_FLAG_AUTO_CORRECT;
    private Book.Item was;
    private String title = "", note = "";
    private LocalDate day;
    private LocalTime time;
    private When.Repeat repeat = When.Repeat.NEVER;
    private long list;
    private LinearLayout when, often;
    private final OnBackInvokedCallback back = this::leaving;
    private boolean guarded;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        overrideActivityTransition(OVERRIDE_TRANSITION_CLOSE, org.dumbify.look.R.anim.page_over, org.dumbify.look.R.anim.page_back);
        long id = getIntent().getLongExtra(ID, 0);
        was = id == 0 ? null : Book.find(this, id);
        if (id != 0 && was == null) { finish(); return; }
        if (was != null) { title = was.title(); note = was.note(); day = was.day(); time = was.time(); repeat = was.repeat(); list = was.list(); }
        else if (getIntent().getCharSequenceExtra(Intent.EXTRA_TEXT) != null) {
            String said = getIntent().getCharSequenceExtra(Intent.EXTRA_TEXT).toString().strip();
            int line = said.indexOf('\n');
            When.Found f = Locale.getDefault().getLanguage().equals("en") ? When.in(line < 0 ? said : said.substring(0, line), LocalDateTime.now()) : new When.Found(line < 0 ? said : said.substring(0, line), null, null, When.Repeat.NEVER);
            title = f.title();
            note = line < 0 ? "" : said.substring(line + 1).strip();
            day = f.day() == null ? LocalDate.now().plusDays(1) : f.day();
            time = f.time();
            repeat = f.repeat();
        }
        title(was == null ? R.string.new_one : R.string.reminder);
        LinearLayout a = panel();
        EditText t = Parts.field(this, R.string.what, title, WORDS), n = Parts.field(this, R.drawable.glyph_notes, R.string.note, note, WORDS | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        t.setTextSize(20);
        hear(t, s -> title = s);
        hear(n, s -> note = s);
        a.addView(t, box(14, 14, 14));
        LinearLayout.LayoutParams p = box(14, 10, 14);
        p.bottomMargin = dp(this, 14);
        n.setMaxLines(8);
        a.addView(n, p);
        when = panel();
        often = panel();
        when();
        often();
        LinearLayout c = panel();
        LinearLayout l = row(c, R.drawable.glyph_list, R.string.list, name(), arrow());
        l.setOnClickListener(v -> {
            List<Over.Item> all = new ArrayList<>();
            all.add(new Over.Item(0, getString(R.string.no_list), list == 0, false, () -> in(l, 0)));
            for (Book.Group g : Book.groups(this)) all.add(new Over.Item(0, g.name(), list == g.id(), false, () -> in(l, g.id())));
            Over.menu(l, all);
        });
        TextView save = Parts.pill(this, R.drawable.glyph_check, getString(R.string.save), Accent.main(), this::save);
        if (was == null) pin(save);
        else {
            LinearLayout both = new LinearLayout(this);
            both.setClipChildren(false);
            both.addView(Parts.pill(this, R.drawable.glyph_trash, getString(R.string.delete), Parts.QUIET, () -> Over.alert(this, null, getString(R.string.delete_title, was.title()), repeat.kind() == When.Kind.NEVER ? null : getString(R.string.all_times), List.of(
                    new Over.Answer(getString(R.string.keep), false, null), new Over.Answer(getString(R.string.delete), true, () -> { Book.delete(this, Set.of(was.id())); finish(); })))), new LinearLayout.LayoutParams(0, -2, 1));
            LinearLayout.LayoutParams q = new LinearLayout.LayoutParams(0, -2, 1);
            q.leftMargin = dp(this, 10);
            both.addView(save, q);
            pin(both);
        }
        if (state == null) rise();
        touched();
    }

    private String name() { Book.Group g = Book.group(this, list); return g == null ? getString(R.string.no_list) : g.name(); }
    private void in(View row, long to) { list = to; Parts.say(row.findViewById(android.R.id.summary), name()); touched(); }

    private void hear(EditText e, java.util.function.Consumer<String> set) {
        e.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) {}
            @Override public void afterTextChanged(Editable s) { set.accept(s.toString()); touched(); }
        });
    }

    // ---- When

    /** The switch has to slide over first. */
    private void again(Runnable what) { page.postDelayed(() -> { Parts.unfold(page); what.run(); }, 240); touched(); }

    private void when() {
        when.removeAllViews();
        flip(when, R.drawable.glyph_calendar, R.string.on_day, day != null, on -> { day = on ? LocalDate.now() : null; if (!on) { time = null; repeat = When.Repeat.NEVER; } again(() -> { when(); often(); }); });
        if (day == null) return;
        TextView month = Parts.heading(this, Say.month(YearMonth.from(day)));
        month.setGravity(Gravity.CENTER);
        when.addView(month, box(14, 2, 14));
        LinearLayout.LayoutParams p = box(14, 6, 14);
        p.bottomMargin = dp(this, 12);
        when.addView(new MonthView(this, day, d -> { day = d; touched(); }, to -> Parts.say(month, Say.month(to))), p);
        line(when);
        flip(when, R.drawable.glyph_clock, R.string.at_time, time != null, null, getString(R.string.in_morning, Say.time(this, Book.MORNING)), on -> { time = on ? LocalTime.now().plusHours(1).withMinute(0).withSecond(0).withNano(0) : null; again(this::when); });
        if (time == null) return;
        LinearLayout.LayoutParams q = box(14, 0, 14);
        q.bottomMargin = dp(this, 14);
        when.addView(Wheel.Row.time(this, time.getHour(), time.getMinute(), (h, m) -> { time = LocalTime.of(h, m); touched(); }), q);
    }

    private void often() {
        often.removeAllViews();
        often.setVisibility(day == null ? View.GONE : View.VISIBLE);
        if (day == null) return;
        choice(often, R.drawable.glyph_repeat, R.string.repeats, 0, new int[] {R.string.never, R.string.daily, R.string.weekly, R.string.monthly, R.string.yearly}, repeat.kind().ordinal(), i -> {
            boolean more = i > 0 != (repeat.kind() != When.Kind.NEVER) || (i == When.Kind.WEEKS.ordinal()) != (repeat.kind() == When.Kind.WEEKS) || i > 0;
            repeat = new When.Repeat(When.Kind.values()[i], 1, 0);
            if (more) again(this::often); else touched();
        });
        if (repeat.kind() == When.Kind.NEVER) return;
        line(often);
        step(often, 0, R.string.how_often, repeat.every(), 1, 99, n -> Say.repeat(this, new When.Repeat(repeat.kind(), n, 0)), n -> { repeat = new When.Repeat(repeat.kind(), n, repeat.days()); touched(); });
        if (repeat.kind() != When.Kind.WEEKS) return;
        LinearLayout days = new LinearLayout(this);
        days.setClipChildren(false);
        DayOfWeek first = WeekFields.of(Locale.getDefault()).getFirstDayOfWeek();
        for (int i = 0; i < 7; i++) {
            DayOfWeek d = first.plus(i);
            TextView t = text(this, d.getDisplayName(TextStyle.NARROW, Locale.getDefault()), 15, Parts.WHITE, 600);
            t.setGravity(Gravity.CENTER);
            t.setContentDescription(d.getDisplayName(TextStyle.FULL, Locale.getDefault()));
            Runnable show = () -> t.setBackground(Parts.round(this, on(d) ? Accent.main() : Parts.QUIET, 24));
            show.run();
            Parts.asSwitch(t, () -> on(d));
            t.setOnClickListener(v -> {
                int now = (repeat.days() == 0 ? When.bit(day.getDayOfWeek()) : repeat.days()) ^ When.bit(d);
                if (now == 0) return;                                   // on no day at all is never
                repeat = new When.Repeat(When.Kind.WEEKS, repeat.every(), now);
                show.run();
                touched();
            });
            Parts.press(t);
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, dp(this, 48), 1);
            if (i > 0) p.leftMargin = dp(this, 5);
            days.addView(t, p);
        }
        LinearLayout.LayoutParams p = box(14, 2, 14);
        p.bottomMargin = dp(this, 16);
        often.addView(days, p);
    }

    private boolean on(DayOfWeek d) { return ((repeat.days() == 0 ? When.bit(day.getDayOfWeek()) : repeat.days()) & When.bit(d)) != 0; }

    // ---- Saving

    private boolean moved() { return was == null || !java.util.Objects.equals(day, was.day()) || !java.util.Objects.equals(time, was.time()) || !repeat.equals(was.repeat()); }
    private boolean changed() { return was == null ? !title.isBlank() || !note.isBlank() : moved() || !title.equals(was.title()) || !note.equals(was.note()) || list != was.list(); }

    private void touched() {
        boolean want = changed();
        if (want == guarded) return;
        guarded = want;
        if (want) getOnBackInvokedDispatcher().registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT, back); else getOnBackInvokedDispatcher().unregisterOnBackInvokedCallback(back);
    }

    private void leaving() { Over.alert(this, null, getString(R.string.leave), null, List.of(new Over.Answer(getString(R.string.throw_away), true, this::finish), new Over.Answer(getString(R.string.save), false, this::save))); }

    private void save() {
        if (title.isBlank()) { ((ViewGroup) page.getChildAt(1)).getChildAt(0).requestFocus(); return; }
        Book.Item i = (was == null ? Book.fresh("") : was).words(title.strip(), note.strip()).in(list);
        if (moved()) {
            // The first of the days it is for, not a Tuesday that happened to be picked.
            LocalDate from = repeat.kind() == When.Kind.WEEKS && repeat.days() != 0 && day != null ? new When.Repeat(When.Kind.WEEKS, 1, repeat.days()).next(day, day.minusDays(1)) : day;
            i = i.when(from, time, repeat);
            if (i.rings() != 0 && i.rings() < System.currentTimeMillis()) i = i.said(false);             // the owner sees that it is late. No need to say so
        }
        Book.put(this, i);
        finish();
    }
}
