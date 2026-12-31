package org.dumbify.system;

import android.app.StatusBarManager;
import android.app.role.RoleManager;
import android.bluetooth.BluetoothManager;
import android.content.Context;
import android.content.Intent;
import android.net.wifi.WifiManager;
import android.os.Handler;
import android.os.Process;
import android.os.SystemProperties;
import android.provider.Settings;

import java.util.function.Consumer;

/**
 * Everything only the system may do, and nothing else.
 *
 * Compiled into a build, this app is the system user and does these itself. Added to a finished LineageOS build it isn't, so it
 * asks the helper: vendor-extra/helper/dumbify-do.sh.
 */
@SuppressWarnings("deprecation")
final class Privileged {
    // Expanding, notification icons, system icons, clock, the chip for calls and timers: android.view.View.STATUS_BAR_DISABLE_*
    private static final int ANDROIDS_BAR = 0x00010000 | 0x00020000 | 0x00100000 | 0x00800000 | 0x04000000;
    private static final boolean SYSTEM = Process.myUid() == Process.SYSTEM_UID;

    static void home(Context c, String app, Consumer<Boolean> done) {
        if (SYSTEM) {
            c.getSystemService(RoleManager.class).addRoleHolderAsUser(RoleManager.ROLE_HOME, app, 0, Process.myUserHandle(), c.getMainExecutor(), done);
            return;
        }
        ask("home", true);
        wait(new Handler(c.getMainLooper()), 50, done);
    }

    /** Apps that came with the phone may do this themselves. Android gives its own bar back by itself if this app ever stops. */
    static void hideAndroidsBar(Context c, boolean hide) {
        c.getSystemService(StatusBarManager.class).disable(hide ? ANDROIDS_BAR : 0);
    }

    static void wifi(Context c, boolean on) {
        if (SYSTEM) c.getSystemService(WifiManager.class).setWifiEnabled(on); else ask("wifi", on);
    }

    static void bluetooth(Context c, boolean on) {
        android.bluetooth.BluetoothAdapter a = c.getSystemService(BluetoothManager.class).getAdapter();
        if (!SYSTEM) ask("bluetooth", on);
        else if (a != null && on) a.enable();
        else if (a != null) a.disable();
    }

    static void flight(Context c, boolean on) {
        if (!SYSTEM) { ask("flight", on); return; }
        Settings.Global.putInt(c.getContentResolver(), Settings.Global.AIRPLANE_MODE_ON, on ? 1 : 0);
        c.sendBroadcast(new Intent(Intent.ACTION_AIRPLANE_MODE_CHANGED).putExtra("state", on));
    }

    /** Needed once, to notice when an app goes full screen. */
    static void drawOverApps(Context c) {
        if (!SYSTEM && !Settings.canDrawOverlays(c)) ask("overlay", true);
    }

    /** What our own apps need and Android gives nobody by itself. Asked for once: what the owner takes away later stays away. */
    static void rights(Context c) {
        // Once as well: the owner may give this to another app later.
        if (Settings.Secure.getInt(c.getContentResolver(), "dumbify_assist_given", 0) == 0) {
            ask("assist", true);
            Settings.Secure.putInt(c.getContentResolver(), "dumbify_assist_given", 1);
        }
        if (Settings.Secure.getInt(c.getContentResolver(), "dumbify_rights_given", 0) == 1) return;
        ask("rights", true);
        Settings.Secure.putInt(c.getContentResolver(), "dumbify_rights_given", 1);
    }

    /** The owner's own sites have changed. The helper copies them to where the resolver's list is made. */
    static void lists() {
        SystemProperties.set("sys.dumbify.do.lists", Long.toString(System.nanoTime()));
    }

    private static void ask(String what, boolean on) { SystemProperties.set("sys.dumbify.do." + what, on ? "1" : "0"); }

    private static void wait(Handler h, int left, Consumer<Boolean> done) {
        if ("1".equals(SystemProperties.get("sys.dumbify.did.home", ""))) done.accept(true);
        else if (left == 0) done.accept(false);
        else h.postDelayed(() -> wait(h, left - 1, done), 100);
    }

    private Privileged() {}
}
