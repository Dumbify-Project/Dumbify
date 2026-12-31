package org.dumbify.system;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.net.Uri;
import android.os.Binder;
import android.os.Bundle;
import android.provider.Settings;

import org.dumbify.look.Accent;

/**
 * The few things the launcher asks the system for: its Controls page flips radios, and its glass slider is for every app.
 * Only the launcher that came with the phone is let in. Android itself says who is asking, so another app can't pretend to be it.
 */
public final class Door extends ContentProvider {
    private static final String LAUNCHER = "org.dumbify.launcher";

    @Override public boolean onCreate() { return true; }

    @Override public Bundle call(String what, String value, Bundle more) {
        Context c = getContext();
        if (!LAUNCHER.equals(getCallingPackage()) || !cameWithThePhone(c)) throw new SecurityException("not for " + getCallingPackage());
        long who = Binder.clearCallingIdentity();
        try {
            boolean on = "1".equals(value), known = on || "0".equals(value);
            switch (what) {
                case "wifi" -> { if (known) Privileged.wifi(c, on); }
                case "bluetooth" -> { if (known) Privileged.bluetooth(c, on); }
                case "flight" -> { if (known) Privileged.flight(c, on); }
                case "glass" -> {
                    float f = Float.parseFloat(value);
                    known = f >= 0 && f <= 1;
                    if (known) Settings.Secure.putFloat(c.getContentResolver(), Accent.GLASS, f);
                }
                case "wall" -> {
                    known = value != null && (value.isEmpty() || org.dumbify.moving.Moving.find(value) != null);
                    if (known) Settings.Secure.putString(c.getContentResolver(), "dumbify_wall", value);
                }
                default -> known = false;
            }
            Bundle b = new Bundle();
            b.putBoolean("done", known);
            return b;
        } catch (NumberFormatException e) {
            return Bundle.EMPTY;
        } finally {
            Binder.restoreCallingIdentity(who);
        }
    }

    private static boolean cameWithThePhone(Context c) {
        try {
            return (c.getPackageManager().getApplicationInfo(LAUNCHER, 0).flags & ApplicationInfo.FLAG_SYSTEM) != 0;
        } catch (PackageManager.NameNotFoundException e) {
            return false;
        }
    }

    @Override public Cursor query(Uri u, String[] what, String where, String[] with, String order) { return null; }
    @Override public String getType(Uri u) { return null; }
    @Override public Uri insert(Uri u, ContentValues v) { return null; }
    @Override public int update(Uri u, ContentValues v, String where, String[] with) { return 0; }
    @Override public int delete(Uri u, String where, String[] with) { return 0; }
}
