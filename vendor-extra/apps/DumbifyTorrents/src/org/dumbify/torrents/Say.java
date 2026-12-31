package org.dumbify.torrents;

import android.content.Context;
import android.text.format.Formatter;

/** Sizes, speeds and how long it takes. */
final class Say {
    static String size(Context c, long b) { return Formatter.formatShortFileSize(c, b); }
    static String speed(Context c, long b) { return c.getString(R.string.a_second, size(c, b)); }

    static String left(Context c, long seconds) {
        if (seconds > 48 * 3600) return c.getString(R.string.long_time);
        long m = (seconds + 59) / 60;
        return seconds < 60 ? c.getString(R.string.under_minute) : m < 60 ? c.getString(R.string.minutes_left, m) : c.getString(R.string.hours_left, m / 60, m % 60);
    }

    /** One line about how it is going. */
    static String how(Context c, Engine.Item i) {
        String far = size(c, i.done()) + " / " + size(c, i.size());
        return switch (i.state()) {
            case LOOKING -> c.getString(R.string.looking);
            case CHOOSE -> c.getString(R.string.choose, size(c, i.size()));
            case CHECKING -> c.getString(R.string.checking);
            case FETCHING -> i.down() > 0 ? far + "  ·  " + speed(c, i.down()) + "  ·  " + left(c, (i.size() - i.done()) / Math.max(1, i.down())) : far + "  ·  " + c.getString(i.peers() == 0 ? R.string.nobody : R.string.starting);
            case WAITING -> c.getString(R.string.waiting) + (i.size() > 0 ? "  ·  " + far : "");
            case PAUSED -> c.getString(R.string.paused) + (i.size() > 0 ? "  ·  " + far : "");
            case MOVING -> c.getString(R.string.moving);
            case DONE -> size(c, i.size());
            case SHARING -> size(c, i.size()) + "  ·  " + c.getString(R.string.sharing_at, speed(c, i.up()));
            case FAILED -> c.getString(R.string.failed, i.trouble());
        };
    }

    private Say() {}
}
