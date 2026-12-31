package org.dumbify.launcher

import android.content.ComponentName
import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.provider.Telephony
import android.telecom.TelecomManager

enum class Kind(val label: String) { Phone("Phone"), Messages("Messages"), Utility("Utilities"), Other("Everything else") }

/** Decides what is a distraction and what may notify. Pure text matching, so it can be tested. */
class Rules(text: String) {
    private val packages = HashSet<String>()
    private val words = HashSet<String>()

    init {
        text.lineSequence().map { it.trim().lowercase() }.filter { it.isNotEmpty() && it[0] != '#' && it[0] != '[' }
            .forEach { if (it[0] == '~') words += it.drop(1) else packages += it }
    }

    fun distracting(pkg: String, label: String, category: Int = ApplicationInfo.CATEGORY_UNDEFINED): Boolean {
        val id = pkg.lowercase()
        if (isMessenger(id) || isPhone(id)) return false
        var part = id
        while (true) { if (part in packages) return true; val dot = part.lastIndexOf('.'); if (dot < 0) break; part = part.take(dot) }
        if ((label.lowercase().split(SPLIT) + id.split(SPLIT)).any { it in words }) return true
        return category == ApplicationInfo.CATEGORY_SOCIAL || category == ApplicationInfo.CATEGORY_NEWS
    }

    companion object {
        private val SPLIT = Regex("[^\\p{L}\\p{N}]+")
        /** Android files its own phone app under "social", as it does its contacts. Reaching people is what a phone is for. */
        fun isPhone(pkg: String) = pkg.endsWith(".dialer") || pkg.endsWith(".contacts") || pkg == "com.android.phone"

        /** Private messengers count as Messages. Android files them under "social", but they have no feed. */
        private val messengers = setOf(
            "org.thoughtcrime.securesms", "im.molly.app", "com.whatsapp", "com.whatsapp.w4b", "org.telegram.messenger", "org.thunderdog.challegram",
            "ch.threema.app", "im.vector.app", "io.element.android.x", "com.google.android.apps.messaging", "com.android.messaging", "com.android.mms",
            "com.simplemobiletools.smsmessenger", "org.fossify.messages", "network.loki.messenger", "com.wire", "chat.simplex.app", "eu.siacs.conversations", "com.facebook.orca", "com.skype.raider",
        )
        fun isMessenger(pkg: String) = pkg in messengers

        @Volatile private var loaded: Rules? = null
        fun get(context: Context) = loaded ?: Rules(context.resources.openRawResource(R.raw.distracting).bufferedReader().readText()).also { loaded = it }

        private val tools = Regex("authenticat|password|bitwarden|keepass|1password|vpn|2fa|duo|calendar|clock|alarm|timer|weather|note|torch|calculator|file|backup|magisk|dumbify")

        fun kind(context: Context, pkg: String): Kind {
            val pm = context.packageManager
            val telecom = context.getSystemService(TelecomManager::class.java)
            if (pkg == telecom?.defaultDialerPackage || pkg == telecom?.systemDialerPackage || pkg.endsWith(".dialer") || pkg == "com.android.server.telecom" || pkg == "com.android.phone") return Kind.Phone
            if (isMessenger(pkg) || pkg == Telephony.Sms.getDefaultSmsPackage(context)) return Kind.Messages
            val info = runCatching { pm.getApplicationInfo(pkg, 0) }.getOrNull() ?: return Kind.Other
            val label = info.loadLabel(pm).toString()
            if (get(context).distracting(pkg, label, info.category)) return Kind.Other
            val system = info.flags and ApplicationInfo.FLAG_SYSTEM != 0
            val useful = info.category in setOf(ApplicationInfo.CATEGORY_PRODUCTIVITY, ApplicationInfo.CATEGORY_MAPS, ApplicationInfo.CATEGORY_ACCESSIBILITY)
            // App stores ship with the system on many phones, but nobody needs to hear from one.
            if (pkg == "com.android.vending") return Kind.Other
            return if (system || useful || tools.containsMatchIn("$pkg $label".lowercase())) Kind.Utility else Kind.Other
        }
    }
}

/** The owner's choice wins, then the default for that kind of app. */
fun mayNotify(kind: Kind, choice: Boolean?) = choice ?: (kind != Kind.Other)

fun ComponentName.isInstalled(pm: PackageManager) = runCatching { pm.getActivityInfo(this, 0) }.isSuccess
