package org.dumbify.launcher

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.animateOffsetAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.round
import kotlinx.coroutines.launch

/** What is being carried on the home screen, and what it is over. Things only swap within their group. */
class Dragging {
    var group by mutableStateOf(""); var from by mutableStateOf(-1); var over by mutableStateOf(-1); var by by mutableStateOf(Offset.Zero)
    /** The carried item, drawn above everything else. */
    var item by mutableStateOf<(@Composable () -> Unit)?>(null)
    var settling = false
    /** Holding still opens options. Once it has moved at all, it is a drag, wherever it ends up. */
    var moved = false
    private var pull = Offset.Zero
    /** Returns false while the finger is only trembling. */
    fun pull(by: Offset, slop: Float): Boolean {
        if (moved) { this.by += by; return true }
        pull += by
        if (pull.getDistance() <= slop) return false
        moved = true; return true
    }
    val spots = mutableStateMapOf<Pair<String, Int>, Rect>()
    val home get() = spots[group to from] ?: Rect.Zero

    fun find(center: Offset) = spots.entries.filter { it.key.first == group }.minByOrNull { (it.value.center - center).getDistanceSquared() }
        ?.takeIf { it.value.inflate(it.value.minDimension * 0.4f).contains(center) }?.key?.second ?: -1
    fun clear() { group = ""; from = -1; over = -1; by = Offset.Zero; item = null; settling = false; moved = false; pull = Offset.Zero }
}

/** Holds the home screen, plus whatever is being carried over it. */
@Composable
fun Carry(drag: Dragging, watch: () -> Boolean = { false }, over: @Composable (GraphicsLayer) -> Unit = {}, content: @Composable () -> Unit) {
    val below = rememberGraphicsLayer()
    var root by remember { mutableStateOf(Offset.Zero) }
    Box(Modifier.fillMaxSize().onGloballyPositioned { root = it.positionInWindow() }) {
        // While glass is carried, the screen under it is recorded so the glass can bend it.
        Box(Modifier.fillMaxSize().drawWithContent {
            if (drag.item != null || watch()) { below.record { this@drawWithContent.drawContent() }; drawLayer(below) } else drawContent()
        }) { content() }
        over(below)
        drag.item?.let { item ->
            val box = drag.home
            val lift = remember { Animatable(1f) }
            LaunchedEffect(Unit) { lift.animateTo(if (box.width > box.height * 0.9f && box.width > 300f) 1.04f else 1.12f, spring(0.55f, 420f)) }
            Box(
                Modifier.offset { (box.topLeft - root + drag.by).round() }.size(with(LocalDensity.current) { box.width.toDp() }, with(LocalDensity.current) { box.height.toDp() })
                    .graphicsLayer { scaleX = lift.value; scaleY = lift.value },
                Alignment.Center,
            ) { CompositionLocalProvider(LocalBelow provides below) { item() } }
        }
    }
}

/** Hold and move to rearrange. Hold and let go to get [onHold]. */
@Composable
fun Movable(drag: Dragging, group: String, index: Int, modifier: Modifier = Modifier, onHold: () -> Unit, onSwap: (Int, Int) -> Unit, content: @Composable () -> Unit) {
    val haptics = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val hold by rememberUpdatedState(onHold)
    val swap by rememberUpdatedState(onSwap)
    val shown by rememberUpdatedState(content)
    val mine = drag.group == group && drag.from == index
    // Whatever is underneath moves aside, into the place the carried item came from.
    val aside = drag.group == group && drag.over == index && !mine
    val target = if (aside) drag.home.topLeft - (drag.spots[group to index]?.topLeft ?: drag.home.topLeft) else Offset.Zero
    val step by animateOffsetAsState(target, if (drag.from < 0) snap() else spring(0.8f, 380f), label = "aside")
    val fade by animateFloatAsState(if (mine) 0f else 1f, snap(), label = "gone")

    fun start() { drag.item = { shown() }; drag.by = Offset.Zero; drag.over = index; drag.from = index; drag.group = group; haptics.performHapticFeedback(HapticFeedbackType.LongPress) }
    fun move(by: Offset, slop: Float) {
        if (!drag.pull(by, slop)) return
        val over = drag.find(drag.home.center + drag.by)
        if (over != drag.over) { drag.over = over; if (over >= 0) haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove) }
    }
    fun drop() {
        if (!drag.moved) { drag.clear(); hold(); return }
        val to = drag.over.takeIf { it >= 0 } ?: index
        val rest = (drag.spots[group to to] ?: drag.home).topLeft - drag.home.topLeft
        drag.settling = true
        scope.launch {
            Animatable(drag.by, Offset.VectorConverter).animateTo(rest, spring(0.82f, 520f)) { drag.by = value }
            if (to != index) { haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove); swap(index, to) }
            drag.clear()
        }
    }

    Box(
        modifier.onGloballyPositioned { if (drag.from < 0) drag.spots[group to index] = it.boundsInWindow() }
            .pointerInput(group, index) {
                // Watches ahead of the button inside, so once a hold begins the button never sees a tap.
                awaitEachGesture {
                    val down = awaitFirstDown(false, PointerEventPass.Initial)
                    if (drag.settling || drag.from >= 0) return@awaitEachGesture
                    val left = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
                        while (true) {
                            val c = awaitPointerEvent(PointerEventPass.Initial).changes.firstOrNull { it.id == down.id }
                            if (c == null || !c.pressed || (c.position - down.position).getDistance() > viewConfiguration.touchSlop) break
                        }
                        true
                    }
                    if (left != null) return@awaitEachGesture
                    start()
                    var done = false
                    try {
                        while (!done) {
                            val c = awaitPointerEvent(PointerEventPass.Initial).changes.firstOrNull { it.id == down.id } ?: break
                            val by = c.positionChange(); c.consume()
                            if (!c.pressed) { done = true; drop() } else if (by != Offset.Zero) move(by, viewConfiguration.touchSlop)
                        }
                    } finally { if (!done) drag.clear() }
                }
            }
            .offset { if (drag.from < 0) Offset.Zero.round() else step.round() }.graphicsLayer { alpha = fade },
        Alignment.Center,
    ) { CompositionLocalProvider(LocalAbsent provides mine) { content() } }
}
