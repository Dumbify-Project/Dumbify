package org.dumbify.music;

import static org.dumbify.look.Parts.dp;
import static org.dumbify.look.Parts.text;

import android.annotation.SuppressLint;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.RenderEffect;
import android.graphics.Shader;
import android.media.audiofx.AudioEffect;
import android.os.Bundle;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.VelocityTracker;
import android.view.View;
import android.view.ViewConfiguration;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.dumbify.look.Accent;
import org.dumbify.look.More;
import org.dumbify.look.Over;
import org.dumbify.look.Parts;
import org.dumbify.look.Spring;

import java.util.List;

/** The song that is on, large. Slide the cover sideways for another, or down to close. Also opens a sound another app hands over. */
public final class NowActivity extends Page {
    private Cover cover;
    private ImageView glow, play, star, mix, again, moon;
    private TextView title, by, at, left, next, nothing;
    private Parts.Line line;
    private View body;
    private Song shown;
    private float asked = -1;                                       // where the finger is on the line
    private int way;                                                // which side the next cover comes from
    private final Spring side = new Spring(0, .5f, v -> { cover.setTranslationX((float) v); glow.setTranslationX((float) v); }), down = new Spring(0, .5f, v -> whole.setTranslationY((float) v));
    private final Runnable tick = this::tick;

    @SuppressLint("ClickableViewAccessibility")
    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        setTitle(R.string.now);
        scroll.setFillViewport(true);
        scroll.setVerticalFadingEdgeEnabled(false);
        page.setClipChildren(false);

