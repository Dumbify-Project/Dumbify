package org.dumbify.gallery;

import static org.dumbify.look.Parts.dp;
import static org.dumbify.look.Parts.text;

import android.app.Activity;
import android.app.KeyguardManager;
import android.content.ClipData;
import android.content.Intent;
import android.graphics.drawable.ColorDrawable;
import android.media.AudioManager;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.MediaStore;
import android.text.format.DateFormat;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.VideoView;

import org.dumbify.gallery.Shots.Shot;
import org.dumbify.look.Accent;
import org.dumbify.look.Pane;
import org.dumbify.look.Parts;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * One picture at a time, on black. Tap for the date and the buttons.
 *
 * Opened by the camera while the phone is locked, it shows the pictures the camera hands over and no others, and offers no way out
 * of them: no sharing, no gallery behind it.
 */
public final class ViewActivity extends Activity implements Stage.Told {
    static final String AT = "at";
    private static final String SECURE = "android.provider.action.REVIEW_SECURE";
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Runnable follow = this::follow;
    private final ColorDrawable black = new ColorDrawable(0xFF000000);
    private List<Shot> all;
    private Stage stage;
    private FrameLayout root;
    private LinearLayout head, foot;
    private TextView date;
    private ImageView play;
    private VideoView video;
    private Parts.Line place;
    private boolean bars = true, locked, own, hidden, asking, busy;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        Accent.load(this);
        locked = SECURE.equals(getIntent().getAction());
        if (locked) setShowWhenLocked(true);
        setVolumeControlStream(AudioManager.STREAM_MUSIC);
        int at = state != null ? state.getInt(AT) : getIntent().getIntExtra(AT, 0);
        own = !locked && getIntent().getData() == null;                 // never the gallery itself over the lock
        all = own ? Shots.shown : given();
        if (all.isEmpty() || at >= all.size()) { finish(); return; }     // Android had closed us, and the list with it

