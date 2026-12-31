package org.dumbify.system;

import static org.dumbify.look.Parts.dp;
import static org.dumbify.look.Parts.text;

import android.app.NotificationManager;
import android.app.UiModeManager;
import android.app.admin.DevicePolicyManager;
import android.bluetooth.BluetoothManager;
import android.content.Intent;
import android.graphics.drawable.GradientDrawable;
import android.media.AudioManager;
import android.media.Ringtone;
import android.media.RingtoneManager;
import android.net.Uri;
import android.net.wifi.WifiManager;
import android.os.BatteryManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.provider.Settings;
import android.text.InputType;
import android.text.format.Formatter;
import android.transition.AutoTransition;
import android.transition.TransitionManager;
import android.view.Gravity;
import android.view.View;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.dumbify.look.Accent;
import org.dumbify.look.GlassActivity;
import org.dumbify.look.Parts;

import java.text.NumberFormat;
import java.util.List;

/**
 * Settings. Seven short pages with what people really change, and one door to all of Android's settings at the bottom.
 * Each page is its own copy of this activity, so Android's back gesture works as everywhere else.
 */
public final class MainActivity extends GlassActivity {
    private static final String PAGE = "page";
    private TextView ownText;
    private final TextView[] tones = new TextView[3];

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        overrideActivityTransition(OVERRIDE_TRANSITION_CLOSE, org.dumbify.look.R.anim.page_over, org.dumbify.look.R.anim.page_back);
        String which = getIntent().getStringExtra(PAGE);
        switch (which == null ? "" : which) {
            case "connections" -> connections();
            case "sound" -> sound();
            case "screen" -> screen();
            case "notifications" -> notifications();
            case "blocking" -> blocking();
            case "lock" -> lock();
            case "phone" -> phone();
            case "controls" -> { title(R.string.controls_try); TryPage.fill(this, page); LinearLayout t = panel(); tick(t, 0, R.string.wifi, true, v -> {}); line(t); radios(t, new int[] {R.string.words_s, R.string.words_m}, 0, v -> {}); }
            default -> home();
        }

