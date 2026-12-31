package org.dumbify.launcher

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.spring
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlin.math.abs

/** The further you pull, the harder it gets, and it never goes past [limit]. */
fun rubber(pull: Float, limit: Float) = pull * limit / (abs(pull) + limit)

/** Something soft: it leans and stretches toward the finger, thins as it does, and wobbles back when let go. */
class Jelly(private val scope: CoroutineScope) {
    private val pull = Animatable(Offset.Zero, Offset.VectorConverter)
    fun follow(by: Offset, limit: Float) { val d = by.getDistance(); val to = if (d < 1f) Offset.Zero else by * (rubber(d, limit) / d); scope.launch { pull.animateTo(to, spring(0.75f, 1400f)) } }
    fun letGo() { scope.launch { pull.animateTo(Offset.Zero, spring(0.34f, 340f)) } }

    /** Growth is in pixels, not percent, so a wide button stretches as much as a small one. */
    fun shape(on: GraphicsLayerScope, lean: Float = 0.3f) = with(on) {
        val v = pull.value
        if (v == Offset.Zero || size.minDimension <= 0f) return@with
        scaleX *= 1f + (abs(v.x) * 0.55f - abs(v.y) * 0.22f) / size.width
        scaleY *= 1f + (abs(v.y) * 0.55f - abs(v.x) * 0.22f) / size.height
        translationX = v.x * lean; translationY = v.y * lean
    }
}

@Composable
fun rememberJelly(): Jelly { val scope = rememberCoroutineScope(); return remember { Jelly(scope) } }

/** Follows the finger without taking the touch from whatever is inside. */
@Composable
fun Modifier.jelly(j: Jelly = rememberJelly()) = graphicsLayer { j.shape(this) }.pointerInput(j) {
    awaitEachGesture {
        val down = awaitFirstDown(false, PointerEventPass.Initial)
        while (true) {
            val c = awaitPointerEvent(PointerEventPass.Initial).changes.firstOrNull { it.id == down.id } ?: break
            if (!c.pressed) break
            j.follow(c.position - down.position, 20.dp.toPx())
        }
        j.letGo()
    }
}
