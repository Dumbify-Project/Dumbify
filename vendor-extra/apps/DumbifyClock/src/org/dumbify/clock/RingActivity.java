package org.dumbify.clock;

import static org.dumbify.look.Parts.dp;
import static org.dumbify.look.Parts.text;

import android.app.Activity;
import android.graphics.drawable.GradientDrawable;
import android.media.AudioManager;
import android.os.Bundle;
import android.text.format.DateFormat;
import android.view.Gravity;
import android.view.View;
import android.view.WindowInsets;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.window.OnBackInvokedDispatcher;

import org.dumbify.look.Accent;
import org.dumbify.look.GlassClock;
import org.dumbify.look.Pane;
import org.dumbify.look.Parts;
import org.dumbify.look.Rings;

import java.util.Date;

/** What rings, over everything, the lock included. The time in glass, rings on the water, and two buttons a sleepy thumb can't miss. */
public final class RingActivity extends Activity {
    private FrameLayout root;
    private LinearLayout middle, foot;
    private GlassClock clock;
    private Rings rings;
    private TextView name;
    private Ring.What shown;
    private boolean leaving, flat;                      // flat: the phone lies on its side, as on a nightstand
    private final Runnable beat = this::beat;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        setVolumeControlStream(AudioManager.STREAM_ALARM);
        // Going back would leave it ringing with nothing to stop it by.
        getOnBackInvokedDispatcher().registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT, () -> {});
        flat = getResources().getConfiguration().orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE;
        root = new FrameLayout(this);
        Accent.load(this);
        root.setBackgroundColor(Accent.deep(0x70));
        rings = new Rings(this);
        root.addView(rings);
        middle = new LinearLayout(this);
        middle.setOrientation(LinearLayout.VERTICAL);
        clock = new GlassClock(this);
        middle.addView(clock, new LinearLayout.LayoutParams(-1, -2));
        name = text(this, "", 22, 0xE6FFFFFF, 550);
        name.setGravity(Gravity.CENTER);
        name.setPadding(dp(this, 28), 0, dp(this, 28), 0);
        middle.addView(name, new LinearLayout.LayoutParams(-1, -2));
        FrameLayout.LayoutParams at = new FrameLayout.LayoutParams(-1, -2, Gravity.CENTER);
        at.bottomMargin = dp(this, flat ? 84 : 110);
        root.addView(middle, at);
        foot = new LinearLayout(this);
        foot.setOrientation(flat ? LinearLayout.HORIZONTAL : LinearLayout.VERTICAL);
        root.addView(foot, new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM));
        root.setOnApplyWindowInsetsListener((v, all) -> {
            android.graphics.Insets i = all.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
            foot.setPadding(i.left + dp(this, 20), 0, i.right + dp(this, 20), i.bottom + dp(this, flat ? 14 : 26));
            return WindowInsets.CONSUMED;
        });
        org.dumbify.look.Backdrop.on(root);
        setContentView(root);
        getWindow().setBackgroundBlurRadius(0);
    }

    @Override protected void onStart() {
        super.onStart();
        Ring.watcher = this::look;
        look();
    }

    @Override protected void onStop() {
        super.onStop();
        Ring.watcher = null;
        root.removeCallbacks(beat);
    }

    private void look() {
        Ring.What w = Ring.front();
        if (w == null) { leave(); return; }
        if (w.equals(shown)) { root.removeCallbacks(beat); beat(); return; }
        shown = w;
        name.setText(w.alarm() ? Notes.name(this, w) : w.label().isEmpty() ? getString(R.string.time_up, Clock.words(w.length())) : w.label());
        foot.removeAllViews();
        button(w.alarm() ? R.drawable.glyph_snooze : R.drawable.glyph_plus, w.alarm() ? getString(R.string.snooze, Clock.words(Clock.SNOOZE)) : getString(R.string.more_time), Accent.glass(), w.alarm() ? 92 : 68, () -> Ring.later(this, w.id()));
        button(R.drawable.glyph_stop, getString(R.string.stop), Accent.main(), w.alarm() ? 68 : 92, () -> Ring.stop(this, w.id()));
        root.removeCallbacks(beat);
        beat();
        for (View v : new View[] {middle, foot}) {
            v.setAlpha(0);
            v.setTranslationY(dp(this, v == middle ? 0 : 30));
            v.animate().alpha(1).translationY(0).setStartDelay(v == middle ? 0 : 220).setDuration(520).setInterpolator(Parts.EASE);
        }
        middle.setScaleX(.9f);
        middle.setScaleY(.9f);
        middle.animate().scaleX(1).scaleY(1);
    }

    private void button(int glyph, String words, int color, int upright, Runnable run) {
        int tall = flat ? 64 : upright;
        TextView b = Parts.pill(this, glyph, words, color, run);
        b.setTextSize(20);
        b.setMinHeight(dp(this, tall));
        boolean stops = color == Accent.main();
        Pane.on(b, tall / 2f, () -> stops ? Accent.main() & 0xFFFFFF | 0xE6000000 : Accent.glass());
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(flat ? 0 : -1, -2, flat ? 1 : 0);
        if (!flat) p.topMargin = dp(this, 12);
        else if (foot.getChildCount() > 0) p.leftMargin = dp(this, 12);
        foot.addView(b, p);
    }

    /** New rings, for as long as it sounds. */
    private void beat() {
        clock.show(DateFormat.format(DateFormat.is24HourFormat(this) ? "H:mm" : "h:mm", new Date()).toString());
        rings.spread();
        root.postDelayed(beat, 4600);
    }

    private void leave() {
        if (leaving) return;
        leaving = true;
        root.removeCallbacks(beat);
        rings.still();
        root.animate().alpha(0).setDuration(shown == null ? 0 : 280).setInterpolator(Parts.EASE).withEndAction(() -> {
            finishAndRemoveTask();
            overrideActivityTransition(OVERRIDE_TRANSITION_CLOSE, 0, 0);
        });
    }
}
