package org.dumbify.launcher

import android.content.pm.ApplicationInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class RulesTest {
    private val rules = Rules(File("src/main/res/raw/distracting.txt").readText())
    private fun hidden(pkg: String, label: String = "") = rules.distracting(pkg, label)

    @Test fun hidesTheObviousOnes() = listOf(
        "com.instagram.android" to "Instagram", "com.zhiliaoapp.musically" to "TikTok", "com.reddit.frontpage" to "Reddit", "dev.djara.wafrn_rn" to "Wafrn",
        "com.google.android.youtube" to "YouTube", "com.draftkings.sportsbook" to "DraftKings", "com.chase.sig.android" to "Chase", "com.venmo" to "Venmo",
        "com.tinder" to "Tinder", "com.einnovation.temu" to "Temu", "com.netflix.mediaclient" to "Netflix",
    ).forEach { (p, l) -> assertTrue(p, hidden(p, l)) }

    @Test fun catchesUnknownAppsByName() {
        assertTrue(hidden("com.example.a", "First National Bank")); assertTrue(hidden("com.example.b", "Lucky Casino")); assertTrue(hidden("com.example.c", "Daily News"))
    }

    @Test fun keepsUtilities() = listOf(
        "com.bitwarden.authenticator" to "Bitwarden Authenticator", "com.x8bit.bitwarden" to "Bitwarden", "com.oneplus.deskclock" to "Clock", "md.obsidian" to "Obsidian",
        "ch.protonmail.android" to "Proton Mail", "org.fdroid.fdroid" to "F-Droid", "com.example.powerbank" to "Powerbank Meter", "com.example.alpha" to "Alphabet Notes", "com.amaze.filemanager" to "Amaze",
    ).forEach { (p, l) -> assertFalse(p, hidden(p, l)) }

    @Test fun messengersAreNotSocialMedia() = assertFalse(rules.distracting("org.thoughtcrime.securesms", "Signal", ApplicationInfo.CATEGORY_SOCIAL))
    /** Android calls its own phone app social. Hidden for that, nobody could find how to call. */
    @Test fun thePhoneIsNoDistraction() {
        assertFalse(rules.distracting("com.android.dialer", "Phone", ApplicationInfo.CATEGORY_SOCIAL))
        assertFalse(rules.distracting("com.google.android.dialer", "Phone", ApplicationInfo.CATEGORY_SOCIAL))
        assertFalse(rules.distracting("org.dumbify.contacts", "Contacts", ApplicationInfo.CATEGORY_SOCIAL))
        assertTrue(rules.distracting("com.cnn.mobile.android.phone", "CNN"))
    }
    @Test fun usesAndroidsOwnCategory() = assertTrue(rules.distracting("com.example.new", "Chirpy", ApplicationInfo.CATEGORY_SOCIAL))
    @Test fun onlyWholePackagePartsMatch() = assertFalse(hidden("com.kickstart.notes", "Kickstart"))

    @Test fun notificationsFollowTheKindUnlessChosen() {
        assertTrue(mayNotify(Kind.Messages, null)); assertTrue(mayNotify(Kind.Utility, null)); assertFalse(mayNotify(Kind.Other, null))
        assertTrue(mayNotify(Kind.Other, true)); assertEquals(false, mayNotify(Kind.Phone, false))
    }
}
