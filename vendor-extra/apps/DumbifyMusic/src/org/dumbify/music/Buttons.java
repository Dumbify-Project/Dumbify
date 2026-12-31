package org.dumbify.music;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.view.KeyEvent;

/** The button on a pair of headphones, long after the music was last on: it goes on where it was. */
public final class Buttons extends BroadcastReceiver {
    @Override public void onReceive(Context c, Intent i) {
        KeyEvent k = Intent.ACTION_MEDIA_BUTTON.equals(i.getAction()) ? i.getParcelableExtra(Intent.EXTRA_KEY_EVENT, KeyEvent.class) : null;
        if (k == null || k.getAction() != KeyEvent.ACTION_DOWN || k.getRepeatCount() > 0) return;
        if (k.getKeyCode() != KeyEvent.KEYCODE_MEDIA_PLAY && k.getKeyCode() != KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE && k.getKeyCode() != KeyEvent.KEYCODE_HEADSETHOOK) return;
        try {
            c.startForegroundService(new Intent(c, Player.class).setAction(Player.TOGGLE));
        } catch (IllegalStateException e) {
            android.util.Log.w("DumbifyMusic", "not allowed to start now", e);
        }
    }
}
