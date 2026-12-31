package org.dumbify.system;

import android.content.ContentResolver;
import android.os.SystemProperties;
import android.provider.Settings;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileReader;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Everything the screen can change. Nothing in here draws. */
final class Switchboard {
    private static final File LISTS = new File("/product/etc/dumbify/blocklists");

    /** Who answers "am I online?". The first is the build's own default, so choosing it clears the setting. */
    static final int GRAPHENE = 0, GOOGLE = 1, OFF = 2;

    static boolean blocking(String list) {
        return SystemProperties.getBoolean("persist.dumbify.block." + list, false);
    }

    /** init notices the change and rebuilds the blocked list: hosts/dumbify-hosts.rc. */
    static void block(String list, boolean on) {
        SystemProperties.set("persist.dumbify.block." + list, on ? "1" : "0");
    }

    static int size(String list) {
        int n = 0;
        try (BufferedReader in = new BufferedReader(new FileReader(new File(LISTS, list + ".txt")))) {
            for (String line; (line = in.readLine()) != null; ) if (!line.isEmpty() && line.charAt(0) != '#') n++;
        } catch (IOException e) {
            return 0;
        }
        return n;
    }

    /** The owner's own sites, kept as an ordinary setting. */
    static List<String> own(ContentResolver r, String name) {
        String s = Settings.Secure.getString(r, "dumbify_" + name);
        return s == null ? new ArrayList<>() : domains(s);
    }

    static void own(ContentResolver r, List<String> blocked, List<String> allowed) {
        Settings.Secure.putString(r, "dumbify_blocked", String.join(",", blocked));
        Settings.Secure.putString(r, "dumbify_allowed", String.join(",", allowed));
        Privileged.lists();
    }

    /** Takes what people really paste: addresses with https://, paths, spaces, capitals. */
    static List<String> domains(String text) {
        List<String> found = new ArrayList<>();
        for (String word : text.toLowerCase(Locale.ROOT).split("[\\s,;]+")) {
            String d = word.replaceFirst("^[a-z]+://", "").replaceFirst("[/:?#].*$", "").replaceFirst("\\.$", "");
            if (d.matches("[a-z0-9_-]+(\\.[a-z0-9_-]+)+") && !found.contains(d)) found.add(d);
        }
        return found;
    }

    static int onlineCheck(ContentResolver r) {
        if (Settings.Global.getInt(r, "captive_portal_mode", 1) == 0) return OFF;
        String url = Settings.Global.getString(r, "captive_portal_http_url");
        return url != null && url.contains("gstatic.com") ? GOOGLE : GRAPHENE;
    }

    static void onlineCheck(ContentResolver r, int who) {
        Settings.Global.putString(r, "captive_portal_mode", who == OFF ? "0" : null);
        Settings.Global.putString(r, "captive_portal_http_url", who == GOOGLE ? "http://connectivitycheck.gstatic.com/generate_204" : null);
        Settings.Global.putString(r, "captive_portal_https_url", who == GOOGLE ? "https://www.google.com/generate_204" : null);
    }

    /** Magisk puts su on the path. LineageOS's own /system/xbin/su refuses apps, so it doesn't count. */
    static boolean rootForApps() {
        for (String dir : new String[] {"/debug_ramdisk", "/sbin", "/system/bin", "/product/bin"}) {
            if (new File(dir, "su").exists()) return true;
        }
        return false;
    }

    static String property(String name) {
        return SystemProperties.get(name, "");
    }

    private Switchboard() {}
}
