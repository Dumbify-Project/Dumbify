package org.dumbify.notes;

import static org.dumbify.look.Parts.dp;
import static org.dumbify.look.Parts.text;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.text.format.DateUtils;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.dumbify.look.Accent;
import org.dumbify.look.GlassActivity;
import org.dumbify.look.Over;
import org.dumbify.look.Parts;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

/** All notes, pinned ones first. With TRASH, the ones thrown away. */
public final class MainActivity extends GlassActivity {
    static final String TRASH = "trash";
    private static final int OUT = 1, IN = 2;
    private final List<Object> rows = new ArrayList<>();                    // a heading is a String, a note a Note
    private final Rows adapter = new Rows();
    private final Runnable fill = this::fill;
    private EditText search;
    private TextView quiet, empty;
    private boolean trash, shown;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        trash = getIntent().getBooleanExtra(TRASH, false);
        if (trash) {
            overrideActivityTransition(OVERRIDE_TRANSITION_CLOSE, org.dumbify.look.R.anim.page_over, org.dumbify.look.R.anim.page_back);
            title(R.string.trash);
        } else {
            ImageView[] more = {null};
            more[0] = Parts.button(this, R.drawable.glyph_more, getString(R.string.more), () -> Over.menu(more[0], List.of(
                    new Over.Item(R.drawable.glyph_trash, getString(R.string.trash), () -> go(new Intent(this, MainActivity.class).putExtra(TRASH, true))),
                    new Over.Item(R.drawable.glyph_upload, getString(R.string.save_files), () -> startActivityForResult(new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("application/zip").putExtra(Intent.EXTRA_TITLE, getString(R.string.notes) + ".zip"), OUT)),
                    new Over.Item(R.drawable.glyph_download, getString(R.string.bring_files), () -> startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*").putExtra(Intent.EXTRA_MIME_TYPES, new String[] {"text/*", "application/zip"}).putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true), IN)))));
            title(R.string.notes, more[0]);
        }
        quiet = text(this, "", 17, Parts.SOFT, 500);
        page.addView(quiet, box(8, 8, 8));
        list(adapter);
        search = Parts.field(this, R.drawable.glyph_search, R.string.search, "", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        search.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH);
        search.setMinHeight(dp(this, 54));
        search.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) {}
            @Override public void afterTextChanged(Editable s) { fill(); list.setSelection(0); }
        });
        if (trash) {
            empty = Parts.pill(this, R.drawable.glyph_trash_forever, getString(R.string.empty_trash), Parts.QUIET, () -> Over.alert(this, null, getString(R.string.empty_title), getString(R.string.forever), List.of(
                    new Over.Answer(getString(R.string.keep), false, null), new Over.Answer(getString(R.string.delete), true, () -> Shelf.delete(this, Shelf.notes(true))))));
            pin(empty);
        } else {
            LinearLayout bar = new LinearLayout(this);
            bar.setClipChildren(false);
            bar.addView(search, new LinearLayout.LayoutParams(0, -2, 1));
            TextView add = Parts.pill(this, R.drawable.glyph_plus, getString(R.string.add), Accent.main(), () -> go(new Intent(this, EditActivity.class)));
            add.setMinWidth(dp(this, 104));
            add.setMinHeight(dp(this, 54));
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-2, -2);
            p.leftMargin = dp(this, 10);
            bar.addView(add, p);
            dock(bar);
        }
        if (state == null) rise();
    }

    private void go(Intent i) {
        startActivity(i);
        overrideActivityTransition(OVERRIDE_TRANSITION_OPEN, org.dumbify.look.R.anim.page_in, org.dumbify.look.R.anim.page_under);
    }

    @Override protected void onStart() { super.onStart(); Shelf.watch(this, fill); fill(); }
    @Override protected void onStop() { Shelf.unwatch(fill); super.onStop(); }

    // ---- The list

    private static String plain(String s) { return Normalizer.normalize(s, Normalizer.Form.NFD).replaceAll("\\p{M}+", "").toLowerCase(Locale.ROOT); }

    private void fill() {
        if (!Shelf.read()) return;
        String like = plain(search.getText().toString()).strip();
        List<Object> now = new ArrayList<>();
        List<Shelf.Note> all = Shelf.notes(trash);
        boolean any = !all.isEmpty();
        if (!like.isEmpty()) all.removeIf(n -> { String in = plain(n.text()); for (String w : like.split("\\s+")) if (!in.contains(w)) return true; return false; });
        boolean pinned = !trash && !all.isEmpty() && all.get(0).pinned();
        if (pinned) now.add(getString(R.string.pinned));
        for (int i = 0; i < all.size(); i++) {
            if (pinned && i > 0 && all.get(i - 1).pinned() && !all.get(i).pinned()) now.add(getString(R.string.others));
            now.add(all.get(i));
        }
        String words = !all.isEmpty() ? trash ? getString(R.string.trash_text) : "" : getString(!any ? trash ? R.string.trash_empty : R.string.none : R.string.none_found);
        quiet.setText(words);
        quiet.setVisibility(words.isEmpty() ? View.GONE : View.VISIBLE);
        if (empty != null) { empty.setEnabled(any); empty.animate().alpha(any ? 1 : .4f).setDuration(200); }
        if (now.equals(rows)) return;
        boolean first = !shown;
        shown = true;
        if (!first && list.getChildCount() > 0) Parts.unfold(list);
        rows.clear();
        rows.addAll(now);
        adapter.notifyDataSetChanged();
        if (first) { list.setAlpha(0); list.animate().alpha(1).setDuration(260); }
    }

    /** What can be done with a note, here and on its own page. @param threw runs when it went to Trash */
    static List<Over.Item> can(Activity a, Shelf.Note n, Runnable threw) {
        List<Over.Item> out = new ArrayList<>();
        if (n == null) return out;
        out.add(new Over.Item(n.pinned() ? R.drawable.glyph_pin_on : R.drawable.glyph_pin, a.getString(n.pinned() ? R.string.unpin : R.string.pin), () -> Shelf.pin(a, n, !n.pinned())));
        Intent remind = new Intent(Intent.ACTION_SEND).setType("text/plain").setPackage("org.dumbify.reminders").putExtra(Intent.EXTRA_TEXT, Lines.title(n.text()));
        if (remind.resolveActivity(a.getPackageManager()) != null) out.add(new Over.Item(R.drawable.glyph_bell, a.getString(R.string.remind), () -> a.startActivity(remind)));
        out.add(new Over.Item(R.drawable.glyph_share, a.getString(R.string.share), () -> a.startActivity(Intent.createChooser(new Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, Lines.out(n.text())), null))));
        out.add(new Over.Item(R.drawable.glyph_copy, a.getString(R.string.copy), () -> a.getSystemService(android.content.ClipboardManager.class).setPrimaryClip(android.content.ClipData.newPlainText(null, Lines.out(n.text())))));
        out.add(new Over.Item(R.drawable.glyph_trash, a.getString(R.string.to_trash), null, true, () -> { Shelf.trash(a, n, true); if (threw != null) threw.run(); }));
        return out;
    }

    private void thrown(View v, Shelf.Note n) {
        Over.context(v, List.of(new Over.Item(R.drawable.glyph_restore, getString(R.string.restore), () -> Shelf.trash(this, n, false)),
                new Over.Item(R.drawable.glyph_trash_forever, getString(R.string.delete), null, true, () -> Over.alert(this, null, getString(R.string.delete_title), getString(R.string.forever), List.of(
                        new Over.Answer(getString(R.string.keep), false, null), new Over.Answer(getString(R.string.delete), true, () -> Shelf.delete(this, List.of(n))))))));
    }

    private String when(long t) {
        return DateUtils.isToday(t) ? DateUtils.formatDateTime(this, t, DateUtils.FORMAT_SHOW_TIME) : DateUtils.formatDateTime(this, t, DateUtils.FORMAT_SHOW_DATE | DateUtils.FORMAT_ABBREV_MONTH);
    }

    private final class Rows extends BaseAdapter {
        @Override public int getCount() { return rows.size(); }
        @Override public Object getItem(int i) { return rows.get(i); }
        @Override public long getItemId(int i) { return rows.get(i).hashCode(); }
        @Override public int getViewTypeCount() { return 2; }
        @Override public int getItemViewType(int i) { return rows.get(i) instanceof String ? 0 : 1; }
        @Override public boolean areAllItemsEnabled() { return false; }
        @Override public boolean isEnabled(int i) { return false; }                // each row answers touch itself

        @Override public View getView(int i, View old, ViewGroup in) {
            MainActivity a = MainActivity.this;
            if (rows.get(i) instanceof String s) {
                TextView t = old instanceof TextView o ? o : Parts.heading(a, "");
                t.setPadding(dp(a, 36), dp(a, 18), 0, dp(a, 4));
                t.setText(s);
                return t;
            }
            Shelf.Note n = (Shelf.Note) rows.get(i);
            FrameLayout f = old instanceof FrameLayout o ? o : card();
            LinearLayout card = (LinearLayout) f.getChildAt(0);
            String title = Lines.title(n.text()), more = Lines.more(n.text());
            ((TextView) card.getChildAt(0)).setText(title);
            TextView m = (TextView) card.getChildAt(1);
            m.setText(more);
            m.setVisibility(more.isEmpty() ? View.GONE : View.VISIBLE);
            int[] ticks = Lines.count(n.text());
            ((TextView) card.getChildAt(2)).setText(when(trash ? n.trashed() : n.changed()) + (ticks[0] > 0 ? "  ·  " + getString(R.string.ticked, ticks[1], ticks[0]) : ""));
            card.setOnClickListener(v -> { if (trash) thrown(card, n); else go(new Intent(a, EditActivity.class).putExtra(EditActivity.ID, n.id())); });
            card.setOnLongClickListener(v -> { if (trash) thrown(card, n); else Over.context(card, can(a, n, null)); return true; });
            return f;
        }

        private FrameLayout card() {
            MainActivity a = MainActivity.this;
            FrameLayout f = new FrameLayout(a);
            f.setPadding(dp(a, 16), dp(a, 6), dp(a, 16), dp(a, 6));
            f.setClipChildren(false);
            f.setClipToPadding(false);
            LinearLayout card = Parts.glass(a);
            card.setPadding(dp(a, 20), dp(a, 15), dp(a, 20), dp(a, 14));
            TextView title = text(a, "", 18, Parts.WHITE, 620), more = text(a, "", 15.5f, 0xD9FFFFFF, 450), foot = text(a, "", 13.5f, Parts.SOFT, 500);
            title.setMaxLines(2);
            more.setMaxLines(3);
            for (TextView t : new TextView[] {title, more}) t.setEllipsize(android.text.TextUtils.TruncateAt.END);
            card.addView(title);
            card.addView(more, box(0, 4, 0));
            card.addView(foot, box(0, 8, 0));
            Parts.press(card);
            f.addView(card, new FrameLayout.LayoutParams(-1, -2));
            return f;
        }
    }

    // ---- Files, in and out

    @Override protected void onActivityResult(int code, int said, Intent i) {
        super.onActivityResult(code, said, i);
        if (said != RESULT_OK || i == null) return;
        if (code == OUT && i.getData() != null) { Uri to = i.getData(); List<Shelf.Note> all = Shelf.notes(false); Shelf.work(() -> out(to, all)); }
        if (code == IN) {
            List<Uri> from = new ArrayList<>();
            if (i.getClipData() != null) for (int k = 0; k < i.getClipData().getItemCount(); k++) from.add(i.getClipData().getItemAt(k).getUri()); else if (i.getData() != null) from.add(i.getData());
            Shelf.work(() -> in(from));
        }
    }

    private void told(String words) { runOnUiThread(() -> { if (!isDestroyed()) Over.alert(this, null, words, null, List.of(new Over.Answer(getString(R.string.ok), false, null))); }); }

    private void out(Uri to, List<Shelf.Note> all) {
        try (OutputStream o = getContentResolver().openOutputStream(to, "wt"); ZipOutputStream z = new ZipOutputStream(o)) {
            Set<String> names = new HashSet<>();
            for (Shelf.Note n : all) {
                String base = Lines.file(n.text()).isEmpty() ? getString(R.string.note) : Lines.file(n.text()), name = base;
                for (int k = 2; !names.add(name.toLowerCase(Locale.ROOT)); k++) name = base + " " + k;
                ZipEntry e = new ZipEntry(name + ".txt");
                e.setTime(n.changed());
                z.putNextEntry(e);
                z.write(Lines.out(n.text()).getBytes(StandardCharsets.UTF_8));
                z.closeEntry();
            }
            told(getResources().getQuantityString(R.plurals.saved, all.size(), all.size()));
        } catch (IOException | RuntimeException e) {
            android.util.Log.e("DumbifyNotes", "not written", e);
            told(getString(R.string.not_written));
        }
    }

    private void in(List<Uri> from) {
        List<Shelf.Note> found = new ArrayList<>();
        try {
            for (Uri u : from) {
                String type = getContentResolver().getType(u);
                try (InputStream i = getContentResolver().openInputStream(u)) {
                    if (i == null) continue;
                    if (type == null || !type.contains("zip")) { found(found, i.readNBytes(1 << 20), System.currentTimeMillis()); continue; }
                    ZipInputStream z = new ZipInputStream(i);
                    for (ZipEntry e = z.getNextEntry(); e != null && found.size() < 5000; e = z.getNextEntry()) if (!e.isDirectory() && e.getName().matches("(?i).*\\.(txt|md)")) found(found, z.readNBytes(1 << 20), e.getTime() > 0 ? e.getTime() : System.currentTimeMillis());
                }
            }
        } catch (IOException | RuntimeException e) {
            android.util.Log.e("DumbifyNotes", "not all read", e);
        }
        runOnUiThread(() -> { for (Shelf.Note n : found) Shelf.put(this, n); });
        told(found.isEmpty() ? getString(R.string.nothing_read) : getResources().getQuantityString(R.plurals.brought, found.size(), found.size()));
    }

    private static void found(List<Shelf.Note> into, byte[] b, long when) {
        String s = Lines.in(new String(b, StandardCharsets.UTF_8));
        if (!s.isBlank() && s.indexOf(0) < 0) into.add(new Shelf.Note(Shelf.fresh(), s, when, when, false, 0));
    }
}
