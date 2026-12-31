package org.dumbify.system;

import android.content.Context;
import android.os.Looper;
import android.system.Os;

/** Emulator only. Runs the real Privileged.home as the system user, from a root shell:  TryHomeRole PACKAGE */
public final class TryHomeRole {
    @SuppressWarnings("deprecation")
    public static void main(String[] args) throws Exception {
        Os.setgid(1000);                                // the system user, as the real app is
        Os.setuid(1000);
        Looper.prepareMainLooper();
        Class<?> thread = Class.forName("android.app.ActivityThread");
        Context c = (Context) thread.getMethod("getSystemContext").invoke(thread.getMethod("systemMain").invoke(null));
        Privileged.home(c, args[0], ok -> { System.out.println(ok && Os.getuid() == 1000 ? "given" : "refused"); System.exit(ok ? 0 : 1); });
        Looper.loop();
    }
}
