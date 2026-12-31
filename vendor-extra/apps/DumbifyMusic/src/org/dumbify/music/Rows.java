package org.dumbify.music;

import static org.dumbify.look.Parts.dp;

import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;

import org.dumbify.look.Over;
import org.dumbify.look.Parts;

import java.util.ArrayList;
import java.util.List;

/** The rows of every list in Music. Only those on the screen exist. */
final class Rows extends BaseAdapter {
    sealed interface Row {}
    record Head(String name) implements Row {}
    /** @param in what plays on after it. @param number 0 to show its cover instead. @param item its number in the queue, or 0. @param mix the playlist it is shown in and @param place where in that, or 0 */
    record Track(Song song, List<Song> in, int at, int number, long item, long mix, int place) implements Row {
        @Override public boolean equals(Object o) { return o instanceof Track t && t.song.equals(song) && t.at == at && t.number == number && t.item == item && t.mix == mix && t.place == place && (t.in == in || t.in.equals(in)); }
        @Override public int hashCode() { return song.hashCode() * 31 + at; }
    }
    /** @param wide how many there is room for */
    record Shelf(List<Library.Album> albums, int wide) implements Row {}
    record Who(Library.Artist artist) implements Row {}
    record List_(Lists.Mix mix, List<Song> songs) implements Row {}
    record Fresh() implements Row {}

    private final Page page;
    final List<Row> rows = new ArrayList<>();
    /** Room at the right for the letters. */
    int right = 12;
    /** Lets rows be dragged to another place, or null. */
    Sorter sorter;

    Rows(Page p) { page = p; }

    /** @return whether that was anything new */
    boolean set(List<Row> now) {
        if (now.equals(rows)) return false;
        rows.clear();
        rows.addAll(now);
        notifyDataSetChanged();
        return true;
    }

    /** Another one plays: only what is on the screen has to know. */
    void heard(ListView l) {
        for (int i = 0; i < l.getChildCount(); i++) if (l.getChildAt(i).getTag() instanceof Held h && h.row instanceof Track t) playing(h, t);
    }

    @Override public int getCount() { return rows.size(); }
    @Override public Object getItem(int i) { return rows.get(i); }
    @Override public long getItemId(int i) { return i; }
    @Override public int getViewTypeCount() { return 6; }
    @Override public boolean areAllItemsEnabled() { return false; }
    @Override public boolean isEnabled(int i) { return false; }            // each row answers touch itself
    @Override public int getItemViewType(int i) {
        Row r = rows.get(i);
        return r instanceof Head ? 0 : r instanceof Track t ? t.number() > 0 ? 1 : 2 : r instanceof Shelf ? 3 : r instanceof Who ? 4 : 5;
    }

    private static final class Held { Row row; Cover cover; Bars bars; TextView title, under, number; ImageView more; }

    @Override public View getView(int i, View old, ViewGroup in) {
        Row r = rows.get(i);
        if (r instanceof Head h) {
            TextView t = old instanceof TextView o ? o : Parts.heading(page, "");
            t.setPadding(dp(page, 28), dp(page, 18), 0, dp(page, 4));
            t.setText(h.name());
            return t;
        }
        if (r instanceof Shelf s) return shelf(s, old);
        if (r instanceof Track t) return track(t, i, old);
        if (r instanceof Who w) {
            View v = old != null ? old : line(56, true, true);
            Held h = (Held) v.getTag();
            h.row = w;
            Art.into(h.cover, w.artist().songs().get(0), Art.SMALL);
            h.title.setText(w.artist().name());
            h.under.setText(page.getResources().getQuantityString(R.plurals.albums, w.artist().albums().size(), w.artist().albums().size()) + ", " + page.getResources().getQuantityString(R.plurals.songs, w.artist().songs().size(), w.artist().songs().size()));
            v.setOnClickListener(x -> page.open(w.artist()));
            menu(v, h, () -> page.can(w.artist().songs(), null));
            return v;
        }
        if (r instanceof List_ l) {
            View v = old != null ? old : line(56, false, true);
            Held h = (Held) v.getTag();
            h.row = l;
            Art.into(h.cover, l.songs(), Art.SMALL);
            if (l.songs().isEmpty() && l.mix().id() == Lists.FAVORITES) h.cover.sign(R.drawable.glyph_star);
            h.title.setText(Lists.name(page, l.mix()));
            h.under.setText(page.size(l.songs()));
            h.under.setVisibility(View.VISIBLE);
            v.setOnClickListener(x -> page.open(l.mix()));
            h.more.setVisibility(l.songs().isEmpty() && l.mix().id() == Lists.FAVORITES ? View.INVISIBLE : View.VISIBLE);
            menu(v, h, () -> mix(l));
            return v;
        }
        View v = old != null ? old : line(56, false, true);
        Held h = (Held) v.getTag();
        h.row = r;
        h.cover.setTag(null);
        h.cover.sign(R.drawable.glyph_plus);
        h.title.setText(R.string.new_list);
        h.under.setVisibility(View.GONE);
        h.more.setVisibility(View.INVISIBLE);
        v.setOnClickListener(x -> page.name(R.string.new_list, "", n -> Lists.create(page, n, List.of())));
        v.setOnLongClickListener(null);
        v.setLongClickable(false);
        return v;
    }

