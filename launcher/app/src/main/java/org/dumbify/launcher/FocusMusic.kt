package org.dumbify.launcher

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.net.Uri
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlin.math.PI
import kotlin.math.sin

/** Something to focus to. [id] is what is remembered, so it must not change. */
class Track(val id: String, val name: String, val sound: Int, val picture: Int, /** A little out of focus. */ val hint: Int, /** Only its colors. */ val soft: Int)

val Tracks = listOf(
    Track("forest", "Forest", R.raw.focus_forest, R.drawable.focus_forest, R.drawable.focus_forest_hint, R.drawable.focus_forest_soft),
    Track("rain", "Rain", R.raw.focus_rain, R.drawable.focus_rain, R.drawable.focus_rain_hint, R.drawable.focus_rain_soft),
    Track("lofi", "Lo-fi", R.raw.focus_lofi, R.drawable.focus_lofi, R.drawable.focus_lofi_hint, R.drawable.focus_lofi_soft),
    Track("piano", "Piano", R.raw.focus_piano, R.drawable.focus_piano, R.drawable.focus_piano_hint, R.drawable.focus_piano_soft),
    Track("guitar", "Guitar", R.raw.focus_guitar, R.drawable.focus_guitar, R.drawable.focus_guitar_hint, R.drawable.focus_guitar_soft),
    Track("bowl", "Sound bath", R.raw.focus_bowl, R.drawable.focus_bowl, R.drawable.focus_bowl_hint, R.drawable.focus_bowl_soft),
    Track("space", "Space", R.raw.focus_space, R.drawable.focus_space, R.drawable.focus_space_hint, R.drawable.focus_space_soft),
)

/**
 * Plays one of [Tracks] for as long as a focus session lasts. The tracks are a few minutes long, so near its end each one melts into
 * its own beginning, and there is never a gap. Before a session it plays a short taste of what is picked.
 *
 * Everything about sound happens on a thread of its own: Android's media service can take long to answer, and the launcher must not
 * wait for it. Fields are only touched there.
 */
class FocusMusic : Service() {
    /** One playing copy, with its own volume from 0 to 1. */
    private class Voice(val player: MediaPlayer, val track: Track) { var level = 0f; var goal = 1f; var over = IN }

    private val voices = ArrayList<Voice>()
    private val thread = HandlerThread("focus music").also { it.start() }
    private val work = Handler(thread.looper)
    private val audio by lazy { getSystemService(AudioManager::class.java) }
    private var tasteUntil = 0L
    private var hushed = false
    private var last = 0L

