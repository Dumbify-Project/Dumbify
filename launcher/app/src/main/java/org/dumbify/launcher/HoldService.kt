package org.dumbify.launcher

import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.RingtoneManager
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.Handler
import android.os.Looper
import android.os.Parcelable
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.time.LocalDateTime
import java.time.ZoneId

data class Held(val key: String, val pkg: String, val title: String, val text: String, val at: Long, val open: PendingIntent?)

/**
 * Holds notifications with Android's own snooze, so nothing is lost: the system brings each one
 * back at the delivery time even if the launcher is gone.
 */
class HoldService : NotificationListenerService() {
    private val main = Handler(Looper.getMainLooper())

    override fun onListenerConnected() { Store.init(this); live = this; hush(); refresh() }
    override fun onListenerDisconnected() { live = null; held = emptyList(); waiting = emptyList() }
    override fun onNotificationRankingUpdate(map: RankingMap?) = refreshSoon()
    override fun onNotificationRemoved(sbn: StatusBarNotification?) { sbn?.let { alerted -= it.key }; refreshSoon() }

    /**
     * Android normally sounds an alert before a listener can react, so a held notification would still
     * buzz. Instead, ask Android to leave notification sounds to us, and play them only for what gets
     * through. Calls and alarms make their own sound and aren't affected.
     *
     * Android then mutes everything meant as a notification sound, even the preview in Settings, so this is only for phones where
     * [Assistant] can't do it properly.
     */
    fun hush() = requestListenerHints(if (!Assistant.live && (Store.holding || Store.filter)) HINT_HOST_DISABLE_NOTIFICATION_EFFECTS else 0)

    override fun onNotificationPosted(sbn: StatusBarNotification, ranking: RankingMap) {
        Store.init(this)
        if (turnsAway(this, sbn)) {
            cancelNotification(sbn.key)
            if (!sbn.notification.isSummary()) Store.countDropped()
            return
        }
        val due = Store.dueAt(sbn.key)
        if (due != 0L) {
            Store.setDue(sbn.key, 0)
            if (System.currentTimeMillis() >= due - 5_000) { alert(sbn, ranking); return refreshSoon() }
        }
        if (Store.holding && !rightAway(this, sbn)) {
            val at = nextDelivery(LocalDateTime.now(), Store.times).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
            Store.setDue(sbn.key, at)
            snoozeNotification(sbn.key, at - System.currentTimeMillis())
        } else alert(sbn, ranking)
        refreshSoon()
    }

    private val sounds = java.util.concurrent.Executors.newSingleThreadExecutor()
    private var lastAlert = 0L
    private val alerted = HashSet<String>()

    /** Plays what Android would have: the channel's own sound and vibration, within the ringer mode and Do Not Disturb. */
    private fun alert(sbn: StatusBarNotification, map: RankingMap) {
        if (Assistant.live || !(Store.holding || Store.filter) || sbn.packageName == packageName || sbn.notification.isSummary()) return
        val rank = Ranking()
        if (!map.getRanking(sbn.key, rank) || rank.importance < NotificationManager.IMPORTANCE_DEFAULT || !rank.matchesInterruptionFilter()) return
        val again = !alerted.add(sbn.key)
        if (again && sbn.notification.flags and Notification.FLAG_ONLY_ALERT_ONCE != 0) return
        if (System.currentTimeMillis() - lastAlert < 1500) return
        lastAlert = System.currentTimeMillis()
        val mode = getSystemService(AudioManager::class.java).ringerMode
        val channel = rank.channel
        if (mode == AudioManager.RINGER_MODE_NORMAL) channel?.sound?.let { uri ->
            // Not on the main thread: the media service may take its time, and everything here would wait with it.
            sounds.execute { runCatching { RingtoneManager.getRingtone(this, uri)?.apply { audioAttributes = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_NOTIFICATION).build() }?.play() } }
        }
        if (mode != AudioManager.RINGER_MODE_SILENT && (channel?.shouldVibrate() == true || mode == AudioManager.RINGER_MODE_VIBRATE)) {
            getSystemService(Vibrator::class.java).vibrate(
                VibrationEffect.createWaveform(channel?.vibrationPattern?.takeIf { it.isNotEmpty() && it.sum() > 0 } ?: longArrayOf(0, 180, 120, 180), -1),
                VibrationAttributes.createForUsage(VibrationAttributes.USAGE_NOTIFICATION),
            )
        }
    }


    private val again = Runnable { refresh() }
    /** Once for a whole burst, and after a held one has gone. */
    private fun refreshSoon() { main.removeCallbacks(again); main.postDelayed(again, 250) }

    private fun refresh() {
        waiting = runCatching { Notice.all(this) }.getOrDefault(emptyList())
        held = runCatching { snoozedNotifications.orEmpty() }.getOrDefault(emptyArray())
            .filter { !it.notification.isSummary() }
            .sortedByDescending { it.postTime }
            .map { Held(it.key, it.packageName, it.notification.title(), it.notification.body(), it.postTime, it.notification.contentIntent) }
    }

    companion object {
        var live by mutableStateOf<HoldService?>(null); private set
        var held by mutableStateOf<List<Held>>(emptyList()); private set
        /** What is on show, for the Controls page. */
        var waiting by mutableStateOf<List<Notice>>(emptyList()); private set
        private fun rightAway(context: Context, sbn: StatusBarNotification): Boolean {
            val n = sbn.notification
            // Holding a group summary holds everything in the group, favourites included, so never do that.
            // Android takes a summary away by itself once its last notification is held.
            return sbn.packageName == context.packageName || n.isSummary() || sbn.packageName in Store.instant || !sbn.isClearable ||
                // Android's own missed call notice carries no category, so anything from the phone app counts.
                n.category in ALWAYS || Rules.kind(context, sbn.packageName) == Kind.Phone || (n.isMessage() && People.isFavourite(context, n.sender()))
        }

        /** The owner doesn't want to hear from this app at all. */
        fun turnsAway(context: Context, sbn: StatusBarNotification) = Store.filter && sbn.isClearable && sbn.packageName != context.packageName && sbn.notification.category !in ALWAYS &&
            !mayNotify(Rules.kind(context, sbn.packageName), Store.notify[sbn.packageName])

        /** It will wait for the next delivery, unless this is that delivery. */
        fun wouldHold(context: Context, sbn: StatusBarNotification): Boolean {
            val due = Store.dueAt(sbn.key)
            return Store.holding && !rightAway(context, sbn) && (due == 0L || System.currentTimeMillis() < due - 5_000)
        }

        private val ALWAYS = setOf(
            Notification.CATEGORY_CALL, Notification.CATEGORY_MISSED_CALL, Notification.CATEGORY_ALARM,
            Notification.CATEGORY_NAVIGATION, Notification.CATEGORY_TRANSPORT, Notification.CATEGORY_SYSTEM,
        )
    }
}

private fun Notification.isSummary() = flags and Notification.FLAG_GROUP_SUMMARY != 0

/** Who wrote the newest message. Falls back to the title for apps that don't say. */
private fun Notification.sender(): String {
    val messages = extras.getParcelableArray(Notification.EXTRA_MESSAGES, Parcelable::class.java)
    return Notification.MessagingStyle.Message.getMessagesFromBundleArray(messages).lastOrNull()?.senderPerson?.name?.toString() ?: title()
}

private fun Notification.isMessage() = category == Notification.CATEGORY_MESSAGE || extras.getString(Notification.EXTRA_TEMPLATE)?.endsWith("MessagingStyle") == true
private fun Notification.title() = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
private fun Notification.body() = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString().orEmpty()
