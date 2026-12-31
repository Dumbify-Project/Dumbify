package org.dumbify.torrents;

import static org.dumbify.look.Parts.text;

import android.os.Bundle;
import android.widget.LinearLayout;

import org.dumbify.look.GlassActivity;
import org.dumbify.look.Over;
import org.dumbify.look.Parts;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;

/** When it may fetch, how fast, and whether it goes on sharing. */
public final class SettingsActivity extends GlassActivity {
    private static final int[] SPEEDS = {0, 256, 1024, 5120}, NAMES = {R.string.no_limit, R.string.slow, R.string.medium, R.string.fast};

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        overrideActivityTransition(OVERRIDE_TRANSITION_CLOSE, org.dumbify.look.R.anim.page_over, org.dumbify.look.R.anim.page_back);
        title(R.string.settings);
        LinearLayout a = panel();
        flip(a, R.drawable.glyph_wifi, R.string.wifi_only, Engine.kept(this).getBoolean(Engine.WIFI, true), getString(R.string.wifi_on), getString(R.string.wifi_off), on -> set(Engine.WIFI, on));
        line(a);
        flip(a, R.drawable.glyph_share, R.string.keep_sharing, Engine.kept(this).getBoolean(Engine.SHARE, false), getString(R.string.share_on), getString(R.string.share_off), on -> set(Engine.SHARE, on));
        speed(R.drawable.glyph_download, R.string.down_limit, Engine.DOWN);
        speed(R.drawable.glyph_upload, R.string.up_limit, Engine.UP);
        LinearLayout b = panel();
        row(b, R.drawable.glyph_folder, R.string.where_title, getString(R.string.where), null);
        line(b);
        row(b, R.drawable.glyph_document, R.string.licenses, getString(R.string.made_with), arrow()).setOnClickListener(v -> licenses());
        page.addView(text(this, getString(R.string.be_fair), 14.5f, Parts.SOFT, 480), box(12, 18, 12));
        if (state == null) rise();
    }

    private void speed(int glyph, int name, String key) {
        int now = Engine.kept(this).getInt(key, 0), at = 0;
        for (int i = 0; i < SPEEDS.length; i++) if (SPEEDS[i] == now) at = i;
        choice(panel(), glyph, name, 0, NAMES, at, i -> { Engine.kept(this).edit().putInt(key, SPEEDS[i]).apply(); Engine.settings(this); });
    }

    private void set(String key, boolean on) { Engine.kept(this).edit().putBoolean(key, on).apply(); Engine.settings(this); }

    private void licenses() {
        try (InputStream in = getResources().openRawResource(R.raw.notice)) {
            LinearLayout l = new LinearLayout(this);
            l.addView(text(this, new String(in.readAllBytes(), StandardCharsets.UTF_8), 13, 0xD9FFFFFF, 450), box(20, 4, 20));
            Over.sheet(this, l);
        } catch (IOException e) {
            Over.alert(this, null, getString(R.string.made_with), null, List.of(new Over.Answer(getString(R.string.ok), false, null)));
        }
    }
}
