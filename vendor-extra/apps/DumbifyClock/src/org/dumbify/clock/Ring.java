package org.dumbify.clock;

import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.media.AudioAttributes;
import android.media.AudioFocusRequest;
import android.media.AudioManager;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;
import android.os.VibrationAttributes;
import android.os.VibrationEffect;
import android.os.Vibrator;

import java.util.ArrayList;
import java.util.List;

/**
 * Makes the sound, until someone answers or ten minutes have passed. It starts quietly and grows, so it wakes without a jolt.
 */
public final class Ring extends Service {
    /** Something that rings. at: when it was due. length: of a timer. */
    record What(boolean alarm, int id, String label, long at, long length) {}

    /** What is ringing now. The last one is the one on show. */
    static final List<What> now = new ArrayList<>();
    static Runnable watcher;

    private final Handler main = new Handler(Looper.getMainLooper());
    private Sound sound;
    private AudioFocusRequest focus;
    private PowerManager.WakeLock awake;
    private long since;

    static void start(Context c, What w) {
        c.startForegroundService(new Intent(c, Ring.class).putExtra("alarm", w.alarm).putExtra("id", w.id).putExtra("label", w.label).putExtra("at", w.at).putExtra("length", w.length));
    }

    static What front() { return now.isEmpty() ? null : now.get(now.size() - 1); }

    private static What take(int id) {
        for (What w : now) if (w.id == id) { now.remove(w); return w; }
        return null;
    }

    static void stop(Context c, int id) {
        if (take(id) != null) told(c);
    }

    /** Snooze an alarm, or give a timer one more minute. */
    static void later(Context c, int id) {
        What w = take(id);
        if (w == null) return;
        if (w.alarm) Clock.of(c).snooze(id); else Clock.of(c).start(Clock.MINUTE, w.label);
        told(c);
    }

    private static void told(Context c) {
        if (self != null) self.shape();
        if (watcher != null) watcher.run();
    }

    private static Ring self;

    @Override public IBinder onBind(Intent i) { return null; }

    @Override public void onCreate() {
        self = this;
        awake = getSystemService(PowerManager.class).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "DumbifyClock:ring");
        awake.setReferenceCounted(false);
    }

    @Override public int onStartCommand(Intent i, int flags, int start) {
        awake.acquire(Clock.LATE + Clock.MINUTE);
        What w = new What(i.getBooleanExtra("alarm", true), i.getIntExtra("id", 0), i.getStringExtra("label"), i.getLongExtra("at", 0), i.getLongExtra("length", 0));
        take(w.id);
        now.add(w);
        Notes.channels(this);
        shape();
        main.postDelayed(() -> { if (now.contains(w)) { stop(this, w.id); Notes.missed(this, w); } }, Clock.LATE);
        if (watcher != null) watcher.run();
        return START_REDELIVER_INTENT;              // if Android has to restart this, it still rings
    }

    /** Rings if anything should, and is quiet if nothing should. */
    private void shape() {
        What w = front();
        if (w != null) {
            startForeground(Notes.RINGING, Notes.ringing(this, w), ServiceInfo.FOREGROUND_SERVICE_TYPE_SYSTEM_EXEMPTED);
            if (sound == null) play();
            return;
        }
        quiet();
        stopForeground(STOP_FOREGROUND_REMOVE);
        stopSelf();
    }

    private void play() {
        AudioAttributes how = new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build();
        AudioManager audio = getSystemService(AudioManager.class);
        focus = new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT).setAudioAttributes(how).build();
        audio.requestAudioFocus(focus);             // music waits
        sound = new Sound(this, how);
        since = SystemClock.elapsedRealtime();
        grow();
        getSystemService(Vibrator.class).vibrate(VibrationEffect.createWaveform(new long[] {0, 420, 260, 420, 1900}, 0), VibrationAttributes.createForUsage(VibrationAttributes.USAGE_ALARM));
    }

    /** From a whisper to full over 25 seconds. A timer is usually listened for, so it takes 6. During a call it stays a whisper. */
    private void grow() {
        if (sound == null || front() == null) return;
        int mode = getSystemService(AudioManager.class).getMode();
        boolean talking = mode == AudioManager.MODE_IN_CALL || mode == AudioManager.MODE_IN_COMMUNICATION;
        float t = Math.min(1, (SystemClock.elapsedRealtime() - since) / (front().alarm ? 25000f : 6000f)), v = talking ? .08f : .08f + .92f * t * t;
        sound.volume(v);
        main.postDelayed(this::grow, 200);
    }

    private void quiet() {
        main.removeCallbacksAndMessages(null);
        getSystemService(Vibrator.class).cancel();
        if (sound != null) sound.stop();
        sound = null;
        if (focus != null) getSystemService(AudioManager.class).abandonAudioFocusRequest(focus);
        focus = null;
        awake.release();
    }

    @Override public void onDestroy() {
        self = null;
        quiet();
    }
}
