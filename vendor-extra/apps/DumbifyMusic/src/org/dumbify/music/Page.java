package org.dumbify.music;

import static org.dumbify.look.Parts.dp;
import static org.dumbify.look.Parts.text;

import android.app.PendingIntent;
import android.content.Intent;
import android.content.IntentSender;
import android.os.Bundle;
import android.provider.MediaStore;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.dumbify.look.Accent;
import org.dumbify.look.GlassActivity;
import org.dumbify.look.Over;
import org.dumbify.look.Parts;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/** What every page of Music shares: what can be done with a song, and hearing when something changes. */
abstract class Page extends GlassActivity {
    private final Runnable library = () -> fill(), lists = () -> fill(), player = this::heard;

    /** The music on the phone or a playlist is another now. */
    abstract void fill();
    /** Something else plays, or it stopped. */
    abstract void heard();
    /** That playlist was deleted. */
    void gone(long mix) {}

    @Override protected void onStart() {
        super.onStart();
        Library.watch(this, library);
        Lists.watch(lists);
        Player.watch(player);
        Player.wake(this);
        fill();
        heard();
    }

    @Override protected void onStop() {
        Library.unwatch(library);
        Lists.unwatch(lists);
        Player.unwatch(player);
        super.onStop();
    }

    void go(Intent i) {
        startActivity(i);
        overrideActivityTransition(OVERRIDE_TRANSITION_OPEN, org.dumbify.look.R.anim.page_in, org.dumbify.look.R.anim.page_under);
    }

    void open(Library.Album a) { go(new Intent(this, GroupActivity.class).putExtra(GroupActivity.ALBUM, a.id())); }
    void open(Library.Artist a) { go(new Intent(this, GroupActivity.class).putExtra(GroupActivity.ARTIST, a.name())); }
    void open(Lists.Mix m) { go(new Intent(this, GroupActivity.class).putExtra(GroupActivity.MIX, m.id())); }

    int wide() { return flat() ? 4 : 2; }

    /** "3 songs, 12 min" */
    String size(List<Song> songs) {
        long all = songs.stream().mapToLong(Song::length).sum() / 60_000;
        String count = getResources().getQuantityString(R.plurals.songs, songs.size(), songs.size());
        return songs.isEmpty() ? getString(R.string.empty) : count + ", " + (all >= 60 ? getString(R.string.hours, all / 60, all % 60) : getString(R.string.minutes, Math.max(1, all)));
    }

