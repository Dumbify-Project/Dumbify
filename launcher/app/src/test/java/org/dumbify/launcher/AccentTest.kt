package org.dumbify.launcher

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AccentTest {
    @Test fun whiteWritingStaysReadableOnAnyColour() {
        for (h in 0..350 step 10) for (s in listOf(0f, 0.3f, 1f)) {
            val contrast = 1.05f / (Accent.from(Color.hsv(h.toFloat(), s, 1f)).main.luminance() + 0.05f)
            assertTrue("hue $h, saturation $s: $contrast", contrast >= 3.45f)
        }
    }
    @Test fun onlyWholeColoursCount() {
        assertEquals(Color(0xFF5B6FC4), Accent.parse("#5B6FC4"))
        listOf("", "default", "#5B6", "#5B6FC4 ", "red").forEach { assertNull(it, Accent.parse(it)) }
    }
    @Test fun picksTheLiveliest() = assertEquals(Color.Red, Accent.liveliest(listOf(Color.Gray, Color.Red, Color(0xFF203040))))
}