        LinearLayout bar = new LinearLayout(this);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.addView(Parts.button(this, R.drawable.glyph_chevron_down, getString(R.string.close), this::finish));
        nothing = text(this, "", 15, Parts.SOFT, 550);
        nothing.setGravity(Gravity.CENTER);
        nothing.setMaxLines(2);
        nothing.setEllipsize(android.text.TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams w = new LinearLayout.LayoutParams(0, -2, 1);
        w.setMargins(dp(this, 10), 0, dp(this, 10), 0);
        bar.addView(nothing, w);
        ImageView[] more = {null};
        more[0] = Parts.button(this, R.drawable.glyph_more, getString(R.string.more), () -> { Song s = Player.state().song(); if (s != null) Over.menu(more[0], menu(s)); });
        bar.addView(more[0]);
        page.addView(bar, box(0, 0, 0));

        LinearLayout both = new LinearLayout(this);
        both.setOrientation(flat() ? LinearLayout.HORIZONTAL : LinearLayout.VERTICAL);
        both.setGravity(Gravity.CENTER);
        both.setClipChildren(false);
        body = both;
        FrameLayout art = new FrameLayout(this);
        art.setClipChildren(false);
        glow = new ImageView(this);
        glow.setScaleType(ImageView.ScaleType.CENTER_CROP);
        glow.setAlpha(0f);
        glow.setRenderEffect(RenderEffect.createBlurEffect(dp(this, 42), dp(this, 42), Shader.TileMode.DECAL));
        cover = new Cover(this, 36, false);
        // As large as the page allows, and never so large that the buttons leave it.
        android.graphics.Rect all = getWindowManager().getCurrentWindowMetrics().getBounds();
        int size = flat() ? Math.min(all.height() - dp(this, 150), all.width() * 2 / 5) : Math.min(all.width() - dp(this, 56), all.height() - dp(this, 470));
        size = Math.max(size, dp(this, 120));
        art.addView(glow, new FrameLayout.LayoutParams(size, size, Gravity.CENTER));
        art.addView(cover, new FrameLayout.LayoutParams(size, size, Gravity.CENTER));
        cover.setOnTouchListener(new Slide());
        LinearLayout.LayoutParams a = new LinearLayout.LayoutParams(flat() ? size : -1, flat() ? size : 0, flat() ? 0 : 1);
        if (!flat()) art.setMinimumHeight(size + dp(this, 24));
        both.addView(art, a);

        LinearLayout rest = new LinearLayout(this);
        rest.setOrientation(LinearLayout.VERTICAL);
        rest.setClipChildren(false);
        LinearLayout.LayoutParams rp = new LinearLayout.LayoutParams(flat() ? 0 : -1, -2, flat() ? 1 : 0);
        if (flat()) rp.leftMargin = dp(this, 28);
        both.addView(rest, rp);
        page.addView(both, new LinearLayout.LayoutParams(-1, flat() ? -2 : 0, flat() ? 0 : 1));

        LinearLayout head = new LinearLayout(this);
        head.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout words = new LinearLayout(this);
        words.setOrientation(LinearLayout.VERTICAL);
        title = one(25, Parts.WHITE, 650);
        title.setAccessibilityHeading(true);
        title.setEllipsize(android.text.TextUtils.TruncateAt.MARQUEE);          // a name too long for the line goes by once
        title.setMarqueeRepeatLimit(1);
        title.setHorizontalFadingEdgeEnabled(true);
        by = one(17, Parts.SOFT, 500);
        by.setMinHeight(dp(this, 30));
        by.setOnClickListener(v -> { Song s = Player.state().song(); Library.Artist ar = s == null ? null : Library.artist(s.artist()); if (ar != null) open(ar); });
        words.addView(title);
        words.addView(by);
        head.addView(words, new LinearLayout.LayoutParams(0, -2, 1));
        star = sign(R.drawable.glyph_star, R.string.favorite, () -> { Song s = Player.state().song(); if (s != null) Lists.favorite(this, s, !Lists.favorite(this, s)); });
        head.addView(star);
        rest.addView(head, box(8, flat() ? 0 : 6, 0));

        line = new Parts.Line(this, getString(R.string.place), 0, v -> { asked = v; clocks(Player.state(), (long) (v * Player.state().length())); });
        line.done(() -> { if (asked >= 0) Player.seek(this, (long) (asked * Player.state().length())); asked = -1; });
        rest.addView(line, box(4, 6, 4));
        LinearLayout times = new LinearLayout(this);
        at = text(this, "0:00", 13.5f, Parts.SOFT, 550);
        left = text(this, "", 13.5f, Parts.SOFT, 550);
        for (TextView t : new TextView[] {at, left}) t.setFontFeatureSettings("tnum");
        times.addView(at, new LinearLayout.LayoutParams(0, -2, 1));
        times.addView(left);
        rest.addView(times, box(8, -4, 8));

        LinearLayout keys = new LinearLayout(this);
        keys.setGravity(Gravity.CENTER_VERTICAL);
        keys.setClipChildren(false);
        mix = sign(R.drawable.glyph_shuffle, R.string.shuffle, () -> Player.shuffle(this, !Player.state().shuffled()));
        again = sign(R.drawable.glyph_repeat, R.string.repeat, () -> Player.repeat(this, switch (Player.state().repeat()) { case OFF -> Queue.Repeat.ALL; case ALL -> Queue.Repeat.ONE; case ONE -> Queue.Repeat.OFF; }));
        play = Parts.button(this, R.drawable.glyph_play, getString(R.string.play), () -> Player.toggle(this));
        org.dumbify.look.Pane.on(play, 100, () -> Accent.main() & 0xFFFFFF | 0xE6000000);
        play.setPadding(dp(this, 24), dp(this, 24), dp(this, 24), dp(this, 24));
        play.setScaleType(ImageView.ScaleType.FIT_CENTER);
        ImageView back = Parts.button(this, R.drawable.glyph_skip_back, getString(R.string.back), () -> { way = -1; Player.back(this); }), on = Parts.button(this, R.drawable.glyph_skip_next, getString(R.string.next), () -> { way = 1; Player.next(this); });
        View[] row = {mix, back, play, on, again};
        for (int i = 0; i < row.length; i++) {
            if (i > 0) keys.addView(new View(this), new LinearLayout.LayoutParams(0, 1, 1));
            int s = dp(this, i == 2 ? 78 : i % 2 == 1 ? 58 : 48);
            keys.addView(row[i], new LinearLayout.LayoutParams(s, s));
        }
        rest.addView(keys, box(0, flat() ? 4 : 14, 0));

        LinearLayout foot = new LinearLayout(this);
        foot.setGravity(Gravity.CENTER_VERTICAL);
        next = Parts.pill(this, R.drawable.glyph_queue, getString(R.string.queue), Accent.glass(), () -> go(new Intent(this, QueueActivity.class)));
        next.setTextSize(15);
        next.setSingleLine();
        next.setEllipsize(android.text.TextUtils.TruncateAt.END);
        next.setMinHeight(dp(this, 52));
        foot.addView(next, new LinearLayout.LayoutParams(0, -2, 1));
        moon = Parts.button(this, R.drawable.glyph_moon, getString(R.string.sleep), this::sleep);
        LinearLayout.LayoutParams m = new LinearLayout.LayoutParams(dp(this, 52), dp(this, 52));
        m.leftMargin = dp(this, 10);
        foot.addView(moon, m);
        rest.addView(foot, box(0, flat() ? 8 : 22, 0));

        if (state == null) { rise(); handed(getIntent()); }
    }

