package org.dumbify.clock;

import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** Where Android wakes the clock: something is due, the phone started, the time changed, or a button in a notification was pressed. */
public final class Wake extends BroadcastReceiver {
    static final String DUE = "due", PAUSE = "pause", CANCEL = "cancel", WATCH_PAUSE = "watch_pause", WATCH_RESET = "watch_reset",
            UNSNOOZE = "unsnooze", STOP = "stop", LATER = "later";

    static PendingIntent ask(Context c, String what, int id) {
        return PendingIntent.getBroadcast(c, id, new Intent(what, null, c, Wake.class).putExtra("id", id).addFlags(Intent.FLAG_RECEIVER_FOREGROUND),
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
    }

    @Override public void onReceive(Context c, Intent i) {
        Clock clock = Clock.of(c);
        int id = i.getIntExtra("id", 0);
        Clock.Timer t = clock.timer(id);
        Clock.Alarm a = clock.alarm(id);
        switch (String.valueOf(i.getAction())) {
            case PAUSE -> { if (t != null) clock.pause(t); }
            case CANCEL -> { if (t != null) clock.remove(t); }
            case WATCH_PAUSE -> clock.watchPause();
            case WATCH_RESET -> clock.watchReset();
            case UNSNOOZE -> { if (a != null) { a.snooze = 0; clock.changed(); } }
            case STOP -> Ring.stop(c, id);
            case LATER -> Ring.later(c, id);
            case Intent.ACTION_TIME_CHANGED, Intent.ACTION_TIMEZONE_CHANGED -> clock.moved();
            default -> clock.look();
        }
    }
}
