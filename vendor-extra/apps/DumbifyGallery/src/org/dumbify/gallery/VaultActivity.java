package org.dumbify.gallery;

import static org.dumbify.look.Parts.dp;
import static org.dumbify.look.Parts.text;

import android.app.ActivityOptions;
import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.format.DateFormat;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.BaseAdapter;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.window.OnBackInvokedCallback;
import android.window.OnBackInvokedDispatcher;

import org.dumbify.gallery.Shots.Shot;
import org.dumbify.look.Accent;
import org.dumbify.look.GlassActivity;
import org.dumbify.look.Parts;
import org.dumbify.look.Picture;
import org.dumbify.look.PinPad;

import java.io.IOException;
import java.security.GeneralSecurityException;
import java.text.NumberFormat;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** The vault: a PIN, and behind it the pictures. No screenshots, and nothing of it in the list of recent apps. */
public final class VaultActivity extends GlassActivity {
    /** Only change the PIN. */
    static final String CHANGE = "change";
    /** What the gallery wants put in. Too long to hand over in an intent. */
    static List<Shot> waiting = List.of();

    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Runnable count = this::count;
    private final OnBackInvokedCallback back = this::stop;
    private final Rows adapter = new Rows();
    private final Set<Shot> chosen = new LinkedHashSet<>();
    private List<Shot> all = List.of();
    private List<List<Shot>> rows = List.of();
    private PinPad pad;
    private TextView note;
    private String first;                                               // the new PIN, typed once
    private boolean choosing, busy, change, sure;
    private int across;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        change = getIntent().getBooleanExtra(CHANGE, false);
        overrideActivityTransition(OVERRIDE_TRANSITION_CLOSE, org.dumbify.look.R.anim.page_over, org.dumbify.look.R.anim.page_back);
        across = flat() ? 6 : 3;
        title(R.string.vault);
        note = text(this, "", 16, Parts.SOFT, 500);
        note.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        page.addView(note, box(10, 8, 10));
        pad = new PinPad(this, Vault.SHORTEST, Vault.LONGEST, this::typed);
        page.addView(pad, box(0, 8, 0));
        list(adapter);
        look();
        if (state == null) rise();
    }

    @Override protected void onStart() {
        super.onStart();
        Vault.watch(true, false);
        look();
    }

    @Override protected void onStop() {
        super.onStop();
        Vault.watch(false, isChangingConfigurations());
        if (!Vault.isOpen()) { all = List.of(); rows = List.of(); adapter.notifyDataSetChanged(); }
    }

    @Override protected void onDestroy() {
        super.onDestroy();
        main.removeCallbacks(count);
        if (isFinishing()) waiting = List.of();                         // they changed their mind
        worker.shutdown();                                              // what is under way is finished first
    }

    /** The PIN, or the pictures. */
    private void look() {
        boolean in = Vault.isOpen() && !change;
        note.setVisibility(in ? View.VISIBLE : View.GONE);
        pad.setVisibility(in ? View.GONE : View.VISIBLE);
        first = null;
        sure = false;
        if (in) { read(); return; }
        stop();
        if (!Vault.made(this)) ask(R.string.pin_new, R.string.pin_new_text);
        else if (Vault.isOpen() && change) ask(R.string.pin_other, 0);
        else { ask(change ? R.string.pin_old : R.string.pin_enter, 0); count(); }
    }

    private void ask(int what, int under) { pad.ask(getString(what), under == 0 ? "" : getString(under)); }

    /** Counts down after too many wrong ones. */
    private void count() {
        main.removeCallbacks(count);
        if (Vault.isOpen() || !Vault.made(this)) return;
        long left = (Vault.wait(this) + 999) / 1000;
        pad.rest(left > 0);
        if (left == 0) { if (sure) pad.note(getString(R.string.pin_wrong)); return; }
        sure = true;
        pad.tick(getString(R.string.pin_wait, android.text.format.DateUtils.formatElapsedTime(left)));
        main.postDelayed(count, 1000);
    }

    private void typed(String pin) {
        if (busy) return;
        boolean choosingOne = !Vault.made(this) || Vault.isOpen() && change;
        if (choosingOne && first == null) { first = pin; ask(R.string.pin_again, 0); return; }
        if (choosingOne && !first.equals(pin)) { first = null; pad.shake(); ask(R.string.pin_new, R.string.pin_differ); return; }
        busy = true;
        pad.rest(true);
        worker.execute(() -> {
            boolean well;
            int wrong = R.string.pin_wrong;
            try {
                if (choosingOne) { Vault.pin(this, pin); well = true; } else well = Vault.unlock(this, pin);
            } catch (GeneralSecurityException | IOException e) {
                android.util.Log.e("DumbifyGallery", "the vault", e);
                well = false;
                wrong = R.string.not_done;
            }
            boolean yes = well;
            int say = wrong;
            main.post(() -> {
                busy = false;
                pad.rest(false);
                if (!yes) {
                    pad.shake();
                    pad.empty();
                    sure = true;
                    if (Vault.wait(this) > 0) count(); else pad.note(getString(say));
                    return;
                }
                if (choosingOne && change) { finish(); return; }
                if (!isStarted()) { Vault.lock(); return; }              // they left while it was being checked
                Parts.unfold(page);
                look();
            });
        });
    }

    private boolean isStarted() { return whole.getWindowVisibility() == View.VISIBLE; }

    // ---- The pictures

    private void read() {
        if (!waiting.isEmpty()) {
            List<Shot> some = waiting;
            waiting = List.of();
            work(R.string.hiding, some, true);
            return;
        }
        worker.execute(() -> {
            List<Shot> found = Vault.all(this);
            main.post(() -> {
                if (!Vault.isOpen()) return;
                all = found;
                chosen.retainAll(found);
                List<List<Shot>> lines = new ArrayList<>();
                for (int i = 0; i < found.size(); i += across) lines.add(found.subList(i, Math.min(found.size(), i + across)));
                rows = lines;
                adapter.notifyDataSetChanged();
                if (!busy && !sure) say(found.isEmpty() ? getString(R.string.vault_empty) : getResources().getQuantityString(R.plurals.in_vault, found.size(), number(found.size())));
            });
        });
    }

    private void say(String words) { Parts.say(note, words); }

    private String number(int n) { return NumberFormat.getInstance().format(n); }

    /** In, or out again. */
    private void work(int doing, List<Shot> some, boolean in) {
        if (busy) return;
        busy = true;
        stop();
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        note.setText(getString(doing, number(1), number(some.size())));
        worker.execute(() -> {
            java.util.function.IntConsumer at = i -> main.post(() -> note.setText(getString(doing, number(i), number(some.size()))));
            int n = in ? Vault.hide(this, some, at) : Vault.show(this, some, at);
            main.post(() -> {
                busy = false;
                getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
                sure = n < some.size();
                if (sure) say(getString(in ? R.string.not_hidden : R.string.not_shown, number(some.size() - n)));
                read();
            });
        });
    }

    private void tap(Picture p, Shot s) {
        if (busy) return;
        if (choosing) { choose(p, s); return; }
        Shots.shown = all;
        startActivity(new Intent(this, ViewActivity.class).putExtra(ViewActivity.AT, all.indexOf(s)), ActivityOptions.makeScaleUpAnimation(p, 0, 0, p.getWidth(), p.getHeight()).toBundle());
    }

    private void hold(Picture p, Shot s) {
        if (choosing || busy) return;
        p.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
        choosing = true;
        getOnBackInvokedDispatcher().registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT, back);
        choose(p, s);
    }

    private void choose(Picture p, Shot s) {
        if (!chosen.remove(s)) chosen.add(s);
        p.choose(chosen.contains(s), true);
        if (chosen.isEmpty()) stop(); else bar();
    }

    private void stop() {
        if (!choosing) return;
        choosing = false;
        chosen.clear();
        getOnBackInvokedDispatcher().unregisterOnBackInvokedCallback(back);
        unpin();
        adapter.notifyDataSetChanged();
    }

    private void bar() {
        if (foot.getVisibility() != View.VISIBLE) Parts.unfold((ViewGroup) foot.getParent());
        pin(words(R.plurals.chosen), MainActivity.beside(this,
                Parts.action(this, R.drawable.glyph_trash_forever, getString(R.string.delete), Parts.QUIET, this::really),
                Parts.action(this, R.drawable.glyph_unlock, getString(R.string.take_out), Accent.main(), () -> work(R.string.showing, List.copyOf(chosen), false))));
    }

    private void really() {
        pin(words(R.plurals.gone_for_good), MainActivity.beside(this,
                Parts.pill(this, R.drawable.glyph_close, getString(R.string.cancel), Parts.QUIET, this::bar),
                Parts.pill(this, R.drawable.glyph_trash_forever, getString(R.string.delete), Accent.main(), () -> { Vault.delete(this, List.copyOf(chosen)); stop(); read(); })));
    }

    private TextView words(int what) {
        TextView t = text(this, getResources().getQuantityString(what, chosen.size(), number(chosen.size())), 17, Parts.WHITE, 550);
        t.setGravity(Gravity.CENTER);
        t.setPadding(0, dp(this, 6), 0, dp(this, 4));
        return t;
    }

    private final class Rows extends BaseAdapter {
        @Override public int getCount() { return rows.size(); }
        @Override public Object getItem(int i) { return rows.get(i); }
        @Override public long getItemId(int i) { return i; }
        @Override public boolean areAllItemsEnabled() { return false; }
        @Override public boolean isEnabled(int i) { return false; }

        @Override public View getView(int i, View old, ViewGroup in) {
            VaultActivity c = VaultActivity.this;
            LinearLayout row = old instanceof LinearLayout o ? o : new LinearLayout(c);
            row.setPadding(dp(c, 16), 0, dp(c, 16), dp(c, 6));
            while (row.getChildCount() < across) {
                LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1);
                if (row.getChildCount() > 0) p.leftMargin = dp(c, 6);
                Picture one = new Picture(c, 14);
                Parts.press(one);
                row.addView(one, p);
            }
            for (int k = 0; k < across; k++) {
                Picture p = (Picture) row.getChildAt(k);
                p.setVisibility(k < rows.get(i).size() ? View.VISIBLE : View.INVISIBLE);
                if (k >= rows.get(i).size()) continue;
                Shot s = rows.get(i).get(k);
                Shots.show(c, p, s);
                p.choose(chosen.contains(s), false);
                Locale here = Locale.getDefault();
                p.setContentDescription(getString(R.string.said, getString(s.video() ? R.string.video : R.string.photo), DateTimeFormatter.ofPattern(DateFormat.getBestDateTimePattern(here, "dMMMMyjmm"), here).format(s.when())));
                p.setOnClickListener(v -> tap(p, s));
                p.setOnLongClickListener(v -> { hold(p, s); return true; });
            }
            return row;
        }
    }
}
