package org.dumbify.calendar;

import static org.dumbify.look.Parts.dp;
import static org.dumbify.look.Parts.text;

import android.Manifest;
import android.content.ContentUris;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.database.ContentObserver;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.CalendarContract;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.dumbify.look.Accent;
import org.dumbify.look.GlassActivity;
import org.dumbify.look.MonthView;
import org.dumbify.look.Parts;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.YearMonth;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** A month, and what is on the day you touch. No week view, no colours to keep track of, no invitations. */
public final class MainActivity extends GlassActivity {
    private static final String DAY = "day";
    private static final int ASK = 1;
    private final ExecutorService reader = Executors.newSingleThreadExecutor();
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Runnable read = this::read;
    private final ContentObserver changes = new ContentObserver(main) {
        @Override public void onChange(boolean self) { main.removeCallbacks(read); main.postDelayed(read, 150); }
    };
    private MonthView month;
    private TextView name, today;
    private LinearLayout list;
    private Map<LocalDate, List<Book.Item>> days = Map.of();
    private LocalDate shown, dawn;
    private boolean loaded;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        LocalDate day = state != null ? LocalDate.ofEpochDay(state.getLong(DAY)) : asked();
        boolean flat = flat();
        LinearLayout left = page, right = page;
        if (flat) {
            LinearLayout both = new LinearLayout(this);
            both.setClipChildren(false);
            left = column(both, 0);
            right = column(both, 20);
            page.addView(both);
        }
        head(left, day);
        LinearLayout sheet = Parts.glass(this);
        month = new MonthView(this, day, this::show, m -> { Parts.say(name, Say.month(m)); looks(); read(); });
        LinearLayout.LayoutParams p = box(10, flat ? 6 : 14, 10);
        p.bottomMargin = dp(this, flat ? 4 : 8);
        if (flat) {                                     // what is left of the height under the month's name
            android.view.WindowMetrics w = getWindowManager().getCurrentWindowMetrics();
            android.graphics.Insets i = w.getWindowInsets().getInsets(android.view.WindowInsets.Type.systemBars() | android.view.WindowInsets.Type.displayCutout());
            month.fit(w.getBounds().height() - i.top - i.bottom - dp(this, 20 + 48 + 4 + 10));
        }
        sheet.addView(month, p);
        left.addView(sheet, box(0, flat ? 4 : 10, 0));
        list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        right.addView(list, box(0, flat ? 0 : 6, 0));
        right.addView(Parts.pill(this, R.drawable.glyph_calendar_plus, getString(R.string.add), Accent.main(), this::add), box(0, 16, 0));
        shown = day;
        dawn = LocalDate.now();
        looks();
        if (state == null) rise();
        if (!allowed()) { ask(); if (state == null) requestPermissions(new String[] {Manifest.permission.READ_CALENDAR, Manifest.permission.WRITE_CALENDAR, Manifest.permission.POST_NOTIFICATIONS}, ASK); }
    }

    private LinearLayout column(LinearLayout in, int gap) {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1);
        p.leftMargin = dp(this, gap);
        in.addView(c, p);
        return c;
    }

    /** The month's name, the way back to today, and an arrow each way. */
    private void head(LinearLayout into, LocalDate day) {
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        name = text(this, Say.month(YearMonth.from(day)), 38, Parts.WHITE, 650);
        name.setMaxLines(1);
        name.setAutoSizeTextTypeUniformWithConfiguration(20, 38, 1, android.util.TypedValue.COMPLEX_UNIT_SP);
        name.setGravity(Gravity.CENTER_VERTICAL);
        name.setAccessibilityHeading(true);
        row.addView(name, new LinearLayout.LayoutParams(0, dp(this, flat() ? 48 : 54), 1));
        today = Parts.pill(this, getString(R.string.today), Parts.QUIET, () -> { LocalDate now = LocalDate.now(); month.go(now); show(now); });
        today.setTextSize(14);
        today.setMinHeight(dp(this, 48));
        today.setSingleLine();
        row.addView(today);
        View back = arrow(-1, R.string.before);
        row.addView(back);
        row.addView(arrow(1, R.string.after));
        into.addView(row, box(8, 0, 0));
        // Months have names of any length, so the way back to today finds its own place: as far from the last letter as from the arrow.
        Runnable middle = () -> {
            if (name.getLayout() == null || !today.isLaidOut() || today.getVisibility() != View.VISIBLE) return;
            float end = name.getLeft() + name.getPaddingLeft() + name.getLayout().getLineRight(0), arrow = back.getLeft() + dp(this, 19);        // where its line begins
            float to = (end + arrow) / 2 - (today.getLeft() + today.getWidth() / 2f);
            if (!placed) today.setTranslationX(to); else if (Math.abs(to - today.getTranslationX()) > 1) today.animate().translationX(to).setDuration(260).setInterpolator(Parts.EASE);
            placed = true;
        };
        View.OnLayoutChangeListener moved = (v, a, b, c, d, e, f, g, h) -> v.post(middle);
        name.addOnLayoutChangeListener(moved);
        today.addOnLayoutChangeListener(moved);
        name.addTextChangedListener(new android.text.TextWatcher() {
            @Override public void beforeTextChanged(CharSequence t, int a, int b, int c) {}
            @Override public void onTextChanged(CharSequence t, int a, int b, int c) {}
            @Override public void afterTextChanged(android.text.Editable t) { name.post(middle); }
        });
    }

    private boolean placed;

    private View arrow(int by, int says) {
        ImageView v = new ImageView(this);
        v.setImageResource(org.dumbify.look.R.drawable.glyph_chevron_right);
        v.setRotation(by < 0 ? 180 : 0);
        v.setScaleType(ImageView.ScaleType.CENTER);
        v.setContentDescription(getString(says));
        v.setLayoutParams(new LinearLayout.LayoutParams(dp(this, 48), dp(this, 48)));
        v.setOnClickListener(x -> month.turn(by));
        Parts.press(v);
        return v;
    }

    private void looks() {
        boolean away = !shown.equals(LocalDate.now()) || !month.month().equals(YearMonth.now());
        if (away == (today.getVisibility() == View.VISIBLE)) return;
        if (today.isLaidOut()) Parts.unfold((ViewGroup) today.getParent());
        placed = false;
        today.setVisibility(away ? View.VISIBLE : View.GONE);                 // gone, so that the month's name has the room
    }

    /** "content://com.android.calendar/time/1798600000000", or today. */
    private LocalDate asked() {
        Uri u = getIntent().getData();
        try {
            if (u != null && Intent.ACTION_VIEW.equals(getIntent().getAction())) return Instant.ofEpochMilli(ContentUris.parseId(u)).atZone(ZoneId.systemDefault()).toLocalDate();
        } catch (NumberFormatException | UnsupportedOperationException e) {
            return LocalDate.now();
        }
        return LocalDate.now();
    }

    @Override protected void onNewIntent(Intent i) {
        super.onNewIntent(i);
        setIntent(i);
        if (i.getData() != null) { month.go(asked()); show(asked()); }
    }

    @Override protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        out.putLong(DAY, shown.toEpochDay());
    }

    @Override protected void onStart() {
        super.onStart();
        if (!dawn.equals(LocalDate.now())) { recreate(); return; }        // left open overnight
        if (!allowed()) return;
        getContentResolver().registerContentObserver(CalendarContract.CONTENT_URI, true, changes);
        read();
    }

    @Override protected void onStop() {
        super.onStop();
        getContentResolver().unregisterContentObserver(changes);
    }

    @Override protected void onDestroy() {
        super.onDestroy();
        reader.shutdown();
    }

    // ---- Permission

    private boolean allowed() { return checkSelfPermission(Manifest.permission.READ_CALENDAR) == PackageManager.PERMISSION_GRANTED && checkSelfPermission(Manifest.permission.WRITE_CALENDAR) == PackageManager.PERMISSION_GRANTED; }

    private void ask() {
        list.removeAllViews();
        list.addView(text(this, getString(R.string.ask), 16, Parts.SOFT, 500), box(8, 14, 8));
        list.addView(Parts.pill(this, R.drawable.glyph_check, getString(R.string.allow), Parts.QUIET, () -> {
            if (shouldShowRequestPermissionRationale(Manifest.permission.READ_CALENDAR)) requestPermissions(new String[] {Manifest.permission.READ_CALENDAR, Manifest.permission.WRITE_CALENDAR}, ASK);
            else startActivity(new Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", getPackageName(), null)));     // Android won't ask again
        }), box(0, 12, 0));
    }

    @Override public void onRequestPermissionsResult(int code, String[] what, int[] said) {
        if (!allowed()) return;
        getContentResolver().registerContentObserver(CalendarContract.CONTENT_URI, true, changes);
        read();
    }

    // ---- Days

    private void read() {
        if (!allowed() || reader.isShutdown()) return;
        YearMonth m = month.month();
        LocalDate from = min(m.atDay(1), shown), to = max(m.atEndOfMonth(), shown);
        reader.execute(() -> {
            Map<LocalDate, List<Book.Item>> found = Book.between(this, from, to);
            main.post(() -> {
                if (!m.equals(month.month())) return;                      // already on another page
                boolean same = found.equals(days) && loaded;
                days = found;
                month.busy(found.keySet());
                if (!same) fill();
                loaded = true;
            });
        });
    }

    private static LocalDate min(LocalDate a, LocalDate b) { return a.isBefore(b) ? a : b; }
    private static LocalDate max(LocalDate a, LocalDate b) { return a.isAfter(b) ? a : b; }

    private void show(LocalDate day) {
        if (day.equals(shown) && loaded) { looks(); return; }
        shown = day;
        looks();
        if (!allowed()) return;
        list.animate().alpha(0).setDuration(110).withEndAction(() -> { fill(); list.setAlpha(1); rise(list); });
    }

    private void fill() {
        list.removeAllViews();
        list.addView(Parts.heading(this, Say.day(shown)), box(12, 14, 12));
        List<Book.Item> all = days.getOrDefault(shown, List.of());
        if (all.isEmpty()) list.addView(text(this, getString(R.string.nothing), 18, Parts.SOFT, 500), box(12, 8, 12));
        for (Book.Item i : all) item(i);
    }

    private void item(Book.Item i) {
        LinearLayout sheet = Parts.glass(this), row = new LinearLayout(this), words = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(this, 20), dp(this, 14), dp(this, 20), dp(this, 15));
        words.setOrientation(LinearLayout.VERTICAL);
        words.addView(text(this, i.title().isEmpty() ? getString(R.string.untitled) : i.title(), 18, Parts.WHITE, 600));
        String when = when(i);
        words.addView(text(this, i.place().isEmpty() ? when : when + ", " + i.place(), 14.5f, Parts.SOFT, 500), box(0, 3, 0));
        row.addView(words, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1));
        if (!i.allDay() && i.end() < System.currentTimeMillis()) words.setAlpha(.55f);          // it has been
        Parts.press(row);
        row.setOnClickListener(v -> go(EventActivity.open(this, i.id(), i.begin())));
        sheet.addView(row);
        list.addView(sheet, box(0, 10, 0));
    }

    /** Only what this day needs to know: "3:00 PM – 4:00 PM", "until 11:00 AM", "All day". */
    private String when(Book.Item i) {
        LocalDate first = Book.first(i), last = Book.last(i);
        if (i.allDay()) return first.equals(last) || last.equals(shown) ? getString(R.string.all_day) : getString(R.string.all_day) + ", " + getString(R.string.until, Say.shortDay(last));
        LocalTime a = Instant.ofEpochMilli(i.begin()).atZone(ZoneId.systemDefault()).toLocalTime(), b = Instant.ofEpochMilli(i.end()).atZone(ZoneId.systemDefault()).toLocalTime();
        if (first.equals(last)) return i.begin() == i.end() ? Say.time(this, a) : Say.time(this, a) + " – " + Say.time(this, b);
        if (shown.equals(first)) return Say.time(this, a) + ", " + getString(R.string.until, Say.shortDay(last));
        return shown.equals(last) ? getString(R.string.until, Say.time(this, b)) : getString(R.string.all_day);
    }

    private void go(Intent i) {
        startActivity(i);
        overrideActivityTransition(OVERRIDE_TRANSITION_OPEN, org.dumbify.look.R.anim.page_in, org.dumbify.look.R.anim.page_under);
    }

    private void add() {
        if (!allowed()) { ask(); return; }
        LocalTime t = shown.equals(LocalDate.now()) && LocalTime.now().getHour() < 23 ? LocalTime.of(LocalTime.now().getHour() + 1, 0) : LocalTime.of(9, 0);
        go(new Intent(this, EventActivity.class).setAction(Intent.ACTION_INSERT).putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, shown.atTime(t).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()));
    }
}