    List<Over.Item> mix(List_ l) {
        List<Over.Item> can = page.can(l.songs(), null);
        if (l.mix().id() == Lists.FAVORITES) return can;
        can.add(new Over.Item(R.drawable.glyph_edit, page.getString(R.string.rename), () -> page.name(R.string.rename, l.mix().name(), n -> Lists.rename(page, l.mix().id(), n))));
        can.add(new Over.Item(R.drawable.glyph_trash, page.getString(R.string.delete_list), null, true, () -> Over.alert(page, null, page.getString(R.string.delete_title, l.mix().name()), page.getString(R.string.delete_text), List.of(
                new Over.Answer(page.getString(R.string.keep), false, null), new Over.Answer(page.getString(R.string.delete), true, () -> { Lists.delete(page, l.mix().id()); page.gone(l.mix().id()); })))));
        return can;
    }

    /** The same by the button and by holding the row. */
    private void menu(View row, Held h, java.util.function.Supplier<List<Over.Item>> items) {
        h.more.setOnClickListener(x -> { List<Over.Item> all = items.get(); if (!all.isEmpty()) Over.menu(h.more, all); });
        row.setOnLongClickListener(x -> { List<Over.Item> all = items.get(); if (!all.isEmpty()) Over.context(row, all); return true; });
    }

