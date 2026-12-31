package org.dumbify.music;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.ServiceInfo;
import android.graphics.Bitmap;
import android.media.AudioAttributes;
import android.media.AudioFocusRequest;
import android.media.AudioManager;
import android.media.MediaMetadata;
import android.media.MediaPlayer;
import android.media.audiofx.AudioEffect;
import android.media.session.MediaSession;
import android.media.session.PlaybackState;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;
import android.util.AtomicFile;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;
import java.util.function.Consumer;

/**
 * Plays. The next song is made ready while one plays, so there is no gap between them. What was on, and where in it, is kept for next time.
 *
 * Everything about sound happens on one thread of its own, because Android's media service can take its time and the pages must not wait
 * for it. Fields are only touched there. The pages see {@link #state}, and ask for things with the static methods.
 */
public final class Player extends Service {
    /** What the pages show. @param at where in the song it was at [when], on the clock that never jumps. @param trouble the name of a song that can't be played, or null */
    record State(List<Queue.Item<Song>> queue, int index, boolean playing, long at, long when, long length, boolean shuffled, Queue.Repeat repeat, long sleepAt, boolean sleepAfter, String trouble) {
        Song song() { return index < 0 || index >= queue.size() ? null : queue.get(index).what(); }
        long now() { return Math.max(0, Math.min(length, playing ? at + SystemClock.elapsedRealtime() - when : at)); }
        boolean sleeps() { return sleepAt != 0 || sleepAfter; }
    }

    private static final State NOTHING = new State(List.of(), -1, false, 0, 0, 0, false, Queue.Repeat.OFF, 0, false, null);
    private static volatile State state = NOTHING;
    private static final Set<Runnable> watching = new LinkedHashSet<>();
    private static final Handler main = new Handler(Looper.getMainLooper());
    private static final List<Consumer<Player>> asked = new ArrayList<>();
    private static Player self;                                     // main thread only
    private static final String TAG = "DumbifyMusic", CHANNEL = "playing", NEXT = "next", BACK = "back", END = "end";
    static final String TOGGLE = "toggle";
    private static final int NOTE = 1;
    private static final AudioAttributes SOUND = new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build();

    // ---- For the pages, from the main thread

    static State state() { return state; }
    static void watch(Runnable told) { watching.add(told); }
    static void unwatch(Runnable told) { watching.remove(told); }

    /** Brings back what was on last time, without playing it. */
    static void wake(Context c) { if (self == null) tell(c, p -> {}); }

    private static void tell(Context c, Consumer<Player> what) {
        if (self != null) { Player p = self; p.work.post(() -> what.accept(p)); return; }
        asked.add(what);
        try {
            c.getApplicationContext().startService(new Intent(c, Player.class));
        } catch (IllegalStateException e) {                         // the page has just left the screen
            asked.remove(what);
            android.util.Log.w(TAG, "not now", e);
        }
    }

    /** @param start which one first, or -1 for anywhere */
    static void play(Context c, List<Song> songs, int start, boolean shuffle) {
        if (songs.isEmpty()) return;
        List<Song> all = List.copyOf(songs);
        tell(c, p -> { p.queue.set(all, start, shuffle, p.dice); p.changedQueue(); p.open(p.queue.at(), true, 0); });
    }
    static void toggle(Context c) { tell(c, p -> { if (p.playing) p.pause(); else p.start(); }); }
    static void next(Context c) { tell(c, p -> p.skip(1)); }
    static void back(Context c) { tell(c, p -> p.skip(-1)); }
    /** To the one before or after, however far this one is. */
    static void jump(Context c, int way) { tell(c, p -> { int n = way > 0 ? p.queue.next(false) : p.queue.last(); if (n >= 0) p.open(n, p.playing, 0); }); }
    static void seek(Context c, long to) { tell(c, p -> p.seek(to)); }
    static void go(Context c, long item) { tell(c, p -> { int i = p.place(item); if (i >= 0) p.open(i, true, 0); }); }
    static void shuffle(Context c, boolean on) { tell(c, p -> { p.queue.shuffle(on, p.dice); p.changedQueue(); p.ready(); p.publish(); }); }
    static void repeat(Context c, Queue.Repeat r) { tell(c, p -> { p.queue.repeat(r); p.save(); p.ready(); p.publish(); }); }
    static void after(Context c, List<Song> songs) { tell(c, p -> p.add(songs, true)); }
    static void add(Context c, List<Song> songs) { tell(c, p -> p.add(songs, false)); }
    static void move(Context c, long item, int to) { tell(c, p -> { p.queue.move(p.place(item), to); p.changedQueue(); p.ready(); p.publish(); }); }
    static void take(Context c, long item) { tell(c, p -> { int i = p.place(item); if (i >= 0) p.take(i); }); }
    /** @param minutes 0 for never, -1 for after this song */
    static void sleep(Context c, int minutes) { tell(c, p -> p.sleepIn(minutes)); }
    /** Which sound to change, for the phone's equalizer. */
    static int session() { return session; }
    private static volatile int session;

