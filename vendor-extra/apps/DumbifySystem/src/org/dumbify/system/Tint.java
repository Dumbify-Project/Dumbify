package org.dumbify.system;

import android.content.Context;
import android.provider.Settings;

import org.dumbify.look.Accent;
import org.json.JSONException;
import org.json.JSONObject;

/** Hands the owner's colour to Android, for its own pages and for other apps that follow it. */
final class Tint {
    private static final String KEY = "theme_customization_overlay_packages", OF = "android.theme.customization.";

    /** What Android starts out with here: vendor-extra/overlay/DumbifySettingsDefaultsOverlay. */
    private static final String FIRST = "63A3AD";

    static void android(Context c) {
        boolean ours = Accent.chosen(c).equals(Accent.DEFAULT);
        String now = Settings.Secure.getString(c.getContentResolver(), KEY), hex = ours ? FIRST : String.format("%06X", Accent.main() & 0xFFFFFF);
        try {
            JSONObject o = new JSONObject(now == null || now.isEmpty() ? "{}" : now);
            if (hex.equals(o.optString(OF + "system_palette")) || now == null && ours) return;
            o.put(OF + "system_palette", hex).put(OF + "accent_color", hex).put(OF + "color_source", "preset");
            Settings.Secure.putString(c.getContentResolver(), KEY, o.toString());
        } catch (JSONException e) {
            android.util.Log.w("Dumbify", "can't read Android's colours", e);
        }
    }

    private Tint() {}
}
