package org.dumbify.camera;

import static org.dumbify.look.Parts.dp;
import static org.dumbify.look.Parts.text;

import android.Manifest;
import android.app.Activity;
import android.content.ClipData;
import android.content.ContentValues;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Matrix;
import android.graphics.SurfaceTexture;
import android.media.ExifInterface;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.MediaStore;
import android.util.Log;
import android.util.Size;
import android.view.GestureDetector;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.OrientationEventListener;
import android.view.ScaleGestureDetector;
import android.view.TextureView;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.dumbify.look.Accent;
import org.dumbify.look.Pane;
import org.dumbify.look.Parts;
import org.dumbify.look.Picture;

import java.io.ByteArrayInputStream;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.OutputStream;
import java.text.NumberFormat;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Photos and videos. No filters, no modes, no beauty, nothing that suggests what to do with a picture.
 *
 * The page itself never turns: only the signs do, so that the button stays under the thumb.
 */
public class MainActivity extends Activity implements Lens.Told {
    private static final String TAG = "DumbifyCamera";
    private static final int[] FLASH = {Lens.OFF, Lens.AUTO, Lens.ON}, WAITS = {0, 3, 10};
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService saver = Executors.newSingleThreadExecutor();
    private final Runnable tick = this::tick, count = this::count, hush = this::hush;
    /** What was taken since it was opened, newest first. All that can be seen from the lock screen. */
    private final ArrayList<Uri> mine = new ArrayList<>();
    private Lens lens;
    private SharedPreferences kept;
    private FrameLayout root, frame, held;
    private TextureView picture;
    private Over over;
    private Shutter shutter;
    private Picture last;
    private ImageView flash, timer, grid, flip;
    private Parts.Choice modes;
    private LinearLayout top, foot, zooms, confirm;
    private TextView note, time;
    private OrientationEventListener turning;
    private boolean video, front, here, asked, lamp, broad, waitingForUse;
    private int flashing, waiting, left, degrees;
    private float zoom = 1, least = 1, most = 1;
    private long began;
    private Uri filming;
    private byte[] one;

