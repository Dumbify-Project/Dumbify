package org.dumbify.files;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.os.Environment;

/** What other apps open when they say "show downloads". */
public final class DownloadsActivity extends Activity {
    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        startActivity(Environment.isExternalStorageManager()
                ? new Intent(this, FolderActivity.class).putExtra(FolderActivity.PATH, Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS).getPath())
                : new Intent(this, MainActivity.class));
        finish();
    }
}
