package org.dumbify.store;

import android.app.job.JobInfo;
import android.app.job.JobParameters;
import android.app.job.JobScheduler;
import android.app.job.JobService;
import android.content.ComponentName;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;

/** Once a day, charging, on Wi-Fi and not in use: brings what came from here up to date. */
public final class FreshJob extends JobService {
    private static final int ID = 1;
    private volatile boolean stop;

    static SharedPreferences kept(Context c) { return c.getSharedPreferences("store", MODE_PRIVATE); }
    static boolean on(Context c) { return kept(c).getBoolean("fresh", true); }
    static void set(Context c, boolean on) { kept(c).edit().putBoolean("fresh", on).apply(); plan(c); }

    static void plan(Context c) {
        JobScheduler all = c.getSystemService(JobScheduler.class);
        if (!on(c)) { all.cancel(ID); return; }
        if (all.getPendingJob(ID) != null) return;
        all.schedule(new JobInfo.Builder(ID, new ComponentName(c, FreshJob.class)).setPeriodic(24 * 3_600_000L, 6 * 3_600_000L)
                .setRequiredNetworkType(JobInfo.NETWORK_TYPE_UNMETERED).setRequiresCharging(true).setRequiresDeviceIdle(true).setPersisted(true).build());
    }

    /** What its maker has, if that is newer than what is here. Only for apps signed with their own key: others came from somewhere else. */
    static Shop.Offer newer(Context c, Shop.App a) throws java.io.IOException {
        PackageInfo p = Shop.here(c, a);
        if (a.self() || !Shop.signed(a, p)) return null;
        Shop.Offer o = Shop.offer(a);
        return o.code() > p.getLongVersionCode() ? o : null;
    }

    @Override public boolean onStartJob(JobParameters j) {
        new Thread(() -> {
            for (Shop.App a : Shop.all(this)) {
                if (stop) return;
                try {
                    if (newer(this, a) != null) new Fetcher(this, p -> {}).run(a);
                } catch (java.io.IOException e) {
                    android.util.Log.w("DumbifyStore", a.id() + ": " + e);
                }
            }
            jobFinished(j, false);
        }).start();
        return true;
    }

    @Override public boolean onStopJob(JobParameters j) { stop = true; return true; }
}
