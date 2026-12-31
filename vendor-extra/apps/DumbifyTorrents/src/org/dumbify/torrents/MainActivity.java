package org.dumbify.torrents;

import static org.dumbify.look.Parts.dp;
import static org.dumbify.look.Parts.text;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Bundle;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.widget.EditText;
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
import java.util.Map;

/** What is being fetched, and what was. Links and files come from the owner: nothing here looks for any. */
public final class MainActivity extends GlassActivity {
    private static final int FILE = 1;
    private final Runnable told = this::fill;
    private final Map<String, Card> cards = new HashMap<>();
    private LinearLayout list;
    private TextView quiet;
    private EditText field;
    private List<String> order = List.of();

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        title(R.string.torrents, Parts.button(this, R.drawable.glyph_settings, getString(R.string.settings), () -> go(new Intent(this, SettingsActivity.class))));
        quiet = text(this, "", 17, Parts.SOFT, 500);
        page.addView(quiet, box(8, 8, 8));
        list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        list.setClipChildren(false);
        page.setClipChildren(false);
        page.addView(list, new LinearLayout.LayoutParams(-1, -2));
        LinearLayout bar = new LinearLayout(this);
        bar.setClipChildren(false);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        field = Parts.field(this, R.drawable.glyph_link, R.string.paste, "", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        field.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_GO);
        field.setMinHeight(dp(this, 54));
        field.setOnEditorActionListener((v, a, k) -> { add(); return true; });
        bar.addView(field, new LinearLayout.LayoutParams(0, -2, 1));
        ImageView[] plus = {null};
        plus[0] = Parts.button(this, R.drawable.glyph_plus, getString(R.string.add), () -> {
            if (!field.getText().toString().isBlank()) { add(); return; }
            Over.menu(plus[0], List.of(new Over.Item(R.drawable.glyph_paste, getString(R.string.from_clipboard), this::paste),
                    new Over.Item(R.drawable.glyph_file, getString(R.string.from_file), () -> startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"), FILE))));
        });
        org.dumbify.look.Pane.on(plus[0], 100, () -> Accent.main() & 0xFFFFFF | 0xE6000000);
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(dp(this, 54), dp(this, 54));
        p.leftMargin = dp(this, 10);
        bar.addView(plus[0], p);
        dock(bar);
        if (state == null) rise();
        if (state == null && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) requestPermissions(new String[] {Manifest.permission.POST_NOTIFICATIONS}, 1);
    }

    @Override protected void onStart() { super.onStart(); Engine.watch(told); Engine.look(this, ""); fill(); }
    @Override protected void onStop() { Engine.unwatch(told); super.onStop(); }

    private void go(Intent i) {
        startActivity(i);
        overrideActivityTransition(OVERRIDE_TRANSITION_OPEN, org.dumbify.look.R.anim.page_in, org.dumbify.look.R.anim.page_under);
    }

    // ---- Adding

    private void paste() {
        android.content.ClipData d = getSystemService(android.content.ClipboardManager.class).getPrimaryClip();
        CharSequence s = d == null || d.getItemCount() == 0 ? null : d.getItemAt(0).coerceToText(this);
        if (s != null) field.setText(s.toString().strip());
        add();
    }

    private void add() {
        String s = field.getText().toString().strip();
        if (s.isEmpty()) return;
        go(new Intent(this, TorrentActivity.class).setAction(Intent.ACTION_VIEW).setData(Uri.parse(s.matches("[0-9a-fA-F]{40}") ? "magnet:?xt=urn:btih:" + s : s)));
        field.setText("");
        field.clearFocus();
        if (field.getWindowInsetsController() != null) field.getWindowInsetsController().hide(android.view.WindowInsets.Type.ime());
    }

    @Override protected void onActivityResult(int code, int said, Intent i) {
        super.onActivityResult(code, said, i);
        if (code == FILE && said == RESULT_OK && i != null && i.getData() != null) go(new Intent(this, TorrentActivity.class).setAction(Intent.ACTION_VIEW).setData(i.getData()).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION));
    }

    // ---- The list

    private void fill() {
        if (!Engine.read()) return;
        List<Engine.Item> all = Engine.all();
        quiet.setText(R.string.none);
        quiet.setVisibility(all.isEmpty() ? View.VISIBLE : View.GONE);
        List<String> now = all.stream().map(Engine.Item::id).toList();
        if (!now.equals(order)) {
            if (list.isLaidOut()) Parts.unfold(page);
            order = now;
            list.removeAllViews();
            cards.keySet().retainAll(now);
            for (Engine.Item i : all) list.addView(cards.computeIfAbsent(i.id(), k -> new Card()).whole, box(0, 12, 0));
        }
        for (Engine.Item i : all) cards.get(i.id()).show(i);
    }

    private final class Card {
        final LinearLayout whole = Parts.glass(MainActivity.this);
        final TextView name = text(MainActivity.this, "", 17.5f, Parts.WHITE, 600), how = text(MainActivity.this, "", 14, Parts.SOFT, 500);
        final More.Progress far = new More.Progress(MainActivity.this);
        final ImageView button;
        Engine.Item is;

        Card() {
            MainActivity a = MainActivity.this;
            whole.setPadding(dp(a, 20), dp(a, 14), dp(a, 12), dp(a, 16));
            LinearLayout top = new LinearLayout(a);
            top.setGravity(Gravity.CENTER_VERTICAL);
            LinearLayout words = new LinearLayout(a);
            words.setOrientation(LinearLayout.VERTICAL);
            name.setMaxLines(2);
            name.setEllipsize(android.text.TextUtils.TruncateAt.MIDDLE);
            how.setFontFeatureSettings("tnum");
            words.addView(name);
            words.addView(how, box(0, 3, 0));
            top.addView(words, new LinearLayout.LayoutParams(0, -2, 1));
            button = Parts.glyph(a, R.drawable.glyph_pause, 48);
            button.setScaleType(ImageView.ScaleType.CENTER);
            button.setOnClickListener(v -> { if (is == null) return; if (is.state() == Engine.State.FAILED) Engine.again(a, is.id()); else Engine.pause(a, is.id(), is.state() != Engine.State.PAUSED); });
            Parts.press(button);
            top.addView(button);
            whole.addView(top);
            whole.addView(far, box(0, 10, 8));
            whole.setOnClickListener(v -> go(new Intent(a, TorrentActivity.class).putExtra(TorrentActivity.ID, is.id())));
            whole.setOnLongClickListener(v -> { Over.context(whole, can(a, is, null)); return true; });
            Parts.press(whole);
        }

        void show(Engine.Item i) {
            boolean first = is == null, other = first || is.state() != i.state();
            is = i;
            TorrentActivity.put(name, i.name());
            String s = Say.how(MainActivity.this, i);
            if (other && !first) Parts.say(how, s); else TorrentActivity.put(how, s);
            boolean over = i.state() == Engine.State.DONE || i.state() == Engine.State.SHARING || i.state() == Engine.State.CHOOSE;
            far.setVisibility(over ? View.GONE : View.VISIBLE);
            if (!over) far.show(i.state() == Engine.State.LOOKING || i.state() == Engine.State.MOVING ? -1 : i.part());
            how.setTextColor(i.state() == Engine.State.FAILED ? 0xFFFF9C8F : i.state() == Engine.State.CHOOSE ? Accent.light() : Parts.SOFT);
            button.setVisibility(over || i.state() == Engine.State.MOVING ? View.GONE : View.VISIBLE);
            boolean stands = i.state() == Engine.State.PAUSED || i.state() == Engine.State.FAILED;
            int g = i.state() == Engine.State.FAILED ? R.drawable.glyph_refresh : stands ? R.drawable.glyph_play : R.drawable.glyph_pause, w = i.state() == Engine.State.FAILED ? R.string.again : stands ? R.string.resume : R.string.pause;
            if (first) { button.setImageResource(g); button.setContentDescription(getString(w)); } else Parts.change(button, g, getString(w));
        }
    }

    /** What can be done with one, here and on its own page. */
    static List<Over.Item> can(Activity a, Engine.Item i, Runnable gone) {
        List<Over.Item> out = new ArrayList<>();
        out.add(new Over.Item(R.drawable.glyph_link, a.getString(R.string.copy_link), () -> a.getSystemService(android.content.ClipboardManager.class).setPrimaryClip(android.content.ClipData.newPlainText(null, "magnet:?xt=urn:btih:" + i.id() + "&dn=" + Uri.encode(i.name())))));
        boolean done = i.state() == Engine.State.DONE || i.state() == Engine.State.SHARING;
        if (done) out.add(new Over.Item(R.drawable.glyph_close, a.getString(R.string.off_list), () -> { Engine.remove(a, i.id(), false); if (gone != null) gone.run(); }));
        out.add(new Over.Item(R.drawable.glyph_trash, a.getString(done ? R.string.delete_files : R.string.remove), null, true, () -> Over.alert(a, null, a.getString(R.string.remove_title, i.name()), a.getString(done ? R.string.files_too : R.string.part_too), List.of(
                new Over.Answer(a.getString(R.string.keep), false, null), new Over.Answer(a.getString(R.string.delete), true, () -> { Engine.remove(a, i.id(), true); if (gone != null) gone.run(); })))));
        return out;
    }
}
