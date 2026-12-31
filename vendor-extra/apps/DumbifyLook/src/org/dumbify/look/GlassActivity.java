package org.dumbify.look;

import static org.dumbify.look.Parts.dp;
import static org.dumbify.look.Parts.text;

import android.app.Activity;
import android.graphics.drawable.Drawable;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.function.Consumer;
import java.util.function.IntConsumer;

/**
 * A page: the blurred wallpaper, a large title, and sheets of glass one under the other. Every Dumbify app's screens start here, so
 * they look, move and speak to screen readers the same way. Add to {@link GlassActivity#page}, then call {@link GlassActivity#rise()}.
 */
public abstract class GlassActivity extends Activity {
    protected LinearLayout page;
    protected ScrollView scroll;
    /** Stays at the bottom while the page scrolls, for the buttons people came for. Not there until something is added with {@link #pin}. */
    protected LinearLayout foot;
    /** Always in sight, over the tab bar if there is one, also while someone types. See {@link #dock(View)}. */
    private LinearLayout dock;
    /** The tab bar, at the very bottom where a thumb is. */
    private LinearLayout bar;
    /** Instead of the page, for what may be hundreds of rows long: see {@link #list(android.widget.BaseAdapter)}. */
    protected ListView list;
    /** All of it, for {@link Accent#flow}. */
    protected View whole;
    private int worn;
    private Wall wall;
    private boolean seen;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        Accent.load(this);
        worn = Accent.version();
        page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setClipToPadding(false);
        scroll = new ScrollView(this);
        scroll.setId(R.id.look_scroll);                     // with a name, Android remembers how far down it was
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setVerticalFadingEdgeEnabled(true);          // words dissolve before they reach the clock
        scroll.setFadingEdgeLength(dp(this, 72));
        scroll.addView(page);
        foot = new LinearLayout(this);
        foot.setOrientation(LinearLayout.VERTICAL);
        foot.setVisibility(View.GONE);
        LinearLayout all = new LinearLayout(this);
        all.setOrientation(LinearLayout.VERTICAL);
        whole = all;
        all.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
        dock = new LinearLayout(this);
        dock.setVisibility(View.GONE);
        dock.setClipChildren(false);
        dock.setClipToPadding(false);
        all.addView(dock, new LinearLayout.LayoutParams(-1, -2));
        all.addView(foot, new LinearLayout.LayoutParams(-1, -2));
        bar = new LinearLayout(this);
        bar.setVisibility(View.GONE);
        all.addView(bar, new LinearLayout.LayoutParams(-1, -2));
        all.setOnApplyWindowInsetsListener((v, insets) -> {
            android.graphics.Insets i = insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.ime() | WindowInsets.Type.displayCutout());
            if (typing != insets.isVisible(WindowInsets.Type.ime())) { typing = !typing; bars(); }
            boolean last = foot.getVisibility() == View.GONE && bar.getVisibility() == View.GONE, open = last && dock.getVisibility() == View.GONE;                      // nothing below the page
            dock.setPadding(i.left + dp(this, 16), dp(this, flat() ? 4 : 10), i.right + dp(this, 16), last ? i.bottom + dp(this, flat() ? 6 : 14) : 0);
            if (list != null) list.setPadding(0, 0, 0, open ? i.bottom + dp(this, 24) : dp(this, 16));
            page.setPadding(i.left + dp(this, 16), i.top + dp(this, flat() ? 10 : 28), i.right + dp(this, 16), open ? i.bottom + dp(this, flat() ? 10 : 24) : dp(this, 16));
            foot.setPadding(i.left + dp(this, 16), dp(this, 10), i.right + dp(this, 16), i.bottom + dp(this, 14));
            bar.setPadding(i.left + dp(this, 16), dp(this, flat() ? 4 : 10), i.right + dp(this, 16), i.bottom + dp(this, flat() ? 6 : 14));
            return WindowInsets.CONSUMED;
        });
        setContentView(all);
        if (Backdrop.on(all)) getWindow().clearFlags(android.view.WindowManager.LayoutParams.FLAG_SHOW_WALLPAPER);
        else {                                              // a wallpaper that can't be read: Android shows it, blurred, and glass is plain
            Accent.wear(all, () -> all.setBackgroundColor(Accent.deep(0x8C)));
            getWindow().setBackgroundBlurRadius(dp(this, 40));
        }
    }

    /** Back from somewhere else, perhaps from choosing another colour. */
    @Override protected void onStart() {
        super.onStart();
        Accent.load(this);
        if (worn != Accent.version()) Accent.tell(whole);
        Wall now = Wall.of(this);
        if (now != wall) { wall = now; if (seen) recreate(); }          // another wallpaper meanwhile
        seen = true;
        worn = Accent.version();
    }

    /** The phone lies on its side: every bit of height counts. */
    protected boolean flat() { return getResources().getConfiguration().orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE; }

    /** Two to five pages of one app, side by side at the bottom. Hidden while buttons are pinned there, or someone types. */
    protected Parts.Choice tabs(int[] glyphs, int[] names, int at, Parts.Choice.Pick pick) {
        Parts.Choice c = new Parts.Choice(this, glyphs, names, at, pick);
        tabbed = true;
        bar.removeAllViews();
        bar.addView(c, new LinearLayout.LayoutParams(-1, -2));
        bars();
        return c;
    }

    /** Something small that stays above the tabs, such as what is playing. Null takes it away. */
    protected void dock(View what) {
        if (what == null) { if (dock.getVisibility() == View.GONE) return; Parts.unfold((ViewGroup) dock.getParent()); dock.setVisibility(View.GONE); }
        else {
            if (what.getParent() != dock) { dock.removeAllViews(); dock.addView(what, new LinearLayout.LayoutParams(-1, -2)); }
            if (dock.getVisibility() == View.VISIBLE) return;
            Parts.unfold((ViewGroup) dock.getParent());
            dock.setVisibility(View.VISIBLE);
        }
        dock.requestApplyInsets();
    }

    private boolean tabbed, typing;

    private void bars() {
        int to = tabbed && !typing && foot.getVisibility() == View.GONE ? View.VISIBLE : View.GONE;
        if (bar.getVisibility() == to) return;
        bar.setVisibility(to);
        bar.requestApplyInsets();
    }

    /** Takes the pinned buttons away again. */
    protected void unpin() {
        if (foot.getVisibility() == View.GONE) return;
        Parts.unfold((ViewGroup) foot.getParent());
        foot.setVisibility(View.GONE);
        bars();
        foot.requestApplyInsets();
    }

    /**
     * Something of the page that stays in sight: it scrolls along until it reaches the top, and stops there, with the rest passing under
     * its glass. Add what this returns to the page, where it belongs.
     */
    protected View sticky(View what) {
        android.widget.FrameLayout root = findViewById(android.R.id.content), held = new android.widget.FrameLayout(this);
        Pane.on(held, 18, Accent::glass);
        held.addView(what);
        View place = new View(this) {
            @Override protected void onMeasure(int w, int h) {
                int wide = MeasureSpec.getSize(w);
                held.measure(MeasureSpec.makeMeasureSpec(wide, MeasureSpec.EXACTLY), MeasureSpec.UNSPECIFIED);
                setMeasuredDimension(wide, held.getMeasuredHeight());
            }
        };
        int[] at = new int[2], from = new int[2];
        android.view.ViewTreeObserver.OnPreDrawListener follow = () -> {
            place.getLocationInWindow(at);
            root.getLocationInWindow(from);
            float light = 1;
            for (android.view.ViewParent p = place.getParent(); p instanceof View v && v != root; p = v.getParent()) light *= v.getAlpha();
            if (held.getLayoutParams().width != place.getWidth()) { held.getLayoutParams().width = place.getWidth(); held.requestLayout(); }
            held.setTranslationX(at[0] - from[0]);
            held.setTranslationY(Math.max(at[1] - from[1], page.getPaddingTop() - dp(this, flat() ? 6 : 20)));
            held.setAlpha(light);
            return true;
        };
        place.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
            @Override public void onViewAttachedToWindow(View v) {
                if (held.getParent() == null) root.addView(held, new android.widget.FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
                root.getViewTreeObserver().addOnPreDrawListener(follow);
            }
            @Override public void onViewDetachedFromWindow(View v) { root.getViewTreeObserver().removeOnPreDrawListener(follow); root.post(() -> { if (!place.isAttachedToWindow()) root.removeView(held); }); }
        });
        return place;
    }

    /** Puts these in the bar at the bottom, in place of what was there. */
    protected void pin(View... what) {
        foot.removeAllViews();
        for (int i = 0; i < what.length; i++) foot.addView(what[i], box(0, i == 0 ? 0 : 10, 0));
        foot.setVisibility(View.VISIBLE);
        bars();
        foot.requestApplyInsets();
    }

    /** The page becomes the top of a list, whose rows are only made when they come into view. */
    protected ListView list(android.widget.BaseAdapter rows) {
        LinearLayout all = (LinearLayout) whole;
        scroll.removeView(page);
        all.removeView(scroll);
        list = new ListView(this);
        list.setId(R.id.look_scroll);
        list.setDivider(null);
        list.setSelector(android.R.color.transparent);
        list.setClipToPadding(false);
        list.setVerticalScrollBarEnabled(false);
        list.setVerticalFadingEdgeEnabled(true);
        list.setFadingEdgeLength(dp(this, 72));
        list.setOverscrollFooter(null);
        page.setLayoutParams(new ListView.LayoutParams(-1, -2));
        list.addHeaderView(page, null, false);
        list.setAdapter(rows);
        all.addView(list, 0, new LinearLayout.LayoutParams(-1, 0, 1));
        all.requestApplyInsets();
        return list;
    }

    /** Each block rises into place, one just after the other. */
    protected void rise() { rise(page); }

    protected void rise(ViewGroup of) {
        for (int i = 0; i < of.getChildCount(); i++) {
            View v = of.getChildAt(i);
            v.setAlpha(0);
            v.setTranslationY(dp(this, 26));
            v.animate().alpha(1).translationY(0).setStartDelay(40 + 45L * i).setDuration(420).setInterpolator(Parts.EASE);
        }
    }

    /** Side, top, side. In dp. */
    protected LinearLayout.LayoutParams box(int left, int top, int right) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        p.setMargins(dp(this, left), dp(this, top), dp(this, right), 0);
        return p;
    }

    protected void title(int name) {
        setTitle(name);
        TextView t = text(this, getString(name), 38, Parts.WHITE, 650);
        t.setAccessibilityHeading(true);
        LinearLayout.LayoutParams p = box(8, 0, 8);
        p.bottomMargin = dp(this, 8);
        page.addView(t, p);
    }

    /** The title, with a small button at the far end of its line that says a little more. */
    protected void explained(int name, int words, int label) {
        title(name);
        View t = page.getChildAt(page.getChildCount() - 1);
        ViewGroup.LayoutParams p = t.getLayoutParams();
        page.removeView(t);
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setClipChildren(false);
        row.addView(t, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        ImageView b = Parts.glyph(this, R.drawable.glyph_info, 48);
        b.setPadding(dp(this, 12), dp(this, 12), dp(this, 12), dp(this, 12));
        b.setAlpha(.8f);
        b.setContentDescription(getString(label));
        b.setTooltipText(getString(label));
        b.setOnClickListener(v -> {
            TextView w = text(this, getString(words), 16, Parts.WHITE, 500);
            w.setPadding(dp(this, 20), dp(this, 17), dp(this, 20), dp(this, 17));
            Over.popover(b, w);
        });
        Parts.press(b);
        LinearLayout.LayoutParams q = new LinearLayout.LayoutParams(dp(this, 48), dp(this, 48));
        q.topMargin = dp(this, 3);
        q.rightMargin = -dp(this, 14);                                   // the sign itself ends where the panels do, not the space around it
        ((LinearLayout.LayoutParams) p).rightMargin = 0;
        row.addView(b, q);
        page.addView(row, p);
    }

    /** The title, with round buttons after it. */
    protected void title(int name, View... buttons) {
        title(name);
        View t = page.getChildAt(page.getChildCount() - 1);
        ViewGroup.LayoutParams p = t.getLayoutParams();
        page.removeView(t);
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.addView(t, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        for (View b : buttons) {
            LinearLayout.LayoutParams q = new LinearLayout.LayoutParams(dp(this, 52), dp(this, 52));
            q.leftMargin = dp(this, 10);
            row.addView(b, q);
        }
        ((LinearLayout.LayoutParams) p).rightMargin = 0;
        page.addView(row, p);
    }

    protected void section(int name) {
        page.addView(Parts.heading(this, getString(name)), box(20, 28, 20));
    }

    protected LinearLayout panel() {
        LinearLayout panel = Parts.glass(this);
        page.addView(panel, box(0, 14, 0));
        return panel;
    }

    protected void line(LinearLayout panel) {
        View v = new View(this);
        v.setBackgroundColor(0x24FFFFFF);
        LinearLayout.LayoutParams p = box(20, 0, 20);
        p.height = dp(this, 1);
        panel.addView(v, p);
    }

    protected void space(LinearLayout panel) {
        panel.addView(new View(this), new LinearLayout.LayoutParams(1, dp(this, 20)));
    }

    protected View arrow() {
        ImageView v = new ImageView(this);
        v.setImageResource(R.drawable.glyph_chevron_right);
        v.setAlpha(.55f);
        return v;
    }

    /** A name, a quieter line under it, and maybe something at each end. */
    protected LinearLayout row(LinearLayout panel, int glyph, int name, String under, View end) {
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinimumHeight(dp(this, 60));
        row.setPadding(dp(this, 20), dp(this, 14), dp(this, 20), dp(this, 14));
        if (glyph != 0) {
            ImageView g = new ImageView(this);
            Drawable d = getDrawable(glyph);
            g.setImageDrawable(d);
            g.setId(android.R.id.icon);
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(dp(this, 24), dp(this, 24));
            p.rightMargin = dp(this, 18);
            row.addView(g, p);
        }
        LinearLayout words = new LinearLayout(this);
        words.setOrientation(LinearLayout.VERTICAL);
        words.addView(text(this, getString(name), 18, Parts.WHITE, 550));
        TextView quiet = text(this, under == null ? "" : under, 14, Parts.SOFT, 450);
        quiet.setId(android.R.id.summary);
        if (under == null) quiet.setVisibility(View.GONE);
        words.addView(quiet, box(0, 3, 0));
        row.addView(words, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        if (end != null) {
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            p.leftMargin = dp(this, 16);
            row.addView(end, p);
            Parts.press(row);
        }
        panel.addView(row);
        return row;
    }

    protected void flip(LinearLayout panel, int name, boolean start, Consumer<Boolean> set) { flip(panel, name, start, null, null, set); }

    protected void flip(LinearLayout panel, int name, boolean start, String on, String off, Consumer<Boolean> set) { flip(panel, 0, name, start, on, off, set); }

    protected void flip(LinearLayout panel, int glyph, int name, boolean start, Consumer<Boolean> set) { flip(panel, glyph, name, start, null, null, set); }

    protected void flip(LinearLayout panel, int glyph, int name, boolean start, String on, String off, Consumer<Boolean> set) {
        boolean[] now = {start};
        Parts.Toggle toggle = new Parts.Toggle(this, start);
        View row = row(panel, glyph, name, start ? on : off, toggle);
        TextView quiet = row.findViewById(android.R.id.summary);
        Parts.asSwitch(row, () -> now[0]);
        row.setOnClickListener(v -> {
            now[0] = !now[0];
            set.accept(now[0]);
            toggle.set(now[0]);
            if (on != null) Parts.say(quiet, now[0] ? on : off);
        });
    }

    /** Words with a sign before them, in line with the signs of the rows. */
    private View signed(int glyph, int name, float size) {
        TextView t = text(this, getString(name), size, Parts.WHITE, 550);
        if (glyph == 0) return t;
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.addView(Parts.glyph(this, glyph, 24));
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1);
        p.leftMargin = dp(this, 18);
        row.addView(t, p);
        return row;
    }

    protected void choice(LinearLayout panel, int name, int under, int[] names, int picked, IntConsumer pick) { choice(panel, 0, name, under, names, picked, pick); }

    protected void choice(LinearLayout panel, int glyph, int name, int under, int[] names, int picked, IntConsumer pick) {
        panel.addView(signed(glyph, name, 18), box(20, 18, 20));
        if (under != 0) panel.addView(text(this, getString(under), 14, Parts.SOFT, 450), box(glyph == 0 ? 20 : 62, 4, 20));
        LinearLayout.LayoutParams p = box(16, 14, 16);
        p.bottomMargin = dp(this, 18);
        panel.addView(new Parts.Choice(this, names, picked, pick::accept), p);
    }

    /** How many of something, with the number under the name. @param words says a number */
    protected void step(LinearLayout panel, int glyph, int name, int start, int least, int most, java.util.function.IntFunction<String> words, IntConsumer set) {
        TextView[] quiet = {null};
        LinearLayout row = row(panel, glyph, name, words.apply(start), null);
        quiet[0] = row.findViewById(android.R.id.summary);
        row.addView(new More.Stepper(this, getString(name), start, least, most, words, v -> { quiet[0].setText(words.apply(v)); set.accept(v); }));
    }

    /** One line to tick, on its own. */
    protected void tick(LinearLayout panel, int glyph, int name, boolean start, Consumer<Boolean> set) {
        boolean[] now = {start};
        More.Check box = new More.Check(this, start, false);
        View row = row(panel, glyph, name, null, box);
        Parts.asSwitch(row, () -> now[0]);
        row.setOnClickListener(v -> { now[0] = !now[0]; box.set(now[0]); set.accept(now[0]); });
    }

    /** A few lines of which one is picked, for names too long to lie side by side. */
    protected void radios(LinearLayout panel, int[] names, int picked, IntConsumer pick) {
        int[] now = {picked};
        More.Check[] all = new More.Check[names.length];
        for (int i = 0; i < names.length; i++) {
            int k = i;
            if (i > 0) line(panel);
            all[i] = new More.Check(this, i == picked, true);
            View row = row(panel, 0, names[i], null, all[i]);
            Parts.asSwitch(row, () -> now[0] == k);
            row.setOnClickListener(v -> { if (now[0] == k) return; all[now[0]].set(false); all[k].set(true); now[0] = k; pick.accept(k); });
        }
    }

    /** Panes side by side on the page itself, all as wide: the launcher's tiles, or sliders that stand. */
    protected LinearLayout beside(int gap, View... all) {
        LinearLayout row = new LinearLayout(this);
        row.setClipChildren(false);
        for (View v : all) {
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1);
            if (row.getChildCount() > 0) p.leftMargin = dp(this, gap);
            row.addView(v, p);
        }
        page.addView(row, box(0, 12, 0));
        return row;
    }

    protected void slide(LinearLayout panel, int name, float start, Consumer<Float> set) { slide(panel, 0, name, start, set); }

    protected void slide(LinearLayout panel, int glyph, int name, float start, Consumer<Float> set) {
        panel.addView(text(this, getString(name), 16, Parts.WHITE, 550), box(20, 16, 20));
        panel.addView(new Parts.Slider(this, glyph, getString(name), start, false, set), box(16, 8, 16));
    }
}