    /** Everything one can do with songs. @param one the only one, or null for a whole album, artist or list */
    List<Over.Item> can(List<Song> songs, Song one) {
        List<Over.Item> out = new ArrayList<>();
        if (songs.isEmpty()) return out;
        out.add(new Over.Item(R.drawable.glyph_queue_next, getString(R.string.play_next), () -> Player.after(this, songs)));
        out.add(new Over.Item(R.drawable.glyph_queue, getString(R.string.add_queue), () -> Player.add(this, songs)));
        if (songs.stream().anyMatch(s -> s.id() != 0)) out.add(new Over.Item(R.drawable.glyph_plus, getString(R.string.add_to), () -> addTo(songs)));
        if (one == null || one.id() == 0) return out;
        boolean loved = Lists.favorite(this, one);
        out.add(new Over.Item(loved ? R.drawable.glyph_star_on : R.drawable.glyph_star, getString(loved ? R.string.unfavorite : R.string.favorite), () -> Lists.favorite(this, one, !loved)));
        Library.Album al = Library.album(one.albumId());
        Library.Artist ar = Library.artist(one.artist());
        if (al != null) out.add(new Over.Item(R.drawable.glyph_disc, getString(R.string.to_album), () -> open(al)));
        if (ar != null) out.add(new Over.Item(R.drawable.glyph_person, getString(R.string.to_artist), () -> open(ar)));
        out.add(new Over.Item(R.drawable.glyph_share, getString(R.string.share), () -> startActivity(Intent.createChooser(new Intent(Intent.ACTION_SEND).setType("audio/*").putExtra(Intent.EXTRA_STREAM, one.uri()).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), null))));
        out.add(new Over.Item(R.drawable.glyph_trash, getString(R.string.trash), null, true, () -> trash(one)));
        return out;
    }

    /** Android asks first, itself, and keeps it for 30 days. */
    private void trash(Song s) {
        PendingIntent p = MediaStore.createTrashRequest(getContentResolver(), List.of(s.uri()), true);
        try {
            startIntentSenderForResult(p.getIntentSender(), 7, null, 0, 0, 0);
        } catch (IntentSender.SendIntentException e) {
            android.util.Log.w("DumbifyMusic", "not to Trash", e);
        }
    }

    // ---- Playlists

    void addTo(List<Song> songs) {
        LinearLayout in = column();
        in.addView(sheetTitle(getString(R.string.add_to)));
        LinearLayout panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        in.addView(panel, box(0, 8, 0));
        Over[] me = {null};
        LinearLayout fresh = row(panel, R.drawable.glyph_plus, R.string.new_list, null, null);
        fresh.setOnClickListener(v -> { me[0].close(); in.postDelayed(() -> name(R.string.new_list, "", n -> Lists.create(this, n, songs)), 260); });
        Parts.press(fresh);
        for (Lists.Mix m : Lists.all(this)) {
            LinearLayout r = row(panel, m.id() == Lists.FAVORITES ? R.drawable.glyph_star_on : R.drawable.glyph_list, R.string.favorites, size(Lists.songs(m).stream().map(Lists.Placed::song).toList()), null);
            ((TextView) ((ViewGroup) r.getChildAt(1)).getChildAt(0)).setText(Lists.name(this, m));
            r.setOnClickListener(v -> {
                List<Song> add = m.id() != Lists.FAVORITES ? songs : songs.stream().filter(s -> !Lists.favorite(this, s)).toList();       // nothing is a favorite twice
                Lists.add(this, m.id(), add);
                me[0].close();
            });
            Parts.press(r);
        }
        me[0] = Over.sheet(this, in);
    }

    /** Asks for a name, in a sheet over the keyboard. */
    void name(int title, String now, Consumer<String> done) {
        LinearLayout in = column();
        in.addView(sheetTitle(getString(title)));
        EditText e = Parts.field(this, R.string.list_name, now, InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        e.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_DONE);
        in.addView(e, box(0, 14, 0));
        Over[] me = {null};
        Runnable ok = () -> { String n = e.getText().toString().strip(); if (n.isEmpty()) { e.requestFocus(); return; } keys(e, false); me[0].close(); done.accept(n); };
        in.addView(Parts.pill(this, getString(R.string.save), Accent.main(), ok), box(0, 14, 0));
        e.setOnEditorActionListener((v, a, k) -> { ok.run(); return true; });
        me[0] = Over.sheet(this, in);
        e.setSelection(e.length());
        e.requestFocus();
        e.postDelayed(() -> keys(e, true), 160);
    }

    void keys(EditText e, boolean on) {
        if (e.getWindowInsetsController() == null) return;
        if (on) e.getWindowInsetsController().show(android.view.WindowInsets.Type.ime()); else e.getWindowInsetsController().hide(android.view.WindowInsets.Type.ime());
    }

    LinearLayout column() {
        LinearLayout in = new LinearLayout(this);
        in.setOrientation(LinearLayout.VERTICAL);
        in.setClipChildren(false);
        in.setPadding(dp(this, 18), dp(this, 6), dp(this, 18), dp(this, 20));
        return in;
    }

    TextView sheetTitle(String words) {
        TextView t = text(this, words, 24, Parts.WHITE, 650);
        t.setPadding(dp(this, 4), 0, dp(this, 4), 0);
        t.setAccessibilityHeading(true);
        return t;
    }

    /** Play and Shuffle, side by side. */
    LinearLayout both(java.util.function.Supplier<List<Song>> songs) {
        LinearLayout row = new LinearLayout(this);
        row.setClipChildren(false);
        TextView play = Parts.pill(this, R.drawable.glyph_play, getString(R.string.play), Accent.main(), () -> Player.play(this, songs.get(), 0, false)), mix = Parts.pill(this, R.drawable.glyph_shuffle, getString(R.string.shuffle), Parts.QUIET, () -> Player.play(this, songs.get(), -1, true));
        for (TextView t : new TextView[] {play, mix}) {
            t.setTextSize(16);
            t.setMinHeight(dp(this, 54));
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, -2, 1);
            if (row.getChildCount() > 0) p.leftMargin = dp(this, 10);
            row.addView(t, p);
        }
        return row;
    }

    // ---- What is on, at the bottom of a page

    /** Small enough to forget, and always there. */
    final class Mini extends LinearLayout {
        private final Cover cover;
        private final TextView title, by;
        private final android.widget.ImageView button;
        private final android.graphics.Paint paint = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        private Song shown;

        Mini() {
            super(Page.this);
            setGravity(Gravity.CENTER_VERTICAL);
            setPadding(dp(Page.this, 8), dp(Page.this, 7), dp(Page.this, 5), dp(Page.this, 7));
            setMinimumHeight(dp(Page.this, 58));
            Parts.glaze(this);
            setWillNotDraw(false);
            cover = new Cover(Page.this, 60, false);
            addView(cover, new LayoutParams(dp(Page.this, 44), dp(Page.this, 44)));
            LinearLayout words = new LinearLayout(Page.this);
            words.setOrientation(VERTICAL);
            title = one(16, Parts.WHITE, 600);
            by = one(13.5f, Parts.SOFT, 480);
            words.addView(title);
            words.addView(by);
            LayoutParams p = new LayoutParams(0, -2, 1);
            p.leftMargin = dp(Page.this, 12);
            addView(words, p);
            button = sign(R.drawable.glyph_play, R.string.play, () -> Player.toggle(Page.this));
            addView(button);
            addView(sign(R.drawable.glyph_skip_next, R.string.next, () -> Player.next(Page.this)));
            setOnClickListener(v -> go(new Intent(Page.this, NowActivity.class)));
            Parts.press(this);
        }

        void show() {
            Player.State s = Player.state();
            Song song = s.song();
            if (song == null) return;
            boolean first = shown == null;
            if (song != shown) { shown = song; Art.into(cover, song, Art.SMALL); }
            String under = s.trouble() != null ? getString(R.string.trouble, s.trouble()) : song.artist();
            if (first) { title.setText(song.title()); by.setText(under); } else { Parts.say(title, song.title()); Parts.say(by, under); }
            if (first) { button.setImageResource(s.playing() ? R.drawable.glyph_pause : R.drawable.glyph_play); button.setContentDescription(getString(s.playing() ? R.string.pause : R.string.play)); }
            else Parts.change(button, s.playing() ? R.drawable.glyph_pause : R.drawable.glyph_play, getString(s.playing() ? R.string.pause : R.string.play));
            setContentDescription(getString(R.string.on_now, song.title(), song.artist()));
            invalidate();
        }

        /** How far it is, as a thin line along the bottom. */
        @Override protected void dispatchDraw(android.graphics.Canvas c) {
            super.dispatchDraw(c);
            Player.State s = Player.state();
            if (s.length() <= 0) return;
            float l = dp(Page.this, 24), r = getWidth() - l, y = getHeight() - dp(Page.this, 2.5f), at = l + (r - l) * s.now() / s.length();
            paint.setStrokeCap(android.graphics.Paint.Cap.ROUND);
            paint.setStrokeWidth(dp(Page.this, 2));
            paint.setColor(Accent.light());
            c.drawLine(l, y, Math.max(l + 1, at), y, paint);
            if (s.playing()) postInvalidateDelayed(500);
        }
    }

    TextView one(float size, int color, int weight) {
        TextView t = text(this, "", size, color, weight);
        t.setSingleLine();
        t.setEllipsize(android.text.TextUtils.TruncateAt.END);
        return t;
    }

    /** A sign to press, without glass of its own. */
    android.widget.ImageView sign(int glyph, int says, Runnable run) {
        android.widget.ImageView v = Parts.glyph(this, glyph, 48);
        v.setScaleType(android.widget.ImageView.ScaleType.CENTER);
        v.setContentDescription(getString(says));
        v.setTooltipText(getString(says));
        v.setOnClickListener(x -> run.run());
        Parts.press(v);
        return v;
    }

    static String clock(long ms) { long s = ms / 1000; return s >= 3600 ? String.format(java.util.Locale.getDefault(), "%d:%02d:%02d", s / 3600, s / 60 % 60, s % 60) : String.format(java.util.Locale.getDefault(), "%d:%02d", s / 60, s % 60); }
}
