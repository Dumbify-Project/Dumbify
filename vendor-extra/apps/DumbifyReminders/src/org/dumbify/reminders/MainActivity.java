package org.dumbify.reminders;

import static org.dumbify.look.Parts.dp;
import static org.dumbify.look.Parts.text;

import android.Manifest;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.dumbify.look.Accent;
import org.dumbify.look.GlassActivity;
import org.dumbify.look.Over;
import org.dumbify.look.Parts;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;

/** Today, what is planned, the owner's lists, and what is done. With LIST, one of those lists by itself. */
public final class MainActivity extends GlassActivity {
    static final String LIST = "list";
    private static final long ALL = -1;
    private static final int TODAY = 0, PLANNED = 1, LISTS = 2, DONE = 3;

    private sealed interface Row {}
    private record Head(String name, boolean late) implements Row {}
    private record One(Book.Item item, boolean day, boolean list) implements Row {}
    private record Group(long id, String name, int count) implements Row {}

    private final Handler main = new Handler(Looper.getMainLooper());
    private final Runnable told = this::told;
    private final List<Row> rows = new ArrayList<>();
    private final Rows adapter = new Rows();
    /** Ticked just now. They stay for a moment, so that a slip can be taken back. */
    private final Map<Long, Runnable> leaving = new HashMap<>();
    private long list;
    private int tab;
    private TextView quiet, chip;
    private EditText field;
    private ImageView more;
    private String dropped = "";                                    // words whose day the owner didn't want to be one

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        list = getIntent().getLongExtra(LIST, 0);
        if (state != null) tab = state.getInt("tab");
        more = Parts.button(this, R.drawable.glyph_more, getString(R.string.more), () -> { List<Over.Item> can = can(); if (!can.isEmpty()) Over.menu(more, can); });
        if (list != 0) {
            overrideActivityTransition(OVERRIDE_TRANSITION_CLOSE, org.dumbify.look.R.anim.page_over, org.dumbify.look.R.anim.page_back);
            LinearLayout bar = new LinearLayout(this);
            bar.addView(Parts.button(this, R.drawable.glyph_chevron_left, getString(R.string.back), this::finish));
            bar.addView(new View(this), new LinearLayout.LayoutParams(0, 1, 1));
            bar.addView(more);
            page.addView(bar, box(0, 0, 0));
            TextView t = text(this, "", 34, Parts.WHITE, 650);
            t.setId(android.R.id.title);
            t.setAccessibilityHeading(true);
            page.addView(t, box(8, 12, 8));
            if (list == ALL) more.setVisibility(View.INVISIBLE);
        } else title(R.string.reminders, more);
        quiet = text(this, "", 17, Parts.SOFT, 500);
        page.addView(quiet, box(8, 8, 8));
        list(adapter);
        dock(writer());
        if (list == 0) tabs(new int[] {R.drawable.glyph_sun, R.drawable.glyph_calendar, R.drawable.glyph_list, R.drawable.glyph_check_circle}, new int[] {R.string.today, R.string.planned, R.string.lists, R.string.done}, tab, this::turn);
        if (state == null) rise();
        if (state == null && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) requestPermissions(new String[] {Manifest.permission.POST_NOTIFICATIONS}, 1);
    }

    @Override protected void onSaveInstanceState(Bundle b) { super.onSaveInstanceState(b); b.putInt("tab", tab); }

    @Override protected void onStart() {
        super.onStart();
        Book.watch(told);
        Remind.look(this, false);
        told();
        main.postDelayed(minute, 60_000 - System.currentTimeMillis() % 60_000 + 50);
    }

    @Override protected void onStop() {
        main.removeCallbacks(minute);
        for (Runnable r : new ArrayList<>(leaving.values())) { main.removeCallbacks(r); r.run(); }       // leaving the page doesn't undo anything
        Book.unwatch(told);
        super.onStop();
    }

    /** What is late changes by itself. */
    private final Runnable minute = new Runnable() { @Override public void run() { told(); main.postDelayed(this, 60_000 - System.currentTimeMillis() % 60_000 + 50); } };

    void go(Intent i) {
        startActivity(i);
        overrideActivityTransition(OVERRIDE_TRANSITION_OPEN, org.dumbify.look.R.anim.page_in, org.dumbify.look.R.anim.page_under);
    }

    private void turn(int to) {
        if (to == tab) { list().smoothScrollToPosition(0); return; }
        tab = to;
        guess();
        list().animate().alpha(0).setDuration(110).withEndAction(() -> {
            fill(false);
            list().setSelection(0);
            list().setTranslationY(dp(this, 18));
            list().animate().alpha(1).translationY(0).setDuration(300).setInterpolator(Parts.EASE);
        });
    }

    private android.widget.ListView list() { return super.list; }

    // ---- What the page shows

    private void told() { fill(true); }

    private void fill(boolean softly) {
        LocalDateTime at = LocalDateTime.now();
        LocalDate today = at.toLocalDate();
        List<Book.Item> open = Book.open(this);
        List<Row> now = new ArrayList<>();
        String words = "";
        if (list != 0) {
            Book.Group g = list == ALL ? null : Book.group(this, list);
            if (g == null && list != ALL) { finish(); return; }
            String name = g == null ? getString(R.string.all) : g.name();
            setTitle(name);
            ((TextView) page.findViewById(android.R.id.title)).setText(name);
            for (Book.Item i : open) if (list == ALL || i.list() == list) now.add(new One(i, true, list == ALL));
            if (now.isEmpty()) words = getString(R.string.empty_list);
        } else switch (tab) {
            case TODAY -> {
                List<Row> late = new ArrayList<>(), day = new ArrayList<>();
                for (Book.Item i : open) if (i.day() != null && !i.day().isAfter(today)) (i.day().isBefore(today) ? late : day).add(new One(i, i.day().isBefore(today), true));
                if (!late.isEmpty()) { now.add(new Head(getString(R.string.late), true)); now.addAll(late); if (!day.isEmpty()) now.add(new Head(getString(R.string.today), false)); }
                now.addAll(day);
                if (now.isEmpty()) words = getString(R.string.empty_today);
            }
            case PLANNED -> {
                LocalDate last = null;
                boolean late = false;
                for (Book.Item i : open) {
                    if (i.day() == null) continue;
                    if (i.day().isBefore(today)) { if (!late) now.add(new Head(getString(R.string.late), true)); late = true; }
                    else if (!i.day().equals(last)) now.add(new Head(Say.near(this, last = i.day()), false));
                    now.add(new One(i, i.day().isBefore(today), true));
                }
                if (now.isEmpty()) words = getString(R.string.empty_planned);
            }
            case LISTS -> {
                now.add(new Group(ALL, getString(R.string.all), open.size()));
                for (Book.Group g : Book.groups(this)) now.add(new Group(g.id(), g.name(), (int) open.stream().filter(i -> i.list() == g.id()).count()));
                now.add(new Group(0, getString(R.string.new_list), 0));
            }
            default -> {
                for (Book.Item i : Book.done(this)) now.add(new One(i, true, true));
                if (now.isEmpty()) words = getString(R.string.empty_done);
            }
        }
        quiet.setText(words);
        quiet.setVisibility(words.isEmpty() ? View.GONE : View.VISIBLE);
        boolean can = list > 0 || tab == DONE && list == 0 && !now.isEmpty();
        more.setEnabled(can);
        more.animate().alpha(can ? 1 : 0).setDuration(160);
        more.setImportantForAccessibility(can ? View.IMPORTANT_FOR_ACCESSIBILITY_YES : View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        if (now.equals(rows)) { adapter.notifyDataSetChanged(); return; }
        if (softly && list().getChildCount() > 1) Parts.unfold(list());
        rows.clear();
        rows.addAll(now);
        adapter.notifyDataSetChanged();
    }

    private List<Over.Item> can() {
        if (list > 0) {
            Book.Group g = Book.group(this, list);
            int n = (int) Book.open(this).stream().filter(i -> i.list() == list).count();
            return List.of(new Over.Item(R.drawable.glyph_edit, getString(R.string.rename), () -> name(R.string.rename, g.name(), s -> Book.rename(this, list, s))),
                    new Over.Item(R.drawable.glyph_trash, getString(R.string.delete_list), null, true, () -> Over.alert(this, null, getString(R.string.delete_title, g.name()), n == 0 ? null : getResources().getQuantityString(R.plurals.with_it, n, n), List.of(
                            new Over.Answer(getString(R.string.keep), false, null), new Over.Answer(getString(R.string.delete), true, () -> Book.drop(this, list))))));
        }
        return List.of(new Over.Item(R.drawable.glyph_trash, getString(R.string.clear_done), null, true, () -> Over.alert(this, null, getString(R.string.clear_title), getString(R.string.forever), List.of(
                new Over.Answer(getString(R.string.keep), false, null), new Over.Answer(getString(R.string.delete), true, () -> { Set<Long> ids = new HashSet<>(); for (Book.Item i : Book.done(this)) ids.add(i.id()); Book.delete(this, ids); })))));
    }

    /** Asks for a name, in a sheet over the keyboard. */
    private void name(int title, String now, Consumer<String> done) {
        LinearLayout in = new LinearLayout(this);
        in.setOrientation(LinearLayout.VERTICAL);
        in.setClipChildren(false);
        in.setPadding(dp(this, 18), dp(this, 6), dp(this, 18), dp(this, 20));
        TextView t = text(this, getString(title), 24, Parts.WHITE, 650);
        t.setAccessibilityHeading(true);
        in.addView(t, box(4, 0, 4));
        EditText e = Parts.field(this, R.string.name, now, InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        e.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_DONE);
        in.addView(e, box(0, 14, 0));
        Over[] me = {null};
        Runnable ok = () -> { String n = e.getText().toString().strip(); if (n.isEmpty()) { e.requestFocus(); return; } keys(e, false); me[0].close(); done.accept(n); };
        in.addView(Parts.pill(this, getString(R.string.save), Accent.main(), ok), box(0, 14, 0));
        e.setOnEditorActionListener((v, a, k) -> { ok.run(); return true; });
        me[0] = Over.sheet(this, in);
        e.setSelection(e.length());
        e.requestFocus();
        e.postDelayed(() -> keys(e, true), 160);
    }

    private static void keys(EditText e, boolean on) {
        if (e.getWindowInsetsController() == null) return;
        if (on) e.getWindowInsetsController().show(android.view.WindowInsets.Type.ime()); else e.getWindowInsetsController().hide(android.view.WindowInsets.Type.ime());
    }

    // ---- A new one, written where the thumb is

    private LinearLayout writer() {
        LinearLayout both = new LinearLayout(this);
        both.setOrientation(LinearLayout.VERTICAL);
        both.setClipChildren(false);
        chip = Parts.pill(this, R.drawable.glyph_bell, "", Accent.glass(), () -> { dropped = field.getText().toString(); guess(); });
        chip.setTextSize(15);
        chip.setMinHeight(dp(this, 48));
        chip.setSingleLine();
        chip.setEllipsize(android.text.TextUtils.TruncateAt.END);
        chip.setVisibility(View.GONE);
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-2, -2);
        p.bottomMargin = dp(this, 8);
        both.addView(chip, p);
        LinearLayout line = new LinearLayout(this);
        line.setClipChildren(false);
        line.setGravity(Gravity.CENTER_VERTICAL);
        field = Parts.field(this, R.string.new_one, "", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES | InputType.TYPE_TEXT_FLAG_AUTO_CORRECT);
        field.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_DONE);
        field.setMinHeight(dp(this, 54));
        field.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) {}
            @Override public void afterTextChanged(Editable s) { guess(); }
        });
        field.setOnEditorActionListener((v, a, k) -> { add(); return true; });
        line.addView(field, new LinearLayout.LayoutParams(0, -2, 1));
        ImageView plus = Parts.button(this, R.drawable.glyph_plus, getString(R.string.add), () -> { if (field.getText().toString().isBlank()) { field.requestFocus(); keys(field, true); } else add(); });
        org.dumbify.look.Pane.on(plus, 100, () -> Accent.main() & 0xFFFFFF | 0xE6000000);
        LinearLayout.LayoutParams q = new LinearLayout.LayoutParams(dp(this, 54), dp(this, 54));
        q.leftMargin = dp(this, 10);
        line.addView(plus, q);
        both.addView(line, new LinearLayout.LayoutParams(-1, -2));
        return both;
    }

    /** What was typed, and when that is. Without a day of its own, on the page for today it is for today. */
    private When.Found found() {
        String s = field.getText().toString();
        boolean english = Locale.getDefault().getLanguage().equals("en"), no = !dropped.isEmpty() && s.startsWith(dropped);
        When.Found f = english && !no ? When.in(s, LocalDateTime.now()) : new When.Found(s.strip(), null, null, When.Repeat.NEVER);
        return !f.any() && list == 0 && tab == TODAY && !no ? new When.Found(f.title(), LocalDate.now(), null, When.Repeat.NEVER) : f;
    }

    private void guess() {
        if (field.length() == 0) dropped = "";
        When.Found f = found();
        boolean on = f.any() && !f.title().isEmpty();
        if (on) {
            String r = Say.repeat(this, f.repeat()), w = Say.when(this, f.day(), f.time()) + (r.isEmpty() ? "" : "  ·  " + r);
            if (!w.contentEquals(chip.getText())) { chip.setText(w); chip.setContentDescription(getString(R.string.not_then, w)); }
        }
        if (on == (chip.getVisibility() == View.VISIBLE)) return;
        Parts.unfold((ViewGroup) chip.getParent());
        chip.setVisibility(on ? View.VISIBLE : View.GONE);
    }

    private void add() {
        When.Found f = found();
        if (f.title().isEmpty()) return;
        Book.Item i = Book.fresh(f.title()).in(Math.max(0, list));
        if (f.any()) i = i.when(f.day(), f.time(), f.repeat());
        if (i.rings() != 0 && i.time() == null && i.rings() < System.currentTimeMillis()) i = i.said(false);       // for today, made after 9: the list is enough
        dropped = "";
        field.setText("");
        Book.put(this, i);
        // It may not belong on this page. Then it is shown where it went.
        long id = i.id();
        if (rows.stream().noneMatch(r -> r instanceof One o && o.item().id() == id) && list == 0) Over.popover(field, note(i.day() == null ? getString(R.string.went_all) : getString(R.string.went_when, Say.when(this, i.day(), i.time()))));
    }

    private TextView note(String words) {
        TextView t = text(this, words, 16, Parts.WHITE, 500);
        t.setPadding(dp(this, 20), dp(this, 15), dp(this, 20), dp(this, 15));
        return t;
    }

    // ---- The rows

    private void tick(Tick t, Book.Item i) {
        Runnable gone = leaving.remove(i.id());
        if (gone != null) { main.removeCallbacks(gone); t.set(i.done() != 0, true); adapter.notifyDataSetChanged(); return; }
        t.set(i.done() == 0, true);
        Runnable r = () -> { leaving.remove(i.id()); if (i.done() == 0) Book.done(this, i.id()); else Book.undone(this, i.id()); };
        leaving.put(i.id(), r);
        main.postDelayed(r, 1600);
        adapter.notifyDataSetChanged();
    }

    private void hold(View row, Book.Item i) {
        List<Over.Item> can = new ArrayList<>();
        if (i.done() == 0) {
            LocalDate t = LocalDate.now();
            if (!t.equals(i.day())) can.add(new Over.Item(R.drawable.glyph_sun, getString(R.string.today), () -> move(i, t)));
            if (!t.plusDays(1).equals(i.day())) can.add(new Over.Item(R.drawable.glyph_chevron_right, getString(R.string.tomorrow), () -> move(i, t.plusDays(1))));
            can.add(new Over.Item(R.drawable.glyph_calendar, getString(R.string.next_week), () -> move(i, t.plusWeeks(1))));
            can.add(new Over.Item(R.drawable.glyph_edit, getString(R.string.edit), () -> edit(i)));
        }
        can.add(new Over.Item(R.drawable.glyph_trash, getString(R.string.delete), null, true, () -> Book.delete(this, Set.of(i.id()))));
        Over.context(row, can);
    }

    /** Only this time: one that repeats goes on from where it was. */
    private void move(Book.Item i, LocalDate to) {
        Book.Item n = new Book.Item(i.id(), i.title(), i.note(), to, i.time(), i.repeat(), i.began() == null ? to : i.began(), i.list(), 0, "", false, 0, i.made());
        if (n.rings() != 0 && n.rings() < System.currentTimeMillis()) n = n.said(false);
        Book.put(this, n);
    }

    private void edit(Book.Item i) { go(new Intent(this, EditActivity.class).putExtra(EditActivity.ID, i.id())); }

    private final class Rows extends BaseAdapter {
        @Override public int getCount() { return rows.size(); }
        @Override public Object getItem(int i) { return rows.get(i); }
        @Override public long getItemId(int i) { return i; }
        @Override public int getViewTypeCount() { return 3; }
        @Override public int getItemViewType(int i) { return rows.get(i) instanceof Head ? 0 : rows.get(i) instanceof One ? 1 : 2; }
        @Override public boolean areAllItemsEnabled() { return false; }
        @Override public boolean isEnabled(int i) { return false; }            // each row answers touch itself

        @Override public View getView(int i, View old, ViewGroup in) {
            MainActivity a = MainActivity.this;
            Row r = rows.get(i);
            if (r instanceof Head h) {
                TextView t = old instanceof TextView o ? o : Parts.heading(a, "");
                t.setPadding(dp(a, 28), dp(a, 18), 0, dp(a, 2));
                t.setText(h.name());
                return t;
            }
            if (r instanceof Group g) return group(g, old);
            One one = (One) r;
            Book.Item it = one.item();
            LinearLayout row = old instanceof LinearLayout o ? o : row();
            Tick t = (Tick) row.getChildAt(0);
            LinearLayout words = (LinearLayout) row.getChildAt(1);
            TextView title = (TextView) words.getChildAt(0), under = (TextView) words.getChildAt(1);
            boolean done = it.done() != 0 != leaving.containsKey(it.id()), late = it.late(LocalDateTime.now());
            if (t.is() != done || !it.equals(row.getTag())) t.set(done, false);
            row.setTag(it);
            t.setContentDescription(getString(R.string.tick, it.title()));
            t.setOnClickListener(v -> tick(t, it));
            title.setText(it.title());
            title.setTextColor(done ? 0x80FFFFFF : Parts.WHITE);
            title.setPaintFlags(done ? title.getPaintFlags() | android.graphics.Paint.STRIKE_THRU_TEXT_FLAG : title.getPaintFlags() & ~android.graphics.Paint.STRIKE_THRU_TEXT_FLAG);
            List<String> say = new ArrayList<>();
            if (it.later() != 0) say.add(getString(R.string.again_at, moment(it.later())));
            else if (it.day() != null && (one.day() || it.time() != null)) say.add(one.day() ? Say.when(a, it.day(), it.time()) : Say.time(a, it.time()));
            if (it.repeat().kind() != When.Kind.NEVER) say.add(Say.repeat(a, it.repeat()));
            Book.Group g = one.list() ? Book.group(a, it.list()) : null;
            if (g != null) say.add(g.name());
            if (!it.note().isEmpty()) say.add(it.note().replace('\n', ' '));
            under.setText(String.join("  ·  ", say));
            under.setTextColor(late && !done ? 0xFFFF9C8F : Parts.SOFT);
            under.setVisibility(say.isEmpty() ? View.GONE : View.VISIBLE);
            row.setOnClickListener(v -> { if (it.done() == 0) edit(it); else hold(row, it); });
            row.setOnLongClickListener(v -> { hold(row, it); return true; });
            return row;
        }

        private String moment(long at) { LocalDateTime t = LocalDateTime.ofInstant(java.time.Instant.ofEpochMilli(at), java.time.ZoneId.systemDefault()); return Say.when(MainActivity.this, t.toLocalDate(), t.toLocalTime()); }

        private LinearLayout row() {
            MainActivity a = MainActivity.this;
            LinearLayout row = new LinearLayout(a);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setMinimumHeight(dp(a, 62));
            row.setPadding(dp(a, 14), dp(a, 6), dp(a, 24), dp(a, 6));
            Tick t = new Tick(a);
            t.setAccessibilityDelegate(new View.AccessibilityDelegate() {
                @Override public void onInitializeAccessibilityNodeInfo(View v, android.view.accessibility.AccessibilityNodeInfo n) { super.onInitializeAccessibilityNodeInfo(v, n); n.setClassName(android.widget.CheckBox.class.getName()); n.setCheckable(true); n.setChecked(t.is() ? android.view.accessibility.AccessibilityNodeInfo.CHECKED_STATE_TRUE : android.view.accessibility.AccessibilityNodeInfo.CHECKED_STATE_FALSE); }
            });
            row.addView(t, new LinearLayout.LayoutParams(dp(a, 50), dp(a, 50)));
            LinearLayout words = new LinearLayout(a);
            words.setOrientation(LinearLayout.VERTICAL);
            TextView title = text(a, "", 17.5f, Parts.WHITE, 550), under = text(a, "", 14, Parts.SOFT, 470);
            title.setMaxLines(3);
            under.setMaxLines(2);
            for (TextView x : new TextView[] {title, under}) x.setEllipsize(android.text.TextUtils.TruncateAt.END);
            words.addView(title);
            words.addView(under, box(0, 1, 0));
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, -2, 1);
            p.leftMargin = dp(a, 6);
            row.addView(words, p);
            Parts.press(row);
            return row;
        }

        private View group(Group g, View old) {
            MainActivity a = MainActivity.this;
            LinearLayout row = (LinearLayout) old;
            if (row == null) {
                row = new LinearLayout(a);
                row.setGravity(Gravity.CENTER_VERTICAL);
                row.setMinimumHeight(dp(a, 64));
                row.setPadding(dp(a, 26), dp(a, 8), dp(a, 28), dp(a, 8));
                row.addView(Parts.glyph(a, R.drawable.glyph_list, 24));
                LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, -2, 1);
                p.leftMargin = dp(a, 18);
                row.addView(text(a, "", 18, Parts.WHITE, 560), p);
                row.addView(text(a, "", 16, Parts.SOFT, 550));
                Parts.press(row);
            }
            ((ImageView) row.getChildAt(0)).setImageResource(g.id() == ALL ? R.drawable.glyph_tray : g.id() == 0 ? R.drawable.glyph_plus : R.drawable.glyph_list);
            ((TextView) row.getChildAt(1)).setText(g.name());
            ((TextView) row.getChildAt(2)).setText(g.count() == 0 ? "" : String.valueOf(g.count()));
            row.setOnClickListener(v -> { if (g.id() == 0) name(R.string.new_list, "", n -> Book.group(a, n)); else go(new Intent(a, MainActivity.class).putExtra(LIST, g.id())); });
            return row;
        }
    }
}