    protected boolean locked() { return false; }

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        Accent.load(this);
        kept = getSharedPreferences("camera", MODE_PRIVATE);
        String what = String.valueOf(getIntent().getAction());
        asked = MediaStore.ACTION_IMAGE_CAPTURE.equals(what) || MediaStore.ACTION_VIDEO_CAPTURE.equals(what) || MediaStore.ACTION_IMAGE_CAPTURE_SECURE.equals(what);
        video = state != null ? state.getBoolean("video") : MediaStore.ACTION_VIDEO_CAPTURE.equals(what) || MediaStore.INTENT_ACTION_VIDEO_CAMERA.equals(what);
        front = state != null && state.getBoolean("front");
        flashing = kept.getInt("flash", Lens.AUTO);
        waiting = kept.getInt("timer", 0);
        lens = new Lens(this, this);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        build();
        turning = new OrientationEventListener(this) {
            @Override public void onOrientationChanged(int d) {
                if (d == ORIENTATION_UNKNOWN) return;
                int to = (d + 45) / 90 * 90 % 360, off = Math.abs(d - degrees);
                if (to == degrees || Math.min(off, 360 - off) < 55) return;          // not back and forth when it is held in between
                degrees = to;
                lens.held(to);
                turn(true);
            }
        };
        if (!may(Manifest.permission.CAMERA) && state == null) request();
    }

    @Override protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        out.putBoolean("video", video);
        out.putBoolean("front", front);
    }

    @Override protected void onNewIntent(Intent i) {
        super.onNewIntent(i);
        setIntent(i);
    }

    private boolean may(String what) { return checkSelfPermission(what) == PackageManager.PERMISSION_GRANTED; }
    private void request() { requestPermissions(new String[] {Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO}, 1); }
    @Override public void onRequestPermissionsResult(int code, String[] what, int[] said) { if (here) begin(); }

    @Override protected void onResume() {
        super.onResume();
        here = true;
        if (turning.canDetectOrientation()) turning.enable();
        begin();
        newest();
    }

    @Override protected void onPause() {
        super.onPause();
        here = false;
        turning.disable();
        stopWaiting();
        lens.stop();                                                    // ends a recording too, and keeps it
        picture.animate().alpha(0).setDuration(80);
    }

    @Override protected void onDestroy() {
        super.onDestroy();
        saver.shutdown();
    }

    private void begin() {
        if (!may(Manifest.permission.CAMERA)) {
            say(getString(R.string.ask), false);
            note.setOnClickListener(v -> { if (shouldShowRequestPermissionRationale(Manifest.permission.CAMERA)) request(); else startActivity(new Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", getPackageName(), null))); });
            return;
        }
        if (note.hasOnClickListeners()) { note.setOnClickListener(null); note.setClickable(false); hush(); }
        if (here && picture.isAvailable() && !waitingForUse) { lens.held(degrees); lens.flash(flashing); lens.start(picture.getSurfaceTexture(), front, video); }
    }

    // ---- The page

    private void build() {
        root = new FrameLayout(this);
        root.setBackgroundColor(0xFF000000);
        Pane.overPicture(root);
        LinearLayout all = new LinearLayout(this);
        all.setOrientation(LinearLayout.VERTICAL);
        top = new LinearLayout(this);
        top.setGravity(Gravity.CENTER_VERTICAL);
        flash = Parts.button(this, R.drawable.glyph_flash_auto, "", this::flash);
        timer = Parts.button(this, R.drawable.glyph_timer, "", this::timer);
        grid = Parts.button(this, R.drawable.glyph_grid, "", () -> { kept.edit().putBoolean("grid", !kept.getBoolean("grid", false)).apply(); looks(true); });
        for (View v : new View[] {flash, timer, grid}) {
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(dp(this, 48), dp(this, 48));
            p.rightMargin = dp(this, 12);
            top.addView(v, p);
        }
        time = text(this, "", 18, Parts.WHITE, 600);
        time.setFontFeatureSettings("tnum");
        time.setGravity(Gravity.END);
        top.addView(time, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        all.addView(top, new LinearLayout.LayoutParams(-1, -2));

        FrameLayout middle = new FrameLayout(this);
        frame = new FrameLayout(this) {
            @Override protected void onMeasure(int w, int h) {           // as wide as the phone, in the shape of the picture
                int wide = MeasureSpec.getSize(w), high = Math.round(wide * (broad ? 16f / 9 : 4f / 3));
                super.onMeasure(MeasureSpec.makeMeasureSpec(wide, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(high, MeasureSpec.EXACTLY));
            }
        };
        broad = video;
        frame.setBackground(Parts.round(this, 0xFF0A1418, 28));
        frame.setClipToOutline(true);
        picture = new TextureView(this);
        picture.setAlpha(0);
        picture.setSurfaceTextureListener(new TextureView.SurfaceTextureListener() {
            @Override public void onSurfaceTextureAvailable(SurfaceTexture s, int w, int h) { begin(); }
            @Override public void onSurfaceTextureSizeChanged(SurfaceTexture s, int w, int h) {}
            @Override public boolean onSurfaceTextureDestroyed(SurfaceTexture s) { lens.stop(); return true; }
            @Override public void onSurfaceTextureUpdated(SurfaceTexture s) {}
        });
        frame.addView(picture, new FrameLayout.LayoutParams(-1, -1));
        over = new Over(this);
        over.grid(kept.getBoolean("grid", false), false);
        frame.addView(over, new FrameLayout.LayoutParams(-1, -1));
        held = new FrameLayout(this);                                   // what was just taken for another app
        held.setVisibility(View.GONE);
        frame.addView(held, new FrameLayout.LayoutParams(-1, -1));
        note = text(this, "", 16, Parts.WHITE, 550);
        note.setGravity(Gravity.CENTER);
        note.setBackground(Parts.round(this, 0x99000000, 24));
        note.setPadding(dp(this, 20), dp(this, 12), dp(this, 20), dp(this, 12));
        note.setAlpha(0);
        note.setVisibility(View.INVISIBLE);
        note.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        FrameLayout.LayoutParams n = new FrameLayout.LayoutParams(-2, -2, Gravity.CENTER);
        n.leftMargin = n.rightMargin = dp(this, 28);
        frame.addView(note, n);
        touches();
        middle.addView(frame, new FrameLayout.LayoutParams(-1, -2, Gravity.TOP));
        all.addView(middle, new LinearLayout.LayoutParams(-1, 0, 1));
        middle.setClipChildren(false);
        all.setClipChildren(false);
        root.addView(all, new FrameLayout.LayoutParams(-1, -1));

        foot = new LinearLayout(this);
        foot.setOrientation(LinearLayout.VERTICAL);
        foot.setGravity(Gravity.CENTER_HORIZONTAL);
        zooms = new LinearLayout(this);
        zooms.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-2, dp(this, 48));
        p.bottomMargin = dp(this, 12);
        foot.addView(zooms, p);
        LinearLayout buttons = new LinearLayout(this);
        buttons.setGravity(Gravity.CENTER_VERTICAL);
        last = new Picture(this, 18);
        last.setContentDescription(getString(R.string.last));
        last.setOnClickListener(v -> look());
        Parts.press(last);
        shutter = new Shutter(this);
        shutter.film(video);
        shutter.setOnClickListener(v -> press());
        flip = Parts.button(this, R.drawable.glyph_camera_flip, getString(R.string.flip), this::flip);
        ViewGroup.LayoutParams s = new LinearLayout.LayoutParams(dp(this, 56), dp(this, 56));
        for (View v : new View[] {last, shutter, flip}) {
            FrameLayout cell = new FrameLayout(this);
            cell.setClipChildren(false);
            cell.addView(v, new FrameLayout.LayoutParams(v == shutter ? -2 : s.width, v == shutter ? -2 : s.height, Gravity.CENTER));
            buttons.addView(cell, new LinearLayout.LayoutParams(0, -2, 1));
        }
        foot.addView(buttons, new LinearLayout.LayoutParams(-1, -2));
        if (!asked) {
            modes = new Parts.Choice(this, new int[] {R.string.photo, R.string.video}, video ? 1 : 0, i -> mode(i == 1));
            p = new LinearLayout.LayoutParams(dp(this, 220), -2);
            p.topMargin = dp(this, 14);
            foot.addView(modes, p);
        }
        confirm = new LinearLayout(this);
        confirm.setVisibility(View.GONE);
        confirm.addView(Parts.pill(this, R.drawable.glyph_refresh, getString(R.string.again), Parts.QUIET, this::again), new LinearLayout.LayoutParams(0, -2, 1));
        p = new LinearLayout.LayoutParams(0, -2, 1);
        p.leftMargin = dp(this, 10);
        confirm.addView(Parts.pill(this, R.drawable.glyph_check, getString(R.string.use), Accent.main(), this::use), p);
        root.addView(foot, new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM));
        root.addView(confirm, new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM));
        root.setOnApplyWindowInsetsListener((v, i) -> {
            android.graphics.Insets b = i.getInsetsIgnoringVisibility(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
            top.setPadding(dp(this, 14), b.top + dp(this, 6), dp(this, 20), dp(this, 10));
            foot.setPadding(dp(this, 14), 0, dp(this, 14), b.bottom + dp(this, 12));
            confirm.setPadding(dp(this, 16), 0, dp(this, 16), b.bottom + dp(this, 40));
            return WindowInsets.CONSUMED;
        });
        flip.setVisibility(lens.both() ? View.VISIBLE : View.INVISIBLE);
        if (asked) last.setVisibility(View.INVISIBLE);
        looks(false);
        setContentView(root);
    }

    /** What the buttons show and say. */
    private void looks(boolean softly) {
        int glyph = flashing == Lens.OFF ? R.drawable.glyph_flash_off : flashing == Lens.ON ? R.drawable.glyph_flash : R.drawable.glyph_flash_auto;
        int says = flashing == Lens.OFF ? R.string.flash_off : flashing == Lens.ON ? R.string.flash_on : R.string.flash_auto;
        if (video) { boolean on = flashing == Lens.ON; glyph = on ? R.drawable.glyph_flash : R.drawable.glyph_flash_off; says = on ? R.string.light_on : R.string.light_off; }
        sign(flash, glyph, getString(says), softly);
        sign(timer, waiting == 0 ? R.drawable.glyph_timer : R.drawable.glyph_stopwatch, waiting == 0 ? getString(R.string.timer_off) : getString(R.string.timer_on, number(waiting)), softly);
        boolean lines = kept.getBoolean("grid", false);
        over.grid(lines, softly);
        sign(grid, R.drawable.glyph_grid, getString(lines ? R.string.grid_on : R.string.grid_off), softly);
        lit(flash, flashing == Lens.ON);
        lit(timer, waiting > 0);
        lit(grid, lines);
        shutter.setContentDescription(getString(lens.recording() ? R.string.stop : video ? R.string.record : R.string.take));
    }

    private void sign(ImageView v, int glyph, String says, boolean softly) {
        if (softly) { Parts.change(v, glyph, says); return; }
        v.setImageResource(glyph);
        v.setContentDescription(says);
        v.setTooltipText(says);
    }

    private void lit(ImageView v, boolean on) { ((Pane) v.getBackground()).tint(on ? Accent::main : Accent::glass); }

    private static String number(float n) {
        NumberFormat f = NumberFormat.getInstance();
        f.setMaximumFractionDigits(1);
        return f.format(n);
    }

    private void say(String words, boolean passes) {
        main.removeCallbacks(hush);
        note.setText(words);
        note.setVisibility(View.VISIBLE);
        note.animate().alpha(1).setDuration(200).withEndAction(null);
        if (passes) main.postDelayed(hush, 2600);
    }

    private void hush() { note.animate().alpha(0).setDuration(240).withEndAction(() -> note.setVisibility(View.INVISIBLE)); }

    /** The signs stand up, the shorter way round. */
    private void turn(boolean softly) {
        for (View v : new View[] {flash, timer, grid, flip, last}) {
            float to = -degrees, from = v.getRotation();
            while (to - from > 180) to -= 360;
            while (to - from < -180) to += 360;
            if (softly) v.animate().rotation(to).setDuration(320).setInterpolator(Parts.EASE); else v.setRotation(to);
        }
        for (int i = 0; i < zooms.getChildCount(); i++) zooms.getChildAt(i).setRotation(degrees == 180 ? 0 : -degrees);
    }

    private void touches() {
        ScaleGestureDetector pinch = new ScaleGestureDetector(this, new ScaleGestureDetector.SimpleOnScaleGestureListener() {
            @Override public boolean onScale(ScaleGestureDetector d) { zoom(zoom * d.getScaleFactor()); return true; }
        });
        GestureDetector taps = new GestureDetector(this, new GestureDetector.SimpleOnGestureListener() {
            @Override public boolean onDown(MotionEvent e) { return true; }
            @Override public boolean onSingleTapUp(MotionEvent e) {
                if (waitingForUse) return true;
                over.focus(e.getX(), e.getY());
                lens.focus(e.getX() / frame.getWidth(), e.getY() / frame.getHeight());
                return true;
            }
            @Override public boolean onFling(MotionEvent a, MotionEvent b, float vx, float vy) {          // sideways: the other sort of picture
                if (modes == null || pinch.isInProgress() || a == null || Math.abs(vx) < Math.abs(vy) * 1.6f || Math.abs(b.getX() - a.getX()) < dp(MainActivity.this, 70)) return false;
                int to = vx < 0 ? 1 : 0;
                if (video != (to == 1)) modes.getChildAt(to).performClick();
                return true;
            }
        });
        frame.setOnTouchListener((v, e) -> { pinch.onTouchEvent(e); if (e.getPointerCount() == 1) taps.onTouchEvent(e); return true; });
    }

    // ---- Choosing

    private void flash() {
        flashing = video ? flashing == Lens.ON ? Lens.OFF : Lens.ON : FLASH[(flashing + 1) % FLASH.length];
        kept.edit().putInt("flash", flashing).apply();
        lens.flash(flashing);
        looks(true);
        say(String.valueOf(flash.getContentDescription()), true);
    }

    private void timer() {
        int at = 0;
        for (int i = 0; i < WAITS.length; i++) if (WAITS[i] == waiting) at = i;
        waiting = WAITS[(at + 1) % WAITS.length];
        kept.edit().putInt("timer", waiting).apply();
        looks(true);
        say(String.valueOf(timer.getContentDescription()), true);
    }

    private void mode(boolean to) {
        if (video == to || lens.recording()) return;
        stopWaiting();
        video = to;
        shutter.film(to);
        if (video && flashing == Lens.AUTO) flashing = Lens.OFF;        // a light that stays on is asked for each time
        else if (!video) flashing = kept.getInt("flash", Lens.AUTO);
        looks(true);
        away(() -> { Parts.unfold(root); broad = video; frame.requestLayout(); lens.flash(flashing); begin(); });
    }

    private void flip() {
        if (lens.recording()) return;
        stopWaiting();
        front = !front;
        flip.animate().rotationBy(180).setDuration(420).setInterpolator(Parts.EASE);
        away(this::begin);
    }

    /** The picture fades before it changes, and comes back when there is a new one. */
    private void away(Runnable then) { picture.animate().alpha(0).setDuration(140).withEndAction(then); }

    private void zoom(float to) {
        zoom = Math.max(least, Math.min(most, to));
        lens.zoom(zoom);
        steps();
    }

    private void slowly(float to) {
        android.animation.ValueAnimator a = android.animation.ValueAnimator.ofFloat((float) Math.log(zoom), (float) Math.log(to)).setDuration(320);
        a.setInterpolator(Parts.EASE);
        a.addUpdateListener(x -> zoom((float) Math.exp((float) x.getAnimatedValue())));
        a.start();
    }

    /** The steps there are: wide if it can, once, and twice. The one in use shows how close it really is. */
    private void steps() {
        float[] all = least < .95f ? new float[] {least, 1, 2} : new float[] {1, 2};
        if (most < 1.9f && least >= .95f) all = new float[0];
        if (zooms.getChildCount() != all.length) {
            zooms.removeAllViews();
            for (float f : all) {
                TextView t = text(this, "", 14, Parts.WHITE, 650);
                t.setGravity(Gravity.CENTER);
                t.setBackground(Parts.round(this, 0, 24));
                t.setOnClickListener(v -> slowly(f));
                Parts.press(t);
                LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(dp(this, 48), dp(this, 48));
                p.leftMargin = p.rightMargin = dp(this, 4);
                zooms.addView(t, p);
            }
            turn(false);
        }
        int in = 0;
        for (int i = 0; i < all.length; i++) if (zoom >= all[i] - .01f) in = i;
        for (int i = 0; i < all.length; i++) {
            TextView t = (TextView) zooms.getChildAt(i);
            t.setText(number(i == in ? zoom : all[i]) + (i == in ? "×" : ""));
            t.setContentDescription(getString(R.string.zoom, number(i == in ? zoom : all[i])));
            ((android.graphics.drawable.GradientDrawable) t.getBackground()).setColor(i == in ? 0x99000000 : 0x59000000);
            t.setTextColor(i == in ? Accent.light() : Parts.WHITE);
        }
    }

    // ---- Taking

    private void press() {
        if (waitingForUse || !may(Manifest.permission.CAMERA)) return;
        if (left > 0) { stopWaiting(); return; }
        if (lens.recording()) { lens.finish(); return; }
        if (waiting > 0) { left = waiting; count(); return; }
        go();
    }

    @Override public boolean onKeyDown(int key, KeyEvent e) {
        if (key != KeyEvent.KEYCODE_VOLUME_DOWN && key != KeyEvent.KEYCODE_VOLUME_UP && key != KeyEvent.KEYCODE_CAMERA) return super.onKeyDown(key, e);
        if (e.getRepeatCount() == 0) press();
        return true;
    }

    @Override public boolean onKeyUp(int key, KeyEvent e) { return key == KeyEvent.KEYCODE_VOLUME_DOWN || key == KeyEvent.KEYCODE_VOLUME_UP || super.onKeyUp(key, e); }

    private void count() {
        main.removeCallbacks(count);
        if (left == 0) { hush(); go(); return; }
        note.setTextSize(64);
        say(number(left--), false);
        note.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
        note.setScaleX(1.25f);
        note.setScaleY(1.25f);
        note.animate().scaleX(1).scaleY(1).setDuration(420).setInterpolator(Parts.EASE);
        main.postDelayed(count, 1000);
    }

    private void stopWaiting() {
        main.removeCallbacks(count);
        if (left > 0) hush();
        left = 0;
        main.postDelayed(() -> note.setTextSize(16), 260);
    }

    private void go() {
        main.postDelayed(() -> note.setTextSize(16), 260);
        shutter.performHapticFeedback(HapticFeedbackConstants.CONFIRM);
        if (!video) { shutter.drop(); lens.take(); return; }
        boolean sound = may(Manifest.permission.RECORD_AUDIO);
        if (!sound) say(getString(R.string.silent), true);
        Uri out = asked ? getIntent().getParcelableExtra(MediaStore.EXTRA_OUTPUT, Uri.class) : null;
        saver.execute(() -> {
            Uri to = out;
            try {
                if (to == null) to = place(true);
                android.os.ParcelFileDescriptor f = getContentResolver().openFileDescriptor(to, "rw");
                if (f == null) throw new FileNotFoundException();
                Uri u = to;
                main.post(() -> { filming = u; lens.record(f, sound); });
            } catch (IOException | RuntimeException e) {
                Log.w(TAG, "nowhere to record to", e);
                main.post(() -> trouble(R.string.not_saved));
            }
        });
    }

    private Uri place(boolean film) throws IOException {
        ContentValues v = new ContentValues();
        v.put(MediaStore.MediaColumns.DISPLAY_NAME, (film ? "VID_" : "IMG_") + DateTimeFormatter.ofPattern("yyyyMMdd_HHmmssSSS", Locale.ROOT).format(LocalDateTime.now()) + (film ? ".mp4" : ".jpg"));
        v.put(MediaStore.MediaColumns.MIME_TYPE, film ? "video/mp4" : "image/jpeg");
        v.put(MediaStore.MediaColumns.RELATIVE_PATH, "DCIM/Camera/");
        v.put(MediaStore.MediaColumns.IS_PENDING, 1);
        Uri u = getContentResolver().insert(film ? MediaStore.Video.Media.EXTERNAL_CONTENT_URI : MediaStore.Images.Media.EXTERNAL_CONTENT_URI, v);
        if (u == null) throw new IOException("no place");
        return u;
    }

    private void done(Uri u) {
        ContentValues v = new ContentValues();
        v.put(MediaStore.MediaColumns.IS_PENDING, 0);
        getContentResolver().update(u, v, null, null);
    }

    @Override public void taken(byte[] jpeg) {
        over.blink();
        if (asked) { one = jpeg; show(); return; }
        saver.execute(() -> {
            Uri u = null;
            try {
                u = place(false);
                try (OutputStream out = getContentResolver().openOutputStream(u)) {
                    if (out == null) throw new FileNotFoundException();
                    out.write(jpeg);
                }
                done(u);
                Bitmap small = small(jpeg, 256);
                Uri at = u;
                main.post(() -> { mine.add(0, at); last(small); });
            } catch (IOException | RuntimeException e) {
                Log.w(TAG, "not saved", e);
                if (u != null) getContentResolver().delete(u, null, null);
                main.post(() -> trouble(R.string.not_saved));
            }
        });
    }

    /** The right way up, at least this large. */
    private static Bitmap small(byte[] jpeg, int side) throws IOException {
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inJustDecodeBounds = true;
        BitmapFactory.decodeByteArray(jpeg, 0, jpeg.length, o);
        o.inJustDecodeBounds = false;
        o.inSampleSize = Math.max(1, Integer.highestOneBit(Math.max(1, Math.min(o.outWidth, o.outHeight) / side)));
        Bitmap b = BitmapFactory.decodeByteArray(jpeg, 0, jpeg.length, o);
        if (b == null) throw new IOException("not a picture");
        Matrix m = new Matrix();
        int lies = new ExifInterface(new ByteArrayInputStream(jpeg)).getAttributeInt(ExifInterface.TAG_ORIENTATION, 1);
        m.postRotate(lies == ExifInterface.ORIENTATION_ROTATE_90 ? 90 : lies == ExifInterface.ORIENTATION_ROTATE_180 ? 180 : lies == ExifInterface.ORIENTATION_ROTATE_270 ? 270 : 0);
        return Bitmap.createBitmap(b, 0, 0, b.getWidth(), b.getHeight(), m, true);
    }

    private void last(Bitmap b) {
        if (isDestroyed()) return;
        last.setVisibility(View.VISIBLE);
        last.show(b, true);
        last.setScaleX(.7f);
        last.setScaleY(.7f);
        last.animate().scaleX(1).scaleY(1).setDuration(380).setInterpolator(Parts.EASE);
    }

    // ---- What was taken

    /** The newest there is, for the corner. Only our own can be seen without permission for the others, and that is enough. */
    private void newest() {
        if (locked() || asked) { if (mine.isEmpty()) last.setVisibility(View.INVISIBLE); return; }
        saver.execute(() -> {
            List<Uri> all = new ArrayList<>();
            Bundle how = new Bundle();
            how.putString(android.content.ContentResolver.QUERY_ARG_SQL_SELECTION, "media_type IN (1,3)");
            how.putString(android.content.ContentResolver.QUERY_ARG_SQL_SORT_ORDER, "date_added DESC, _id DESC");
            how.putInt(android.content.ContentResolver.QUERY_ARG_LIMIT, 1);
            try (Cursor q = getContentResolver().query(MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL), new String[] {"_id", "media_type"}, how, null)) {
                while (q != null && q.moveToNext()) all.add(android.content.ContentUris.withAppendedId(q.getInt(1) == 3 ? MediaStore.Video.Media.EXTERNAL_CONTENT_URI : MediaStore.Images.Media.EXTERNAL_CONTENT_URI, q.getLong(0)));
            } catch (RuntimeException e) { Log.w(TAG, "none", e); }
            Bitmap b = null;
            if (!all.isEmpty()) try { b = getContentResolver().loadThumbnail(all.get(0), new Size(256, 256), null); } catch (IOException e) { Log.w(TAG, "no small one", e); }
            Bitmap got = b;
            main.post(() -> {
                mine.clear();
                mine.addAll(all);
                last.setVisibility(all.isEmpty() ? View.INVISIBLE : View.VISIBLE);
                if (got != null) last.show(got, false);
            });
        });
    }

    private void look() {
        if (mine.isEmpty() || lens.recording()) return;
        Uri u = mine.get(0);
        Intent i = new Intent(locked() ? MediaStore.ACTION_REVIEW_SECURE : MediaStore.ACTION_REVIEW).setDataAndType(u, getContentResolver().getType(u)).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
        if (locked() && mine.size() > 1) {
            ClipData c = ClipData.newRawUri(null, u);
            for (Uri x : mine.subList(1, mine.size())) c.addItem(new ClipData.Item(x));
            i.setClipData(c);
        }
        try { startActivity(i); } catch (android.content.ActivityNotFoundException e) { Log.w(TAG, "nothing to show it with"); }
    }

    // ---- For another app

    private void show() {
        waitingForUse = true;
        try {
            ImageView v = new ImageView(this);
            v.setImageBitmap(small(one, 1080));
            v.setScaleType(ImageView.ScaleType.FIT_CENTER);
            v.setBackgroundColor(0xFF000000);
            held.removeAllViews();
            held.addView(v);
        } catch (IOException e) {
            again();
            return;
        }
        ask(true);
        lens.stop();
    }

    private void ask(boolean on) {
        waitingForUse = on;
        Parts.unfold(root);
        held.setVisibility(on && one != null ? View.VISIBLE : View.GONE);
        confirm.setVisibility(on ? View.VISIBLE : View.GONE);
        foot.setVisibility(on ? View.GONE : View.VISIBLE);
        top.setVisibility(on ? View.INVISIBLE : View.VISIBLE);
    }

    private void again() { one = null; ask(false); begin(); }

    private void use() {
        Uri out = getIntent().getParcelableExtra(MediaStore.EXTRA_OUTPUT, Uri.class);
        if (one == null) { setResult(RESULT_OK, new Intent().setData(filming).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)); finish(); return; }
        try {
            if (out == null) setResult(RESULT_OK, new Intent().putExtra("data", small(one, 160)));
            else {
                try (OutputStream to = getContentResolver().openOutputStream(out)) {
                    if (to == null) throw new FileNotFoundException();
                    to.write(one);
                }
                setResult(RESULT_OK);
            }
            finish();
        } catch (IOException | RuntimeException e) {
            Log.w(TAG, "not handed over", e);
            trouble(R.string.not_saved);
        }
    }

    // ---- What the lens says

    @Override public void ready(Size shape, float least, float most, boolean lamp) {
        this.least = least;
        this.most = Math.max(1, most);
        if (this.lamp != lamp) { this.lamp = lamp; Parts.unfold(top); }
        flash.setVisibility(lamp ? View.VISIBLE : View.GONE);
        zoom = Math.max(least, Math.min(this.most, lensZoom()));
        steps();
        hush();
        // A little later, or the last picture of before shows through.
        picture.animate().alpha(1).setStartDelay(90).setDuration(260).withEndAction(null);
        picture.postDelayed(() -> picture.animate().setStartDelay(0), 400);
    }

    private boolean wasFront;
    private float lensZoom() { boolean same = wasFront == front; wasFront = front; return same ? zoom : 1; }

    @Override public void focused(boolean well) { if (well) over.focused(); }

    @Override public void trouble(int words) { if (!isDestroyed()) say(getString(words), true); }

    @Override public void recording(boolean on, boolean well) {
        shutter.rolling(on);
        shutter.setContentDescription(getString(on ? R.string.stop : R.string.record));
        if (modes != null) { modes.animate().alpha(on ? 0 : 1).setDuration(220); for (int i = 0; i < 2; i++) modes.getChildAt(i).setEnabled(!on); }
        for (View v : new View[] {flip, last}) { v.animate().alpha(on ? 0 : 1).setDuration(220); v.setEnabled(!on); }
        main.removeCallbacks(tick);
        if (on) { began = SystemClock.elapsedRealtime(); tick(); return; }
        time.setText("");
        Uri u = filming;
        if (u == null) return;
        if (asked) { if (well) { if (getIntent().getParcelableExtra(MediaStore.EXTRA_OUTPUT, Uri.class) == null) done(u); ask(true); } return; }
        filming = null;
        if (saver.isShutdown()) { if (well) done(u); else getContentResolver().delete(u, null, null); return; }
        saver.execute(() -> {
            if (!well) { getContentResolver().delete(u, null, null); return; }
            done(u);
            Bitmap b = null;
            try { b = getContentResolver().loadThumbnail(u, new Size(256, 256), null); } catch (IOException e) { Log.w(TAG, "no small one", e); }
            Bitmap got = b;
            main.post(() -> { mine.add(0, u); last.setVisibility(View.VISIBLE); if (got != null) last(got); });
        });
    }

    private void tick() {
        long s = (SystemClock.elapsedRealtime() - began) / 1000;
        time.setText(android.text.format.DateUtils.formatElapsedTime(s));
        main.postDelayed(tick, 250);
    }
}
