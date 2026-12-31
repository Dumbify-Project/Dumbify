package org.dumbify.gallery;

import static org.dumbify.look.Parts.dp;
import static org.dumbify.look.Parts.text;

import android.Manifest;
import android.app.ActivityOptions;
import android.content.ClipData;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.database.ContentObserver;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.MediaStore;
import android.text.format.DateFormat;
import android.view.HapticFeedbackConstants;
import android.view.View;
import android.view.ViewGroup;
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

import java.text.NumberFormat;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Photos by month, albums, and Trash. Hold one to choose several. No faces, no memories, no cloud. */
public final class MainActivity extends GlassActivity {
    private static final int ASK = 1, PLACE = 2, PHOTOS = 0, ALBUMS = 1, TRASH = 2;
    private static final String TAB = "tab", ALBUM = "album", NAME = "name";
    private record Album(long id, String name, Shot cover, int size) {}

    private final ExecutorService reader = Executors.newSingleThreadExecutor();
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Runnable read = this::read;
    private final ContentObserver changes = new ContentObserver(main) {
        @Override public void onChange(boolean self) { main.removeCallbacks(read); main.postDelayed(read, 250); }
    };
    private final OnBackInvokedCallback back = this::stop;
    private final Rows adapter = new Rows();
    private final Set<Shot> chosen = new LinkedHashSet<>();
    private List<Object> rows = List.of();                              // a heading, a List of pictures, or a List of albums
    private List<Shot> all = List.of();
    private TextView note, allow;
    private View door;
    private boolean asked, picking, choosing, loaded, busy;
    private int tab, across;
    private long album;                                                 // 0: all of them

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        String what = String.valueOf(getIntent().getAction());
        picking = Intent.ACTION_PICK.equals(what) || Intent.ACTION_GET_CONTENT.equals(what);
        album = getIntent().getLongExtra(ALBUM, 0);
        tab = state == null ? PHOTOS : state.getInt(TAB);
        across = flat() ? 6 : 3;
        if (album != 0) {
            title(R.string.gallery);
            ((TextView) page.getChildAt(0)).setText(getIntent().getStringExtra(NAME));
            overrideActivityTransition(OVERRIDE_TRANSITION_CLOSE, org.dumbify.look.R.anim.page_over, org.dumbify.look.R.anim.page_back);
        } else {
            if (picking) title(R.string.choose);
            else {
                door = Parts.button(this, R.drawable.glyph_vault, getString(R.string.vault), () -> go(new Intent(this, VaultActivity.class)));
                title(R.string.gallery, door, Parts.button(this, R.drawable.glyph_settings, getString(R.string.settings), () -> go(new Intent(this, SettingsActivity.class))));
            }
            int[] signs = picking ? new int[] {R.drawable.glyph_photo, R.drawable.glyph_album} : new int[] {R.drawable.glyph_photo, R.drawable.glyph_album, R.drawable.glyph_trash};
            int[] names = picking ? new int[] {R.string.photos, R.string.albums} : new int[] {R.string.photos, R.string.albums, R.string.trash};
            tabs(signs, names, tab, this::turn);
        }
        note = text(this, "", 16, Parts.SOFT, 500);
        note.setVisibility(View.GONE);
        page.addView(note, box(10, 16, 10));
        allow = Parts.pill(this, R.drawable.glyph_check, getString(R.string.allow), Parts.QUIET, () -> {
            if (shouldShowRequestPermissionRationale(Manifest.permission.READ_MEDIA_IMAGES)) request();
            else startActivity(new Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", getPackageName(), null)));
        });
        allow.setVisibility(View.GONE);
        page.addView(allow, box(0, 14, 0));
        page.setMinimumHeight(1);
        list(adapter);
        if (state == null) rise();
        if (!allowed()) { say(getString(R.string.ask)); allow.setVisibility(View.VISIBLE); if (state == null) request(); }
    }