    private View line(int side, boolean round, boolean cover) {
        LinearLayout row = new LinearLayout(page);
        Held h = new Held();
        row.setTag(h);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinimumHeight(dp(page, 62));
        row.setPadding(dp(page, 24), dp(page, 5), dp(page, right), dp(page, 5));
        if (cover) row.addView(h.cover = new Cover(page, round ? 60 : side > 50 ? 15 : 13, round), new LinearLayout.LayoutParams(dp(page, side), dp(page, side)));
        else {
            FrameLayout f = new FrameLayout(page);
            h.number = page.one(16, Parts.SOFT, 550);
            h.number.setGravity(Gravity.CENTER);
            f.addView(h.number, new FrameLayout.LayoutParams(-1, -1));
            f.addView(h.bars = new Bars(page), new FrameLayout.LayoutParams(-1, -1));
            row.addView(f, new LinearLayout.LayoutParams(dp(page, 36), dp(page, 36)));
        }
        LinearLayout words = new LinearLayout(page);
        words.setOrientation(LinearLayout.VERTICAL);
        words.addView(h.title = page.one(17, Parts.WHITE, 560));
        words.addView(h.under = page.one(14, Parts.SOFT, 450));
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1);
        p.leftMargin = dp(page, 14);
        row.addView(words, p);
        h.more = page.sign(R.drawable.glyph_more, R.string.more, () -> {});
        h.more.setAlpha(.7f);
        row.addView(h.more);
        Parts.press(row);
        return row;
    }

    private View track(Track t, int i, View old) {
        View v = old;
        if (v == null) {
            v = line(48, false, t.number() == 0);
            if (sorter != null) {
                ImageView grip = Parts.glyph(page, R.drawable.glyph_grip, 48);
                grip.setScaleType(ImageView.ScaleType.CENTER);
                grip.setAlpha(.7f);
                grip.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);     // a screen reader moves rows with the actions below
                ((LinearLayout) v).addView(grip);
                sorter.handle(grip, v);
            }
        }
        if (sorter != null) sorter.actions(v, i);
        Held h = (Held) v.getTag();
        h.row = t;
        if (t.number() > 0) h.number.setText(String.valueOf(t.number())); else Art.into(h.cover, t.song(), Art.SMALL);
        h.title.setText(t.song().title());
        h.under.setText(t.number() > 0 ? Page.clock(t.song().length()) : t.song().artist());
        v.setOnClickListener(x -> { if (t.item() != 0) Player.go(page, t.item()); else Player.play(page, t.in(), t.at(), Player.state().shuffled()); });
        h.more.setContentDescription(page.getString(R.string.more_about, t.song().title()));
        menu(v, h, () -> {
            List<Over.Item> can = page.can(List.of(t.song()), t.song());
            if (t.item() != 0) can.add(0, new Over.Item(R.drawable.glyph_close, page.getString(R.string.take_out), () -> Player.take(page, t.item())));
            if (t.mix() != 0) can.add(0, new Over.Item(R.drawable.glyph_close, page.getString(R.string.take_out_list), () -> Lists.take(page, t.mix(), t.place())));
            return can;
        });
        playing(h, t);
        return v;
    }

    private void playing(Held h, Track t) {
        Player.State s = Player.state();
        Song on = s.song();
        boolean here = on != null && (t.item() != 0 ? s.queue().get(s.index()).n() == t.item() : on.equals(t.song()));
        if (h.cover != null) h.cover.playing(here, s.playing());
        if (h.bars != null) { h.bars.show(here, s.playing()); h.number.animate().alpha(here ? 0 : 1).setDuration(180); }
        h.title.setTextColor(here ? org.dumbify.look.Accent.light() : Parts.WHITE);
        h.title.setSelected(here);
    }

    // ---- Albums, side by side

    private View shelf(Shelf t, View old) {
        LinearLayout row = (LinearLayout) old;
        if (row == null) {
            row = new LinearLayout(page);
            row.setClipChildren(false);
            row.setPadding(dp(page, 20), dp(page, 8), dp(page, right > 12 ? right : 20), dp(page, 10));
            for (int i = 0; i < t.wide(); i++) {
                LinearLayout one = new LinearLayout(page);
                one.setOrientation(LinearLayout.VERTICAL);
                one.addView(new Cover(page, 22, false), new LinearLayout.LayoutParams(-1, -2));
                TextView name = page.one(16, Parts.WHITE, 600), by = page.one(14, Parts.SOFT, 450);
                LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, -2), q = new LinearLayout.LayoutParams(-1, -2);
                p.setMargins(dp(page, 4), dp(page, 9), dp(page, 4), 0);
                q.setMargins(dp(page, 4), dp(page, 1), dp(page, 4), 0);
                one.addView(name, p);
                one.addView(by, q);
                Parts.press(one);
                LinearLayout.LayoutParams o = new LinearLayout.LayoutParams(0, -2, 1);
                if (i > 0) o.leftMargin = dp(page, 14);
                row.addView(one, o);
            }
        }
        for (int i = 0; i < t.wide(); i++) {
            Library.Album a = i < t.albums().size() ? t.albums().get(i) : null;
            LinearLayout one = (LinearLayout) row.getChildAt(i);
            one.setVisibility(a == null ? View.INVISIBLE : View.VISIBLE);
            if (a == null) continue;
            Art.into((Cover) one.getChildAt(0), a.songs().get(0), 480);
            ((TextView) one.getChildAt(1)).setText(a.name());
            ((TextView) one.getChildAt(2)).setText(a.artist().isEmpty() ? page.getString(R.string.various) : a.artist());
            one.setOnClickListener(x -> page.open(a));
            one.setOnLongClickListener(x -> { Over.context(one, page.can(a.songs(), null)); return true; });
        }
        return row;
    }

    /** Two across, or four with the phone on its side. */
    List<Row> shelves(List<Library.Album> all) {
        List<Row> out = new ArrayList<>();
        int wide = page.wide();
        for (int i = 0; i < all.size(); i += wide) out.add(new Shelf(all.subList(i, Math.min(all.size(), i + wide)), wide));
        return out;
    }

    static List<Row> tracks(List<Song> songs) {
        List<Row> out = new ArrayList<>();
        for (int i = 0; i < songs.size(); i++) out.add(new Track(songs.get(i), songs, i, 0, 0, 0, 0));
        return out;
    }
}
