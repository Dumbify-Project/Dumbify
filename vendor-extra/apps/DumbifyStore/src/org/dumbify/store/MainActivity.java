package org.dumbify.store;

import static org.dumbify.look.Parts.dp;

import android.Manifest;
import android.app.NotificationManager;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.os.Bundle;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.text.format.Formatter;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.dumbify.look.Accent;
import org.dumbify.look.GlassActivity;
import org.dumbify.look.More;
import org.dumbify.look.Over;
import org.dumbify.look.Parts;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** A short list of good apps, and the ones that came from here. No ratings, no charts, nothing to browse for its own sake. */
public final class MainActivity extends GlassActivity {
    /** The whole web is one tap away from everything this phone leaves out. So these are here, but not in sight, and closed again each time. */
    private static final String FOLDED = "browsers";
    private static final String[] KINDS = {"messages", "listen", "ways", "keys", "useful", FOLDED};
    private static final int[] NAMES = {R.string.messages, R.string.listen, R.string.ways, R.string.keys, R.string.useful, R.string.browsers};
    private static final Map<String, Shop.Offer> NEWER = new HashMap<>();             // found since the Store was opened
    private static long looked;

    private final List<Row> rows = new ArrayList<>();
    private final Runnable watch = this::refresh;
    private final ExecutorService asking = Executors.newFixedThreadPool(3);
    private LinearLayout body;
    private TextView news;
    private String find = "";
    private int tab;
    private boolean looking, unfolded;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        if (state != null) tab = state.getInt("tab");
        explained(R.string.store, R.string.intro, R.string.about);
        body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setClipChildren(false);
        page.addView(body, new LinearLayout.LayoutParams(-1, -2));
        tabs(new int[] {R.drawable.glyph_store, R.drawable.glyph_check_circle}, new int[] {R.string.apps, R.string.yours}, tab, this::turn);
        fill();
        if (state == null) rise();
        FreshJob.plan(this);
    }

    @Override protected void onSaveInstanceState(Bundle b) { super.onSaveInstanceState(b); b.putInt("tab", tab); }
    @Override protected void onStart() { super.onStart(); GetService.watch(watch); if (stale) { stale = false; fill(); } refresh(); look(); }
    private boolean stale;
    @Override protected void onStop() { stale = unfolded && tab == 0; unfolded = false; GetService.unwatch(watch); super.onStop(); }
    @Override protected void onDestroy() { asking.shutdownNow(); super.onDestroy(); }

    private void turn(int to) {
        if (to == tab) return;
        tab = to;
        body.animate().alpha(0).setDuration(110).withEndAction(() -> { fill(); scroll.scrollTo(0, 0); body.setAlpha(1); rise(body); });
    }

    // ---- The two pages

    private void fill() {
        body.removeAllViews();
        rows.clear();
        news = null;
        if (tab == 0) shelf(); else mine();
        refresh();
    }

    private void shelf() {
        android.widget.EditText e = Parts.field(this, R.drawable.glyph_search, R.string.search, find, InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        body.addView(sticky(e), box(0, 14, 0));
        LinearLayout list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        list.setClipChildren(false);
        body.addView(list, new LinearLayout.LayoutParams(-1, -2));
        shelves(list);
        e.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) {}
            @Override public void afterTextChanged(Editable s) {
                find = s.toString();
                Parts.unfold(list);
                list.removeAllViews();
                rows.clear();
                shelves(list);
                refresh();
            }
        });
    }

    private void shelves(LinearLayout list) {
        String want = find.trim().toLowerCase(Locale.ROOT);
        boolean shown = false;
        for (int k = 0; k < KINDS.length; k++) {
            LinearLayout panel = null;
            for (Shop.App a : Shop.all(this)) {
                if (!a.kind().equals(KINDS[k]) || !want.isEmpty() && !(a.name() + " " + a.line() + " " + getString(NAMES[k])).toLowerCase(Locale.ROOT).contains(want)) continue;
                if (panel == null && KINDS[k].equals(FOLDED)) {
                    list.addView(fold(list), box(0, 26, 0));
                    if (!unfolded) { shown = true; break; }
                    panel = Parts.glass(this);
                    list.addView(panel, box(0, 10, 0));
                } else if (panel == null) {
                    list.addView(Parts.heading(this, getString(NAMES[k])), box(20, 26, 20));
                    panel = Parts.glass(this);
                    list.addView(panel, box(0, 10, 0));
                } else line(panel);
                add(panel, a);
            }
        }
        if (rows.isEmpty() && !shown) list.addView(quiet(getString(R.string.none_found)), box(20, 28, 20));
    }

    /** One line that opens what is under it. */
    private View fold(LinearLayout list) {
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinimumHeight(dp(this, 60));
        row.setPadding(dp(this, 20), dp(this, 10), dp(this, 18), dp(this, 10));
        Parts.glaze(row);
        LinearLayout words = new LinearLayout(this);
        words.setOrientation(LinearLayout.VERTICAL);
        words.addView(Parts.text(this, getString(R.string.browsers), 18, Parts.WHITE, 550));
        words.addView(Parts.text(this, getString(R.string.browsers_text), 14, Parts.SOFT, 450), box(0, 2, 0));
        row.addView(words, new LinearLayout.LayoutParams(0, -2, 1));
        ImageView arrow = Parts.glyph(this, R.drawable.glyph_chevron_down, 24);
        arrow.setAlpha(.7f);
        arrow.setRotation(unfolded ? 180 : 0);
        row.addView(arrow);
        row.setStateDescription(getString(unfolded ? R.string.unfolded : R.string.folded));
        row.setOnClickListener(v -> {
            unfolded = !unfolded;
            arrow.animate().rotation(unfolded ? 180 : 0).setDuration(260).setInterpolator(Parts.EASE);
            v.postDelayed(() -> {
                Parts.unfold(list);
                list.removeAllViews();
                rows.clear();
                shelves(list);
                refresh();
                if (unfolded) scroll.postDelayed(() -> scroll.smoothScrollTo(0, page.getHeight()), 260);
            }, 120);
        });
        Parts.press(row);
        return row;
    }

    private void mine() {
        LinearLayout top = Parts.glass(this);
        body.addView(top, box(0, 14, 0));
        boolean on = FreshJob.on(this);
        flip(top, R.drawable.glyph_refresh, R.string.fresh, on, getString(R.string.fresh_text), getString(R.string.fresh_off), v -> FreshJob.set(this, v));
        LinearLayout panel = null;
        for (Shop.App a : Shop.all(this)) {
            if (!Shop.signed(a, Shop.here(this, a)) && GetService.state(a) == null) continue;
            if (panel == null) {
                news = quiet(getString(R.string.all_fresh));
                body.addView(news, box(20, 22, 20));
                panel = Parts.glass(this);
                body.addView(panel, box(0, 12, 0));
            } else line(panel);
            add(panel, a);
        }
        if (panel == null) body.addView(quiet(getString(R.string.none_yet)), box(20, 26, 20));
    }

    private TextView quiet(String words) { return Parts.text(this, words, 15.5f, Parts.SOFT, 470); }

    private void add(LinearLayout panel, Shop.App a) {
        GetButton b = new GetButton(this, () -> act(a));
        LinearLayout row = row(panel, a.logo(), R.string.store, "", null);
        View logo = row.findViewById(android.R.id.icon);
        LinearLayout.LayoutParams l = (LinearLayout.LayoutParams) logo.getLayoutParams();
        l.width = l.height = dp(this, 48);
        l.rightMargin = dp(this, 14);
        ViewGroup words = (ViewGroup) row.getChildAt(1);
        ((TextView) words.getChildAt(0)).setText(a.name());
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-2, -2);
        p.leftMargin = dp(this, 12);
        row.addView(b, p);
        row.setPadding(dp(this, 16), dp(this, 10), dp(this, 16), dp(this, 10));
        row.setOnClickListener(v -> about(a));
        Parts.press(row);
        rows.add(new Row(a, b, row.findViewById(android.R.id.summary)));
    }

    private record Row(Shop.App app, GetButton button, TextView under) {}

    // ---- What each one says and does

    private void refresh() {
        for (Row r : rows) show(r);
        if (sheet != null) sheet.run();
        if (news != null) {
            int n = 0;
            for (Row r : rows) if (NEWER.containsKey(r.app.id())) n++;
            Parts.say(news, getString(looking ? R.string.looking : n == 0 ? R.string.all_fresh : R.string.update) + (looking || n == 0 ? "" : ": " + n));
        }
    }

    private void show(Row r) {
        GetService.State s = GetService.state(r.app);
        paint(r.app, r.button);
        String under = s == null ? r.app.line() : switch (s.step()) {
            case WAITING -> getString(R.string.waiting);
            case GETTING -> getString(R.string.getting, Math.round(100 * s.part()) + "%");
            case CHECKING -> getString(R.string.checking);
            case INSTALLING -> getString(R.string.installing);
            case FAILED -> getString(s.problem());
        };
        // Percentages change many times a second: a fade each time would only flicker.
        if (s != null && s.step() == GetService.Step.GETTING) r.under.setText(under); else Parts.say(r.under, under);
    }

    private void paint(Shop.App a, GetButton b) {
        GetService.State s = GetService.state(a);
        if (s != null && s.step() != GetService.Step.FAILED) {
            b.show("", false, s.step() == GetService.Step.GETTING ? s.part() : 2, getString(R.string.stop) + " " + a.name());
            return;
        }
        boolean here = Shop.here(this, a) != null, newer = NEWER.containsKey(a.id());
        String word = getString(!here ? R.string.get : newer ? R.string.update : R.string.open);
        b.show(word, here && newer, -1, word + " " + a.name());
    }

    private void act(Shop.App a) {
        GetService.State s = GetService.state(a);
        if (s != null && s.step() != GetService.Step.FAILED) { if (s.step() == GetService.Step.GETTING || s.step() == GetService.Step.WAITING) GetService.stop(a); return; }
        if (Shop.here(this, a) != null && !NEWER.containsKey(a.id())) {
            Intent i = getPackageManager().getLaunchIntentForPackage(a.id());
            if (i != null) startActivity(i);
            return;
        }
        // The progress in the notifications is a courtesy. Fetching works without it.
        if (checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED && !FreshJob.kept(this).getBoolean("asked", false)) {
            FreshJob.kept(this).edit().putBoolean("asked", true).apply();
            requestPermissions(new String[] {Manifest.permission.POST_NOTIFICATIONS}, 1);
        }
        NEWER.remove(a.id());
        GetService.get(this, a);
    }

    /** Asks each app's own source, at most every ten minutes. */
    private void look() {
        if (looking || android.os.SystemClock.elapsedRealtime() - looked < 600_000 && looked != 0) return;
        List<Shop.App> ask = new ArrayList<>();
        for (Shop.App a : Shop.all(this)) if (!a.self() && Shop.signed(a, Shop.here(this, a))) ask.add(a);
        if (ask.isEmpty()) return;
        looking = true;
        refresh();
        int[] left = {ask.size()};
        boolean[] any = {false};
        for (Shop.App a : ask) asking.execute(() -> {
            Shop.Offer o = null;
            boolean ok = true;
            try { o = FreshJob.newer(this, a); } catch (java.io.IOException e) { ok = false; }
            Shop.Offer found = o;
            boolean reached = ok;
            runOnUiThread(() -> {
                any[0] |= reached;
                if (found != null) NEWER.put(a.id(), found); else if (reached) NEWER.remove(a.id());
                if (--left[0] == 0) { looking = false; if (any[0]) looked = android.os.SystemClock.elapsedRealtime(); }
                refresh();
            });
        });
    }

    // ---- One app

    private Runnable sheet;

    private void about(Shop.App a) {
        LinearLayout in = new LinearLayout(this);
        in.setOrientation(LinearLayout.VERTICAL);
        in.setClipChildren(false);
        in.setPadding(dp(this, 22), dp(this, 8), dp(this, 22), dp(this, 22));
        LinearLayout head = new LinearLayout(this);
        head.setGravity(Gravity.CENTER_VERTICAL);
        ImageView g = Parts.glyph(this, a.logo(), 60);
        head.addView(g);
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, -2, 1);
        p.leftMargin = dp(this, 16);
        head.addView(Parts.text(this, a.name(), 26, Parts.WHITE, 650), p);
        GetButton b = new GetButton(this, () -> act(a));
        head.addView(b);
        in.addView(head);
        in.addView(Parts.text(this, a.line(), 17, Parts.WHITE, 500), box(0, 14, 0));
        in.addView(quiet(getString(a.from().equals("fdroid") ? R.string.from_fdroid : R.string.from_maker)), box(0, 10, 0));
        TextView more = quiet(a.self() ? getString(R.string.self) : " ");
        in.addView(more, box(0, 4, 0));
        TextView remove = Parts.pill(this, R.drawable.glyph_trash, getString(R.string.remove), Parts.QUIET, () -> Over.alert(this, null, getString(R.string.remove_title, a.name()), getString(R.string.remove_text), List.of(
                new Over.Answer(getString(R.string.keep), false, null), new Over.Answer(getString(R.string.remove), true, () -> GetService.remove(this, a)))));
        in.addView(remove, box(0, 20, 0));
        Runnable show = () -> {
            paint(a, b);
            GetService.State s = GetService.state(a);
            if (s != null && s.step() == GetService.Step.FAILED) Parts.say(more, getString(s.problem()));
            PackageInfo i = Shop.here(this, a);
            int to = i == null ? View.GONE : View.VISIBLE;
            if (remove.getVisibility() != to) { if (in.isLaidOut()) Parts.unfold(in); remove.setVisibility(to); }
        };
        show.run();
        sheet = show;
        in.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
            @Override public void onViewAttachedToWindow(View v) {}
            @Override public void onViewDetachedFromWindow(View v) { if (sheet == show) sheet = null; }
        });
        Over.sheet(this, in);
        asking.execute(() -> {
            try {
                Shop.Offer o = Shop.offer(a);
                java.net.HttpURLConnection h = Shop.open(o.url(), 0);
                long size = h.getContentLengthLong();
                h.disconnect();
                String words = (o.version() == null ? "" : getString(R.string.version, o.version()) + ". ") + (size > 0 ? getString(R.string.size, Formatter.formatShortFileSize(this, size)) : "") + (a.self() ? ". " + getString(R.string.self) : "");
                runOnUiThread(() -> Parts.say(more, words));
            } catch (java.io.IOException e) {
                runOnUiThread(() -> Parts.say(more, getString(R.string.bad_net)));
            }
        });
    }
}
