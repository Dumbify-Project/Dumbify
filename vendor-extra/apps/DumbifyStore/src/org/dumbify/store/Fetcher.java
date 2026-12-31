package org.dumbify.store;

import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.content.pm.PackageInstaller;
import android.content.pm.PackageManager;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.function.Consumer;

/** Fetches one app, checks that it is what it says, and hands it to Android. Not on the main thread. */
final class Fetcher {
    private final Context c;
    private final Consumer<Float> progress;

    /** @param progress hears how much is here, 0 to 1, or below 0 when nobody knows */
    Fetcher(Context c, Consumer<Float> progress) { this.c = c; this.progress = progress; }

    void run(Shop.App a) {
        File file = new File(c.getCacheDir(), a.id() + ".apk");
        try {
            if (GetService.STOPPED.remove(a.id())) { GetService.tell(a.id(), null); return; }
            GetService.tell(a.id(), new GetService.State(GetService.Step.GETTING, 0, 0));
            Shop.Offer o = Shop.offer(a);
            if (!download(a, o, file)) { file.delete(); GetService.tell(a.id(), null); return; }
            GetService.tell(a.id(), new GetService.State(GetService.Step.CHECKING, 1, 0));
            int bad = check(a, o, file);
            if (bad != 0) { file.delete(); GetService.tell(a.id(), new GetService.State(GetService.Step.FAILED, 0, bad)); return; }
            GetService.tell(a.id(), new GetService.State(GetService.Step.INSTALLING, 1, 0));
            install(a, file);
        } catch (Full e) {
            file.delete();
            GetService.tell(a.id(), new GetService.State(GetService.Step.FAILED, 0, R.string.bad_space));
        } catch (IOException | RuntimeException e) {
            android.util.Log.w("DumbifyStore", a.id() + ": " + e);
            file.delete();
            GetService.tell(a.id(), new GetService.State(GetService.Step.FAILED, 0, R.string.bad_net));
        }
    }

    private static final class Full extends IOException {}

    /** Picks up where it was when the connection drops. @return false if the owner stopped it */
    private boolean download(Shop.App a, Shop.Offer o, File file) throws IOException {
        file.delete();
        long all = -1;
        for (int tries = 0; ; tries++) {
            HttpURLConnection h = null;
            try {
                long have = file.length();
                h = Shop.open(o.url(), have);
                boolean more = have > 0 && h.getResponseCode() == 206;
                if (!more) have = 0;
                long rest = h.getContentLengthLong();
                if (rest > 0) all = have + rest;
                if (all > 1_000_000_000L) throw new IOException("far too large");
                if (all > 0 && c.getCacheDir().getUsableSpace() < (all - have) + all + 200_000_000L) throw new Full();      // once here, once installed
                try (InputStream in = h.getInputStream(); OutputStream out = new FileOutputStream(file, more)) {
                    byte[] some = new byte[1 << 16];
                    long told = 0;
                    for (int n; (n = in.read(some)) > 0; ) {
                        if (GetService.STOPPED.remove(a.id())) return false;
                        out.write(some, 0, n);
                        have += n;
                        if (have > 1_000_000_000L) throw new IOException("far too large");
                        long now = android.os.SystemClock.uptimeMillis();
                        if (now - told < 120) continue;
                        told = now;
                        float part = all > 0 ? have / (float) all : 0;
                        GetService.tell(a.id(), new GetService.State(GetService.Step.GETTING, part, 0));
                        progress.accept(all > 0 ? part : -1f);
                    }
                }
                if (all > 0 && have < all) throw new IOException("cut short");
                return true;
            } catch (Full e) {
                throw e;
            } catch (IOException e) {
                if (tries == 3) throw e;
                android.os.SystemClock.sleep(1500L << tries);
                if (GetService.STOPPED.remove(a.id())) return false;
            } finally {
                if (h != null) h.disconnect();
            }
        }
    }

    /** @return 0, or what is wrong with it */
    private int check(Shop.App a, Shop.Offer o, File file) throws IOException {
        if (o.sum() != null) {
            try (InputStream in = new FileInputStream(file)) {
                MessageDigest d = MessageDigest.getInstance("SHA-256");
                byte[] some = new byte[1 << 16];
                for (int n; (n = in.read(some)) > 0; ) d.update(some, 0, n);
                if (!HexFormat.of().formatHex(d.digest()).equalsIgnoreCase(o.sum())) return R.string.bad_key;
            } catch (java.security.NoSuchAlgorithmException e) {
                return R.string.bad_key;
            }
        }
        PackageInfo p = c.getPackageManager().getPackageArchiveInfo(file.getPath(), PackageManager.GET_SIGNING_CERTIFICATES);
        if (!Shop.signed(a, p)) return R.string.bad_key;
        PackageInfo old = Shop.here(c, a);
        return old != null && !Shop.signed(a, old) ? R.string.bad_twin : 0;
    }

    private void install(Shop.App a, File file) throws IOException {
        PackageInstaller all = c.getPackageManager().getPackageInstaller();
        PackageInstaller.SessionParams p = new PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL);
        p.setAppPackageName(a.id());                                     // Android refuses the file if it is for another one
        p.setInstallReason(PackageManager.INSTALL_REASON_USER);
        p.setPackageSource(PackageInstaller.PACKAGE_SOURCE_STORE);
        p.setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED);
        p.setSize(file.length());
        int id = all.createSession(p);
        try (PackageInstaller.Session s = all.openSession(id)) {
            try (InputStream in = new FileInputStream(file); OutputStream out = s.openWrite("base.apk", 0, file.length())) {
                in.transferTo(out);
                s.fsync(out);
            }
            s.commit(PendingIntent.getBroadcast(c, id, new Intent(c, DoneReceiver.class).putExtra(GetService.ID, a.id()), PendingIntent.FLAG_MUTABLE | PendingIntent.FLAG_UPDATE_CURRENT).getIntentSender());
        } catch (IOException | RuntimeException e) {
            all.abandonSession(id);
            throw e;
        }
    }
}
