package org.dumbify.music;

import static org.dumbify.look.Parts.dp;
import static org.dumbify.look.Parts.text;

import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.dumbify.look.Over;
import org.dumbify.look.Parts;

import java.util.ArrayList;
import java.util.List;

/** An album, an artist or a playlist: its picture, what it is, and its songs. */
public final class GroupActivity extends Page {
    static final String ALBUM = "album", ARTIST = "artist", MIX = "mix";
    private final Rows rows = new Rows(this);
    private List<Song> songs = List.of();
    private Cover cover;
    private TextView name, under;
    private View both;
    private Mini mini;
    private Sorter sorter;
    private long album, mix;
    private String artist;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        album = getIntent().getLongExtra(ALBUM, -1);
        mix = getIntent().getLongExtra(MIX, 0);
        artist = getIntent().getStringExtra(ARTIST);
        LinearLayout bar = new LinearLayout(this);
        bar.addView(Parts.button(this, R.drawable.glyph_chevron_left, getString(R.string.go_back), this::finish));
        bar.addView(new View(this), new LinearLayout.LayoutParams(0, 1, 1));
        ImageView[] more = {null};
        more[0] = Parts.button(this, R.drawable.glyph_more, getString(R.string.more), () -> { List<Over.Item> can = can(); if (!can.isEmpty()) Over.menu(more[0], can); });
        bar.addView(more[0]);
        page.addView(bar, box(0, 0, 0));
        LinearLayout head = new LinearLayout(this);
        head.setOrientation(flat() ? LinearLayout.HORIZONTAL : LinearLayout.VERTICAL);
        head.setGravity(flat() ? Gravity.CENTER_VERTICAL : Gravity.CENTER_HORIZONTAL);
        cover = new Cover(this, artist != null ? 200 : 32, artist != null);
        int side = dp(this, flat() ? 130 : artist != null ? 168 : 212);
        head.addView(cover, new LinearLayout.LayoutParams(side, side));
        LinearLayout words = new LinearLayout(this);
        words.setOrientation(LinearLayout.VERTICAL);
        name = text(this, "", 27, Parts.WHITE, 650);
        name.setAccessibilityHeading(true);
        under = text(this, "", 15.5f, Parts.SOFT, 500);
        for (TextView t : new TextView[] {name, under}) { t.setGravity(flat() ? Gravity.START : Gravity.CENTER_HORIZONTAL); words.addView(t, box(0, t == name ? 0 : 5, 0)); }
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(flat() ? 0 : -1, -2, flat() ? 1 : 0);
        if (flat()) p.leftMargin = dp(this, 24); else p.topMargin = dp(this, 18);
        head.addView(words, p);
        page.addView(head, box(4, flat() ? 6 : 2, 4));
        both = both(() -> songs);
        page.addView(both, box(0, 20, 0));
        page.addView(new View(this), new LinearLayout.LayoutParams(1, dp(this, 8)));
        list(rows);
        if (mix != 0) {
            ViewGroup all = (ViewGroup) whole;
            ViewGroup.LayoutParams l = list.getLayoutParams();
            all.removeView(list);
            sorter = rows.sorter = new Sorter(this, list, this::move);
            all.addView(sorter, 0, l);
        }
        mini = new Mini();
        if (state == null) rise();
    }

    @Override public void finish() {
        super.finish();
        overrideActivityTransition(OVERRIDE_TRANSITION_CLOSE, org.dumbify.look.R.anim.page_over, org.dumbify.look.R.anim.page_back);
    }

    private List<Over.Item> can() {
        Lists.Mix m = mix == 0 ? null : Lists.find(this, mix);
        List<Over.Item> can = m != null ? rows.mix(new Rows.List_(m, songs)) : can(songs, null);
        Library.Album a = mix == 0 && artist == null ? Library.album(album) : null;
        Library.Artist by = a == null ? null : Library.artist(a.artist());
        if (by != null) can.add(new Over.Item(R.drawable.glyph_person, getString(R.string.to_artist), () -> open(by)));
        return can;
    }

    @Override void gone(long m) { if (m == mix) finish(); }

    @Override void fill() {
        if (!Library.all().read() || sorter != null && sorter.busy()) return;
        List<Rows.Row> now = new ArrayList<>();
        if (mix != 0) {
            Lists.Mix m = Lists.find(this, mix);
            if (m == null) { finish(); return; }
            List<Lists.Placed> all = Lists.songs(m);
            songs = all.stream().map(Lists.Placed::song).toList();
            for (int i = 0; i < all.size(); i++) now.add(new Rows.Track(songs.get(i), songs, i, 0, 0, mix, all.get(i).at()));
            head(Lists.name(this, m), songs.isEmpty() ? getString(mix == Lists.FAVORITES ? R.string.empty_favorites : R.string.empty_list) : size(songs));
        } else if (artist != null) {
            Library.Artist a = Library.artist(artist);
            if (a == null) { finish(); return; }
            // Their albums, newest first, then every song of theirs in that order.
            List<Song> in = new ArrayList<>();
            for (Library.Album al : a.albums()) for (Song s : al.songs()) if (s.artist().equals(artist)) in.add(s);
            songs = List.copyOf(in);
            head(a.name(), size(songs));
            now.add(new Rows.Head(getString(R.string.albums)));
            now.addAll(rows.shelves(a.albums()));
            now.add(new Rows.Head(getString(R.string.songs)));
            now.addAll(Rows.tracks(songs));
        } else {
            Library.Album a = Library.album(album);
            if (a == null) { finish(); return; }
            songs = a.songs();
            head(a.name(), (a.artist().isEmpty() ? getString(R.string.various) : a.artist()) + "\n" + (a.year() > 0 ? a.year() + ", " : "") + size(songs));
            int last = songs.get(songs.size() - 1).disc() != songs.get(0).disc() ? -1 : songs.get(0).disc();
            for (int i = 0; i < songs.size(); i++) {
                Song s = songs.get(i);
                if (s.disc() != last) now.add(new Rows.Head(getString(R.string.disc, last = s.disc())));
                now.add(new Rows.Track(s, songs, i, s.track() > 0 ? s.track() : i + 1, 0, 0, 0));
            }
        }
        both.setVisibility(songs.isEmpty() ? View.GONE : View.VISIBLE);
        Art.into(cover, songs, Art.LARGE);
        rows.set(now);
    }

    private void head(String title, String more) {
        setTitle(title);
        if (name.length() == 0) { name.setText(title); under.setText(more); } else { Parts.say(name, title); Parts.say(under, more); }
    }

    /** Shown at once, then kept. */
    private int move(int from, int to) {
        if (!(rows.rows.get(from) instanceof Rows.Track a) || !(rows.rows.get(to) instanceof Rows.Track b)) return 0;
        rows.rows.add(to, rows.rows.remove(from));
        rows.notifyDataSetChanged();
        Lists.move(this, mix, a.place(), b.place());
        return 0;
    }

    @Override void heard() {
        rows.heard(list);
        mini.show();
        dock(Player.state().song() == null ? null : mini);
    }
}