    @Override protected void onNewIntent(Intent i) { super.onNewIntent(i); setIntent(i); handed(i); }

    /** Another app's sound plays at once, on its own. */
    private void handed(Intent i) {
        if (!Intent.ACTION_VIEW.equals(i.getAction()) || i.getData() == null) return;
        android.net.Uri uri = i.getData();
        new Thread(() -> {
            Song s = Library.from(this, uri);
            runOnUiThread(() -> { if (s != null) Player.play(this, List.of(s), 0, false); else nothing.setText(R.string.not_sound); });
        }).start();
    }

    @Override public void finish() {
        super.finish();
        overrideActivityTransition(OVERRIDE_TRANSITION_CLOSE, org.dumbify.look.R.anim.page_over, org.dumbify.look.R.anim.page_back);
    }

    private List<Over.Item> menu(Song s) {
        List<Over.Item> can = can(List.of(s), s);
        can.removeIf(i -> i.glyph() == R.drawable.glyph_queue_next || i.glyph() == R.drawable.glyph_queue || i.glyph() == R.drawable.glyph_star || i.glyph() == R.drawable.glyph_star_on);     // it is on already, and the star is right here
        Intent sound = new Intent(AudioEffect.ACTION_DISPLAY_AUDIO_EFFECT_CONTROL_PANEL).putExtra(AudioEffect.EXTRA_AUDIO_SESSION, Player.session()).putExtra(AudioEffect.EXTRA_PACKAGE_NAME, getPackageName()).putExtra(AudioEffect.EXTRA_CONTENT_TYPE, AudioEffect.CONTENT_TYPE_MUSIC);
        if (sound.resolveActivity(getPackageManager()) != null) can.add(Math.min(1, can.size()), new Over.Item(R.drawable.glyph_equalizer, getString(R.string.equalizer), () -> startActivityForResult(sound, 8)));
        return can;
    }

    // ---- Showing

    @Override void fill() { stars(); }

    private void stars() {
        Song s = Player.state().song();
        boolean loved = s != null && Lists.favorite(this, s);
        Parts.change(star, loved ? R.drawable.glyph_star_on : R.drawable.glyph_star, getString(loved ? R.string.unfavorite : R.string.favorite));
        star.setColorFilter(loved ? Accent.light() : Parts.WHITE);
        star.setVisibility(s != null && s.id() == 0 ? View.INVISIBLE : View.VISIBLE);
    }

