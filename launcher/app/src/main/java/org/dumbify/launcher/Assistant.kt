package org.dumbify.launcher

import android.app.NotificationManager
import android.os.Bundle
import android.service.notification.Adjustment
import android.service.notification.NotificationAssistantService
import android.service.notification.StatusBarNotification

/**
 * In Dumbify OS, Android asks this about each notification before it makes a sound. What will be held or turned away is marked quiet
 * then, so Android plays the sound of everything else itself, as it should. [HoldService] does the holding a moment later.
 *
 * On other phones nobody may be asked this but the maker's own app. There HoldService has to silence all notifications and play the
 * sounds itself.
 */
class Assistant : NotificationAssistantService() {
    override fun onListenerConnected() { live = true; HoldService.live?.hush() }
    override fun onListenerDisconnected() { live = false; HoldService.live?.hush() }

    override fun onNotificationEnqueued(sbn: StatusBarNotification): Adjustment? {
        Store.init(this)
        val quiet = runCatching { HoldService.turnsAway(this, sbn) || HoldService.wouldHold(this, sbn) }.getOrDefault(false)
        if (!quiet) return null
        return Adjustment(sbn.packageName, sbn.key, Bundle().apply { putInt(Adjustment.KEY_IMPORTANCE, NotificationManager.IMPORTANCE_LOW) }, "held by Dumbify", sbn.user)
    }

    override fun onNotificationSnoozedUntilContext(sbn: StatusBarNotification, criterion: String) {}

    companion object { @Volatile var live = false; private set }
}
