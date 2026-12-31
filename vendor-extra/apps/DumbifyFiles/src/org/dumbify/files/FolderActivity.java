package org.dumbify.files;

import static org.dumbify.look.Parts.dp;
import static org.dumbify.look.Parts.text;

import android.content.ClipData;
import android.content.Intent;
import android.graphics.Bitmap;
import android.media.ThumbnailUtils;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.text.TextUtils;
import android.text.format.DateUtils;
import android.text.format.Formatter;
import android.util.Log;
import android.util.LruCache;
import android.util.Size;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.BaseAdapter;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.window.OnBackInvokedCallback;
import android.window.OnBackInvokedDispatcher;

import org.dumbify.look.Accent;
import org.dumbify.look.GlassActivity;
import org.dumbify.look.Pane;
import org.dumbify.look.Parts;
import org.dumbify.look.Picture;

import java.io.File;
import java.io.IOException;
import java.text.Collator;
import java.text.NumberFormat;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** One folder, or Trash. Tap to open, hold to choose several. */
public final class FolderActivity extends GlassActivity {
    static final String PATH = "path", NAME = "name";
    private static final int BY_NAME = 0, BY_DATE = 1;

    /** One line. Kept as it was read, so that drawing never has to look at the storage. */
    private record Thing(File file, Box.Gone gone, String name, boolean folder, long size, long date, int inside) {
        Object key() { return file != null ? file : gone.uri(); }
        @Override public boolean equals(Object o) { return o instanceof Thing t && t.key().equals(key()) && t.size == size && t.date == date && t.inside == inside; }
        @Override public int hashCode() { return key().hashCode(); }
    }

    /** Picked up, on the way to another folder. */
    private static List<File> carried = List.of();
    private static boolean moving;
    /** One thing after another, and what has begun is finished, whichever page is open. */
    private static final ExecutorService WORK = Executors.newSingleThreadExecutor();
    private static final ExecutorService SMALL = Executors.newFixedThreadPool(2);
    private static final LruCache<File, Bitmap> KEPT = new LruCache<>((int) (Runtime.getRuntime().maxMemory() / 10)) {
        @Override protected int sizeOf(File f, Bitmap b) { return b.getByteCount(); }
    };

    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService reader = Executors.newSingleThreadExecutor();
    private final OnBackInvokedCallback back = this::closed;
    private final Rows adapter = new Rows();
    private final Set<Object> chosen = new LinkedHashSet<>();
    private List<Thing> things = List.of();
    private File here;                                                  // null: Trash
    private EditText search, name;
    private TextView note;
    private volatile int asked;                                         // counts searches, so that an old one stops
    private boolean busy, catching, loaded;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        overrideActivityTransition(OVERRIDE_TRANSITION_CLOSE, org.dumbify.look.R.anim.page_over, org.dumbify.look.R.anim.page_back);
        String p = getIntent().getStringExtra(PATH), n = getIntent().getStringExtra(NAME);
        here = p == null ? null : new File(p);
        if (here == null) title(R.string.trash);
        else title(R.string.files, Parts.button(this, R.drawable.glyph_sort, getString(R.string.sort), this::sort), Parts.button(this, R.drawable.glyph_folder_plus, getString(R.string.new_folder), () -> naming(null)));
        if (here != null) {
            TextView t = (TextView) ((ViewGroup) page.getChildAt(0)).getChildAt(0);
            String called = n != null ? n : here.getName().equals("Download") ? getString(R.string.downloads) : here.getName();
            t.setText(called);
            t.setTextSize(called.length() > 14 ? 26 : 34);
            t.setMaxLines(2);
            t.setEllipsize(TextUtils.TruncateAt.END);
            setTitle(called);
            search = Parts.field(this, R.drawable.glyph_search, R.string.search, "", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
            search.addTextChangedListener(new android.text.TextWatcher() {
                @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
                @Override public void onTextChanged(CharSequence s, int a, int b, int c) {}
                @Override public void afterTextChanged(android.text.Editable s) { read(); }
            });
            page.addView(search, box(0, 10, 0));
        }
        note = text(this, "", 16, Parts.SOFT, 500);
        note.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        note.setVisibility(View.GONE);
        LinearLayout.LayoutParams q = box(10, 14, 10);
        q.bottomMargin = dp(this, 6);
        page.addView(note, q);
        page.addView(new View(this), new LinearLayout.LayoutParams(1, dp(this, 10)));
        list(adapter);
        if (state == null) rise();
    }