    @Override void heard() {
        Player.State s = Player.state();
        Song song = s.song();
        body.animate().alpha(song == null ? .4f : 1).setDuration(220);
        Parts.say(nothing, s.trouble() != null ? getString(R.string.trouble, s.trouble()) : song == null ? getString(R.string.nothing) : song.album());
        Parts.change(play, s.playing() ? R.drawable.glyph_pause : R.drawable.glyph_play, getString(s.playing() ? R.string.pause : R.string.play));
        lit(mix, s.shuffled(), R.string.shuffle);
        Parts.change(again, s.repeat() == Queue.Repeat.ONE ? R.drawable.glyph_repeat_one : R.drawable.glyph_repeat, getString(switch (s.repeat()) { case OFF -> R.string.repeat; case ALL -> R.string.repeat_all; case ONE -> R.string.repeat_one; }));
        again.setColorFilter(s.repeat() == Queue.Repeat.OFF ? 0xB8FFFFFF : Accent.light());
        moon.setColorFilter(s.sleeps() ? Accent.light() : Parts.WHITE);
        Queue.Item<Song> then = s.index() >= 0 && s.repeat() != Queue.Repeat.ONE && s.queue().size() > 1 ? s.index() + 1 < s.queue().size() ? s.queue().get(s.index() + 1) : s.repeat() == Queue.Repeat.ALL ? s.queue().get(0) : null : null;
        Parts.say(next, R.drawable.glyph_queue, then == null ? getString(R.string.queue) : getString(R.string.next_is, then.what().title()));
        if (song != null && !song.equals(shown)) change(song);
        tick();
    }

    private void lit(ImageView v, boolean on, int says) {
        v.setColorFilter(on ? Accent.light() : 0xB8FFFFFF);
        v.setSelected(on);
        v.setStateDescription(getString(on ? R.string.on : R.string.off));
    }

    private void change(Song song) {
        boolean first = shown == null;
        shown = song;
        if (first) { title.setText(song.title()); by.setText(song.artist()); } else { Parts.say(title, song.title()); Parts.say(by, song.artist()); }
        title.postDelayed(() -> title.setSelected(true), 1200);
        title.setSelected(false);
        Runnable put = () -> {
            Art.into(cover, song, Art.LARGE);
            Art.fetch(this, song, Art.LARGE, b -> { if (song.equals(shown)) shine(b); });
        };
        if (first || way == 0) put.run();
        else {                                                          // the old one leaves, the new one follows it in
            float out = getWindow().getDecorView().getWidth();
            float was = side.at();
            int w = way;
            cover.animate().alpha(0).setDuration(120).withEndAction(() -> { put.run(); side.set(w * out * .5f); cover.animate().alpha(1).setDuration(200); side.go(0, .82f, 260); });
            side.go(was - w * out * .4f, 1, 300);
        }
        way = 0;
        stars();
    }

    /** The cover's own colors, as light around it. */
    private void shine(Bitmap b) {
        glow.animate().alpha(0).setDuration(160).withEndAction(() -> { glow.setImageBitmap(b); glow.animate().alpha(b == null ? 0 : .62f).setDuration(500); });
    }

    private void clocks(Player.State s, long now) {
        String a = clock(now), b = "-" + clock(Math.max(0, s.length() / 1000 - now / 1000) * 1000);       // both change at the same moment, or the page never rests
        if (!a.contentEquals(at.getText())) at.setText(a);
        if (!b.contentEquals(left.getText())) left.setText(b);
    }

    /** Only while it plays and somebody looks. */
    private void tick() {
        whole.removeCallbacks(tick);
        Player.State s = Player.state();
        if (asked < 0) { clocks(s, s.now()); line.show(s.length() <= 0 ? 0 : (float) s.now() / s.length()); }
        if (s.playing()) whole.postDelayed(tick, 200);
    }

    @Override protected void onStop() { whole.removeCallbacks(tick); super.onStop(); }

    // ---- Sleep