    @Override protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        out.putInt(TAB, tab);
    }

    @Override protected void onStart() {
        super.onStart();
        if (door != null) door.setVisibility(Vault.made(this) && Vault.shown(this) ? View.VISIBLE : View.GONE);
        if (allowed()) { getContentResolver().registerContentObserver(MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL), true, changes); read(); }
    }

    @Override protected void onStop() {
        super.onStop();
        getContentResolver().unregisterContentObserver(changes);
    }

    @Override protected void onDestroy() {
        super.onDestroy();
        reader.shutdown();
    }

    private void request() { requestPermissions(new String[] {Manifest.permission.READ_MEDIA_IMAGES, Manifest.permission.READ_MEDIA_VIDEO, Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED}, ASK); }

    /** Also when only some were allowed: then those are what there is. */
    private boolean allowed() { return checkSelfPermission(Manifest.permission.READ_MEDIA_IMAGES) == PackageManager.PERMISSION_GRANTED || checkSelfPermission(Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED) == PackageManager.PERMISSION_GRANTED; }

    @Override public void onRequestPermissionsResult(int code, String[] what, int[] said) {
        if (code == PLACE) hide(); else if (allowed()) recreate();
    }

    private void say(String words) {
        note.setText(words);
        note.setVisibility(words.isEmpty() ? View.GONE : View.VISIBLE);
    }

    // ---- What there is

    private void turn(int to) {
        if (to == tab) return;
        int way = to > tab ? 1 : -1;
        tab = to;
        stop();
        list.animate().alpha(0).setDuration(120).withEndAction(() -> {
            rows = List.of();
            adapter.notifyDataSetChanged();
            loaded = false;
            list.setSelection(0);
            list.setTranslationX(way * dp(this, 30));
            read();
        });
    }

    private void read() {
        if (!allowed() || reader.isShutdown()) return;
        int now = tab;
        String only = picking && getIntent().getType() != null ? getIntent().getType() : "";
        reader.execute(() -> {
            List<Shot> found = new ArrayList<>(Shots.all(this, now == TRASH));
            if (album != 0) found.removeIf(s -> s.album() != album);
            if (only.contains("image")) found.removeIf(Shot::video);
            if (only.contains("video")) found.removeIf(s -> !s.video());
            List<Object> lines = now == ALBUMS ? albums(found) : months(found, now == TRASH);
            main.post(() -> {
                if (now != tab) return;
                all = found;
                chosen.retainAll(found);
                if (choosing) bar();
                say(found.isEmpty() ? getString(now == TRASH ? R.string.trash_empty : R.string.none) : now == TRASH ? getString(R.string.trash_text) : "");
                if (!lines.equals(rows)) { rows = lines; adapter.notifyDataSetChanged(); }
                if (!loaded) { list.setAlpha(0); list.animate().alpha(1).translationX(0).setDuration(300).setInterpolator(Parts.EASE); }
                loaded = true;
            });
        });
    }

    private List<Object> months(List<Shot> of, boolean plain) {
        List<Object> out = new ArrayList<>();
        YearMonth last = null;
        List<Shot> line = null;
        Locale here = Locale.getDefault();
        for (Shot s : of) {
            YearMonth m = YearMonth.from(s.when());
            if (!plain && !m.equals(last)) {
                last = m;
                line = null;
                out.add(DateTimeFormatter.ofPattern(DateFormat.getBestDateTimePattern(here, m.getYear() == LocalDate.now().getYear() ? "LLLL" : "LLLLy"), here).format(m.atDay(1)));
            }
            if (line == null || line.size() == across) out.add(line = new ArrayList<>());
            line.add(s);
        }
        return out;
    }

    private List<Object> albums(List<Shot> of) {
        Map<Long, Album> found = new LinkedHashMap<>();
        for (Shot s : of) found.merge(s.album(), new Album(s.album(), s.albumName().isEmpty() ? getString(R.string.other) : s.albumName(), s, 1), (a, b) -> new Album(a.id, a.name, a.cover, a.size + 1));
        List<Object> out = new ArrayList<>();
        List<Album> line = null;
        for (Album a : found.values()) {
            if (line == null || line.size() == across - 1) out.add(line = new ArrayList<>());
            line.add(a);
        }
        return out;
    }

    // ---- Touching them

    private void tap(Picture p, Shot s) {
        if (choosing) { choose(p, s); return; }
        if (picking) {
            setResult(RESULT_OK, new Intent().setDataAndType(s.uri(), s.type()).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION));
            finish();
            return;
        }
        if (tab == TRASH) { hold(p, s); return; }                         // nothing to look at here, only to put back or let go
        Shots.shown = all;
        startActivity(new Intent(this, ViewActivity.class).putExtra(ViewActivity.AT, all.indexOf(s)), ActivityOptions.makeScaleUpAnimation(p, 0, 0, p.getWidth(), p.getHeight()).toBundle());
    }

    private void hold(Picture p, Shot s) {
        if (picking || choosing) return;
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

    /** Back to looking. */
    private void stop() {
        if (!choosing) return;
        choosing = false;
        chosen.clear();
        getOnBackInvokedDispatcher().unregisterOnBackInvokedCallback(back);
        unpin();
        for (int i = 0; i < list.getChildCount(); i++) if (list.getChildAt(i) instanceof LinearLayout row) for (int k = 0; k < row.getChildCount(); k++) if (row.getChildAt(k) instanceof Picture p) p.choose(false, true);
    }

    private String many(int what) { return getResources().getQuantityString(what, chosen.size(), NumberFormat.getInstance().format(chosen.size())); }

    private void bar() {
        if (chosen.isEmpty()) { stop(); return; }
        if (foot.getVisibility() != View.VISIBLE) Parts.unfold((ViewGroup) foot.getParent());
        if (tab == TRASH) pin(words(many(R.plurals.chosen)), pair(Parts.pill(this, R.drawable.glyph_trash_forever, getString(R.string.for_good), Parts.QUIET, this::really), Parts.pill(this, R.drawable.glyph_restore, getString(R.string.restore), Accent.main(), () -> work(false))));
        else pin(words(many(R.plurals.chosen)), beside(this, Parts.action(this, R.drawable.glyph_trash, getString(R.string.delete), Parts.QUIET, this::sure),
                Parts.action(this, R.drawable.glyph_vault, getString(R.string.hide), Parts.QUIET, this::hide), Parts.action(this, R.drawable.glyph_share, getString(R.string.share), Accent.main(), this::share)));
    }

    private TextView words(String s) {
        TextView t = text(this, s, 17, Parts.WHITE, 550);
        t.setGravity(android.view.Gravity.CENTER);
        t.setPadding(0, dp(this, 6), 0, dp(this, 4));
        return t;
    }

    private LinearLayout pair(TextView a, TextView b) { return beside(this, a, b); }

    static LinearLayout beside(android.content.Context c, TextView... all) {
        LinearLayout row = new LinearLayout(c);
        for (TextView t : all) {
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1);
            if (row.getChildCount() > 0) p.leftMargin = dp(c, 10);
            row.addView(t, p);
        }
        return row;
    }

    private void go(Intent i) {
        startActivity(i);
        overrideActivityTransition(OVERRIDE_TRANSITION_OPEN, org.dumbify.look.R.anim.page_in, org.dumbify.look.R.anim.page_under);
    }

    /** Into the vault. It asks for its PIN, or for a new one, then takes them. */
    private void hide() {
        if (checkSelfPermission(Manifest.permission.ACCESS_MEDIA_LOCATION) != PackageManager.PERMISSION_GRANTED && !asked) {      // or they would lose where they were taken
            asked = true;
            requestPermissions(new String[] {Manifest.permission.ACCESS_MEDIA_LOCATION}, PLACE);
            return;
        }
        VaultActivity.waiting = List.copyOf(chosen);
        stop();
        go(new Intent(this, VaultActivity.class));
    }

    private void sure() { pin(words(many(R.plurals.to_trash)), pair(Parts.pill(this, R.drawable.glyph_close, getString(R.string.cancel), Parts.QUIET, this::bar), Parts.pill(this, R.drawable.glyph_trash, getString(R.string.delete), Accent.main(), () -> work(false)))); }

    private void really() { pin(words(many(R.plurals.gone_for_good)), pair(Parts.pill(this, R.drawable.glyph_close, getString(R.string.cancel), Parts.QUIET, this::bar), Parts.pill(this, R.drawable.glyph_trash_forever, getString(R.string.for_good), Accent.main(), () -> work(true)))); }

    /** Into Trash or out of it, depending on where we are. Or gone. */
    private void work(boolean forGood) {
        if (busy) return;
        busy = true;
        List<Shot> some = List.copyOf(chosen);
        boolean in = tab != TRASH;
        reader.execute(() -> {
            int n = forGood ? Shots.delete(this, some) : Shots.trash(this, some, in);
            main.post(() -> {
                busy = false;
                stop();
                read();
                if (n < some.size()) say(getString(R.string.not_done));
            });
        });
    }

    private void share() {
        ArrayList<Uri> uris = new ArrayList<>();
        boolean videos = false, photos = false;
        ClipData clip = null;
        for (Shot s : chosen) {
            uris.add(s.uri());
            if (s.video()) videos = true; else photos = true;
            if (clip == null) clip = ClipData.newRawUri(null, s.uri()); else clip.addItem(new ClipData.Item(s.uri()));
        }
        Intent i = uris.size() == 1 ? new Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_STREAM, uris.get(0)) : new Intent(Intent.ACTION_SEND_MULTIPLE).putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris);
        i.setType(videos && photos ? "*/*" : videos ? "video/*" : "image/*").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION).setClipData(clip);
        startActivity(Intent.createChooser(i, null));
        stop();
    }

    // ---- The rows

    private final class Rows extends BaseAdapter {
        @Override public int getCount() { return rows.size(); }
        @Override public Object getItem(int i) { return rows.get(i); }
        @Override public long getItemId(int i) { return i; }
        @Override public int getViewTypeCount() { return 3; }
        @Override public int getItemViewType(int i) { return rows.get(i) instanceof String ? 0 : ((List<?>) rows.get(i)).get(0) instanceof Shot ? 1 : 2; }
        @Override public boolean areAllItemsEnabled() { return false; }
        @Override public boolean isEnabled(int i) { return false; }

        @Override public View getView(int i, View old, ViewGroup in) {
            MainActivity c = MainActivity.this;
            if (rows.get(i) instanceof String s) {
                TextView t = old instanceof TextView o ? o : Parts.heading(c, "");
                t.setPadding(dp(c, 28), dp(c, 20), 0, dp(c, 8));
                t.setTextColor(Accent.light());
                t.setText(s);
                return t;
            }
            List<?> line = (List<?>) rows.get(i);
            boolean shots = line.get(0) instanceof Shot;
            int n = shots ? across : across - 1;
            LinearLayout row = old instanceof LinearLayout o && o.getChildCount() == n ? o : row(n, shots);
            for (int k = 0; k < n; k++) {
                View cell = row.getChildAt(k);
                cell.setVisibility(k < line.size() ? View.VISIBLE : View.INVISIBLE);
                if (k >= line.size()) continue;
                if (line.get(k) instanceof Shot s) picture((Picture) cell, s); else if (line.get(k) instanceof Album a) album((LinearLayout) cell, a);
            }
            return row;
        }

        private void picture(Picture p, Shot s) {
            Shots.show(MainActivity.this, p, s);
            p.choose(chosen.contains(s), false);
            Locale here = Locale.getDefault();
            p.setContentDescription(getString(R.string.said, getString(s.video() ? R.string.video : R.string.photo), DateTimeFormatter.ofPattern(DateFormat.getBestDateTimePattern(here, "dMMMMyjmm"), here).format(s.when())));
            p.setOnClickListener(v -> tap(p, s));
            p.setOnLongClickListener(v -> { hold(p, s); return true; });
        }

        private void album(LinearLayout cell, Album a) {
            Shots.show(MainActivity.this, (Picture) cell.getChildAt(0), a.cover);
            ((TextView) cell.getChildAt(1)).setText(a.name);
            ((TextView) cell.getChildAt(2)).setText(NumberFormat.getInstance().format(a.size));
            cell.setOnClickListener(v -> {
                Intent i = new Intent(MainActivity.this, MainActivity.class).putExtra(ALBUM, a.id).putExtra(NAME, a.name);
                if (picking) startActivityForResult(i.setAction(getIntent().getAction()).setType(getIntent().getType()), ASK); else startActivity(i);
                overrideActivityTransition(OVERRIDE_TRANSITION_OPEN, org.dumbify.look.R.anim.page_in, org.dumbify.look.R.anim.page_under);
            });
        }

        private LinearLayout row(int n, boolean shots) {
            MainActivity c = MainActivity.this;
            LinearLayout row = new LinearLayout(c);
            row.setPadding(dp(c, 16), 0, dp(c, 16), dp(c, shots ? 6 : 18));
            for (int k = 0; k < n; k++) {
                LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1);
                if (k > 0) p.leftMargin = dp(c, shots ? 6 : 12);
                View cell;
                if (shots) cell = new Picture(c, 14);
                else {
                    LinearLayout l = new LinearLayout(c);
                    l.setOrientation(LinearLayout.VERTICAL);
                    l.addView(new Picture(c, 24));
                    TextView name = text(c, "", 16, Parts.WHITE, 600);
                    name.setSingleLine();
                    name.setEllipsize(android.text.TextUtils.TruncateAt.END);
                    l.addView(name, box(8, 8, 8));
                    l.addView(text(c, "", 14, Parts.SOFT, 500), box(8, 0, 8));
                    cell = l;
                }
                Parts.press(cell);
                row.addView(cell, p);
            }
            return row;
        }
    }

    /** One was picked inside an album. */
    @Override protected void onActivityResult(int code, int result, Intent data) {
        if (result != RESULT_OK || !picking) return;
        setResult(RESULT_OK, data);
        finish();
    }
}