    // ---- The service

    private final Queue<Song> queue = new Queue<>();
    private final Random dice = new Random();
    private final HandlerThread thread = new HandlerThread("music", android.os.Process.THREAD_PRIORITY_AUDIO);
    private Handler work;
    private AudioManager audio;
    private MediaSession controls;
    private AudioFocusRequest focus;
    private MediaPlayer now, then;
    private int thenAt = -1, failed;
    private boolean playing, waiting, holds, unplugs, front;
    private float loud = 1, goal = 1;
    private Runnable faded;
    private long sleepAt, startAt;
    private boolean sleepAfter;
    private String trouble;
    private Song shownFor;
    private Bitmap picture;

    /** Headphones came off: nobody around needs to hear it. */
    private final BroadcastReceiver unplugged = new BroadcastReceiver() { @Override public void onReceive(Context c, Intent i) { if (playing) pause(); } };

    @Override public IBinder onBind(Intent i) { return null; }

    @Override public void onCreate() {
        super.onCreate();
        thread.start();
        work = new Handler(thread.getLooper());
        audio = getSystemService(AudioManager.class);
        NotificationChannel ch = new NotificationChannel(CHANNEL, getString(R.string.playing), NotificationManager.IMPORTANCE_LOW);
        ch.setShowBadge(false);
        ch.setLockscreenVisibility(Notification.VISIBILITY_PUBLIC);
        getSystemService(NotificationManager.class).createNotificationChannel(ch);
        focus = new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN).setAudioAttributes(SOUND).setOnAudioFocusChangeListener(this::focus, work).build();
        controls = new MediaSession(this, "music");
        controls.setSessionActivity(page());
        controls.setPlaybackToLocal(SOUND);
        controls.setMediaButtonBroadcastReceiver(new android.content.ComponentName(this, Buttons.class));
        controls.setCallback(new MediaSession.Callback() {
            @Override public void onPlay() { start(); }
            @Override public void onPause() { pause(); }
            @Override public void onStop() { pause(); }
            @Override public void onSkipToNext() { skip(1); }
            @Override public void onSkipToPrevious() { skip(-1); }
            @Override public void onSeekTo(long to) { seek(to); }
        }, work);
        self = this;
        work.post(() -> {
            if (session == 0) session = audio.generateAudioSessionId();
            restore();
            sendBroadcast(new Intent(AudioEffect.ACTION_OPEN_AUDIO_EFFECT_CONTROL_SESSION).putExtra(AudioEffect.EXTRA_AUDIO_SESSION, session).putExtra(AudioEffect.EXTRA_PACKAGE_NAME, getPackageName()).putExtra(AudioEffect.EXTRA_CONTENT_TYPE, AudioEffect.CONTENT_TYPE_MUSIC));
        });
        Library.watch(this, missing);
    }

    @Override public int onStartCommand(Intent i, int flags, int id) {
        String what = i == null || i.getAction() == null ? "" : i.getAction();
        // Android wants to see a notification at once when it was a button on one that started this.
        if (!what.isEmpty() && !what.equals(END)) front(true);
        for (Consumer<Player> a : asked) work.post(() -> a.accept(this));
        asked.clear();
        work.post(() -> {
            switch (what) {
                case TOGGLE -> { if (playing) pause(); else start(); }
                case NEXT -> skip(1);
                case BACK -> skip(-1);
                case END -> { pause(); main.post(this::leave); }
                default -> {}
            }
            if (!what.isEmpty() && !playing) main.post(() -> front(false));
        });
        return START_NOT_STICKY;
    }

    /** Swiped out of the recent apps. Music goes on; anything else can go. */
    @Override public void onTaskRemoved(Intent root) { if (!state.playing()) leave(); }

    private void leave() {
        front(false);
        getSystemService(NotificationManager.class).cancel(NOTE);
        stopSelf();
    }

    @Override public void onDestroy() {
        self = null;
        Library.unwatch(missing);
        work.post(() -> {
            sendBroadcast(new Intent(AudioEffect.ACTION_CLOSE_AUDIO_EFFECT_CONTROL_SESSION).putExtra(AudioEffect.EXTRA_AUDIO_SESSION, session).putExtra(AudioEffect.EXTRA_PACKAGE_NAME, getPackageName()));
            save();
            playing = false;
            listen(false);
            work.removeCallbacksAndMessages(null);
            letGo();
            audio.abandonAudioFocusRequest(focus);
            controls.release();
            thread.quitSafely();
        });
        super.onDestroy();
    }

    // ---- Playing. All of this on the thread

    private int place(long item) {
        List<Queue.Item<Song>> all = queue.all();
        for (int i = 0; i < all.size(); i++) if (all.get(i).n() == item) return i;
        return -1;
    }

    private MediaPlayer make(Song s) {
        MediaPlayer p = new MediaPlayer(this);
        try {
            p.setAudioAttributes(SOUND);
            p.setAudioSessionId(session);
            p.setWakeMode(this, PowerManager.PARTIAL_WAKE_LOCK);
            p.setDataSource(this, s.uri());
            p.prepare();
            p.setOnCompletionListener(this::ended);
            p.setOnErrorListener((m, a, b) -> {
                android.util.Log.w(TAG, "stopped working: " + a + " " + b);
                if (m == now) bad(s); else if (m == then) { then = null; thenAt = -1; m.release(); }
                return true;
            });
            return p;
        } catch (IOException | RuntimeException e) {
            android.util.Log.w(TAG, "can't play " + s.uri(), e);
            p.release();
            return null;
        }
    }

    private void letGo() {
        work.removeCallbacks(fade);
        faded = null;
        if (now != null) now.release();
        if (then != null) then.release();
        now = then = null;
        thenAt = -1;
    }

    /** Another song. @param play or only get it ready */
    private void open(int index, boolean play, long from) {
        letGo();
        queue.go(index);
        Song s = queue.now();
        startAt = 0;
        if (s == null) { playing = false; quiet(); publish(); return; }
        if (!play) { playing = false; startAt = from; quiet(); publish(); save(); return; }                   // opened when it is needed
        now = make(s);
        if (now == null) { bad(s); return; }
        if (from > 0) now.seekTo(from, MediaPlayer.SEEK_CLOSEST);
        if (!hear()) { startAt = from; playing = false; publish(); return; }
        failed = 0;
        loud = goal = 1;
        now.setVolume(1, 1);
        now.start();
        playing = true;
        ready();
        listen(true);
        publish();
        save();
    }

    /** It can't be played. On to the next, unless none of them can. */
    private void bad(Song s) {
        trouble = s.title();
        work.removeCallbacks(calm);
        work.postDelayed(calm, 5000);
        boolean go = ++failed < Math.min(queue.size(), 25);
        int n = go ? queue.next(false) : -1;
        if (n >= 0 && n != queue.at()) { open(n, true, 0); return; }
        failed = 0;
        open(queue.at(), false, 0);
    }
    private final Runnable calm = () -> { trouble = null; publish(); };

    /** Makes the one after this ready, to follow without a gap. */
    private void ready() {
        if (now == null) return;
        int n = sleepAfter ? -1 : queue.next(true);
        now.setNextMediaPlayer(null);
        if (then != null) { then.release(); then = null; }
        thenAt = n;
        if (n < 0) return;
        then = make(queue.all().get(n).what());
        if (then != null) now.setNextMediaPlayer(then);
    }

    private void ended(MediaPlayer p) {
        if (p != now) return;
        if (sleepAfter) { sleepAfter = false; int n = queue.next(true); open(n < 0 ? 0 : n, false, 0); return; }
        if (then != null) {                                             // it has begun by itself
            p.release();
            now = then;
            then = null;
            queue.go(thenAt);
            failed = 0;
            if (!playing) now.pause();
            ready();
            publish();
            save();
            return;
        }
        int n = queue.next(true);
        open(Math.max(n, 0), n >= 0, 0);
    }

    private void start() {
        waiting = false;
        if (playing || queue.now() == null) return;
        if (now == null) { open(queue.at(), true, startAt); return; }
        if (!hear()) return;
        playing = true;
        now.start();
        fade(1, null);
        ready();
        listen(true);
        publish();
    }

    private void pause() {
        waiting = false;
        if (!playing) return;
        halt();
    }

    private void halt() {
        playing = false;
        quiet();
        MediaPlayer p = now;
        startAt = p == null ? 0 : p.getCurrentPosition();
        fade(0, () -> { if (p == now && p != null && !playing) p.pause(); });
        publish();
        save();
    }

    private void quiet() { listen(false); if (!waiting && holds) { holds = false; audio.abandonAudioFocusRequest(focus); } }

    private void skip(int way) {
        if (way < 0 && (at() > 4000 || queue.last() < 0)) { seek(0); return; }
        int n = way > 0 ? queue.next(false) : queue.last();
        if (n < 0) { open(0, false, 0); return; }
        open(n, playing, 0);
    }

    private void seek(long to) {
        if (now == null) startAt = Math.max(0, to); else now.seekTo(Math.max(0, Math.min(to, now.getDuration())), MediaPlayer.SEEK_CLOSEST);
        if (now != null) startAt = to;
        publish(now == null ? startAt : Math.max(0, Math.min(to, now.getDuration())));
        save();
    }

    private long at() { return now == null || !playing ? startAt : now.getCurrentPosition(); }

    private void add(List<Song> songs, boolean next) {
        boolean first = queue.size() == 0;
        if (next) queue.after(songs); else queue.add(songs);
        changedQueue();
        if (first) open(0, false, 0);
        ready();
        publish();
    }

    private void take(int i) {
        boolean was = playing;
        if (queue.take(i)) open(queue.at(), was && queue.size() > 0, 0); else { ready(); publish(); }
        changedQueue();
    }

    /** Files that are gone from the phone leave the queue. */
    private final Runnable missing = () -> {
        Library.All lib = Library.all();
        if (!lib.read() || work == null) return;
        work.post(() -> {
            List<Queue.Item<Song>> all = queue.all();
            for (int i = all.size() - 1; i >= 0; i--) { Song s = all.get(i).what(); if (s.id() != 0 && !lib.byId().containsKey(s.id())) take(i); }
        });
    };

    /** A short slope instead of a click. */
    private void fade(float to, Runnable then) {
        goal = to;
        faded = then;
        work.removeCallbacks(fade);
        work.post(fade);
    }
    private final Runnable fade = new Runnable() {
        @Override public void run() {
            loud += Math.signum(goal - loud) * Math.min(Math.abs(goal - loud), .1f);
            if (now != null) now.setVolume(loud, loud);
            if (loud != goal) { work.postDelayed(this, 14); return; }
            Runnable r = faded;
            faded = null;
            if (r != null) r.run();
        }
    };

    // ---- Other sounds

    private boolean hear() {
        if (holds) return true;
        return holds = audio.requestAudioFocus(focus) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED;
    }

    private void focus(int change) {
        switch (change) {
            case AudioManager.AUDIOFOCUS_LOSS -> { holds = false; waiting = false; if (playing) halt(); }               // something else plays now
            case AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> { if (playing) { waiting = true; halt(); } }                // a call: it goes on afterward
            case AudioManager.AUDIOFOCUS_GAIN -> { if (waiting) start(); }
            default -> {}                                               // Android itself turns it down for a moment
        }
    }

    private void listen(boolean on) {
        if (on == unplugs) return;
        unplugs = on;
        if (on) registerReceiver(unplugged, new IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY), null, work, RECEIVER_NOT_EXPORTED); else unregisterReceiver(unplugged);
    }

    // ---- Falling asleep to it

    private void sleepIn(int minutes) {
        work.removeCallbacks(asleep);
        left = 100;
        if (playing) fade(1, null);                                 // it may have been on its way down
        sleepAfter = minutes < 0;
        sleepAt = minutes > 0 ? SystemClock.elapsedRealtime() + minutes * 60_000L : 0;
        if (minutes > 0) work.postDelayed(asleep, minutes * 60_000L);
        ready();
        publish();
    }
    /** The music keeps the phone awake for as long as it plays, so this comes in time. */
    private int left = 100;
    private final Runnable asleep = new Runnable() {
        @Override public void run() {                                   // ten slow seconds down
            if (playing && now != null && left > 0) { left--; float v = left / 100f; now.setVolume(v * v, v * v); work.postDelayed(this, 100); return; }
            left = 100;
            sleepAt = 0;
            loud = 0;
            if (playing) halt(); else publish();
        }
    };

    // ---- Telling

    private void publish() { publish(at()); }

    private void publish(long at) {
        Song s = queue.now();
        long length = s == null ? 0 : now != null ? now.getDuration() : s.length();
        State n = new State(queue.all(), queue.at(), playing, at, SystemClock.elapsedRealtime(), length, queue.shuffled(), queue.repeat(), sleepAt, sleepAfter, trouble);
        state = n;
        controls.setPlaybackState(new PlaybackState.Builder().setActions(PlaybackState.ACTION_PLAY | PlaybackState.ACTION_PAUSE | PlaybackState.ACTION_PLAY_PAUSE | PlaybackState.ACTION_STOP | PlaybackState.ACTION_SKIP_TO_NEXT | PlaybackState.ACTION_SKIP_TO_PREVIOUS | PlaybackState.ACTION_SEEK_TO)
                .setState(s == null ? PlaybackState.STATE_NONE : playing ? PlaybackState.STATE_PLAYING : PlaybackState.STATE_PAUSED, at, playing ? 1 : 0).build());
        if (s != shownFor) {
            shownFor = s;
            picture = null;
            if (s != null) work.post(() -> { if (shownFor != s) return; picture = Art.of(this, s, 480); about(s, state.length()); main.post(this::note); });
        }
        if (s != null) about(s, length);
        controls.setActive(playing || controls.isActive() && s != null);
        main.post(() -> { note(); for (Runnable r : new ArrayList<>(watching)) r.run(); });
        work.removeCallbacks(keep);
        if (playing) work.postDelayed(keep, 10_000);
    }

    private void about(Song s, long length) {
        MediaMetadata.Builder b = new MediaMetadata.Builder().putString(MediaMetadata.METADATA_KEY_TITLE, s.title()).putString(MediaMetadata.METADATA_KEY_ARTIST, s.artist()).putString(MediaMetadata.METADATA_KEY_ALBUM, s.album())
                .putLong(MediaMetadata.METADATA_KEY_DURATION, length);
        if (picture != null) b.putBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART, picture);
        controls.setMetadata(b.build());
    }

    private PendingIntent page() { return PendingIntent.getActivity(this, 1, new Intent(this, NowActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT); }

    private Notification.Action button(int glyph, int name, String what) {
        return new Notification.Action.Builder(android.graphics.drawable.Icon.createWithResource(this, glyph), getString(name), PendingIntent.getForegroundService(this, 0, new Intent(this, Player.class).setAction(what), PendingIntent.FLAG_IMMUTABLE)).build();
    }

    private Notification notice() {
        State n = state;
        Song s = n.song();
        return new Notification.Builder(this, CHANNEL).setSmallIcon(R.drawable.ic_small).setContentTitle(s == null ? getString(R.string.music) : s.title()).setContentText(s == null ? null : s.artist()).setLargeIcon(picture)
                .setCategory(Notification.CATEGORY_TRANSPORT).setVisibility(Notification.VISIBILITY_PUBLIC).setShowWhen(false).setOngoing(n.playing()).setContentIntent(page())
                .setDeleteIntent(PendingIntent.getService(this, 0, new Intent(this, Player.class).setAction(END), PendingIntent.FLAG_IMMUTABLE))
                .addAction(button(R.drawable.glyph_skip_back, R.string.back, BACK)).addAction(n.playing() ? button(R.drawable.glyph_pause, R.string.pause, TOGGLE) : button(R.drawable.glyph_play, R.string.play, TOGGLE)).addAction(button(R.drawable.glyph_skip_next, R.string.next, NEXT))
                .setStyle(new Notification.MediaStyle().setMediaSession(controls.getSessionToken()).setShowActionsInCompactView(0, 1, 2)).build();
    }

    /** While it plays the notification can't be lost, and Android keeps this going. Paused, it can be slid away. */
    private void note() {
        if (self != this) return;
        if (state.playing()) { front(true); return; }
        if (!front) return;                                             // nothing has played yet since this began, so there is nothing to show
        stopForeground(STOP_FOREGROUND_DETACH);
        if (state.song() != null) getSystemService(NotificationManager.class).notify(NOTE, notice()); else leave();
    }

    private void front(boolean on) {
        if (!on) { stopForeground(STOP_FOREGROUND_DETACH); return; }
        front = true;
        try {
            startForeground(NOTE, notice(), ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK);
        } catch (IllegalStateException e) {                             // from too far in the background. It plays for as long as Android lets it
            android.util.Log.w(TAG, "not in front", e);
        }
    }

    // ---- For next time

    private final Runnable keep = new Runnable() { @Override public void run() { save(); if (playing) work.postDelayed(this, 10_000); } };

    private void save() {
        getSharedPreferences("player", MODE_PRIVATE).edit().putInt("index", queue.at()).putLong("at", at()).putString("repeat", queue.repeat().name()).apply();
    }

    private AtomicFile file() { return new AtomicFile(new File(getFilesDir(), "queue.json")); }

    private void changedQueue() {
        AtomicFile f = file();
        FileOutputStream to = null;
        try {
            JSONArray songs = new JSONArray();
            for (Queue.Item<Song> i : queue.all()) songs.put(i.what().id());
            JSONObject o = new JSONObject().put("songs", songs);
            if (queue.before() != null) o.put("before", new JSONArray(queue.before()));
            to = f.startWrite();
            to.write(o.toString().getBytes(StandardCharsets.UTF_8));
            f.finishWrite(to);
        } catch (IOException | JSONException e) {
            if (to != null) f.failWrite(to);
            android.util.Log.w(TAG, "the queue wasn't saved", e);
        }
        save();
    }

    private void restore() {
        AtomicFile f = file();
        if (!f.getBaseFile().exists()) { publish(); return; }
        Library.All lib = Library.now(this);
        try {
            JSONObject o = new JSONObject(new String(f.readFully(), StandardCharsets.UTF_8));
            JSONArray ids = o.getJSONArray("songs"), b = o.optJSONArray("before");
            List<Song> songs = new ArrayList<>();
            int index = getSharedPreferences("player", MODE_PRIVATE).getInt("index", 0), to = 0;
            boolean same = false, whole = true;
            for (int i = 0; i < ids.length(); i++) {
                Song s = lib.byId().get(ids.getLong(i));
                if (s == null) { whole = false; continue; }
                if (i == index) { to = songs.size(); same = true; }
                songs.add(s);
            }
            List<Integer> before = null;
            if (b != null && whole) { before = new ArrayList<>(); for (int i = 0; i < b.length(); i++) before.add(b.getInt(i)); }
            queue.restore(songs, before, to, Queue.Repeat.valueOf(getSharedPreferences("player", MODE_PRIVATE).getString("repeat", "OFF")));
            startAt = same ? getSharedPreferences("player", MODE_PRIVATE).getLong("at", 0) : 0;
        } catch (IOException | JSONException | IllegalArgumentException e) {
            android.util.Log.w(TAG, "what was on can't be read", e);
        }
        publish();
    }
}