    @Override protected void onStart() {
        super.onStart();
        if (here != null && !here.isDirectory()) { finish(); return; }
        read();
        bar();
    }

    @Override protected void onDestroy() {
        super.onDestroy();
        asked++;
        reader.shutdownNow();
    }

    private void say(String words) {
        note.setText(words);
        note.setVisibility(words.isEmpty() ? View.GONE : View.VISIBLE);
    }

    private String many(int what, int n) { return getResources().getQuantityString(what, n, NumberFormat.getInstance().format(n)); }

    // ---- What is in it

    private void read() {
        int mine = ++asked;
        String what = search == null ? "" : search.getText().toString().trim().toLowerCase(Locale.getDefault());
        int order = getPreferences().getInt("sort", BY_NAME);
        reader.execute(() -> {
            List<Thing> found = new ArrayList<>();
            boolean shut = false;
            if (here == null) for (Box.Gone g : Box.trash(this)) found.add(new Thing(null, g, g.name(), false, g.size(), 0, 0));
            else if (!what.isEmpty()) Box.search(here, what, f -> { if (found.size() < 500) found.add(thing(f)); }, () -> mine == asked && found.size() < 500);
            else {
                File[] all = here.listFiles();
                shut = all == null;
                if (all != null) for (File f : all) if (!f.isHidden()) found.add(thing(f));
            }
            Collator c = Collator.getInstance();
            Comparator<Thing> by = order == BY_DATE ? Comparator.comparingLong(Thing::date).reversed() : order == BY_NAME ? (a, b) -> c.compare(a.name, b.name) : Comparator.comparingLong(Thing::size).reversed();
            if (here != null) found.sort(Comparator.comparing((Thing t) -> !t.folder).thenComparing(by));
            boolean closed = shut;
            main.post(() -> {
                if (mine != asked) return;
                if (!busy) say(closed ? getString(R.string.closed) : !found.isEmpty() ? here == null ? getString(R.string.trash_text) : "" : getString(here == null ? R.string.trash_empty : what.isEmpty() ? R.string.empty : R.string.none_found));
                if (!found.equals(things)) { things = found; adapter.notifyDataSetChanged(); }
                if (chosen.retainAll(found.stream().map(Thing::key).toList()) && catching) bar();
                if (!loaded) { list.setAlpha(0); list.animate().alpha(1).setDuration(260); }
                loaded = true;
            });
        });
    }

    private android.content.SharedPreferences getPreferences() { return getSharedPreferences("files", MODE_PRIVATE); }

    private static Thing thing(File f) {
        boolean folder = f.isDirectory();
        String[] in = folder ? f.list((d, n) -> !n.startsWith(".")) : null;
        return new Thing(f, null, f.getName(), folder, folder ? 0 : f.length(), f.lastModified(), folder ? in == null ? -1 : in.length : 0);
    }

    private void sort() {
        int to = (getPreferences().getInt("sort", BY_NAME) + 1) % 3;
        getPreferences().edit().putInt("sort", to).apply();
        list.animate().alpha(0).setDuration(110).withEndAction(() -> { loaded = false; read(); });
        passing(getString(to == BY_NAME ? R.string.by_name : to == BY_DATE ? R.string.by_date : R.string.by_size));
    }

    /** Says something for a moment, at the bottom, where nothing jumps for it. */
    private void passing(String words) {
        if (catching || !carried.isEmpty() || busy) return;
        if (foot.getVisibility() != View.VISIBLE) Parts.unfold((ViewGroup) foot.getParent());
        TextView t = words(words);
        pin(t);
        main.postDelayed(() -> { if (t.getParent() == foot) closed(); }, 1800);
    }

