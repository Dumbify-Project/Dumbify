package org.dumbify.system;

import static org.dumbify.look.Parts.dp;

import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.os.BatteryManager;
import android.provider.Settings;
import android.telephony.SignalStrength;
import android.telephony.TelephonyManager;
import android.text.format.DateFormat;
import android.view.DisplayCutout;
import android.view.View;
import android.view.WindowInsets;
import android.view.WindowManager;

import org.dumbify.look.Parts;

import java.util.Date;

/** The status bar: the time, whether something is waiting, how you are connected, and the battery. Nothing else ever appears here. */
final class StatusLine extends View {
    private final Paint words = new Paint(Paint.ANTI_ALIAS_FLAG), paint = new Paint(Paint.ANTI_ALIAS_FLAG), shade = new Paint();
    private final Drawable wifi, plane, moon;
    private String time = "";
    private int battery, bars;
    private boolean charging, onWifi, flying, quiet, waiting;
    private float shown = 1, room;
    private boolean recording, calling;
    private final java.util.Set<String> cameras = new java.util.HashSet<>();
    private android.animation.ValueAnimator making;

    StatusLine(Context c) {
        super(c);
        words.setTypeface(c.getResources().getFont(org.dumbify.look.R.font.figtree));
        words.setFontVariationSettings("'wght' 650");
        words.setTextSize(dp(c, 15));
        wifi = c.getDrawable(R.drawable.glyph_wifi);
        plane = c.getDrawable(R.drawable.glyph_plane);
        moon = c.getDrawable(R.drawable.glyph_moon);
        look();
    }

    private final ConnectivityManager.NetworkCallback network = new ConnectivityManager.NetworkCallback() {
        @Override public void onCapabilitiesChanged(Network n, NetworkCapabilities to) { onWifi = to.hasTransport(NetworkCapabilities.TRANSPORT_WIFI); post(StatusLine.this::look); }
        @Override public void onLost(Network n) { onWifi = false; post(StatusLine.this::look); }
    };
    // Android's green light for a microphone or camera in use stays, in the right corner. These make room for it.
    private final android.media.AudioManager.AudioRecordingCallback microphone = new android.media.AudioManager.AudioRecordingCallback() {
        @Override public void onRecordingConfigChanged(java.util.List<android.media.AudioRecordingConfiguration> now) { recording = !now.isEmpty(); makeRoom(); }
    };
    private final android.hardware.camera2.CameraManager.AvailabilityCallback camera = new android.hardware.camera2.CameraManager.AvailabilityCallback() {
        @Override public void onCameraAvailable(String id) { cameras.remove(id); makeRoom(); }
        @Override public void onCameraUnavailable(String id) { cameras.add(id); makeRoom(); }
    };

