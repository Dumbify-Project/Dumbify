package org.dumbify.clock;

import android.content.Context;
import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioTrack;
import android.media.MediaPlayer;
import android.media.RingtoneManager;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import java.io.IOException;
import java.io.InputStream;

/**
 * The owner's alarm sound or, if that can't be played for any reason, our own chime. An alarm is never silent because a file has gone.
 *
 * Android plays files through a service of its own and waits for it, for ever if it has crashed. So that happens on a thread of its
 * own, and if nothing is heard within a moment the chime plays, straight to the speaker.
 */
final class Sound {
    private static final int WAIT = 2500, RATE = 24000, HEADER = 44;
    private final Context c;
    private final AudioAttributes how;
    private final Handler main = new Handler(Looper.getMainLooper());
    private MediaPlayer player;
    private AudioTrack chime;
    private boolean over;
    private float loud;

    Sound(Context c, AudioAttributes how) {
        this.c = c;
        this.how = how;
        Thread t = new Thread(this::chosen, "alarm sound");
        t.setDaemon(true);
        t.start();
        main.postDelayed(this::chime, WAIT);
    }

    private void chosen() {
        MediaPlayer p = null;
        try {
            Uri u = RingtoneManager.getActualDefaultRingtoneUri(c, RingtoneManager.TYPE_ALARM);
            if (u == null) { chime(); return; }
            p = new MediaPlayer();
            p.setAudioAttributes(how);
            p.setDataSource(c, u);
            p.setLooping(true);
            p.setOnErrorListener((m, a, b) -> { failed(m); return true; });     // it broke while playing
            p.prepare();
            synchronized (this) {
                if (over || chime != null) { p.release(); return; }             // too late
                p.setVolume(loud, loud);
                p.start();
                player = p;
            }
        } catch (IOException | RuntimeException e) {
            Log.w("DumbifyClock", "can't play the chosen sound", e);
            if (p != null) p.release();
            chime();
        }
    }

    private synchronized void failed(MediaPlayer m) {
        if (player == m) player = null;
        m.release();
        chime();
    }

    private synchronized void chime() {
        if (over || player != null || chime != null) return;
        try (InputStream in = c.getResources().openRawResource(R.raw.chime)) {
            byte[] all = in.readAllBytes();
            int size = all.length - HEADER;
            AudioTrack t = new AudioTrack.Builder().setAudioAttributes(how).setTransferMode(AudioTrack.MODE_STATIC).setBufferSizeInBytes(size)
                    .setAudioFormat(new AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT).setSampleRate(RATE).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build()).build();
            t.write(all, HEADER, size);
            t.setLoopPoints(0, size / 2, -1);
            t.setVolume(loud);
            t.play();
            chime = t;
        } catch (IOException | RuntimeException e) {
            Log.e("DumbifyClock", "can't play the chime either", e);            // it still vibrates and lights the screen
        }
    }

    synchronized void volume(float v) {
        loud = v;
        if (player != null) player.setVolume(v, v);
        if (chime != null) chime.setVolume(v);
    }

    synchronized void stop() {
        over = true;
        main.removeCallbacksAndMessages(null);
        if (player != null) player.release();
        if (chime != null) chime.release();
        player = null;
        chime = null;
    }
}
