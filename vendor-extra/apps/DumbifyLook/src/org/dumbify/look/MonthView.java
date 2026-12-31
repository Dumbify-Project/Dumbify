package org.dumbify.look;

import static org.dumbify.look.Parts.dp;

import android.content.Context;
import android.text.format.DateFormat;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.TextView;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.format.DateTimeFormatter;
import java.time.format.TextStyle;
import java.time.temporal.WeekFields;
import java.util.Locale;
import java.util.Set;
import java.util.function.Consumer;

/** One month. Tap a day, or slide sideways for the month before and after. Always the same height, so nothing below it jumps. */
public final class MonthView extends FrameLayout {
    private final Consumer<LocalDate> picked;
    private final Consumer<YearMonth> turned;
    private YearMonth month;
    private LocalDate day;
    private Set<LocalDate> busy = Set.of();
    private Page page;
    private float fromX, fromY;
    private boolean sliding;
    private int tall;

    /** @param turned hears about every other month that comes into view */
    public MonthView(Context c, LocalDate day, Consumer<LocalDate> picked, Consumer<YearMonth> turned) {
        super(c);
        this.day = day;
        this.picked = picked;
        this.turned = turned;
        month = YearMonth.from(day);
        addView(page = new Page(c));
    }

    /** Squeezes the weeks into this height, in pixels. Only for a phone on its side. */
    public MonthView fit(int height) {
        tall = height;
        requestLayout();
        return this;
    }

    public YearMonth month() { return month; }
    public LocalDate day() { return day; }

    /** The days that get a dot. */
    public void busy(Set<LocalDate> days) {
        busy = days;
        page.dots();
    }

    /** Goes to a day, turning the page if it has to. */
    public void go(LocalDate to) {
        day = to;
        if (!YearMonth.from(to).equals(month)) turn(YearMonth.from(to)); else page.choose();
    }

    public void turn(int by) { turn(month.plusMonths(by)); }

    private void turn(YearMonth to) {
        int way = to.isAfter(month) ? 1 : -1;
        Page old = page;
        month = to;
        addView(page = new Page(getContext()));
        old.animate().translationX(-way * getWidth() * .5f).alpha(0).setDuration(240).setInterpolator(Parts.EASE).withEndAction(() -> removeView(old));
        page.setTranslationX(way * getWidth() * .5f + old.getTranslationX() * .5f);
        page.setAlpha(0);
        page.animate().translationX(0).alpha(1).setDuration(340).setInterpolator(Parts.EASE);
        turned.accept(to);
    }

    @Override public boolean onInterceptTouchEvent(MotionEvent e) {
        if (e.getActionMasked() == MotionEvent.ACTION_DOWN) { fromX = e.getX(); fromY = e.getY(); sliding = false; }
        if (e.getActionMasked() == MotionEvent.ACTION_MOVE && !sliding) {
            float x = Math.abs(e.getX() - fromX);
            if (x > ViewConfiguration.get(getContext()).getScaledTouchSlop() && x > Math.abs(e.getY() - fromY) * 1.4f) {
                sliding = true;
                getParent().requestDisallowInterceptTouchEvent(true);
            }
        }
        return sliding;
    }

    @Override public boolean onTouchEvent(MotionEvent e) {
        if (e.getActionMasked() == MotionEvent.ACTION_DOWN) return true;
        if (!sliding && e.getActionMasked() == MotionEvent.ACTION_MOVE) onInterceptTouchEvent(e);
        if (!sliding) return true;
        float by = e.getX() - fromX;
        if (e.getActionMasked() == MotionEvent.ACTION_MOVE) page.setTranslationX(by * .6f);
        else if (e.getActionMasked() == MotionEvent.ACTION_UP && Math.abs(by) > dp(getContext(), 44)) turn(by < 0 ? 1 : -1);
        else page.animate().translationX(0).setDuration(260).setInterpolator(Parts.EASE);
        return true;
    }

    private final class Page extends ViewGroup {
        private static final int HEAD = 7;                      // the letters above the days
        private final int blanks;
        private final YearMonth of = month;

        Page(Context c) {
            super(c);
            Locale here = Locale.getDefault();
            DayOfWeek first = WeekFields.of(here).getFirstDayOfWeek();
            for (int i = 0; i < HEAD; i++) {
                TextView t = Parts.text(c, first.plus(i).getDisplayName(TextStyle.NARROW_STANDALONE, here), 13, Parts.SOFT, 600);
                t.setGravity(Gravity.CENTER);
                t.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
                addView(t);
            }
            blanks = Math.floorMod(of.atDay(1).getDayOfWeek().getValue() - first.getValue(), 7);
            DateTimeFormatter full = DateTimeFormatter.ofPattern(DateFormat.getBestDateTimePattern(here, "EEEEdMMMM"), here);
            for (int d = 1; d <= of.lengthOfMonth(); d++) {
                LocalDate date = of.atDay(d);
                Day v = new Day(c, String.format(here, "%d", d), date.equals(day), false);
                v.setContentDescription(full.format(date));
                v.setSelected(date.equals(day));
                v.ring(date.equals(LocalDate.now()));
                v.dot(busy.contains(date));
                Parts.press(v);
                v.setOnClickListener(x -> { day = date; choose(); picked.accept(date); });
                addView(v);
            }
        }

        void choose() {
            for (int d = 1; d <= of.lengthOfMonth(); d++) {
                Day v = (Day) getChildAt(HEAD + d - 1);
                boolean on = of.atDay(d).equals(day);
                if (on != v.isSelected()) { v.setSelected(on); v.set(on); }
            }
        }

        void dots() { for (int d = 1; d <= of.lengthOfMonth(); d++) ((Day) getChildAt(HEAD + d - 1)).dot(busy.contains(of.atDay(d))); }

        private int row() { return tall == 0 ? dp(getContext(), 48) : (tall - head()) / ((blanks + of.lengthOfMonth() + 6) / 7); }
        private int head() { return dp(getContext(), 26); }

        @Override protected void onMeasure(int w, int h) {
            int width = MeasureSpec.getSize(w), cell = MeasureSpec.makeMeasureSpec(width / 7, MeasureSpec.EXACTLY);
            for (int i = 0; i < getChildCount(); i++) getChildAt(i).measure(cell, MeasureSpec.makeMeasureSpec(i < HEAD ? head() : row(), MeasureSpec.EXACTLY));
            setMeasuredDimension(width, tall == 0 ? head() + row() * 6 : tall);
        }

        @Override protected void onLayout(boolean changed, int l, int t, int r, int b) {
            for (int i = 0; i < getChildCount(); i++) {
                View v = getChildAt(i);
                int at = i < HEAD ? i : blanks + i - HEAD, x = at % 7 * (r - l) / 7, y = i < HEAD ? 0 : head() + at / 7 * row();
                v.layout(x, y, x + v.getMeasuredWidth(), y + v.getMeasuredHeight());
            }
        }
    }
}
