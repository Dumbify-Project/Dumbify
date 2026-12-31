package org.dumbify.store;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInstaller;

/** Android says how an install or a removal went. */
public final class DoneReceiver extends BroadcastReceiver {
    @Override public void onReceive(Context c, Intent i) {
        String id = i.getStringExtra("id");
        if (id != null) GetService.done(c, id, i.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE), i.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE));
    }
}
