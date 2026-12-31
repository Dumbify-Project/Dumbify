package org.dumbify.look;

import android.animation.ValueAnimator;
import android.app.WallpaperColors;
import android.app.WallpaperManager;
import android.content.Context;
import android.graphics.Color;
import android.provider.Settings;
import android.view.View;
import android.view.ViewGroup;

/**
 * The owner's colour, for every Dumbify app. Chosen in Settings, Screen, and kept as Android's secure setting "dumbify_accent":
 * nothing or "default" for Dumbify's teal, "wallpaper" to follow the wallpaper, or a colour such as "#5B6FC4".
 *
 * Use {@link #main} and its companions when drawing. What sets a colour once, when it is made, says so with {@link #wear}, and is
 * then told when the colour changes.
 */
public final class Accent {
    public static final String SETTING = "dumbify_accent", DEFAULT = "default", WALLPAPER = "wallpaper", GLASS = "dumbify_glass";
    private static final int[] OURS = {0xFF2C94A6, 0xFFFFD0BC, 0xFF04141B, 0xFF082230, 0xFF0A5C6B};
    private static int[] now = OURS.clone();
    private static ValueAnimator run;
    private static int version;
    private static float frost = .5f;

    /** Buttons and switches that are on. White words can be read on it, whatever was chosen. */
    public static int main() { return now[0]; }
    /** Small headings and dots. */
    public static int light() { return now[1]; }
    /** What dims the wallpaper behind a page, this see-through (0 to 255). */
    public static int deep(int alpha) { return now[2] & 0xFFFFFF | alpha << 24; }
    /** The tint in the glass. */
    public static int glass() { return now[3] & 0xFFFFFF | 0x47000000; }
    /** Signs drawn on white. */
    public static int ink() { return now[4]; }

    /** How frosted the owner likes glass, from 0 (clear) to 1. The slider for it is in the launcher's settings. */
    public static float frost() { return frost; }

    /** Changes each time the colour does. */
    public static int version() { return version; }

    public static String chosen(Context c) {
        String s = Settings.Secure.getString(c.getContentResolver(), SETTING);
        return s == null || s.isEmpty() ? DEFAULT : s;
    }

    /** Looks up the owner's choice. True if the colour is now another one. */
    public static boolean load(Context c) {
        int[] wanted = colours(c);
        float glass = Math.max(0, Math.min(1, Settings.Secure.getFloat(c.getContentResolver(), GLASS, .5f)));
        if (glass != frost) { frost = glass; version++; }
        if (java.util.Arrays.equals(wanted, now) || run != null && run.isRunning()) return false;
        now = wanted;
        version++;
        return true;
    }

    /** As {@link #load}, but flowing from the old colour to the new. */
    public static void flow(Context c, View... over) {
        int[] from = now.clone(), to = colours(c);
        if (run != null) run.cancel();
        run = ValueAnimator.ofFloat(0, 1).setDuration(520);
        run.setInterpolator(Parts.EASE);
        run.addUpdateListener(a -> {
            for (int i = 0; i < to.length; i++) now[i] = Parts.mix(from[i], to[i], (float) a.getAnimatedValue());
            for (View v : over) tell(v);
        });
        now = from;
        version++;
        run.start();
    }

    /** Sets a colour now, and again whenever the owner's colour changes. */
    public static void wear(View v, Runnable set) {
        v.setTag(R.id.look_wears, set);
        set.run();
    }

    /** The colour changed: everything in here puts it on. */
    public static void tell(View v) {
        if (v.getTag(R.id.look_wears) instanceof Runnable set) set.run();
        v.invalidate();
        if (v instanceof ViewGroup g) for (int i = 0; i < g.getChildCount(); i++) tell(g.getChildAt(i));
    }

    private static int[] colours(Context c) {
        String s = chosen(c);
        if (s.equals(DEFAULT)) return OURS.clone();
        int picked;
        try {
            picked = s.equals(WALLPAPER) ? wallpaper(c) : Color.parseColor(s);
        } catch (IllegalArgumentException e) {
            picked = 0;
        }
        return picked == 0 ? OURS.clone() : from(picked);
    }

    /** The liveliest of the wallpaper's three main colours. 0 when there is no telling, as with some live wallpapers. */
    private static int wallpaper(Context c) {
        WallpaperColors w = c.getSystemService(WallpaperManager.class).getWallpaperColors(WallpaperManager.FLAG_SYSTEM);
        if (w == null) return 0;
        Color[] all = {w.getPrimaryColor(), w.getSecondaryColor(), w.getTertiaryColor()};
        float best = -1;
        int found = 0;
        for (int i = 0; i < all.length; i++) {
            if (all[i] == null) continue;
            float[] hsv = new float[3];
            Color.colorToHSV(all[i].toArgb(), hsv);
            float lively = hsv[1] * (.35f + hsv[2]) * (1 - .12f * i);          // the first covers most of the picture
            if (lively > best) { best = lively; found = all[i].toArgb(); }
        }
        return found;
    }

    /** A family of five from one colour. */
    static int[] from(int color) {
        float[] hsv = new float[3];
        Color.colorToHSV(color, hsv);
        float hue = hsv[0], much = Math.min(hsv[1], .76f);
        boolean grey = much < .1f;
        if (!grey) much = Math.max(much, .4f);
        float bright = .92f;
        while (bright > .2f && 1.05f / (Color.luminance(hsv(hue, much, bright)) + .05f) < 3.5f) bright -= .01f;       // as easy to read on as our teal
        return new int[] {hsv(hue, much, bright), hsv(hue, grey ? 0 : .24f, 1), hsv(hue, grey ? .1f : .78f, .1f), hsv(hue, grey ? .1f : .72f, .19f), hsv(hue, Math.min(.9f, much * 1.2f), .42f)};
    }

    /** What a choice will look like once it is made. */
    public static int preview(int color) { return from(color)[0]; }

    private static int hsv(float h, float s, float v) { return Color.HSVToColor(new float[] {h, s, v}); }

    private Accent() {}
}