    // ---- Touching

    private void tap(Thing t) {
        if (busy) return;
        if (catching || here == null) { choose(t); return; }
        if (t.folder) {
            startActivity(new Intent(this, FolderActivity.class).putExtra(PATH, t.file.getPath()));
            overrideActivityTransition(OVERRIDE_TRANSITION_OPEN, org.dumbify.look.R.anim.page_in, org.dumbify.look.R.anim.page_under);
            return;
        }
        if (!carried.isEmpty()) return;
        Intent i = new Intent(Intent.ACTION_VIEW).setDataAndType(HandProvider.uri(t.file), HandProvider.type(this, t.name)).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        if (zip(t)) { choose(t); return; }                               // what one wants of those is to unpack them
        try { startActivity(i); } catch (android.content.ActivityNotFoundException | SecurityException e) { passing(getString(R.string.no_app)); }
    }

    private static boolean zip(Thing t) { return t.name.toLowerCase(Locale.ROOT).endsWith(".zip"); }

    private void choose(Thing t) {
        if (busy || !carried.isEmpty()) return;
        if (!catching) {
            catching = true;
            getOnBackInvokedDispatcher().registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT, back);
        }
        if (!chosen.remove(t.key())) chosen.add(t.key());
        adapter.notifyDataSetChanged();
        if (chosen.isEmpty()) closed(); else bar();
    }

    private List<Thing> chosen() { return things.stream().filter(t -> chosen.contains(t.key())).toList(); }

    private void closed() {
        if (catching) getOnBackInvokedDispatcher().unregisterOnBackInvokedCallback(back);
        catching = false;
        name = null;
        chosen.clear();
        adapter.notifyDataSetChanged();
        if (!carried.isEmpty()) { bar(); return; }
        unpin();
    }

    private TextView words(String s) {
        TextView t = text(this, s, 17, Parts.WHITE, 550);
        t.setGravity(Gravity.CENTER);
        t.setPadding(0, dp(this, 6), 0, dp(this, 4));
        return t;
    }

    private LinearLayout beside(View... all) {
        LinearLayout row = new LinearLayout(this);
        for (View v : all) {
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1);
            if (row.getChildCount() > 0) p.leftMargin = dp(this, 8);
            row.addView(v, p);
        }
        return row;
    }

    private TextView action(int glyph, int words, int color, Runnable run) { return Parts.action(this, glyph, getString(words), color, run); }
    private TextView pill(int glyph, int words, int color, Runnable run) { return Parts.pill(this, glyph, getString(words), color, run); }

    /** What can be done with what is chosen, or with what is being carried. */
    private void bar() {
        if (busy) return;
        if (!catching && carried.isEmpty()) return;
        if (foot.getVisibility() != View.VISIBLE) Parts.unfold((ViewGroup) foot.getParent());
        name = null;
        if (!carried.isEmpty()) {
            pin(words(getString(R.string.to_where)), beside(pill(R.drawable.glyph_close, R.string.cancel, Parts.QUIET, () -> { carried = List.of(); closed(); }),
                    pill(R.drawable.glyph_paste, moving ? R.string.move_here : R.string.copy_here, Accent.main(), this::drop)));
            return;
        }
        List<Thing> now = chosen();
        TextView head = words(many(R.plurals.chosen, now.size()));
        if (here == null) {
            pin(head, beside(action(R.drawable.glyph_trash_forever, R.string.delete, Parts.QUIET, () -> sure(R.plurals.gone_for_good, now.size(), () -> work(now, t -> Box.forGood(this, t.gone)))),
                    action(R.drawable.glyph_restore, R.string.restore, Accent.main(), () -> work(now, t -> Box.restore(this, t.gone)))));
            return;
        }
        boolean one = now.size() == 1;
        List<File> files = now.stream().map(Thing::file).toList();
        LinearLayout first = beside(action(R.drawable.glyph_copy, R.string.copy, Parts.QUIET, () -> carry(files, false)), action(R.drawable.glyph_move, R.string.move, Parts.QUIET, () -> carry(files, true)),
                one ? action(R.drawable.glyph_edit, R.string.rename, Parts.QUIET, () -> naming(now.get(0))) : action(R.drawable.glyph_archive, R.string.pack, Parts.QUIET, () -> pack(files)));
        TextView last = one && zip(now.get(0)) ? action(R.drawable.glyph_archive, R.string.unpack, Accent.main(), () -> work(now, t -> { Box.unpack(this, t.file); return true; }))
                : now.stream().anyMatch(Thing::folder) ? action(R.drawable.glyph_archive, R.string.pack, Accent.main(), () -> pack(files)) : action(R.drawable.glyph_share, R.string.share, Accent.main(), () -> share(now));
        LinearLayout second = beside(action(R.drawable.glyph_trash, R.string.delete, Parts.QUIET, () -> sure(R.plurals.to_trash, now.size(), () -> work(now, t -> { Box.trash(this, t.file); return true; }))), last);
        pin(head, first, second);
    }

    private void sure(int what, int n, Runnable yes) {
        pin(words(many(what, n)), beside(pill(R.drawable.glyph_close, R.string.cancel, Parts.QUIET, this::bar), pill(here == null ? R.drawable.glyph_trash_forever : R.drawable.glyph_trash, R.string.delete, Accent.main(), yes)));
    }

    private void carry(List<File> some, boolean move) {
        carried = List.copyOf(some);
        moving = move;
        closed();
    }

    private void drop() {
        List<File> some = carried;
        for (File f : some) if (Box.within(here, f)) { passingOver(getString(R.string.inside)); return; }
        carried = List.of();
        boolean move = moving;
        work(some, f -> { if (move) Box.move(this, f, here); else Box.copy(this, f, here); return true; });
    }

    private void passingOver(String words) { ((TextView) foot.getChildAt(0)).setText(words); }

    private void pack(List<File> some) {
        String n = some.size() == 1 ? some.get(0).getName() + ".zip" : getString(R.string.archive);
        work(List.of(some), all -> { Box.pack(this, all, here, n); return true; });
    }

    private void share(List<Thing> some) {
        ArrayList<Uri> uris = new ArrayList<>();
        ClipData clip = null;
        String type = null;
        for (Thing t : some) {
            Uri u = HandProvider.uri(t.file);
            uris.add(u);
            if (clip == null) clip = ClipData.newRawUri(null, u); else clip.addItem(new ClipData.Item(u));
            String is = HandProvider.type(this, t.name);
            type = type == null || type.equals(is) ? is : type.split("/")[0].equals(is.split("/")[0]) ? is.split("/")[0] + "/*" : "*/*";
        }
        Intent i = uris.size() == 1 ? new Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_STREAM, uris.get(0)) : new Intent(Intent.ACTION_SEND_MULTIPLE).putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris);
        i.setType(type).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION).setClipData(clip);
        startActivity(Intent.createChooser(i, null));
        closed();
    }

    /** @param t what to rename, or null for a new folder */
    private void naming(Thing t) {
        if (busy || !carried.isEmpty() || t == null && catching) return;
        if (foot.getVisibility() != View.VISIBLE) Parts.unfold((ViewGroup) foot.getParent());
        if (t == null) { catching = true; getOnBackInvokedDispatcher().registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT, back); }
        TextView head = words(getString(t == null ? R.string.new_folder : R.string.rename));
        name = Parts.field(this, t == null || t.folder ? R.drawable.glyph_folder : R.drawable.glyph_file, R.string.name, t == null ? "" : t.name, InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        EditText e = name;
        pin(head, e, beside(pill(R.drawable.glyph_close, R.string.cancel, Parts.QUIET, this::closed), pill(R.drawable.glyph_check, t == null ? R.string.make : R.string.save, Accent.main(), () -> {
            String n = e.getText().toString().trim();
            if (n.isEmpty() || n.contains("/") || n.equals(".") || n.equals("..")) { Parts.say(head, getString(R.string.bad_name)); return; }
            if (t != null && n.equals(t.name)) { closed(); return; }
            File to = new File(t == null ? here : t.file.getParentFile(), n);
            if (to.exists() && (t == null || !n.equalsIgnoreCase(t.name))) { Parts.say(head, getString(R.string.taken)); return; }
            work(List.of(n), x -> { if (t == null) return to.mkdir(); Box.rename(this, t.file, x); return true; });
        })));
        e.requestFocus();
        int dot = t == null || t.folder ? -1 : t.name.lastIndexOf('.');
        e.setSelection(0, dot > 0 ? dot : e.length());                   // what it ends in stays, unless one means to change it
        e.postDelayed(() -> getSystemService(android.view.inputmethod.InputMethodManager.class).showSoftInput(e, 0), 250);
    }

    private interface Job<T> { boolean with(T one) throws IOException; }

    private <T> void work(List<T> some, Job<T> job) {
        if (busy) return;
        busy = true;
        if (catching) getOnBackInvokedDispatcher().unregisterOnBackInvokedCallback(back);
        catching = false;
        chosen.clear();
        name = null;
        adapter.notifyDataSetChanged();
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        TextView head = words(getString(R.string.working));
        pin(head);
        NumberFormat f = NumberFormat.getInstance();
        WORK.execute(() -> {
            int well = 0, at = 0;
            boolean full = false;
            for (T one : some) {
                String n = getString(R.string.done_some, f.format(++at), f.format(some.size()));
                if (some.size() > 1) main.post(() -> head.setText(n));
                try {
                    if (job.with(one)) well++;
                } catch (Box.Full e) {
                    full = true;
                    break;
                } catch (IOException | RuntimeException e) {
                    Log.w("DumbifyFiles", "not done", e);
                }
            }
            String said = full ? getString(R.string.no_room) : well < some.size() ? getString(R.string.not_done) : "";
            main.post(() -> {
                busy = false;
                if (isDestroyed()) return;
                getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
                closed();
                read();
                if (!said.isEmpty()) main.postDelayed(() -> passing(said), 320);
            });
        });
    }

    // ---- The rows

    private int glyph(Thing t) {
        if (t.folder) return R.drawable.glyph_folder;
        String type = t.gone != null && t.gone.type() != null ? t.gone.type() : HandProvider.type(this, t.name);
        if (type.startsWith("image/")) return R.drawable.glyph_photo;
        if (type.startsWith("video/")) return R.drawable.glyph_video;
        if (type.startsWith("audio/")) return R.drawable.glyph_music;
        if (type.startsWith("text/") || type.contains("pdf") || type.contains("document") || type.contains("epub")) return R.drawable.glyph_document;
        if (type.contains("zip") || type.contains("compressed") || type.contains("-tar")) return R.drawable.glyph_archive;
        return type.contains("android.package") ? R.drawable.glyph_app : R.drawable.glyph_file;
    }

    private String under(Thing t) {
        if (t.folder) return t.inside < 0 ? getString(R.string.closed) : many(R.plurals.things, t.inside);
        String size = Formatter.formatShortFileSize(this, t.size);
        if (t.gone != null) return size;
        String date = DateUtils.formatDateTime(this, t.date, DateUtils.FORMAT_SHOW_DATE | DateUtils.FORMAT_ABBREV_MONTH);
        String from = search != null && search.length() > 0 && t.file.getParentFile() != null && !t.file.getParentFile().equals(here) ? t.file.getParentFile().getName() : date;
        return getString(R.string.under, size, from);
    }

    private final class Rows extends BaseAdapter {
        @Override public int getCount() { return things.size(); }
        @Override public Object getItem(int i) { return things.get(i); }
        @Override public long getItemId(int i) { return i; }
        @Override public boolean areAllItemsEnabled() { return false; }
        @Override public boolean isEnabled(int i) { return false; }

        @Override public View getView(int i, View old, ViewGroup in) {
            FolderActivity c = FolderActivity.this;
            FrameLayout cell = old instanceof FrameLayout o ? o : cell();
            LinearLayout row = (LinearLayout) cell.getChildAt(0);
            Thing t = things.get(i);
            boolean on = chosen.contains(t.key());
            FrameLayout sign = (FrameLayout) row.getChildAt(0);
            ImageView g = (ImageView) sign.getChildAt(0);
            Picture p = (Picture) sign.getChildAt(1);
            g.setImageResource(on ? R.drawable.glyph_check_circle : glyph(t));
            g.setVisibility(View.VISIBLE);
            p.setVisibility(View.INVISIBLE);
            p.setTag(t.file);
            if (!on && t.file != null && !t.folder) small(t.file, p, g);
            LinearLayout words = (LinearLayout) row.getChildAt(1);
            ((TextView) words.getChildAt(0)).setText(t.name);
            ((TextView) words.getChildAt(1)).setText(under(t));
            ((Pane) row.getBackground()).tint(on ? () -> Accent.main() & 0xFFFFFF | 0x99000000 : Accent::glass);
            row.setSelected(on);
            row.setOnClickListener(v -> tap(t));
            row.setOnLongClickListener(v -> { if (!catching) v.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS); choose(t); return true; });
            return cell;
        }

        /** A picture's own picture. */
        private void small(File f, Picture p, ImageView g) {
            String type = HandProvider.type(FolderActivity.this, f.getName());
            if (!type.startsWith("image/")) return;
            Bitmap b = KEPT.get(f);
            if (b != null) { p.show(b, false); p.setVisibility(View.VISIBLE); g.setVisibility(View.INVISIBLE); return; }
            SMALL.execute(() -> {
                if (!f.equals(p.getTag())) return;
                try {
                    Bitmap got = ThumbnailUtils.createImageThumbnail(f, new Size(160, 160), null);
                    KEPT.put(f, got);
                    main.post(() -> { if (f.equals(p.getTag())) { p.show(got, true); p.setVisibility(View.VISIBLE); g.setVisibility(View.INVISIBLE); } });
                } catch (IOException | RuntimeException e) {
                    Log.i("DumbifyFiles", "no small picture of " + f.getName());
                }
            });
        }

        private FrameLayout cell() {
            FolderActivity c = FolderActivity.this;
            FrameLayout cell = new FrameLayout(c);
            LinearLayout row = new LinearLayout(c), words = new LinearLayout(c);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setMinimumHeight(dp(c, 64));
            row.setPadding(dp(c, 14), dp(c, 9), dp(c, 18), dp(c, 9));
            Pane.on(row, 22, Accent::glass);
            FrameLayout sign = new FrameLayout(c);
            sign.addView(Parts.glyph(c, R.drawable.glyph_file, 26), new FrameLayout.LayoutParams(dp(c, 26), dp(c, 26), Gravity.CENTER));
            sign.addView(new Picture(c, 12), new FrameLayout.LayoutParams(-1, -1));
            row.addView(sign, new LinearLayout.LayoutParams(dp(c, 42), dp(c, 42)));
            words.setOrientation(LinearLayout.VERTICAL);
            TextView n = text(c, "", 17, Parts.WHITE, 550);
            n.setSingleLine();
            n.setEllipsize(TextUtils.TruncateAt.MIDDLE);                  // the end says what sort of file it is
            words.addView(n);
            TextView u = text(c, "", 14, Parts.SOFT, 450);
            u.setSingleLine();
            u.setEllipsize(TextUtils.TruncateAt.END);
            words.addView(u, box(0, 2, 0));
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1);
            p.leftMargin = dp(c, 12);
            row.addView(words, p);
            Parts.press(row);
            FrameLayout.LayoutParams q = new FrameLayout.LayoutParams(-1, -2);
            q.setMargins(dp(c, 16), 0, dp(c, 16), dp(c, 8));
            cell.addView(row, q);
            return cell;
        }
    }
}
