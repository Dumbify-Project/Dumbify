package org.dumbify.launcher

import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LayersTest {
    private fun glass(l: Float, t: Float, r: Float, b: Float) = Body(Rect(l, t, r, b), 10f, null, false)
    private fun icon(l: Float, t: Float) = Body(Rect(l, t, l + 60, t + 60), 18f, Color.Red, true)
    private val dock = glass(0f, 500f, 400f, 600f)
    private val inDock = icon(20f, 520f)
    private val nextInDock = icon(100f, 520f)
    private val above = icon(20f, 430f)
    private val card = glass(0f, 380f, 400f, 425f)
    private val all = listOf(dock, inDock, nextInDock, above, card)
    private fun seen(b: Body) = reflections(b, all, 100f).map { it.first }

    @Test fun aContainerNeverReflectsWhatItHolds() = assertTrue(seen(dock).none { it === inDock || it === nextInDock })
    @Test fun aContainerReflectsContentAndContainersAroundIt() = assertEquals(setOf(above, card), seen(dock).toSet())
    @Test fun contentReflectsOnlyContent() = assertTrue(seen(inDock).all { it.content })
    @Test fun dockAndHomeIconsShareALayer() = assertTrue(seen(inDock).any { it === above } && seen(above).any { it === inDock })
    @Test fun reflectionFadesAsThingsOverlap() {
        val half = icon(20f, 460f) // 60 tall, 20 of it over the dock
        val gain = reflections(dock, listOf(dock, half), 100f).single().second
        assertEquals(1f - 20f / 60f, gain, 0.01f)
    }
}