    private void sleep() {
        Player.State s = Player.state();
        LinearLayout in = column();
        in.addView(sheetTitle(getString(R.string.sleep)));
        long rest = s.sleepAt() == 0 ? 0 : Math.max(1, (s.sleepAt() - android.os.SystemClock.elapsedRealtime() + 59_999) / 60_000);
        in.addView(text(this, s.sleepAfter() ? getString(R.string.sleep_song) : rest > 0 ? getResources().getQuantityString(R.plurals.sleep_left, (int) rest, rest) : getString(R.string.sleep_text), 15.5f, Parts.SOFT, 500), box(4, 4, 4));
        LinearLayout panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        in.addView(panel, box(0, 10, 0));
        Over[] me = {null};
        int[] minutes = {0, 15, 30, 45, 60, 90, -1};
        for (int m : minutes) {
            if (m == 0 && !s.sleeps()) continue;
            LinearLayout r = row(panel, m == 0 ? R.drawable.glyph_close : m < 0 ? R.drawable.glyph_music : R.drawable.glyph_moon, m == 0 ? R.string.sleep_off : m < 0 ? R.string.sleep_after : R.string.sleep, null, m < 0 && s.sleepAfter() ? new More.Check(this, true, true) : null);
            if (m > 0) ((TextView) ((android.view.ViewGroup) r.getChildAt(1)).getChildAt(0)).setText(getString(R.string.in_minutes, m));
            r.setOnClickListener(v -> { Player.sleep(this, m); me[0].close(); });
            Parts.press(r);
        }
        me[0] = Over.sheet(this, in);
    }

    // ---- Sliding the cover

    private final class Slide implements View.OnTouchListener {
        private float x, y;
        private int mode;                                           // 0 not yet, 1 sideways, 2 down
        private VelocityTracker speed;

        @SuppressLint("ClickableViewAccessibility")
        @Override public boolean onTouch(View v, MotionEvent e) {
            float dx = e.getRawX() - x, dy = e.getRawY() - y;
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN -> { x = e.getRawX(); y = e.getRawY(); mode = 0; speed = VelocityTracker.obtain(); }
                case MotionEvent.ACTION_MOVE -> {
                    int slop = ViewConfiguration.get(NowActivity.this).getScaledTouchSlop();
                    if (mode == 0 && Math.hypot(dx, dy) > slop) {
                        mode = Math.abs(dx) > Math.abs(dy) ? 1 : dy > 0 && scroll.getScrollY() == 0 ? 2 : 0;
                        if (mode != 0) v.getParent().requestDisallowInterceptTouchEvent(true);
                    }
                    if (mode == 1) side.set(dx); else if (mode == 2) down.set(Math.max(0, dy));
                }
                case MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    boolean up = e.getActionMasked() == MotionEvent.ACTION_UP;
                    speed.computeCurrentVelocity(1000);
                    float vx = speed.getXVelocity(), vy = speed.getYVelocity(), far = dp(NowActivity.this, 90), fast = dp(NowActivity.this, 500);
                    if (mode == 1) {
                        int to = !up ? 0 : dx < -far || vx < -fast && dx < 0 ? 1 : dx > far || vx > fast && dx > 0 ? -1 : 0;
                        Player.State s = Player.state();
                        boolean can = to > 0 ? s.index() + 1 < s.queue().size() || s.repeat() != Queue.Repeat.OFF : to < 0 && (s.index() > 0 || s.repeat() == Queue.Repeat.ALL);
                        if (can && s.queue().size() > 1) { way = to; Player.jump(NowActivity.this, to); } else side.go(0, .7f, 300);
                    } else if (mode == 2) { if (up && (dy > far * 1.4f || vy > fast)) { down.go(whole.getHeight(), 1, 200); finish(); } else down.go(0, .8f, 320); }
                    speed.recycle();
                    return true;
                }
                default -> {}
            }
            // On the screen, not in the cover, which moves along with the finger.
            MotionEvent s = MotionEvent.obtain(e);
            s.setLocation(e.getRawX(), e.getRawY());
            speed.addMovement(s);
            s.recycle();
            return true;
        }
    }
}
