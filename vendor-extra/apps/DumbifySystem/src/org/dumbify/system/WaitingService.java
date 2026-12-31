package org.dumbify.system;

import android.app.Notification;
import android.app.NotificationManager;
import android.service.notification.NotificationListenerService;
import android.service.notification.StatusBarNotification;

import java.util.ArrayList;
import java.util.List;

/** Knows what is waiting, for the lock screen, the panel and the banners. What the launcher holds for the digest isn't listed. */
public final class WaitingService extends NotificationListenerService {
    private static WaitingService self;
    private final java.util.Map<String, String> seen = new java.util.HashMap<>();

    /** Worth the owner's attention. */
    static List<StatusBarNotification> now() { return some(true); }

    /** The rest: things an app itself marked as unimportant. */
    static List<StatusBarNotification> hushed() { return some(false); }

    private static List<StatusBarNotification> some(boolean loud) {
        List<StatusBarNotification> found = new ArrayList<>();
        if (self == null) return found;
        Ranking rank = new Ranking();
        try {
            for (StatusBarNotification n : self.getActiveNotifications()) {
                boolean group = (n.getNotification().flags & Notification.FLAG_GROUP_SUMMARY) != 0;
                if (group || !self.getCurrentRanking().getRanking(n.getKey(), rank) || rank.isSuspended() || rank.getImportance() <= NotificationManager.IMPORTANCE_MIN) continue;
                boolean playing = Notification.CATEGORY_TRANSPORT.equals(n.getNotification().category);
                if (loud == (rank.getImportance() >= NotificationManager.IMPORTANCE_DEFAULT || playing)) found.add(n);
            }
        } catch (RuntimeException e) {                  // the listener is being unbound
            return found;
        }
        return found;
    }

    static boolean anythingRinging() {
        for (StatusBarNotification n : now()) if (ringing(n)) return true;
        return false;
    }

    /** On a call, or one is ringing. Android's audio mode can say "in call" long after hanging up, so this asks the call's notification. */
    static boolean calling() {
        if (self == null) return false;
        try {
            for (StatusBarNotification n : self.getActiveNotifications()) if (n.isOngoing() && Notification.CATEGORY_CALL.equals(n.getNotification().category)) return true;
        } catch (RuntimeException e) {
            return false;
        }
        return false;
    }

    static int held() {
        if (self == null) return 0;
        try {
            int n = 0;
            for (StatusBarNotification s : self.getSnoozedNotifications()) if ((s.getNotification().flags & Notification.FLAG_GROUP_SUMMARY) == 0) n++;
            return n;
        } catch (RuntimeException e) {
            return 0;
        }
    }

    /** A ringing call or alarm. Android opens these by itself only while the phone is locked, so otherwise the banner is all there is. */
    static boolean ringing(StatusBarNotification n) {
        return n.getNotification().fullScreenIntent != null;
    }

    /** Still there, and important enough for a banner. */
    static boolean interrupts(StatusBarNotification n) {
        if (self == null) return false;
        Notification it = n.getNotification();
        if ((it.flags & Notification.FLAG_GROUP_SUMMARY) != 0) return false;
        Ranking rank = new Ranking();
        try {
            for (StatusBarNotification a : self.getActiveNotifications(new String[] {n.getKey()}))
                return self.getCurrentRanking().getRanking(a.getKey(), rank) && rank.getImportance() >= NotificationManager.IMPORTANCE_HIGH && rank.matchesInterruptionFilter();
        } catch (RuntimeException e) {
            return false;
        }
        return false;
    }

    static void dismiss(StatusBarNotification n) {
        if (self != null) self.cancelNotification(n.getKey());
    }

    private static void changed() {
        Shade.changed();
    }

    /**
     * Says something it didn't say before. Android's Messages puts up every unread conversation again each time one text comes in.
     * Without this the banner would show an old one, and an answer would go to the wrong person.
     */
    private boolean news(StatusBarNotification n) {
        android.os.Bundle x = n.getNotification().extras;
        Notification.MessagingStyle.Message m = last(n);
        String last = m == null ? "" : m.getTimestamp() + "|" + m.getText();
        String says = x.getCharSequence(Notification.EXTRA_TITLE) + "|" + x.getCharSequence(Notification.EXTRA_TEXT) + "|" + n.getNotification().when + "|" + last;
        return !says.equals(seen.put(n.getKey(), says));
    }

    private static Notification.MessagingStyle.Message last(StatusBarNotification n) {
        android.os.Parcelable[] all = n.getNotification().extras.getParcelableArray(Notification.EXTRA_MESSAGES, android.os.Parcelable.class);
        Notification.MessagingStyle.Message last = null;
        if (all != null && all.length > 0) for (Notification.MessagingStyle.Message m : Notification.MessagingStyle.Message.getMessagesFromBundleArray(all)) last = m;
        return last;
    }

    /** When its newest message was written, or what it is about happened. */
    static long said(StatusBarNotification n) {
        Notification.MessagingStyle.Message m = last(n);
        return m != null ? m.getTimestamp() : n.getNotification().when > 0 ? n.getNotification().when : n.getPostTime();
    }

    @Override public void onListenerConnected() {
        self = this;
        try {
            for (StatusBarNotification n : getActiveNotifications()) news(n);       // these were here before us
        } catch (RuntimeException e) {
            seen.clear();
        }
        changed();
    }
    @Override public void onListenerDisconnected() { self = null; }
    @Override public void onNotificationRemoved(StatusBarNotification n) {
        seen.remove(n.getKey());
        changed();
        Shade.gone(n);
    }
    @Override public void onNotificationPosted(StatusBarNotification n) {
        changed();
        if (!ringing(n)) Shade.answered(n);
        boolean fresh = news(n);
        if (fresh && (n.getNotification().flags & Notification.FLAG_ONLY_ALERT_ONCE) == 0 || ringing(n)) Shade.posted(n);
    }
}