    private val focus by lazy {
        AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN).setAudioAttributes(SOUND).setWillPauseWhenDucked(false).setOnAudioFocusChangeListener({ change ->
            when (change) {
                AudioManager.AUDIOFOCUS_LOSS -> leave()                                                  // something else plays now
                AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> { hushed = true; voices.forEach { runCatching { it.player.pause() } } }
                AudioManager.AUDIOFOCUS_GAIN -> if (hushed) { hushed = false; voices.forEach { v -> v.level = 0f; runCatching { v.player.start() } } }
            }
        }, work).build()
    }

    /** Headphones came off: nobody around needs to hear it. */
    private val unplugged = object : BroadcastReceiver() { override fun onReceive(c: Context, i: Intent) { work.post { leave() } } }

    override fun onBind(i: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        Store.init(this)
        registerReceiver(unplugged, IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY), RECEIVER_NOT_EXPORTED)
    }

    override fun onStartCommand(i: Intent?, flags: Int, id: Int): Int {
        val track = Tracks.firstOrNull { it.id == i?.getStringExtra(TRACK) }
        getSystemService(NotificationManager::class.java).createNotificationChannel(NotificationChannel(CHANNEL, "Focus", NotificationManager.IMPORTANCE_LOW))
        startForeground(2, Notification.Builder(this, CHANNEL).setSmallIcon(R.drawable.ic_ripple).setContentTitle("Focus").setContentText(track?.name).setOngoing(true).setCategory(Notification.CATEGORY_TRANSPORT)
            .setContentIntent(PendingIntent.getActivity(this, 5, MainActivity.page(this, Screen.Focus), PendingIntent.FLAG_IMMUTABLE)).build(), ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
        val taste = i?.getBooleanExtra(TASTE, false) == true
        // Shown as picked right away. The sound follows as soon as it can.
        tell(track?.id.orEmpty())
        work.post { if (track == null) leave() else turnTo(track, taste) }
        return START_NOT_STICKY
    }

    private fun turnTo(track: Track, taste: Boolean) {
        tasteUntil = if (taste) SystemClock.elapsedRealtime() + TASTE_FOR else 0
        val now = voices.lastOrNull { it.goal > 0f }
        if (now?.track == track) return                                                                      // from a taste straight into the session
        if (now == null && audio.requestAudioFocus(focus) != AudioManager.AUDIOFOCUS_REQUEST_GRANTED) return leave()
        voices.forEach { it.goal = 0f; it.over = SWITCH }
        begin(track, if (now == null) IN else SWITCH)
    }

    private fun begin(track: Track, over: Float) {
        val p = MediaPlayer()
        runCatching {
            p.setAudioAttributes(SOUND)
            p.setWakeMode(this, PowerManager.PARTIAL_WAKE_LOCK)
            p.setDataSource(this, Uri.parse("android.resource://$packageName/${track.sound}"))
            p.setVolume(0f, 0f)
            p.prepare()
            if (!hushed) p.start()
        }.onFailure { p.release(); if (voices.none { it.goal > 0f }) leave(); return }
        voices += Voice(p, track).also { it.over = over }
        work.removeCallbacks(turn); last = 0; work.post(turn)
    }

    /** Moves every volume a little toward where it should be, starts the next round in time, and lets go of what has faded. */
    private val turn = object : Runnable {
        override fun run() {
            val now = SystemClock.elapsedRealtime(); val by = if (last == 0L) 0f else (now - last) / 1000f; last = now
            if (!hushed) {
                for (v in voices.toList()) {
                    v.level = if (v.goal > v.level) (v.level + by / v.over).coerceAtMost(v.goal) else (v.level - by / v.over).coerceAtLeast(v.goal)
                    // Two that cross keep the same strength together this way, instead of a dip in the middle.
                    val loud = sin(v.level * PI / 2).toFloat()
                    runCatching { v.player.setVolume(loud, loud) }
                    if (v.goal == 0f && v.level == 0f) { voices.remove(v); runCatching { v.player.release() } }
                }
                val v = voices.lastOrNull()
                if (v != null && v.goal > 0f) {
                    val left = runCatching { v.player.duration - v.player.currentPosition }.getOrDefault(0)
                    if (tasteUntil in 1..now || tasteUntil == 0L && !Focus.active) leave()
                    else if (left < CROSS * 1000) { v.goal = 0f; v.over = CROSS - 0.3f; begin(v.track, CROSS); return }
                }
            }
            if (voices.isEmpty()) stopSelf() else work.postDelayed(this, if (voices.any { it.level != it.goal }) 40 else 400)
        }
    }

    private fun leave() {
        tell("")
        voices.forEach { it.goal = 0f; it.over = OUT }
        if (hushed || voices.isEmpty()) stopSelf() else { work.removeCallbacks(turn); work.post(turn) }
    }

    override fun onDestroy() {
        unregisterReceiver(unplugged)
        tell("")
        work.removeCallbacks(turn)
        work.post { voices.forEach { runCatching { it.player.release() } }; voices.clear(); audio.abandonAudioFocusRequest(focus) }
        thread.quitSafely()
        super.onDestroy()
    }

    companion object {
        /** The track that sounds now, or nothing. */
        var playing by mutableStateOf(""); private set
        private val main = Handler(Looper.getMainLooper())
        private fun tell(id: String) { if (Looper.myLooper() == Looper.getMainLooper()) playing = id else main.post { playing = id } }
        private const val TRACK = "track"; private const val TASTE = "taste"; private const val CHANNEL = "focus"
        private const val TASTE_FOR = 14_000L
        /** Seconds: coming in, going out, from one track to another, and a track into its own beginning. */
        private const val IN = 2.2f; private const val OUT = 1.8f; private const val SWITCH = 1.6f; private const val CROSS = 6f
        private val SOUND = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build()

        /** @param taste only a few seconds of it, to choose by */
        fun play(context: Context, id: String, taste: Boolean) {
            if (id.isEmpty()) return stop(context)
            runCatching { context.startForegroundService(Intent(context, FocusMusic::class.java).putExtra(TRACK, id).putExtra(TASTE, taste)) }
        }
        /** Fades it out. */
        fun stop(context: Context) { if (playing.isNotEmpty()) runCatching { context.startService(Intent(context, FocusMusic::class.java)) } }
    }
}
