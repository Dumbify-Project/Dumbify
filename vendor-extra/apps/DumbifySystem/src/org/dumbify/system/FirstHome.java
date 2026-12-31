package org.dumbify.system;

import android.content.ContentResolver;
import android.content.Context;
import android.content.Intent;
import android.database.ContentObserver;
import android.os.Handler;
import android.provider.Settings;
import android.util.Log;

/**
 * Makes the Dumbify launcher the home app once, when setup finishes, and never again.
 *
 * Android has several home apps to choose from and would otherwise ask. After this one time the choice is the owner's:
 * whatever they pick in Settings, Default apps stays picked.
 */
final class FirstHome {
    private static final String LAUNCHER = "org.dumbify.launcher", DONE = "dumbify_first_home_done", SETUP = "user_setup_complete";
    private static boolean asking;

    static void watch(Context c) {
        ContentResolver r = c.getContentResolver();
        if (Settings.Secure.getInt(r, DONE, 0) == 1) return;
        r.registerContentObserver(Settings.Secure.getUriFor(SETUP), false, new ContentObserver(new Handler(c.getMainLooper())) {
            @Override public void onChange(boolean self) { hand(c); }
        });
        hand(c);
    }

    private static void hand(Context c) {
        ContentResolver r = c.getContentResolver();
        if (asking || Settings.Secure.getInt(r, SETUP, 0) != 1 || Settings.Secure.getInt(r, DONE, 0) == 1) return;
        asking = true;
        Privileged.home(c, LAUNCHER, ok -> {
            asking = false;
            if (!ok) {                                  // try again next time the phone starts
                Log.w("Dumbify", "could not become the home app");
                return;
            }
            Settings.Secure.putInt(r, DONE, 1);
            // Setup may already have opened home and met Android's "Select a Home app" question.
            c.startActivity(new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        });
    }

    private FirstHome() {}
}