    /** Listens only while it is on the screen. The bar is built anew now and then, and Android stops an app that keeps adding listeners. */
    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        Context c = getContext();
        c.getSystemService(ConnectivityManager.class).registerDefaultNetworkCallback(network);
        c.getSystemService(android.media.AudioManager.class).registerAudioRecordingCallback(microphone, new android.os.Handler(c.getMainLooper()));
        c.getSystemService(android.hardware.camera2.CameraManager.class).registerAvailabilityCallback(c.getMainExecutor(), camera);
    }

    @Override protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        Context c = getContext();
        c.getSystemService(ConnectivityManager.class).unregisterNetworkCallback(network);
        c.getSystemService(android.media.AudioManager.class).unregisterAudioRecordingCallback(microphone);
        c.getSystemService(android.hardware.camera2.CameraManager.class).unregisterAvailabilityCallback(camera);
    }

    private void makeRoom() {
        float to = recording || calling || !cameras.isEmpty() ? dp(getContext(), 46) : 0;
        if (making != null) making.cancel();
        making = android.animation.ValueAnimator.ofFloat(room, to).setDuration(260);
        making.setInterpolator(Parts.EASE);
        making.addUpdateListener(a -> { room = (float) a.getAnimatedValue(); invalidate(); });
        making.start();
    }

    int tall() {
        Rect r = new Rect();
        WindowInsets i = getContext().getSystemService(WindowManager.class).getMaximumWindowMetrics().getWindowInsets();
        r.top = i.getInsetsIgnoringVisibility(WindowInsets.Type.statusBars()).top;
        return Math.max(r.top, dp(getContext(), 24));
    }

    /** Reads the state again, and redraws only if something changed. */
    void look() {
        Context c = getContext();
        Intent b = c.registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
        String t = DateFormat.format(DateFormat.is24HourFormat(c) ? "H:mm" : "h:mm", new Date()).toString();
        int level = b == null ? 0 : b.getIntExtra(BatteryManager.EXTRA_LEVEL, 0) * 100 / Math.max(b.getIntExtra(BatteryManager.EXTRA_SCALE, 100), 1);
        boolean power = b != null && b.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0;
        boolean fly = Settings.Global.getInt(c.getContentResolver(), Settings.Global.AIRPLANE_MODE_ON, 0) == 1;
        boolean dnd = Settings.Global.getInt(c.getContentResolver(), "zen_mode", 0) != 0;
        SignalStrength s = c.getSystemService(TelephonyManager.class).getSignalStrength();
        int signal = c.getSystemService(TelephonyManager.class).getSimState() != TelephonyManager.SIM_STATE_READY || s == null ? 0 : s.getLevel();
        boolean some = !WaitingService.now().isEmpty();
        if (calling != WaitingService.calling()) { calling = !calling; makeRoom(); }
        String before = time + battery + charging + flying + quiet + bars + waiting + said;
        time = t; battery = level; charging = power; flying = fly; quiet = dnd; bars = signal; waiting = some; said = onWifi;
        if (!before.equals(time + battery + charging + flying + quiet + bars + waiting + said)) {
            setContentDescription(time + ", " + battery + "%");
            invalidate();
        }
    }
    private boolean said;

    /** Leaves with Android's bar when a video or our lock screen takes the whole screen. */
    void show(boolean here) {
        float to = here ? 1 : 0;
        if (to == shown) return;
        shown = to;
        animate().alpha(to).setDuration(220).setInterpolator(Parts.EASE);
    }

    @Override protected void onSizeChanged(int w, int h, int ow, int oh) {
        // Apps can be any colour. A breath of shade keeps white words readable on all of them.
        shade.setShader(new LinearGradient(0, 0, 0, h, 0x6604141B, 0x0004141B, Shader.TileMode.CLAMP));
    }

    @Override protected void onDraw(Canvas c) {
        int w = getWidth(), h = getHeight();
        float left = dp(getContext(), 24), right = w - left, mid = h / 2f + dp(getContext(), 1);
        DisplayCutout hole = getDisplay().getCutout();
        if (hole != null) {                             // keep clear of the camera, whichever side it is on
            Rect r = hole.getBoundingRectTop();
            if (!r.isEmpty() && r.right < w / 2) left = Math.max(left, r.right + dp(getContext(), 8));
            if (!r.isEmpty() && r.left > w / 2) right = Math.min(right, r.left - dp(getContext(), 8));
        }
        right -= room;
        c.drawRect(0, 0, w, h, shade);
        words.setColor(Parts.WHITE);
        c.drawText(time, left, mid - (words.ascent() + words.descent()) / 2, words);
        if (waiting) {
            paint.setColor(0xFFE98A6C);
            c.drawCircle(left + words.measureText(time) + dp(getContext(), 9), mid, dp(getContext(), 3), paint);
        }

        float bw = dp(getContext(), 25), bh = dp(getContext(), 12), x = right - bw;
        paint.setColor(0x4DFFFFFF);
        c.drawRoundRect(x, mid - bh / 2, right, mid + bh / 2, bh / 2, bh / 2, paint);
        paint.setColor(battery <= 15 && !charging ? 0xFFE98A6C : charging ? 0xFF7FD6C2 : Parts.WHITE);
        c.save();
        c.clipRect(x, 0, x + Math.max(bw * battery / 100f, bh * .4f), h);
        c.drawRoundRect(x, mid - bh / 2, right, mid + bh / 2, bh / 2, bh / 2, paint);
        c.restore();
        x -= dp(getContext(), 8);
        if (flying) x = glyph(c, plane, x, mid);
        else {
            for (int i = 3; i >= 0; i--) {
                float bar = dp(getContext(), 3), tall = dp(getContext(), 4 + i * 2.6f), foot = mid + dp(getContext(), 6);
                paint.setColor(i < bars ? Parts.WHITE : 0x4DFFFFFF);
                c.drawRoundRect(x - bar, foot - tall, x, foot, bar / 2, bar / 2, paint);
                x -= dp(getContext(), 5);
            }
            x -= dp(getContext(), 3);
        }
        if (onWifi) x = glyph(c, wifi, x, mid);
        if (quiet) glyph(c, moon, x, mid);
    }

    private float glyph(Canvas c, Drawable d, float right, float mid) {
        int s = dp(getContext(), 16);
        d.setBounds(Math.round(right - s), Math.round(mid - s / 2f), Math.round(right), Math.round(mid + s / 2f));
        d.draw(c);
        return right - s - dp(getContext(), 7);
    }
}
