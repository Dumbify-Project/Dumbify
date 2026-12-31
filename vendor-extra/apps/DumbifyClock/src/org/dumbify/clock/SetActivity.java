package org.dumbify.clock;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.provider.AlarmClock;

import java.util.List;

/** Another app asks for an alarm or a timer. Nothing to see: it is set, and the clock opens to show it unless the app asked it not to. */
public final class SetActivity extends Activity {
    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        Intent i = getIntent();
        String label = i.getStringExtra(AlarmClock.EXTRA_MESSAGE);
        boolean timer = AlarmClock.ACTION_SET_TIMER.equals(i.getAction()), done = timer ? timer(i, label == null ? "" : label) : alarm(i, label == null ? "" : label);
        if (!done || !i.getBooleanExtra(AlarmClock.EXTRA_SKIP_UI, false)) startActivity(MainActivity.intent(this, timer ? 1 : 0));
        finish();
    }

    private boolean timer(Intent i, String label) {
        int s = i.getIntExtra(AlarmClock.EXTRA_LENGTH, 0);
        if (s < 1 || s > 86400) return false;
        Clock.of(this).start(s * 1000L, label);
        return true;
    }

    private boolean alarm(Intent i, String label) {
        int h = i.getIntExtra(AlarmClock.EXTRA_HOUR, -1), m = i.getIntExtra(AlarmClock.EXTRA_MINUTES, 0), days = 0;
        if (h < 0 || h > 23 || m < 0 || m > 59) return false;
        List<Integer> on = i.getIntegerArrayListExtra(AlarmClock.EXTRA_DAYS);
        if (on != null) for (int d : on) if (d >= 1 && d <= 7) days |= 1 << (d + 5) % 7;          // Android counts from Sunday, which is 1
        Clock.of(this).add(h, m, days, label);
        return true;
    }
}
