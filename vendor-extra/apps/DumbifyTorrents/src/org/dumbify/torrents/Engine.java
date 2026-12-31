package org.dumbify.torrents;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ServiceInfo;
import android.media.MediaScannerConnection;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.Uri;
import android.net.wifi.WifiManager;
import android.os.Environment;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;
import android.os.StatFs;
import android.util.AtomicFile;

import com.frostwire.jlibtorrent.AddTorrentParams;
import com.frostwire.jlibtorrent.AlertListener;
import com.frostwire.jlibtorrent.ErrorCode;
import com.frostwire.jlibtorrent.FileStorage;
import com.frostwire.jlibtorrent.MoveFlags;
import com.frostwire.jlibtorrent.Priority;
import com.frostwire.jlibtorrent.SessionHandle;
import com.frostwire.jlibtorrent.SessionManager;
import com.frostwire.jlibtorrent.SessionParams;
import com.frostwire.jlibtorrent.SettingsPack;
import com.frostwire.jlibtorrent.TcpEndpoint;
import com.frostwire.jlibtorrent.TorrentFlags;
import com.frostwire.jlibtorrent.TorrentHandle;
import com.frostwire.jlibtorrent.TorrentInfo;
import com.frostwire.jlibtorrent.TorrentStatus;
import com.frostwire.jlibtorrent.alerts.Alert;
import com.frostwire.jlibtorrent.alerts.AlertType;
import com.frostwire.jlibtorrent.alerts.FileErrorAlert;
import com.frostwire.jlibtorrent.alerts.SaveResumeDataAlert;
import com.frostwire.jlibtorrent.alerts.StorageMovedFailedAlert;
import com.frostwire.jlibtorrent.alerts.TorrentAlert;
import com.frostwire.jlibtorrent.alerts.TorrentErrorAlert;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;

/**
 * Fetches. Runs only while there is something to fetch or to share, and says so in a notification.
 *
 * The engine under it is jlibtorrent, which talks to strangers and reads what they send. So this app is let in nowhere: it has no
 * right to other apps' files, and what it makes itself lies in Download/Torrents. Until all of it is there, that is a hidden folder,
 * or half a song would show up in Music.
 *
 * Everything about the engine happens on one thread. The pages see {@link #all}, and ask with the static methods.
 */
public final class Engine extends Service {
    /** LOOKING: it has only a link so far. CHOOSE: known, and waiting for the owner to pick. WAITING: for Wi-Fi. MOVING: all there, and being put in its place */
    enum State { LOOKING, CHOOSE, CHECKING, FETCHING, WAITING, PAUSED, MOVING, DONE, SHARING, FAILED }
    /** @param path below the folder it is in */
    record Part(String path, long size, long done, boolean wanted) {}
    /** @param folder where it is now. @param parts empty unless a page looks at this one. @param shared how much others got */
    record Item(String id, String name, State state, long done, long size, int down, int up, int peers, long shared, String trouble, long added, String folder, List<Part> parts) {
        float part() { return size <= 0 ? 0 : Math.min(1, done / (float) size); }
        boolean active() { return state == State.LOOKING || state == State.CHECKING || state == State.FETCHING || state == State.MOVING || state == State.SHARING; }
    }

    static final String WIFI = "wifi", SHARE = "share", DOWN = "down", UP = "up";
    private static final String TAG = "DumbifyTorrents", CHANNEL = "fetching", READY = "ready", STOP = "stop";
    private static volatile List<Item> all = List.of();
    private static volatile boolean read;
    private static volatile String looked = "";
    private static final Set<Runnable> watching = new LinkedHashSet<>();
    private static final Handler main = new Handler(Looper.getMainLooper());
    private static final List<Consumer<Engine>> asked = new ArrayList<>();
    private static Engine self;                                     // main thread only

    // ---- For the pages, from the main thread

    static List<Item> all() { return all; }
    static boolean read() { return read; }
    static Item find(String id) { for (Item i : all) if (i.id().equals(id)) return i; return null; }
    static void watch(Runnable told) { watching.add(told); }
    static void unwatch(Runnable told) { watching.remove(told); }
    /** Which one is open. Its files are only counted while it is. */
    static void look(Context c, String id) { looked = id; tell(c, Engine::publish); }

