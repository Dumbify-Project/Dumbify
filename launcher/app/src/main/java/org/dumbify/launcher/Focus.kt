package org.dumbify.launcher

import android.app.AlarmManager
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** A quiet timer. With Do Not Disturb access it silences everything except alarms and starred callers. */
object Focus {
    val active get() = Store.focusEnd > System.currentTimeMillis()

    fun start(context: Context, minutes: Int) { Store.setFocus(System.currentTimeMillis() + minutes * 60_000L, minutes); quiet(context, true); schedule(context); FocusMusic.play(context, Store.focusMusic, false) }
    fun extend(context: Context, minutes: Int) { Store.setFocus(Store.focusEnd + minutes * 60_000L, Store.focusTotal + minutes); schedule(context) }

    fun end(context: Context) {
        Store.setFocus(0, 25)
        quiet(context, false)
        FocusMusic.stop(context)
        context.getSystemService(AlarmManager::class.java).cancel(pending(context))
    }

    fun canQuiet(context: Context) = context.getSystemService(NotificationManager::class.java).isNotificationPolicyAccessGranted

    fun isQuiet(context: Context) = context.getSystemService(NotificationManager::class.java).currentInterruptionFilter.let { it != NotificationManager.INTERRUPTION_FILTER_ALL && it != NotificationManager.INTERRUPTION_FILTER_UNKNOWN }

    /** Do Not Disturb: alarms and starred callers still get through. Turning it off also ends a focus session. */
    fun quiet(context: Context, on: Boolean) {
        val nm = context.getSystemService(NotificationManager::class.java)
        if (!nm.isNotificationPolicyAccessGranted) return
        if (on) nm.notificationPolicy = NotificationManager.Policy(
            // Music and videos the owner starts themself aren't interruptions. Without this, Android would mute those as well.
            NotificationManager.Policy.PRIORITY_CATEGORY_CALLS or NotificationManager.Policy.PRIORITY_CATEGORY_ALARMS or NotificationManager.Policy.PRIORITY_CATEGORY_MEDIA,
            NotificationManager.Policy.PRIORITY_SENDERS_STARRED, 0,
        )
        nm.setInterruptionFilter(if (on) NotificationManager.INTERRUPTION_FILTER_PRIORITY else NotificationManager.INTERRUPTION_FILTER_ALL)
    }

    /** On the minute, also while the phone sleeps. An ordinary alarm may come up to three quarters of the session late. */
    private fun schedule(context: Context) {
        val alarms = context.getSystemService(AlarmManager::class.java)
        if (alarms.canScheduleExactAlarms()) alarms.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, Store.focusEnd, pending(context))
        else alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, Store.focusEnd, pending(context))
    }

    private fun pending(context: Context) =
        PendingIntent.getBroadcast(context, 1, Intent(context, FocusEndReceiver::class.java), PendingIntent.FLAG_IMMUTABLE)
}

class FocusEndReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) { Store.init(context); if (!Focus.active) Focus.end(context) }
}
