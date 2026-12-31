package org.dumbify.launcher

import android.content.pm.ApplicationInfo
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.File

class CategoryTest {
    private val sorter = Sorter(File("src/main/res/raw/categories.txt").readText())

    @Test fun knowsCommonApps() = mapOf(
        "md.obsidian" to Category.Productivity, "net.mullvad.mullvadvpn" to Category.Tools, "org.torproject.torbrowser" to Category.Communication, "com.duolingo" to Category.Education,
        "com.google.android.apps.photosgo" to Category.Photography, "com.spotify.music" to Category.Music, "com.ubercab" to Category.Maps, "com.ubercab.eats" to Category.Food,
    ).forEach { (p, c) -> assertEquals(p, c, sorter.sort(p, "")) }

    @Test fun messengersAreCommunicationWhateverAndroidSays() = assertEquals(Category.Communication, sorter.sort("org.thoughtcrime.securesms", "Signal", android = ApplicationInfo.CATEGORY_SOCIAL))
    @Test fun anyGameIsAGame() = assertEquals(Category.Games, sorter.sort("com.example.a", "Weather Quest", android = ApplicationInfo.CATEGORY_GAME))
    @Test fun namesHelpWithUnknownApps() = assertEquals(Category.Food, sorter.sort("com.example.a", "Recipe Box"))
    @Test fun fallsBackToAndroidThenGivesUp() {
        assertEquals(Category.Maps, sorter.sort("com.example.a", "Zorble", android = ApplicationInfo.CATEGORY_MAPS))
        assertEquals(Category.Tools, sorter.sort("com.example.a", "Zorble", system = true))
        assertEquals(Category.Unsorted, sorter.sort("com.example.a", "Zorble"))
    }
}