        hidden = own && Vault.ours(all.get(0).uri());
        if (hidden) getWindow().addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE);
        root = new FrameLayout(this);
        root.setBackground(black);
        Pane.overPicture(root);
        stage = new Stage(this, all, at, this);
        root.addView(stage);
        play = new ImageView(this);
        play.setImageResource(R.drawable.glyph_play);
        play.setScaleType(ImageView.ScaleType.CENTER);
        play.setBackground(Parts.round(this, 0x73000000, 40));
        play.setContentDescription(getString(R.string.play));
        play.setOnClickListener(v -> play());
        Parts.press(play);
        root.addView(play, new FrameLayout.LayoutParams(dp(this, 80), dp(this, 80), Gravity.CENTER));

        head = new LinearLayout(this);
        head.setBackground(new android.graphics.drawable.GradientDrawable(android.graphics.drawable.GradientDrawable.Orientation.TOP_BOTTOM, new int[] {0x99000000, 0}));
        date = text(this, "", 17, Parts.WHITE, 600);
        date.setGravity(Gravity.CENTER);
        head.addView(date, new LinearLayout.LayoutParams(-1, -2));
        root.addView(head, new FrameLayout.LayoutParams(-1, -2, Gravity.TOP));
        foot = new LinearLayout(this);
        foot.setOrientation(LinearLayout.VERTICAL);
        foot.setBackground(new android.graphics.drawable.GradientDrawable(android.graphics.drawable.GradientDrawable.Orientation.BOTTOM_TOP, new int[] {0x99000000, 0}));
        root.addView(foot, new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM));
        root.setOnApplyWindowInsetsListener((v, i) -> {
            android.graphics.Insets s = i.getInsetsIgnoringVisibility(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
            head.setPadding(s.left + dp(this, 20), s.top + dp(this, 12), s.right + dp(this, 20), dp(this, 26));
            foot.setPadding(s.left + dp(this, 16), dp(this, 26), s.right + dp(this, 16), s.bottom + dp(this, 14));
            return WindowInsets.CONSUMED;
        });
        setContentView(root);
        getWindow().getInsetsController().setSystemBarsBehavior(WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
        at(at);
    }

    @Override protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        if (stage != null) out.putInt(AT, stage.at());
    }

    /** What another app sent. */
    private List<Shot> given() {
        List<Shot> some = new ArrayList<>();
        add(some, getIntent().getData());
        ClipData more = getIntent().getClipData();
        if (more != null && !Intent.ACTION_VIEW.equals(getIntent().getAction())) for (int i = 0; i < more.getItemCount(); i++) add(some, more.getItemAt(i).getUri());
        return some;
    }

    private void add(List<Shot> to, Uri u) {
        if (u == null || Vault.ours(u) || to.stream().anyMatch(s -> s.uri().equals(u))) return;
        String type = null;
        try {
            type = getContentResolver().getType(u);
        } catch (RuntimeException e) {
            type = getIntent().getType();                               // an app that hands something over and then won't say what
        }
        if (type == null) type = getIntent().getType();
        to.add(new Shot(u, type != null && type.startsWith("video/"), type, 0, 0, 0, ""));
    }

    // ---- What the stage says

    @Override public void at(int i) {
        quiet();
        Shot s = all.get(i);
        Locale here = Locale.getDefault();
        boolean thisYear = s.when().getYear() == LocalDate.now().getYear();
        date.setText(s.taken() == 0 ? "" : DateTimeFormatter.ofPattern(DateFormat.getBestDateTimePattern(here, (thisYear ? "dMMMM" : "dMMMMy") + (DateFormat.is24HourFormat(this) ? "Hm" : "hma")), here).format(s.when()));
        play.setVisibility(s.video() ? View.VISIBLE : View.GONE);
        play.setAlpha(1f);
        stage.setContentDescription(getString(s.video() ? R.string.video : R.string.photo) + ", " + date.getText());
        buttons();
    }

    @Override public void tapped() {
        if (asking) { asking = false; buttons(); return; }
        bars(!bars);
    }

    @Override public void pulled(float far) {
        black.setAlpha(Math.round(255 * (1 - .85f * far)));
        head.setAlpha(bars ? 1 - Math.min(1, far * 3) : 0);
        foot.setAlpha(head.getAlpha());
        if (all.get(stage.at()).video()) play.setAlpha(1 - Math.min(1, far * 3));
    }

    @Override public void leave() {
        quiet();
        head.animate().alpha(0).setDuration(120);
        foot.animate().alpha(0).setDuration(120);
        stage.animate().alpha(0).translationY(dp(this, 60)).setDuration(170).setInterpolator(Parts.EASE);
        root.animate().alpha(0).setDuration(200).withEndAction(() -> { finish(); overrideActivityTransition(OVERRIDE_TRANSITION_CLOSE, 0, 0); });
    }

    private void bars(boolean on) {
        bars = on;
        for (View v : new View[] {head, foot}) {
            v.setVisibility(View.VISIBLE);
            v.animate().alpha(on ? 1 : 0).setDuration(200).withEndAction(() -> v.setVisibility(on ? View.VISIBLE : View.INVISIBLE));
        }
        WindowInsetsController w = getWindow().getInsetsController();
        if (on) w.show(WindowInsets.Type.systemBars()); else w.hide(WindowInsets.Type.systemBars());
    }

    // ---- Buttons

    private void buttons() {
        asking = false;
        foot.removeAllViews();
        place = null;
        if (all.get(stage.at()).video() && video != null) {
            place = new Parts.Line(this, getString(R.string.position), 0, v -> { if (video != null && video.getDuration() > 0) video.seekTo(Math.round(video.getDuration() * v)); });
            foot.addView(place, row(0));
        }
        Shot s = all.get(stage.at());
        boolean ours = MediaStore.AUTHORITY.equals(s.uri().getAuthority());
        if (locked && getSystemService(KeyguardManager.class).isKeyguardLocked()) {
            if (ours) foot.addView(Parts.pill(this, R.drawable.glyph_trash, getString(R.string.delete), Parts.QUIET, this::sure), row(8));
            return;
        }
        if (hidden) {
            foot.addView(MainActivity.beside(this, Parts.action(this, R.drawable.glyph_trash_forever, getString(R.string.delete), Parts.QUIET, this::sure), Parts.action(this, R.drawable.glyph_unlock, getString(R.string.take_out), Parts.QUIET, this::out)), row(8));
            return;
        }
        TextView share = Parts.pill(this, R.drawable.glyph_share, getString(R.string.share), Parts.QUIET, this::share);
        foot.addView(ours ? pair(Parts.pill(this, R.drawable.glyph_trash, getString(R.string.delete), Parts.QUIET, this::sure), share) : share, row(8));
    }

    private LinearLayout.LayoutParams row(int top) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, -2);
        p.topMargin = dp(this, top);
        return p;
    }

    private LinearLayout pair(TextView a, TextView b) {
        LinearLayout row = new LinearLayout(this);
        row.addView(a, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1);
        p.leftMargin = dp(this, 10);
        row.addView(b, p);
        return row;
    }

    private void share() {
        Shot s = all.get(stage.at());
        Intent i = new Intent(Intent.ACTION_SEND).setType(s.type() == null ? "image/*" : s.type()).putExtra(Intent.EXTRA_STREAM, s.uri()).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        i.setClipData(ClipData.newRawUri(null, s.uri()));
        startActivity(Intent.createChooser(i, null));
    }

    private void sure() {
        quiet();
        asking = true;
        Parts.unfold(root);
        foot.removeAllViews();
        say(getResources().getQuantityString(hidden ? R.plurals.gone_for_good : R.plurals.to_trash, 1, "1"));
        foot.addView(pair(Parts.pill(this, R.drawable.glyph_close, getString(R.string.cancel), Parts.QUIET, () -> { Parts.unfold(root); buttons(); }), Parts.pill(this, R.drawable.glyph_trash, getString(R.string.delete), Accent.main(), this::trash)), row(12));
    }

    private void say(String words) {
        TextView t = text(this, words, 17, Parts.WHITE, 550);
        t.setGravity(Gravity.CENTER);
        foot.addView(t, row(8));
    }

    private void trash() { away(s -> hidden ? Vault.delete(this, List.of(s)) : Shots.trash(this, List.of(s), true)); }

    /** Out of the vault, back among the others. */
    private void out() { away(s -> Vault.show(this, List.of(s), n -> {})); }

    private void away(java.util.function.ToIntFunction<Shot> how) {
        if (busy) return;
        busy = true;
        int i = stage.at();
        Shot s = all.get(i);
        new Thread(() -> {
            boolean done = how.applyAsInt(s) == 1;
            main.post(() -> {
                busy = false;
                if (isDestroyed()) return;
                if (!done) { buttons(); say(getString(R.string.not_done)); return; }
                all = new ArrayList<>(all);
                all.remove(i);
                if (own) Shots.shown = all;
                if (all.isEmpty()) { finish(); return; }
                stage.set(all, i);
                at(stage.at());
            });
        }).start();
    }

    // ---- Videos

    private void play() {
        if (video != null) {
            if (video.isPlaying()) { video.pause(); play.animate().alpha(1).setDuration(160); }
            else { video.start(); play.animate().alpha(0).setDuration(200); main.post(follow); }
            return;
        }
        video = new VideoView(this);
        video.setOnPreparedListener(m -> { play.animate().alpha(0).setDuration(200); video.start(); buttons(); main.post(follow); });
        video.setOnCompletionListener(m -> { quiet(); play.animate().alpha(1).setDuration(200); buttons(); });
        video.setOnErrorListener((m, a, b) -> { quiet(); play.setAlpha(1f); buttons(); say(getString(R.string.cant_play)); return true; });
        video.setOnClickListener(v -> play());
        root.addView(video, 1, new FrameLayout.LayoutParams(-1, -1, Gravity.CENTER));
        video.setVideoURI(all.get(stage.at()).uri());
        getWindow().addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
    }

    private void follow() {
        if (video == null) return;
        if (place != null && video.getDuration() > 0) place.show(video.getCurrentPosition() / (float) video.getDuration());
        if (video.isPlaying()) main.postDelayed(follow, 60);
    }

    /** Ends a video. */
    private void quiet() {
        main.removeCallbacks(follow);
        if (video == null) return;
        VideoView v = video;
        video = null;
        v.stopPlayback();
        root.removeView(v);
        getWindow().clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
    }

    @Override protected void onStart() {
        super.onStart();
        if (!hidden) return;
        Vault.watch(true, false);
        if (!Vault.isOpen()) finish();                                  // it locked itself while we were away
    }

    @Override protected void onStop() {
        super.onStop();
        if (hidden) Vault.watch(false, isChangingConfigurations());
    }

    @Override protected void onPause() {
        super.onPause();
        if (video != null && video.isPlaying()) { video.pause(); play.setAlpha(1f); }
    }

    @Override protected void onDestroy() {
        super.onDestroy();
        if (stage != null) stage.end();
    }
}
