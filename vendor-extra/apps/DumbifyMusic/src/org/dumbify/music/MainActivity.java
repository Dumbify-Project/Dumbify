package org.dumbify.music;

import static org.dumbify.look.Parts.dp;
import static org.dumbify.look.Parts.text;

import android.Manifest;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.window.OnBackInvokedCallback;
import android.window.OnBackInvokedDispatcher;

import org.dumbify.look.Accent;
import org.dumbify.look.Over;
import org.dumbify.look.Parts;

import java.util.ArrayList;
import java.util.List;

/** The music on the phone: songs, albums, artists and the owner's playlists. Nothing is recommended, counted or looked up. */
public final class MainActivity extends Page {
    private static final int ASK = 1, SONGS = 0, ALBUMS = 1, ARTISTS = 2, LISTS = 3;
    private final Rows rows = new Rows(this);
    private final int[] top = new int[4], off = new int[4];
    private final List<Integer> starts = new ArrayList<>();
    private Library.Sort sort = Library.Sort.TITLE;
    private int tab;
    private String find;                                            // null while nobody searches
    private Parts.Choice tabs;
    private LinearLayout bottom, buttons;
    private ImageView sorter, look;
    private TextView quiet, allow, open;
    private EditText field;
    private Mini mini;
    private Rail rail;
    private final OnBackInvokedCallback leave = () -> search(false);

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        if (state != null) tab = state.getInt("tab");
        sort = Library.Sort.valueOf(getPreferences(MODE_PRIVATE).getString("sort", "TITLE"));
        sorter = Parts.button(this, R.drawable.glyph_sort, getString(R.string.sort), this::sorts);
        title(R.string.music, sorter);
        quiet = text(this, "", 17, Parts.SOFT, 500);
        quiet.setVisibility(View.GONE);
        page.addView(quiet, box(8, 14, 8));
        allow = Parts.pill(this, getString(R.string.allow), Accent.main(), this::ask);
        allow.setVisibility(View.GONE);
        page.addView(allow, box(0, 18, 0));
        buttons = both(() -> Library.songs(sort));
        buttons.setVisibility(View.GONE);
        page.addView(buttons, box(0, 8, 0));
        rows.right = 26;
        list(rows);

        // The list, and the letters beside it.
        ViewGroup all = (ViewGroup) whole;
        ViewGroup.LayoutParams p = list.getLayoutParams();
        all.removeView(list);
        FrameLayout both = new FrameLayout(this);
        both.addView(list, new FrameLayout.LayoutParams(-1, -1));
        rail = new Rail(this, i -> { if (i < starts.size()) list.setSelection(starts.get(i) + list.getHeaderViewsCount()); });
        FrameLayout.LayoutParams r = new FrameLayout.LayoutParams(dp(this, 130), -1, android.view.Gravity.END);
        r.topMargin = dp(this, 176);                                  // below the two buttons
        both.addView(rail, r);
        all.addView(both, 0, p);

