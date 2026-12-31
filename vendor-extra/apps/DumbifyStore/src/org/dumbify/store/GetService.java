package org.dumbify.store;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInstaller;
import android.content.pm.ServiceInfo;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;

import java.io.File;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Fetches, checks and installs, one app at a time, also while the Store is closed. */
public final class GetService extends Service {
    enum Step { WAITING, GETTING, CHECKING, INSTALLING, FAILED }
    /** @param part how much of it is here, 0 to 1. @param problem what went wrong, as words to show */
    record State(Step step, float part, int problem) {}

    static final String ID = "id";
    private static final String CHANNEL = "getting";
    private static final Map<String, State> NOW = new LinkedHashMap<>();
    private static final java.util.Set<Runnable> WATCHING = new java.util.HashSet<>();
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    static final java.util.Set<String> STOPPED = java.util.concurrent.ConcurrentHashMap.newKeySet();
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private int left;

    static void get(Context c, Shop.App a) {
        State s = NOW.get(a.id());
        if (s != null && s.step != Step.FAILED) return;
        STOPPED.remove(a.id());
        tell(a.id(), new State(Step.WAITING, 0, 0));
        c.startForegroundService(new Intent(c, GetService.class).putExtra(ID, a.id()));
    }

    static void stop(Shop.App a) { STOPPED.add(a.id()); }

    // ---- Who is looking. All on the main thread.

    static State state(Shop.App a) { return NOW.get(a.id()); }
    static void watch(Runnable r) { WATCHING.add(r); }
    static void unwatch(Runnable r) { WATCHING.remove(r); }
    static void forget(Shop.App a) { NOW.remove(a.id()); }

    static void tell(String id, State s) {
        if (Looper.myLooper() != Looper.getMainLooper()) { MAIN.post(() -> tell(id, s)); return; }
        if (s == null) NOW.remove(id); else NOW.put(id, s);
        for (Runnable r : java.util.List.copyOf(WATCHING)) r.run();
    }

    /** From {@link DoneReceiver}, once Android has made up its mind. */
    static void done(Context c, String id, int status, String why) {
        new File(c.getCacheDir(), id + ".apk").delete();
        if (status == PackageInstaller.STATUS_SUCCESS) { tell(id, null); return; }
        int words = status == PackageInstaller.STATUS_FAILURE_STORAGE ? R.string.bad_space : status == PackageInstaller.STATUS_FAILURE_CONFLICT ? R.string.bad_twin : R.string.bad_other;
        android.util.Log.w("DumbifyStore", id + ": " + status + " " + why);
        tell(id, new State(Step.FAILED, 0, words));
    }

    // ---- The work

    @Override public IBinder onBind(Intent i) { return null; }

    @Override public int onStartCommand(Intent i, int flags, int start) {
        Shop.App a = i == null ? null : Shop.find(this, i.getStringExtra(ID));
        getSystemService(NotificationManager.class).createNotificationChannel(new NotificationChannel(CHANNEL, getString(R.string.store), NotificationManager.IMPORTANCE_LOW));
        startForeground(1, notice(a == null ? getString(R.string.store) : getString(R.string.getting, a.name()), -1), ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC);
        if (a == null) { if (left == 0) stopSelf(); return START_NOT_STICKY; }
        left++;
        worker.execute(() -> {
            new Fetcher(this, part -> getSystemService(NotificationManager.class).notify(1, notice(getString(R.string.getting, a.name()), part))).run(a);
            MAIN.post(() -> { if (--left == 0) stopSelf(); });
        });
        return START_NOT_STICKY;
    }

    @Override public void onDestroy() { worker.shutdownNow(); super.onDestroy(); }

    private Notification notice(String words, float part) {
        Notification.Builder b = new Notification.Builder(this, CHANNEL).setSmallIcon(R.drawable.ic_small).setContentTitle(words).setOngoing(true).setOnlyAlertOnce(true).setCategory(Notification.CATEGORY_PROGRESS)
                .setContentIntent(PendingIntent.getActivity(this, 0, new Intent(this, MainActivity.class), PendingIntent.FLAG_IMMUTABLE));
        return b.setProgress(100, Math.round(100 * Math.max(0, part)), part < 0).build();
    }

    static void remove(Context c, Shop.App a) {
        c.getPackageManager().getPackageInstaller().uninstall(a.id(), PendingIntent.getBroadcast(c, a.id().hashCode(), new Intent(c, DoneReceiver.class).putExtra(ID, a.id()), PendingIntent.FLAG_MUTABLE | PendingIntent.FLAG_UPDATE_CURRENT).getIntentSender());
    }
}