        if (state == null) rise();
    }

    // ---- The pages

    private void home() {
        title(R.string.title);
        LinearLayout a = panel();
        door(a, R.drawable.glyph_wifi, R.string.connections, R.string.connections_text, "connections");
        line(a);
        door(a, R.drawable.glyph_volume, R.string.sound, R.string.sound_text, "sound");
        line(a);
        door(a, R.drawable.glyph_sun, R.string.screen, R.string.screen_text, "screen");
        LinearLayout b = panel();
        door(b, R.drawable.glyph_bell, R.string.notifications, R.string.notifications_text, "notifications");
        line(b);
        door(b, R.drawable.glyph_shield, R.string.blocking, R.string.blocking_text, "blocking");
        line(b);
        door(b, R.drawable.glyph_lock, R.string.lock, R.string.lock_text, "lock");
        LinearLayout c = panel();
        door(c, R.drawable.glyph_phone_device, R.string.phone, R.string.phone_text, "phone");
        line(c);
        link(c, R.drawable.glyph_settings, R.string.everything, getString(R.string.everything_text), new Intent(Settings.ACTION_SETTINGS));
    }

    private Parts.Tile[] tiles = {};
    private Runnable truth;
    private long touched;

    private Parts.Tile radio(int glyph, int name, java.util.function.BooleanSupplier now, java.util.function.Consumer<Boolean> set) {
        return new Parts.Tile(this, glyph, name, R.string.on, R.string.off, now.getAsBoolean(), on -> { touched = android.os.SystemClock.uptimeMillis(); set.accept(on); });
    }

    @Override protected void onResume() { super.onResume(); if (truth != null) page.post(truth); }
    @Override protected void onPause() { super.onPause(); page.removeCallbacks(truth); }

    private void connections() {
        title(R.string.connections);
        WifiManager w = getSystemService(WifiManager.class);
        BluetoothManager blue = getSystemService(BluetoothManager.class);
        java.util.function.BooleanSupplier[] is = {w::isWifiEnabled, () -> blue.getAdapter() != null && blue.getAdapter().isEnabled(), () -> Settings.Global.getInt(getContentResolver(), Settings.Global.AIRPLANE_MODE_ON, 0) == 1};
        tiles = new Parts.Tile[] {
            radio(R.drawable.glyph_wifi, R.string.wifi, is[0], on -> Privileged.wifi(this, on)),
            radio(R.drawable.glyph_bluetooth, R.string.bluetooth, is[1], on -> Privileged.bluetooth(this, on)),
            radio(R.drawable.glyph_plane, R.string.flight, is[2], on -> Privileged.flight(this, on)),
        };
        beside(12, tiles[0], tiles[1]);
        beside(12, tiles[2]);
        truth = () -> {
            // They take a moment to change, and can be changed elsewhere.
            if (android.os.SystemClock.uptimeMillis() - touched > 4000) for (int i = 0; i < is.length; i++) tiles[i].show(is[i].getAsBoolean());
            page.postDelayed(truth, 700);
        };
        LinearLayout a = panel();
        link(a, R.drawable.glyph_signal, R.string.wifi_choose, null, new Intent(Settings.ACTION_WIFI_SETTINGS));
        line(a);
        link(a, R.drawable.glyph_link, R.string.bluetooth_choose, null, new Intent(Settings.ACTION_BLUETOOTH_SETTINGS));
        line(a);
        link(a, R.drawable.glyph_data, R.string.mobile, null, new Intent(Settings.ACTION_NETWORK_OPERATOR_SETTINGS));
        line(a);
        link(a, R.drawable.glyph_globe, R.string.hotspot, null, new Intent("com.android.settings.TETHER_SETTINGS"));
        LinearLayout d = panel();
        choice(d, R.drawable.glyph_check_circle, R.string.check, R.string.check_text, new int[] {R.string.check_graphene, R.string.check_google, R.string.check_off},
                Switchboard.onlineCheck(getContentResolver()), i -> Switchboard.onlineCheck(getContentResolver(), i));
    }

    private void sound() {
        title(R.string.sound);
        beside(10, loud(R.drawable.glyph_bell, R.string.sound_ring, AudioManager.STREAM_RING), loud(R.drawable.glyph_music, R.string.sound_media, AudioManager.STREAM_MUSIC),
                loud(R.drawable.glyph_alarm, R.string.sound_alarm, AudioManager.STREAM_ALARM), loud(R.drawable.glyph_phone, R.string.sound_call, AudioManager.STREAM_VOICE_CALL));
        LinearLayout b = panel();
        flip(b, R.drawable.glyph_vibrate, R.string.vibrate_ring, Settings.System.getInt(getContentResolver(), "vibrate_when_ringing", 0) == 1, on -> Settings.System.putInt(getContentResolver(), "vibrate_when_ringing", on ? 1 : 0));
        line(b);
        tone(b, R.drawable.glyph_phone, R.string.tone_ring, RingtoneManager.TYPE_RINGTONE, 0);
        line(b);
        tone(b, R.drawable.glyph_bell, R.string.tone_note, RingtoneManager.TYPE_NOTIFICATION, 1);
        line(b);
        tone(b, R.drawable.glyph_alarm, R.string.tone_alarm, RingtoneManager.TYPE_ALARM, 2);
    }

    private void screen() {
        title(R.string.screen);
        android.content.ContentResolver r = getContentResolver();
        page.addView(new Parts.Slider(this, R.drawable.glyph_sun, getString(R.string.brightness), Settings.System.getInt(r, Settings.System.SCREEN_BRIGHTNESS, 120) / 255f, false, v -> Settings.System.putInt(r, Settings.System.SCREEN_BRIGHTNESS, Math.max(3, Math.round(v * 255)))), box(0, 14, 0));
        LinearLayout a = panel();
        flip(a, R.drawable.glyph_eye, R.string.auto_bright, Settings.System.getInt(r, Settings.System.SCREEN_BRIGHTNESS_MODE, 0) == 1, on -> Settings.System.putInt(r, Settings.System.SCREEN_BRIGHTNESS_MODE, on ? 1 : 0));
        LinearLayout b = panel();
        flip(b, R.drawable.glyph_moon, R.string.dark, (getResources().getConfiguration().uiMode & 48) == 32, on -> getSystemService(UiModeManager.class).setNightMode(on ? UiModeManager.MODE_NIGHT_YES : UiModeManager.MODE_NIGHT_NO));
        line(b);
        flip(b, R.drawable.glyph_warm, R.string.warm, Settings.Secure.getInt(r, "night_display_activated", 0) == 1, on -> Settings.Secure.putInt(r, "night_display_activated", on ? 1 : 0));
        line(b);
        flip(b, R.drawable.glyph_rotate, R.string.rotate, Settings.System.getInt(r, Settings.System.ACCELEROMETER_ROTATION, 0) == 1, on -> Settings.System.putInt(r, Settings.System.ACCELEROMETER_ROTATION, on ? 1 : 0));
        colour();
        LinearLayout c = panel();
        float[] sizes = {.9f, 1, 1.15f, 1.3f};
        choice(c, R.drawable.glyph_text, R.string.words, 0, new int[] {R.string.words_s, R.string.words_m, R.string.words_l, R.string.words_xl}, nearest(sizes, Settings.System.getFloat(r, Settings.System.FONT_SCALE, 1)),
                i -> page.postDelayed(() -> Settings.System.putFloat(r, Settings.System.FONT_SCALE, sizes[i]), 360));      // after the highlight has slid
        LinearLayout d = panel();
        float[] rests = {15000, 30000, 60000, 300000};
        choice(d, R.drawable.glyph_hourglass, R.string.rest, R.string.rest_text, new int[] {R.string.rest_15, R.string.rest_30, R.string.rest_60, R.string.rest_300}, nearest(rests, Settings.System.getInt(r, Settings.System.SCREEN_OFF_TIMEOUT, 60000)),
                i -> Settings.System.putInt(r, Settings.System.SCREEN_OFF_TIMEOUT, (int) rests[i]));
        section(R.string.look);
        LinearLayout e = panel();
        ours(e, R.drawable.glyph_lock, R.string.lock_screen_name, "dumbify_lock_screen", R.string.lock_on, () -> Shade.apply(this));
        line(e);
        ours(e, R.drawable.glyph_settings, R.string.shade, Shade.SETTING, R.string.shade_on, () -> Shade.apply(this));
    }

    /** Android builds its pages, this one included, again for another colour. So it hears of it once the owner is done choosing. */
    @Override protected void onStop() {
        super.onStop();
        Tint.android(this);
    }

    // Taken through Accent.preview, so each is as light as white words on it allow.
    private static final int[] COLOURS = {0xFF3F86C9, 0xFF5A6CD0, 0xFF8B62C9, 0xFFC2558A, 0xFFC7503F, 0xFFC27B2C, 0xFF7E8B35, 0xFF3E9464, 0xFF2C94A6, 0xFF687C88};
    private static final int[] NAMES = {R.string.blue, R.string.indigo, R.string.violet, R.string.rose, R.string.red, R.string.amber, R.string.olive, R.string.green, R.string.teal, R.string.grey};

    /** The owner's colour: ours, one of ten, or the wallpaper's. The whole page flows over to it. */
    private void colour() {
        LinearLayout a = panel();
        String now = Accent.chosen(this);
        int at = now.equals(Accent.DEFAULT) ? 0 : now.equals(Accent.WALLPAPER) ? 2 : 1;
        Swatch[] all = new Swatch[COLOURS.length];
        LinearLayout rows = new LinearLayout(this);
        rows.setOrientation(LinearLayout.VERTICAL);
        for (int r = 0; r < 2; r++) {
            LinearLayout row = new LinearLayout(this);
            for (int i = r * 5; i < r * 5 + 5; i++) {
                int k = i;
                Swatch s = all[i] = new Swatch(this, Accent.preview(COLOURS[i]), name(COLOURS[i]).equalsIgnoreCase(now));
                s.setContentDescription(getString(NAMES[i]));
                s.setOnClickListener(v -> { for (Swatch o : all) o.set(o == s); wear(name(COLOURS[k])); });
                Parts.press(s);
                row.addView(s, new LinearLayout.LayoutParams(0, dp(this, 56), 1));
            }
            rows.addView(row);
        }
        rows.setVisibility(at == 1 ? View.VISIBLE : View.GONE);
        choice(a, R.drawable.glyph_palette, R.string.accent, R.string.accent_text, new int[] {R.string.accent_default, R.string.accent_colour, R.string.accent_wallpaper}, at, i -> {
            Parts.unfold(page);
            rows.setVisibility(i == 1 ? View.VISIBLE : View.GONE);
            Swatch on = null;
            for (Swatch s : all) if (s.isSelected()) on = s;
            if (i == 1 && on == null) (on = all[0]).set(true);                  // something has to be the first
            wear(i == 0 ? Accent.DEFAULT : i == 2 ? Accent.WALLPAPER : name(COLOURS[java.util.Arrays.asList(all).indexOf(on)]));
        });
        LinearLayout.LayoutParams p = box(14, 0, 14);
        p.bottomMargin = dp(this, 14);
        a.addView(rows, p);
    }

    private static String name(int colour) { return String.format("#%06X", colour & 0xFFFFFF); }

    private void wear(String choice) {
        Settings.Secure.putString(getContentResolver(), Accent.SETTING, choice);
        Accent.flow(this, whole);
    }

    private void notifications() {
        title(R.string.notifications);
        NotificationManager n = getSystemService(NotificationManager.class);
        LinearLayout a = panel();
        flip(a, R.drawable.glyph_moon, R.string.quiet, n.getCurrentInterruptionFilter() > NotificationManager.INTERRUPTION_FILTER_ALL, getString(R.string.quiet_on), getString(R.string.quiet_off),
                on -> { if (n.isNotificationPolicyAccessGranted()) n.setInterruptionFilter(on ? NotificationManager.INTERRUPTION_FILTER_PRIORITY : NotificationManager.INTERRUPTION_FILTER_ALL); });
        LinearLayout b = panel();
        link(b, R.drawable.glyph_tray, R.string.digest, getString(R.string.digest_text), new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME));
        line(b);
        link(b, R.drawable.glyph_apps, R.string.each_app, getString(R.string.each_app_text), new Intent("android.settings.ALL_APPS_NOTIFICATION_SETTINGS"));
        LinearLayout c = panel();
        choice(c, R.drawable.glyph_lock, R.string.while_locked, R.string.while_locked_text, new int[] {R.string.who, R.string.nothing}, 1 - Settings.Secure.getInt(getContentResolver(), "dumbify_lock_names", 1),
                i -> Settings.Secure.putInt(getContentResolver(), "dumbify_lock_names", 1 - i));
    }

    private void blocking() {
        title(R.string.blocking);
        LinearLayout a = panel();
        list(a, R.drawable.glyph_shield, "ads", R.string.ads, R.string.ads_on, R.string.ads_off);
        line(a);
        list(a, R.drawable.glyph_people, "social", R.string.social, R.string.social_on, R.string.social_off);
        LinearLayout b = panel();
        own(b);
    }

    private void lock() {
        title(R.string.lock);
        LinearLayout a = panel();
        link(a, R.drawable.glyph_key, R.string.pin, getString(R.string.pin_text), new Intent(DevicePolicyManager.ACTION_SET_NEW_PASSWORD));
        if (getPackageManager().hasSystemFeature("android.hardware.fingerprint")) {
            line(a);
            link(a, R.drawable.glyph_person, R.string.finger, null, new Intent(Settings.ACTION_BIOMETRIC_ENROLL));
        }
        LinearLayout b = panel();
        flip(b, R.drawable.glyph_location, R.string.location, Settings.Secure.getInt(getContentResolver(), "location_mode", 0) != 0, getString(R.string.location_on), getString(R.string.location_off),
                on -> Settings.Secure.putInt(getContentResolver(), "location_mode", on ? 3 : 0));
        line(b);
        link(b, R.drawable.glyph_eye, R.string.may, getString(R.string.may_text), new Intent("android.settings.PRIVACY_SETTINGS"));
        section(R.string.root);
        LinearLayout c = panel();
        row(c, R.drawable.glyph_key, R.string.root_apps, getString(Switchboard.rootForApps() ? R.string.root_ready : R.string.root_missing), null);
        LinearLayout.LayoutParams q = box(20, 0, 20);
        q.bottomMargin = dp(this, 18);
        c.addView(text(this, getString(R.string.root_text), 14, Parts.SOFT, 450), q);
    }

    private void phone() {
        title(R.string.phone);
        LinearLayout a = panel();
        int level = getSystemService(BatteryManager.class).getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY);
        row(a, R.drawable.glyph_battery, R.string.battery, getString(R.string.percent, level), null);
        line(a);
        flip(a, R.drawable.glyph_battery_saver, R.string.saver, Settings.Global.getInt(getContentResolver(), "low_power", 0) == 1, on -> Settings.Global.putInt(getContentResolver(), "low_power", on ? 1 : 0));
        line(a);
        java.io.File data = Environment.getDataDirectory();
        link(a, R.drawable.glyph_storage, R.string.storage, getString(R.string.storage_text, Formatter.formatShortFileSize(this, data.getUsableSpace()), Formatter.formatShortFileSize(this, data.getTotalSpace())), new Intent(Settings.ACTION_INTERNAL_STORAGE_SETTINGS));
        LinearLayout b = panel();
        link(b, R.drawable.glyph_apps, R.string.apps, getString(R.string.apps_text), new Intent(Settings.ACTION_MANAGE_ALL_APPLICATIONS_SETTINGS));
        line(b);
        link(b, R.drawable.glyph_star, R.string.defaults, getString(R.string.defaults_text), new Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS));
        LinearLayout c = panel();
        link(c, R.drawable.glyph_calendar, R.string.date, null, new Intent(Settings.ACTION_DATE_SETTINGS));
        line(c);
        link(c, R.drawable.glyph_globe, R.string.language, null, new Intent(Settings.ACTION_LOCALE_SETTINGS));
        line(c);
        link(c, R.drawable.glyph_person, R.string.access, null, new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS));
        page.addView(text(this, getString(R.string.about, Switchboard.property("ro.dumbify.version"), Switchboard.property("ro.dumbify.lineage"),
                Build.VERSION.RELEASE, Build.VERSION.SECURITY_PATCH), 14, Parts.SOFT, 450), box(20, 26, 20));
    }

    // ---- What the pages are made of

    private static int nearest(float[] of, float to) {
        int best = 0;
        for (int i = 1; i < of.length; i++) if (Math.abs(of[i] - to) < Math.abs(of[best] - to)) best = i;
        return best;
    }

    private void go(Intent i) {
        try {
            startActivity(i);
        } catch (android.content.ActivityNotFoundException | SecurityException e) {
            startActivity(new Intent(Settings.ACTION_SETTINGS));       // this phone keeps it somewhere else
        }
    }

    /** To one of our own pages. */
    private void door(LinearLayout panel, int glyph, int name, int under, String to) {
        View row = row(panel, glyph, name, getString(under), arrow());
        row.setOnClickListener(v -> {
            startActivity(new Intent(this, MainActivity.class).putExtra(PAGE, to));
            overrideActivityTransition(OVERRIDE_TRANSITION_OPEN, org.dumbify.look.R.anim.page_in, org.dumbify.look.R.anim.page_under);
        });
    }

    /** To one of Android's pages. */
    private void link(LinearLayout panel, int glyph, int name, String under, Intent to) {
        row(panel, glyph, name, under, arrow()).setOnClickListener(v -> go(to));
    }

    private void list(LinearLayout panel, int glyph, String list, int name, int on, int off) {
        String count = NumberFormat.getInstance().format(Switchboard.size(list));
        flip(panel, glyph, name, Switchboard.blocking(list), getString(on, count), getString(off), to -> Switchboard.block(list, to));
    }

    /** One of our screens, or Android's own. */
    private void ours(LinearLayout panel, int glyph, int name, String setting, int on, Runnable changed) {
        flip(panel, glyph, name, Settings.Secure.getInt(getContentResolver(), setting, 1) == 1, getString(on), getString(R.string.androids), to -> {
            Settings.Secure.putInt(getContentResolver(), setting, to ? 1 : 0);
            changed.run();
        });
    }

    /** The launcher's slider, with its name below it. */
    private View loud(int glyph, int name, int stream) {
        AudioManager a = getSystemService(AudioManager.class);
        float top = a.getStreamMaxVolume(stream);
        int least = a.getStreamMinVolume(stream);
        LinearLayout both = new LinearLayout(this);
        both.setOrientation(LinearLayout.VERTICAL);
        both.setClipChildren(false);
        both.addView(new Parts.Slider(this, glyph, getString(name), a.getStreamVolume(stream) / top, true, v -> a.setStreamVolume(stream, Math.max(least, Math.round(v * top)), 0)), new LinearLayout.LayoutParams(-1, dp(this, 190)));
        TextView t = text(this, getString(name), 14, Parts.WHITE, 550);
        t.setGravity(Gravity.CENTER);
        t.setSingleLine();
        t.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        both.addView(t, box(0, 8, 0));
        return both;
    }

    private void tone(LinearLayout panel, int glyph, int name, int type, int slot) {
        View row = row(panel, glyph, name, called(type), arrow());
        tones[slot] = row.findViewById(android.R.id.summary);
        row.setOnClickListener(v -> startActivityForResult(new Intent(RingtoneManager.ACTION_RINGTONE_PICKER).putExtra(RingtoneManager.EXTRA_RINGTONE_TYPE, type)
                .putExtra(RingtoneManager.EXTRA_RINGTONE_EXISTING_URI, RingtoneManager.getActualDefaultRingtoneUri(this, type)).putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_DEFAULT, false), type));
    }

    private String called(int type) {
        Uri u = RingtoneManager.getActualDefaultRingtoneUri(this, type);
        Ringtone r = u == null ? null : RingtoneManager.getRingtone(this, u);
        return r == null ? getString(R.string.silent) : r.getTitle(this);
    }

    @Override protected void onActivityResult(int type, int result, Intent data) {
        if (result != RESULT_OK || data == null) return;
        RingtoneManager.setActualDefaultRingtoneUri(this, type, data.getParcelableExtra(RingtoneManager.EXTRA_RINGTONE_PICKED_URI, Uri.class));
        Parts.say(tones[type == RingtoneManager.TYPE_RINGTONE ? 0 : type == RingtoneManager.TYPE_NOTIFICATION ? 1 : 2], called(type));
    }

    private void own(LinearLayout panel) {
        List<String> blocked = Switchboard.own(getContentResolver(), "blocked"), allowed = Switchboard.own(getContentResolver(), "allowed");
        LinearLayout row = row(panel, R.drawable.glyph_edit, R.string.own, summary(blocked, allowed), arrow());
        ownText = row.findViewById(android.R.id.summary);
        View arrow = row.getChildAt(row.getChildCount() - 1);
        LinearLayout editor = new LinearLayout(this);
        editor.setOrientation(LinearLayout.VERTICAL);
        editor.setVisibility(View.GONE);
        EditText block = field(R.string.block_hint, blocked), allow = field(R.string.allow_hint, allowed);
        editor.addView(block, box(16, 0, 16));
        editor.addView(allow, box(16, 10, 16));
        TextView save = text(this, getString(R.string.save), 16, Parts.WHITE, 600);
        save.setGravity(Gravity.CENTER);
        save.setMinHeight(dp(this, 48));
        GradientDrawable fill = Parts.round(this, Accent.main(), 24);
        save.setBackground(fill);
        Accent.wear(save, () -> fill.setColor(Accent.main()));
        Parts.press(save);
        LinearLayout.LayoutParams p = box(16, 12, 16);
        p.bottomMargin = dp(this, 16);
        editor.addView(save, p);
        panel.addView(editor);
        row.setOnClickListener(v -> {
            TransitionManager.beginDelayedTransition(page, new AutoTransition().setOrdering(AutoTransition.ORDERING_TOGETHER).setDuration(300).setInterpolator(Parts.EASE));
            boolean open = editor.getVisibility() == View.GONE;
            editor.setVisibility(open ? View.VISIBLE : View.GONE);
            arrow.animate().rotation(open ? 90 : 0).setDuration(300).setInterpolator(Parts.EASE);
        });
        save.setOnClickListener(v -> {
            List<String> b = Switchboard.domains(block.getText().toString()), a = Switchboard.domains(allow.getText().toString());
            Switchboard.own(getContentResolver(), b, a);
            block.setText(String.join("\n", b));
            allow.setText(String.join("\n", a));
            Parts.say(ownText, summary(b, a));
            Parts.say(save, getString(R.string.saved));
            save.postDelayed(() -> Parts.say(save, getString(R.string.save)), 1600);
        });
    }

    private String summary(List<String> blocked, List<String> allowed) {
        return blocked.isEmpty() && allowed.isEmpty() ? getString(R.string.own_none) : getString(R.string.own_some, blocked.size(), allowed.size());
    }

    private EditText field(int hint, List<String> lines) {
        return Parts.field(this, hint, String.join("\n", lines), InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE | InputType.TYPE_TEXT_VARIATION_URI);
    }
}