        mini = new Mini();
        look = Parts.button(this, R.drawable.glyph_search, getString(R.string.search), () -> search(true));
        open = Parts.pill(this, R.drawable.glyph_search, getString(R.string.search), Accent.glass(), () -> search(true));
        open.setTextSize(16);
        open.setMinHeight(dp(this, 54));
        field = Parts.field(this, R.drawable.glyph_search, R.string.search_all, "", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        field.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH);
        field.setMinHeight(dp(this, 54));
        field.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) {}
            @Override public void afterTextChanged(Editable s) { if (find == null) return; find = s.toString(); fill(); list.setSelection(0); }
        });
        bottom = new LinearLayout(this);
        bottom.setGravity(android.view.Gravity.CENTER_VERTICAL);
        bottom.setClipChildren(false);
        LinearLayout.LayoutParams m = new LinearLayout.LayoutParams(0, -2, 1), f = new LinearLayout.LayoutParams(0, -2, 1), o = new LinearLayout.LayoutParams(0, -2, 1), l = new LinearLayout.LayoutParams(dp(this, 58), dp(this, 58));
        l.leftMargin = dp(this, 10);
        bottom.addView(mini, m);
        bottom.addView(open, o);
        bottom.addView(field, f);
        bottom.addView(look, l);
        arrange();
        dock(bottom);
        tabs = tabs(new int[] {R.drawable.glyph_music, R.drawable.glyph_disc, R.drawable.glyph_person, R.drawable.glyph_list}, new int[] {R.string.songs, R.string.albums, R.string.artists, R.string.playlists}, tab, this::turn).signs();
        if (state == null) rise();
        if (!Library.allowed(this) && state == null) requestPermissions(new String[] {Manifest.permission.READ_MEDIA_AUDIO, Manifest.permission.POST_NOTIFICATIONS}, ASK);
    }

    @Override protected void onSaveInstanceState(Bundle b) { super.onSaveInstanceState(b); b.putInt("tab", tab); }

    private void ask() {
        if (shouldShowRequestPermissionRationale(Manifest.permission.READ_MEDIA_AUDIO)) requestPermissions(new String[] {Manifest.permission.READ_MEDIA_AUDIO}, ASK);
        else startActivity(new Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", getPackageName(), null)));
    }

    @Override public void onRequestPermissionsResult(int code, String[] what, int[] said) { if (Library.allowed(this)) recreate(); }

    // ---- What the list shows

    private void turn(int to) {
        if (find != null) search(false);
        if (to == tab) { list.smoothScrollToPosition(0); return; }
        top[tab] = list.getFirstVisiblePosition();
        off[tab] = list.getChildCount() == 0 ? 0 : list.getChildAt(0).getTop() - list.getPaddingTop();
        tab = to;
        soften(() -> { fill(); list.setSelectionFromTop(top[tab], off[tab]); });
    }

    /** What was there fades, and what comes rises a little. */
    private void soften(Runnable change) {
        list.animate().alpha(0).setDuration(110).withEndAction(() -> {
            change.run();
            list.setTranslationY(dp(this, 18));
            list.animate().alpha(1).translationY(0).setDuration(300).setInterpolator(Parts.EASE);
        });
    }

    @Override void fill() {
        Library.All lib = Library.all();
        boolean can = Library.allowed(this);
        List<Rows.Row> now = new ArrayList<>();
        if (find != null) found(now); else switch (tab) {
            case SONGS -> {
                List<Song> songs = Library.songs(sort);
                String last = null;
                for (int i = 0; i < songs.size(); i++) {
                    String h = sort == Library.Sort.TITLE ? Library.letter(songs.get(i).title()) : sort == Library.Sort.ARTIST ? songs.get(i).artist() : null;
                    if (h != null && !h.equals(last)) now.add(new Rows.Head(last = h));
                    now.add(new Rows.Track(songs.get(i), songs, i, 0, 0, 0, 0));
                }
            }
            case ALBUMS -> now.addAll(rows.shelves(lib.albums()));
            case ARTISTS -> {
                String last = null;
                for (Library.Artist a : lib.artists()) {
                    String h = Library.letter(a.name());
                    if (!h.equals(last)) now.add(new Rows.Head(last = h));
                    now.add(new Rows.Who(a));
                }
            }
            default -> {
                for (Lists.Mix m : Lists.all(this)) now.add(new Rows.List_(m, Lists.songs(m).stream().map(Lists.Placed::song).toList()));
                now.add(new Rows.Fresh());
            }
        }
        rows.set(now);

        starts.clear();
        List<String> letters = new ArrayList<>();
        if (find == null && now.size() > 40 && (tab == ARTISTS || tab == SONGS && sort != Library.Sort.ADDED)) for (int i = 0; i < now.size(); i++) if (now.get(i) instanceof Rows.Head h) {
            String l = Library.letter(h.name());
            if (letters.isEmpty() || !letters.get(letters.size() - 1).equals(l)) { letters.add(l); starts.add(i); }
        }
        rail.show(letters);

        String words = !can ? getString(R.string.ask) : !lib.read() ? "" : find != null ? now.isEmpty() && !find.isBlank() ? getString(R.string.none_found) : "" : lib.songs().isEmpty() && tab != LISTS ? getString(R.string.none) : "";
        quiet.setText(words);
        show(quiet, !words.isEmpty());
        show(allow, !can);
        show(buttons, find == null && tab == SONGS && !lib.songs().isEmpty());
        boolean sorts = find == null && tab == SONGS && !lib.songs().isEmpty();
        if (sorter.isEnabled() != sorts) { sorter.setEnabled(sorts); sorter.animate().alpha(sorts ? 1 : 0).setDuration(200); }
        sorter.setImportantForAccessibility(sorts ? View.IMPORTANT_FOR_ACCESSIBILITY_YES : View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        heard();
    }

    private static void show(View v, boolean on) { v.setVisibility(on ? View.VISIBLE : View.GONE); }

    private void found(List<Rows.Row> now) {
        if (find.isBlank()) return;
        Library.All lib = Library.all();
        List<Library.Artist> who = lib.artists().stream().filter(a -> Library.fits(find, a.name())).limit(6).toList();
        List<Library.Album> albums = lib.albums().stream().filter(a -> Library.fits(find, a.name(), a.artist())).limit(6).toList();
        List<Song> songs = lib.songs().stream().filter(s -> Library.fits(find, s.title(), s.artist(), s.album())).toList();
        List<Lists.Mix> mixes = Lists.all(this).stream().filter(m -> Library.fits(find, Lists.name(this, m))).toList();
        if (!who.isEmpty()) { now.add(new Rows.Head(getString(R.string.artists))); for (Library.Artist a : who) now.add(new Rows.Who(a)); }
        if (!albums.isEmpty()) { now.add(new Rows.Head(getString(R.string.albums))); now.addAll(rows.shelves(albums)); }
        if (!mixes.isEmpty()) { now.add(new Rows.Head(getString(R.string.playlists))); for (Lists.Mix m : mixes) now.add(new Rows.List_(m, Lists.songs(m).stream().map(Lists.Placed::song).toList())); }
        if (!songs.isEmpty()) { now.add(new Rows.Head(getString(R.string.songs))); now.addAll(Rows.tracks(songs)); }
    }

    @Override void heard() {
        rows.heard(list);
        mini.show();
        boolean on = Player.state().song() != null;
        if (on != (mini.getVisibility() == View.VISIBLE) && find == null) { Parts.unfold(bottom); arrange(); }
    }

    private void sorts() {
        List<Over.Item> all = new ArrayList<>();
        int[] names = {R.string.by_title, R.string.by_artist, R.string.by_added};
        for (Library.Sort s : Library.Sort.values()) all.add(new Over.Item(0, getString(names[s.ordinal()]), sort == s, false, () -> {
            if (sort == s) return;
            sort = s;
            getPreferences(MODE_PRIVATE).edit().putString("sort", s.name()).apply();
            soften(() -> { fill(); list.setSelection(0); });
        }));
        Over.menu(sorter, all);
    }

    // ---- Searching, where the thumb is

    private void arrange() {
        boolean on = Player.state().song() != null, search = find != null;
        show(mini, on && !search);
        show(open, !on && !search);
        show(field, search);
        show(look, on || search);
    }

    private void search(boolean on) {
        if (on == (find != null)) return;
        Parts.unfold(bottom);
        find = on ? "" : null;
        arrange();
        Parts.change(look, on ? R.drawable.glyph_close : R.drawable.glyph_search, getString(on ? R.string.end_search : R.string.search));
        look.setOnClickListener(v -> search(find == null));
        if (on) {
            getOnBackInvokedDispatcher().registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT, leave);
            field.requestFocus();
            field.postDelayed(() -> keys(field, true), 60);
        } else {
            getOnBackInvokedDispatcher().unregisterOnBackInvokedCallback(leave);
            keys(field, false);
            field.clearFocus();
            field.setText("");
        }
        soften(() -> { fill(); list.setSelection(0); });
    }
}
