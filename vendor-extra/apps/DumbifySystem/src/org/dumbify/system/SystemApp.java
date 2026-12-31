package org.dumbify.system;

import android.app.Application;
import android.provider.Settings;

/** Stays running, like the rest of the system's own interface, and looks after the status bar, panel and lock screen in Shade. */
public final class SystemApp extends Application {
    @Override public void onCreate() {
        super.onCreate();
        Privileged.rights(this);
        FirstHome.watch(this);
        Shade.apply(this);
        getContentResolver().registerContentObserver(Settings.Secure.getUriFor("user_setup_complete"), false, new android.database.ContentObserver(new android.os.Handler(getMainLooper())) {
            @Override public void onChange(boolean self) { Shade.apply(SystemApp.this); }
        });
    }
}
