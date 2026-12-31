package org.dumbify.files;

import static org.dumbify.look.Parts.text;

import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.os.Environment;
import android.os.storage.StorageManager;
import android.os.storage.StorageVolume;
import android.provider.Settings;
import android.text.format.Formatter;
import android.view.View;
import android.widget.LinearLayout;

import org.dumbify.look.Accent;
import org.dumbify.look.GlassActivity;
import org.dumbify.look.Parts;

import java.io.File;

/** Where files are: the few folders people know, the storages themselves, and Trash. */
public final class MainActivity extends GlassActivity {
    private String shown = "";

    @Override protected void onStart() {
        super.onStart();
        StringBuilder now = new StringBuilder().append(Environment.isExternalStorageManager());
        for (StorageVolume v : getSystemService(StorageManager.class).getStorageVolumes()) now.append(v.getDirectory());
        if (now.toString().equals(shown)) return;                       // only when a card came, or the permission
        shown = now.toString();
        fill();
    }

    private void fill() {
        page.removeAllViews();
        title(R.string.files);
        if (!Environment.isExternalStorageManager()) {
            page.addView(text(this, getString(R.string.ask), 17, Parts.SOFT, 500), box(8, 14, 8));
            page.addView(Parts.pill(this, R.drawable.glyph_check, getString(R.string.allow), Accent.main(),
                    () -> startActivity(new Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.fromParts("package", getPackageName(), null)))), box(0, 18, 0));
            rise();
            return;
        }
        LinearLayout a = panel();
        known(a, R.drawable.glyph_download, R.string.downloads, Environment.DIRECTORY_DOWNLOADS);
        known(a, R.drawable.glyph_document, R.string.documents, Environment.DIRECTORY_DOCUMENTS);
        known(a, R.drawable.glyph_music, R.string.music, Environment.DIRECTORY_MUSIC);
        known(a, R.drawable.glyph_mic, R.string.recordings, Environment.DIRECTORY_RECORDINGS);
        LinearLayout b = panel();
        for (StorageVolume v : getSystemService(StorageManager.class).getStorageVolumes()) {
            File d = v.getDirectory();
            if (d == null) continue;
            if (b.getChildCount() > 0) line(b);
            boolean usb = !v.isPrimary() && String.valueOf(v.getDescription(this)).toLowerCase(java.util.Locale.ROOT).contains("usb");
            int name = v.isPrimary() ? R.string.phone : usb ? R.string.usb : R.string.card;
            row(b, v.isPrimary() ? R.drawable.glyph_phone_device : usb ? R.drawable.glyph_usb : R.drawable.glyph_sd_card, name,
                    getString(R.string.free, Formatter.formatShortFileSize(this, d.getUsableSpace()), Formatter.formatShortFileSize(this, d.getTotalSpace())), arrow()).setOnClickListener(x -> go(d, getString(name)));
        }
        LinearLayout c = panel();
        row(c, R.drawable.glyph_trash, R.string.trash, null, arrow()).setOnClickListener(v -> go(null, getString(R.string.trash)));
        rise();
    }

    private void known(LinearLayout in, int glyph, int name, String folder) {
        if (in.getChildCount() > 0) line(in);
        File f = Environment.getExternalStoragePublicDirectory(folder);
        View row = row(in, glyph, name, null, arrow());
        row.setOnClickListener(v -> {
            if (!f.isDirectory() && !f.mkdirs()) return;
            go(f, getString(name));
        });
    }

    /** @param to null for Trash */
    private void go(File to, String name) {
        startActivity(new Intent(this, FolderActivity.class).putExtra(FolderActivity.PATH, to == null ? null : to.getPath()).putExtra(FolderActivity.NAME, name));
        overrideActivityTransition(OVERRIDE_TRANSITION_OPEN, org.dumbify.look.R.anim.page_in, org.dumbify.look.R.anim.page_under);
    }
}