    static SharedPreferences kept(Context c) { return c.getSharedPreferences("torrents", MODE_PRIVATE); }
    static File place() { return new File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "Torrents"); }
    private static File hidden() { return new File(place(), ".unfinished"); }
    static long room() { try { return new StatFs(Environment.getExternalStorageDirectory().getPath()).getAvailableBytes(); } catch (IllegalArgumentException e) { return Long.MAX_VALUE; } }

    static void tell(Context c, Consumer<Engine> what) {
        if (self != null) { Engine e = self; e.work.post(() -> what.accept(e)); return; }
        asked.add(what);
        try {
            c.getApplicationContext().startService(new Intent(c, Engine.class));
        } catch (IllegalStateException e) {                         // the page has just left the screen
            asked.remove(what);
            android.util.Log.w(TAG, "not now", e);
        }
    }

    /** @param then gets the torrent's id, or null when that wasn't one, on the main thread */
    static void add(Context c, String link, Consumer<String> then) { tell(c, e -> { String id = e.open(link, null); main.post(() -> then.accept(id)); }); }
    static void add(Context c, byte[] file, Consumer<String> then) { tell(c, e -> { String id = e.open(null, file); main.post(() -> then.accept(id)); }); }
    static void begin(Context c, String id, boolean[] wanted) { tell(c, e -> e.choose(id, wanted)); }
    static void pause(Context c, String id, boolean on) { tell(c, e -> e.halt(id, on)); }
    static void again(Context c, String id) { tell(c, e -> { One o = e.ones.get(id); if (o != null) { o.paused = false; o.tries = 0; e.again(o); } }); }
    static void remove(Context c, String id, boolean files) { tell(c, e -> e.drop(id, files)); }
    static void settings(Context c) { tell(c, e -> { e.limits(); e.network(); e.publish(); }); }

    // ---- What is kept about each

    private static final class One {
        String id, name = "", link, trouble;
        /** The hidden folder it has to itself, and where it lies once it is finished: straight in Torrents, or in a folder there when its name was taken. */
        String spot = Long.toString(System.nanoTime(), 36), beside = "";
        boolean twice;
        int tries;
        boolean gaveUp;
        /** What was ticked last. The engine takes a moment to know, and until then it still calls the old choice finished. */
        boolean[] wanted;
        /** On the way to where the finished ones are, rather than back from there. */
        boolean home;
        File unfinished() { return new File(hidden(), spot); }
        File finished() { return beside.isEmpty() ? place() : new File(place(), beside); }
        File where() { return finished ? finished() : unfinished(); }
        boolean paused, chosen, finished, moving, going;
        long added = System.currentTimeMillis(), shared;
        TorrentHandle handle;
        long saved;
    }

    private final Map<String, One> ones = new HashMap<>();
    private final HandlerThread thread = new HandlerThread("torrents");
    private Handler work;
    private SessionManager session;
    private PowerManager.WakeLock awake;
    private WifiManager.WifiLock radio;
    private boolean mayRun = true, front, over, told;

    @Override public IBinder onBind(Intent i) { return null; }

    @Override public void onCreate() {
        super.onCreate();
        thread.start();
        work = new Handler(thread.getLooper());
        NotificationManager m = getSystemService(NotificationManager.class);
        NotificationChannel a = new NotificationChannel(CHANNEL, getString(R.string.fetching), NotificationManager.IMPORTANCE_LOW);
        a.setShowBadge(false);
        m.createNotificationChannels(List.of(a, new NotificationChannel(READY, getString(R.string.ready), NotificationManager.IMPORTANCE_DEFAULT)));
        awake = getSystemService(PowerManager.class).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "dumbify:torrents");
        radio = getSystemService(WifiManager.class).createWifiLock(WifiManager.WIFI_MODE_FULL_LOW_LATENCY, "dumbify:torrents");
        awake.setReferenceCounted(false);
        radio.setReferenceCounted(false);
        self = this;
        work.post(this::start);
        getSystemService(ConnectivityManager.class).registerDefaultNetworkCallback(net, work);
    }

    @Override public int onStartCommand(Intent i, int flags, int id) {
        for (Consumer<Engine> a : asked) work.post(() -> a.accept(this));
        asked.clear();
        if (i != null && STOP.equals(i.getAction())) work.post(() -> { for (One o : ones.values()) if (!o.finished) halt(o.id, true); });
        return START_STICKY;
    }

    @Override public void onDestroy() {
        self = null;
        over = true;
        getSystemService(ConnectivityManager.class).unregisterNetworkCallback(net);
        work.post(() -> {
            work.removeCallbacksAndMessages(null);
            if (session != null) session.stop();
            if (awake.isHeld()) awake.release();
            if (radio.isHeld()) radio.release();
            thread.quitSafely();
        });
        super.onDestroy();
    }

    // ---- Starting. From here on, all on the thread

    private File folder() { File f = new File(getFilesDir(), "torrents"); if (!f.isDirectory() && !f.mkdirs()) android.util.Log.e(TAG, "no folder"); return f; }

    private void start() {
        try {
            session = new SessionManager();
            SettingsPack s = new SettingsPack();
            s.setPeerFingerprint(SessionManager.peerFingerprint("LT"));                 // what the engine calls itself. Nothing about Dumbify
            s.setString(com.frostwire.jlibtorrent.swig.settings_pack.string_types.user_agent.swigValue(), "libtorrent");
            // It opens no doors in the owner's router by itself. Others are reached from here.
            s.setBoolean(com.frostwire.jlibtorrent.swig.settings_pack.bool_types.enable_upnp.swigValue(), false);
            s.setBoolean(com.frostwire.jlibtorrent.swig.settings_pack.bool_types.enable_natpmp.swigValue(), false);
            // Android keeps apps away from what else is on the owner's network, and that is as it should be.
            s.setEnableLsd(false);
            // It says nothing to anyone until there is something to fetch.
            s.setEnableDht(false);
            // It can't be told which certificates this phone trusts: OpenSSL doesn't listen to its environment inside an Android app. So a
            // secure tracker is talked to in secret, but not asked for its papers. Trackers only say who else is there, most have no
            // security at all, and every piece that arrives is checked against the torrent itself.
            s.validateHttpsTrackers(false);
            s.connectionsLimit(120);
            // After a pause it may go straight back to the same people. By itself it would wait a minute.
            s.setInteger(com.frostwire.jlibtorrent.swig.settings_pack.int_types.min_reconnect_time.swigValue(), 8);
            s.setInteger(com.frostwire.jlibtorrent.swig.settings_pack.int_types.aio_threads.swigValue(), 1);
            session.addListener(alerts);
            session.start(new SessionParams(s));
            limits();
        } catch (UnsatisfiedLinkError | RuntimeException e) {
            android.util.Log.e(TAG, "the engine doesn't start", e);
            session = null;
        }
        File[] in = folder().listFiles((d, n) -> n.endsWith(".json"));
        for (File f : in == null ? new File[0] : in) {
            try {
                JSONObject j = new JSONObject(new String(new AtomicFile(f).readFully(), StandardCharsets.UTF_8));
                One o = new One();
                o.id = f.getName().substring(0, f.getName().length() - 5);
                o.name = j.optString("name");
                o.link = j.has("link") ? j.getString("link") : null;
                o.paused = j.optBoolean("paused");
                o.chosen = j.optBoolean("chosen");
                o.finished = j.optBoolean("finished");
                o.added = j.optLong("added");
                o.spot = j.optString("spot", o.spot);
                o.beside = j.optString("beside");
                ones.put(o.id, o);
                AddTorrentParams p = null;
                File r = new File(folder(), o.id + ".resume");
                if (r.exists()) try { p = AddTorrentParams.readResumeData(new AtomicFile(r).readFully()); } catch (IOException | RuntimeException e) { android.util.Log.w(TAG, "starts over: " + o.id, e); }
                if (o.link != null) {
                    AddTorrentParams link = AddTorrentParams.parseMagnetUri(o.link);
                    if (p == null) p = link;
                    else {                                              // whoever the link names is asked again, too
                        List<TcpEndpoint> who = new ArrayList<>(p.peers());
                        who.addAll(link.peers());
                        p.peers(who);
                    }
                }
                if (p != null) enter(o, p); else o.trouble = getString(R.string.lost);
            } catch (IOException | JSONException | RuntimeException e) {
                android.util.Log.e(TAG, f.getName() + " can't be read", e);
            }
        }
        read = true;
        network();
        publish();
        work.postDelayed(beat, 1000);
    }

    private void limits() {
        if (session == null) return;
        session.downloadRateLimit(kept(this).getInt(DOWN, 0) * 1024);
        session.uploadRateLimit(kept(this).getInt(UP, 0) * 1024);
    }

    /** Hands it to the engine, standing still. */
    private void enter(One o, AddTorrentParams p) {
        if (session == null) return;
        p.savePath(o.where().getPath());
        com.frostwire.jlibtorrent.swig.torrent_flags_t f = p.flags().and_(TorrentFlags.AUTO_MANAGED.inv()).or_(TorrentFlags.PAUSED);
        // Until the owner has chosen, it can find out what is in there, but not ask for any of it.
        f = o.chosen ? f.and_(TorrentFlags.UPLOAD_MODE.inv()) : f.or_(TorrentFlags.UPLOAD_MODE);
        p.flags(f);
        ErrorCode e = new ErrorCode(new com.frostwire.jlibtorrent.swig.error_code());
        TorrentHandle h = new SessionHandle(session.swig()).addTorrent(p, e);
        if (e.isError() || !h.isValid()) { o.trouble = e.message(); return; }
        o.handle = h;
        run(o);
    }

    private String open(String link, byte[] file) {
        if (session == null) return null;
        try {
            AddTorrentParams p;
            if (file != null) { p = new AddTorrentParams(); p.torrentInfo(TorrentInfo.bdecode(file)); } else p = AddTorrentParams.parseMagnetUri(link.strip());
            String id = (file != null ? p.torrentInfo().infoHashes() : p.getInfoHashes()).getBest().toHex();
            if (ones.containsKey(id)) return id;                        // it is here already
            One o = new One();
            o.id = id;
            o.link = link;
            o.name = file != null ? p.torrentInfo().name() : p.name() == null ? "" : p.name();
            ones.put(id, o);
            enter(o, p);
            if (o.trouble != null) { ones.remove(id); return null; }
            keep(o);
            if (file != null) save(o);
            publish();
            return id;
        } catch (RuntimeException e) {
            android.util.Log.w(TAG, "not a torrent", e);
            return null;
        }
    }

    // ---- What the owner asks

    private void choose(String id, boolean[] wanted) {
        One o = ones.get(id);
        TorrentInfo t = o == null || o.handle == null ? null : o.handle.torrentFile();
        if (t == null || wanted.length != t.numFiles()) return;
        Priority[] p = new Priority[wanted.length];
        for (int i = 0; i < p.length; i++) p[i] = wanted[i] && !t.files().padFileAt(i) ? Priority.FOUR : Priority.IGNORE;
        o.wanted = wanted;
        o.handle.prioritizeFiles(p);
        boolean more = o.finished;                                      // of one that was done: back to where the unfinished are
        if (more) o.spot = Long.toString(System.nanoTime(), 36);
        prepare(o, t.files(), p);
        o.handle.unsetFlags(TorrentFlags.UPLOAD_MODE);
        o.chosen = true;
        o.paused = false;
        if (more) {
            o.finished = false;
            o.moving = true;
            o.home = false;
            o.handle.moveStorage(o.unfinished().getPath(), MoveFlags.ALWAYS_REPLACE_FILES);
        }
        run(o);
        keep(o);
        save(o);
        publish();
    }

    /** Android's storage can't take it when two threads make the same file at once. So all of them are made beforehand, one by one, still empty. */
    private void prepare(One o, FileStorage f, Priority[] p) {
        File in = o.unfinished();
        for (int i = 0; i < f.numFiles(); i++) {
            if (p[i] == Priority.IGNORE) continue;
            File to = new File(f.filePath(i, in.getPath()));
            try {
                if (!to.getCanonicalPath().startsWith(in.getCanonicalPath() + "/")) { o.trouble = getString(R.string.no_torrent); return; }      // the engine sees to that. Twice is better
                File dir = to.getParentFile();
                if (dir != null && !dir.isDirectory() && !dir.mkdirs()) throw new IOException("no folder " + dir);
                if (!to.exists() && !to.createNewFile() && !to.exists()) throw new IOException("no file " + to);
            } catch (IOException e) {
                android.util.Log.w(TAG, "can't make a file", e);
            }
        }
    }

    /** Takes away what is left of a folder that is ours alone: empty ones, and in the hidden place also files. */
    private static void sweep(File f) {
        File[] in = f.listFiles();
        if (in != null) for (File x : in) sweep(x);
        boolean ours = f.getPath().startsWith(hidden().getPath() + "/");
        if ((f.isDirectory() || ours) && !f.delete() && ours) android.util.Log.w(TAG, "still there: " + f);
    }

    private void halt(String id, boolean on) {
        One o = ones.get(id);
        if (o == null) return;
        o.paused = on;
        run(o);
        keep(o);
        if (on) save(o);
        publish();
    }

    private void drop(String id, boolean files) {
        One o = ones.remove(id);
        if (o == null) return;
        boolean partly = !o.finished;                                   // half a file is no use to anyone
        if (o.handle != null && session != null) { if (files || partly) session.remove(o.handle, SessionHandle.DELETE_FILES); else session.remove(o.handle); }
        o.handle = null;
        if (partly || files) work.postDelayed(() -> { sweep(o.unfinished()); if (!o.beside.isEmpty()) sweep(o.finished()); }, 2500);          // once the engine has let go of them
        for (One x : ones.values()) run(x);
        if (ones.isEmpty() && speaks) { speaks = false; session.stopDht(); }
        new AtomicFile(new File(folder(), id + ".json")).delete();
        new AtomicFile(new File(folder(), id + ".resume")).delete();
        publish();
    }

    /** Lets it run, or not, by everything that has a say in it. */
    private void run(One o) {
        if (o.handle == null || !o.handle.isValid()) return;
        boolean go = mayRun && !o.paused && o.trouble == null && (o.chosen || o.handle.torrentFile() == null) && (!o.finished || kept(this).getBoolean(SHARE, false)) || o.moving;
        if (go) o.handle.resume(); else o.handle.pause();
        o.going = go && !o.moving && (!o.finished || kept(this).getBoolean(SHARE, false)) && (o.chosen || o.handle.torrentFile() == null);
        boolean any = ones.values().stream().anyMatch(x -> x.going);
        if (any != speaks) { speaks = any; if (any) session.startDht(); else session.stopDht(); }
    }
    private boolean speaks;

    // ---- The network

    private final ConnectivityManager.NetworkCallback net = new ConnectivityManager.NetworkCallback() {
        @Override public void onCapabilitiesChanged(Network n, NetworkCapabilities c) { network(); }
        @Override public void onLost(Network n) { network(); }
    };

    /** Not on a network that is paid for by the gigabyte, unless the owner says so. */
    private void network() {
        ConnectivityManager m = getSystemService(ConnectivityManager.class);
        NetworkCapabilities c = m.getNetworkCapabilities(m.getActiveNetwork());
        boolean may = c != null && c.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) && (!kept(this).getBoolean(WIFI, true) || c.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED));
        boolean other = may != mayRun;
        mayRun = may;
        for (One o : ones.values()) run(o);
        if (other) publish();
    }

    // ---- What the engine says

    private final AlertListener alerts = new AlertListener() {
        private final int[] of = AlertType.codes(AlertType.METADATA_RECEIVED, AlertType.TORRENT_FINISHED, AlertType.SAVE_RESUME_DATA, AlertType.STORAGE_MOVED, AlertType.STORAGE_MOVED_FAILED, AlertType.TORRENT_ERROR, AlertType.FILE_ERROR);
        @Override public int[] types() { return of; }
        /** On the engine's own thread, and what it hands over is gone afterward. So everything needed is read here. */
        @Override public void alert(Alert<?> a) {
            if (!(a instanceof TorrentAlert<?> t)) return;
            String id;
            try { id = t.handle().infoHash().toHex(); } catch (RuntimeException e) { return; }
            switch (a.type()) {
                case SAVE_RESUME_DATA -> { byte[] b = AddTorrentParams.writeResumeData(((SaveResumeDataAlert) a).params()).bencode(); post(id, o -> write(id + ".resume", b)); }
                case METADATA_RECEIVED -> post(id, o -> { run(o); TorrentInfo i = o.handle.torrentFile(); if (i != null) o.name = i.name(); keep(o); save(o); publish(); });
                case TORRENT_FINISHED -> post(id, Engine.this::finished);
                case STORAGE_MOVED -> post(id, Engine.this::moved);
                case STORAGE_MOVED_FAILED -> { String w = ((StorageMovedFailedAlert) a).error().message(); post(id, o -> refused(o, w)); }
                case TORRENT_ERROR -> { String w = ((TorrentErrorAlert) a).error().message(); post(id, o -> stopped(o, w)); }
                case FILE_ERROR -> { String w = ((FileErrorAlert) a).error().message();  post(id, o -> stopped(o, w)); }
                default -> {}
            }
        }
        private void post(String id, Consumer<One> what) { work.post(() -> { One o = ones.get(id); if (o != null && !over) what.accept(o); }); }
    };

    /** All that was wanted is there. It is also said of one that was finished long ago, each time it is started. */
    private void finished(One o) {
        if (o.finished || o.moving || !o.chosen || !whole(o)) return;
        o.moving = true;
        o.home = true;
        TorrentInfo t = o.handle.torrentFile();
        String top = t == null || t.numFiles() == 0 ? "" : t.files().filePath(0).split("/")[0];
        // Never over something that is there already, whoever put it there.
        if (new File(o.finished(), top).exists()) o.beside = free();
        o.handle.moveStorage(o.finished().getPath(), MoveFlags.FAIL_IF_EXIST);
        publish();
    }

    /** Whether everything that was ticked is there, counted file by file. */
    private static boolean whole(One o) {
        TorrentInfo t = o.handle.torrentFile();
        if (t == null) return false;
        if (o.wanted == null) return o.handle.status().isFinished();
        FileStorage f = t.files();
        long[] far = o.handle.fileProgress(TorrentHandle.PIECE_GRANULARITY);
        for (int i = 0; i < o.wanted.length; i++) if (o.wanted[i] && !f.padFileAt(i) && (i >= far.length || far[i] < f.fileSize(i))) return false;
        return true;
    }

    private static String free() { for (int n = 2; ; n++) if (!new File(place(), String.valueOf(n)).exists()) return String.valueOf(n); }

    /** Android's storage sometimes drops out for a moment. That is no reason to bother anyone: it goes on by itself, three times. */
    private void stopped(One o, String why) {
        if (o.trouble == null && o.tries < 3) {
            o.tries++;
            o.trouble = why;
            run(o);
            work.postDelayed(() -> { if (ones.get(o.id) == o && why.equals(o.trouble)) again(o); }, 4000L * o.tries);
        } else { o.trouble = why; o.gaveUp = o.tries >= 3; }
        run(o);
        publish();
    }

    private void again(One o) {
        o.trouble = null;
        o.gaveUp = false;
        o.twice = false;
        if (o.handle != null && o.handle.isValid()) {
            o.handle.swig().clear_error();
            if (o.chosen && !o.finished && o.handle.status().isFinished()) { run(o); finished(o); return; }          // it was all there, and only had to be put away
        }
        run(o);
        keep(o);
        publish();
    }

    /** Android may refuse a name for reasons it doesn't tell. In a folder of its own it can't. */
    private void refused(One o, String why) {
        if (!o.finished && !o.twice) { o.twice = true; o.beside = free(); o.handle.moveStorage(o.finished().getPath(), MoveFlags.FAIL_IF_EXIST); return; }
        o.moving = false;
        stopped(o, why);
    }

    private void moved(One o) {
        o.moving = false;
        if (!o.home) {                                                  // it went back, for more of it. An empty folder would be in its way later
            TorrentInfo t = o.handle.torrentFile();
            String top = t == null || t.numFiles() == 0 ? "" : t.files().filePath(0).split("/")[0];
            if (!top.isEmpty()) sweep(new File(o.finished(), top));
            if (whole(o)) { finished(o); return; }
            run(o);
            save(o);
            publish();
            return;
        }
        o.finished = true;
        o.twice = false;
        o.tries = 0;
        sweep(o.unfinished());
        run(o);
        keep(o);
        save(o);
        publish();
        List<String> there = new ArrayList<>();
        TorrentInfo t = o.handle.torrentFile();
        if (t != null) { Priority[] p = o.handle.filePriorities(); FileStorage f = t.files(); for (int i = 0; i < f.numFiles(); i++) if (!f.padFileAt(i) && (i >= p.length || p[i] != Priority.IGNORE)) there.add(f.filePath(i, o.finished().getPath())); }
        if (!there.isEmpty()) MediaScannerConnection.scanFile(this, there.toArray(String[]::new), null, null);          // now Music and Gallery know it
        getSystemService(NotificationManager.class).notify(o.id, 2, new Notification.Builder(this, READY).setSmallIcon(R.drawable.ic_small).setContentTitle(o.name).setContentText(getString(R.string.is_ready)).setAutoCancel(true)
                .setContentIntent(page(o.id)).build());
    }

    private PendingIntent page(String id) {
        Intent i = id == null ? new Intent(this, MainActivity.class) : new Intent(this, TorrentActivity.class).setData(Uri.parse("torrent:" + id)).putExtra(TorrentActivity.ID, id);
        return PendingIntent.getActivity(this, 0, i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
    }

    // ---- Keeping

    private void keep(One o) {
        try {
            JSONObject j = new JSONObject().put("name", o.name).put("paused", o.paused).put("chosen", o.chosen).put("finished", o.finished).put("added", o.added).put("spot", o.spot).put("beside", o.beside);
            if (o.link != null) j.put("link", o.link);
            write(o.id + ".json", j.toString().getBytes(StandardCharsets.UTF_8));
        } catch (JSONException e) {
            android.util.Log.e(TAG, "not kept", e);
        }
    }

    private void write(String name, byte[] b) {
        AtomicFile f = new AtomicFile(new File(folder(), name));
        FileOutputStream to = null;
        try {
            to = f.startWrite();
            to.write(b);
            f.finishWrite(to);
        } catch (IOException e) {
            if (to != null) f.failWrite(to);
            android.util.Log.e(TAG, "not written: " + name, e);
        }
    }

    /** Asks the engine how far it is. The answer comes as an alert, and is what it goes on from next time. */
    private void save(One o) {
        o.saved = System.currentTimeMillis();
        if (o.handle != null && o.handle.isValid() && o.handle.torrentFile() != null) o.handle.saveResumeData(TorrentHandle.SAVE_INFO_DICT);
    }

    // ---- Telling

    private final Runnable beat = new Runnable() {
        @Override public void run() {
            long now = System.currentTimeMillis();
            for (One o : ones.values()) if (o.handle != null && now - o.saved > 60_000 && o.handle.isValid() && o.handle.needSaveResumeData()) save(o);
            publish();
            work.postDelayed(this, 1000);
        }
    };

    private Item item(One o) {
        List<Part> parts = List.of();
        String where = o.where().getPath();
        if (o.handle == null || !o.handle.isValid()) return new Item(o.id, name(o), State.FAILED, 0, 0, 0, 0, 0, 0, o.trouble == null ? getString(R.string.lost) : o.trouble, o.added, where, parts);
        TorrentStatus s = o.handle.status();
        TorrentInfo t = s.hasMetadata() ? o.handle.torrentFile() : null;
        State st = o.trouble != null ? o.tries > 0 && o.tries <= 3 && !o.gaveUp ? State.CHECKING : State.FAILED : o.moving ? State.MOVING : t == null ? mayRun && !o.paused ? State.LOOKING : o.paused ? State.PAUSED : State.WAITING
                : !o.chosen ? State.CHOOSE : o.finished ? s.uploadPayloadRate() > 0 || kept(this).getBoolean(SHARE, false) && mayRun && !o.paused ? State.SHARING : State.DONE
                : o.paused ? State.PAUSED : !mayRun ? State.WAITING : s.state() == TorrentStatus.State.CHECKING_FILES || s.state() == TorrentStatus.State.CHECKING_RESUME_DATA ? State.CHECKING : State.FETCHING;
        if (t != null && o.id.equals(looked)) {
            parts = new ArrayList<>();
            FileStorage f = t.files();
            long[] far = o.handle.fileProgress(TorrentHandle.PIECE_GRANULARITY);
            Priority[] p = o.handle.filePriorities();
            for (int i = 0; i < f.numFiles(); i++) if (!f.padFileAt(i)) parts.add(new Part(f.filePath(i), f.fileSize(i), i < far.length ? far[i] : 0, i >= p.length || p[i] != Priority.IGNORE)); else parts.add(new Part("", 0, 0, false));
        }
        return new Item(o.id, name(o), st, o.chosen ? s.totalWantedDone() : 0, t == null ? 0 : o.chosen ? s.totalWanted() : t.totalSize(), s.downloadPayloadRate(), s.uploadPayloadRate(), s.numPeers(), s.allTimeUpload(), o.trouble, o.added, where, parts);
    }

    private String name(One o) { return o.name == null || o.name.isBlank() || o.name.equals(o.id) ? getString(R.string.unnamed) : o.name; }

    private void publish() {
        if (over) return;
        List<Item> now = new ArrayList<>();
        for (One o : ones.values()) try { now.add(item(o)); } catch (RuntimeException e) { android.util.Log.w(TAG, "can't say how " + o.id + " is", e); }
        now.sort(Comparator.comparingLong(Item::added).reversed());
        boolean other = !now.equals(all) || !told;
        told = true;
        all = Collections.unmodifiableList(now);
        boolean busy = now.stream().anyMatch(Item::active);
        if (busy != awake.isHeld()) { if (busy) { awake.acquire(12 * 3_600_000L); radio.acquire(); } else { awake.release(); if (radio.isHeld()) radio.release(); } }
        main.post(() -> { note(busy, now); if (other) for (Runnable r : new ArrayList<>(watching)) r.run(); });
    }

    /** While it works, there is a notification, and Android lets it go on. When all is quiet and no page is open, it ends. */
    private void note(boolean busy, List<Item> now) {
        if (self != this) return;
        if (!busy) {
            if (front) { stopForeground(STOP_FOREGROUND_REMOVE); front = false; }
            // One that waits for Wi-Fi has to hear when there is some.
            if (watching.isEmpty() && now.stream().noneMatch(i -> i.state() == State.WAITING)) stopSelf();
            return;
        }
        long size = 0, done = 0, down = 0;
        int n = 0;
        String one = "";
        for (Item i : now) if (i.active() && i.state() != State.SHARING) { n++; one = i.name(); size += i.size(); done += i.done(); down += i.down(); }
        Notification.Builder b = new Notification.Builder(this, CHANNEL).setSmallIcon(R.drawable.ic_small).setOngoing(true).setOnlyAlertOnce(true).setShowWhen(false).setCategory(Notification.CATEGORY_PROGRESS).setContentIntent(page(null))
                .setContentTitle(n == 0 ? getString(R.string.sharing) : n == 1 ? one : getResources().getQuantityString(R.plurals.torrents, n, n)).setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE);
        if (n > 0) b.setContentText(size == 0 ? getString(R.string.looking) : Say.speed(this, down) + (down > 0 ? "  ·  " + Say.left(this, (size - done) / Math.max(1, down)) : "")).setProgress(1000, size == 0 ? 0 : (int) (1000 * done / size), size == 0)
                .addAction(new Notification.Action.Builder((android.graphics.drawable.Icon) null, getString(R.string.pause), PendingIntent.getService(this, 0, new Intent(this, Engine.class).setAction(STOP), PendingIntent.FLAG_IMMUTABLE)).build());
        if (front) { getSystemService(NotificationManager.class).notify(1, b.build()); return; }
        try {
            startForeground(1, b.build(), ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
            front = true;
        } catch (IllegalStateException e) {
            android.util.Log.w(TAG, "not in front", e);
        }
    }
}
