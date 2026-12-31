package org.dumbify.launcher

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.graphics.graphicsLayer
import kotlinx.coroutines.launch
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.unit.dp
import kotlin.math.abs

/** The wallpaper and everything the glass needs to know about it. */
/** On its side, a keyboard would cover the whole screen with a black text box of its own. No field here wants that. */
@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
private fun CalmKeyboard(content: @Composable () -> Unit) = androidx.compose.ui.platform.InterceptPlatformTextInput({ request, next ->
    next.startInputMethod { info ->
        request.createInputConnection(info).also { info.imeOptions = info.imeOptions or android.view.inputmethod.EditorInfo.IME_FLAG_NO_FULLSCREEN or android.view.inputmethod.EditorInfo.IME_FLAG_NO_EXTRACT_UI }
    }
}, content)

@Composable
fun Stage(wall: Wall, shift: () -> Offset = { Offset.Zero }, water: Water = remember { Water() }, over: @Composable (GraphicsLayer, (Boolean, Boolean) -> Unit) -> Unit = { _, _ -> }, content: @Composable () -> Unit) {
    val metrics = LocalResources.current.displayMetrics
    var size by remember { mutableStateOf(Offset(metrics.widthPixels.toFloat(), metrics.heightPixels.toFloat())) }
    // While something glass lies over the whole screen, the screen is recorded so that glass can bend it.
    // One that moves does so while this can be seen.
    val life = androidx.lifecycle.compose.LocalLifecycleOwner.current
    androidx.lifecycle.compose.LifecycleStartEffect(wall, life) { wall.moving?.start(); onStopOrDispose { wall.moving?.stop() } }
    val below = rememberGraphicsLayer()
    var covered by remember { mutableStateOf(false) }
    // It also steps back, so writing on clear glass stays readable.
    var behind by remember { mutableStateOf(false) }
    val step = animateFloatAsState(if (behind) 0.45f else 1f, tween(240), label = "behind")
    CompositionLocalProvider(LocalWall provides wall, LocalScreen provides size, LocalWallShift provides shift, LocalWater provides water) {
        Box(Modifier.fillMaxSize().onSizeChanged { size = Offset(it.width.toFloat(), it.height.toFloat()) }.wallpaper()) {
            Box(Modifier.fillMaxSize().drawWithContent { if (covered) { below.record { this@drawWithContent.drawContent() }; below.alpha = step.value; drawLayer(below) } else drawContent() }) { Layer(Modifier.safeDrawingPadding()) { CalmKeyboard(content) } }
            over(below) { up, open -> covered = up; behind = open }
        }
    }
}

/** The phone is on its side. */
val sideways @Composable get() = LocalScreen.current.let { it.x > it.y }

/** A layer whose elements reflect each other, and nothing outside it. */
@Composable
fun Layer(modifier: Modifier = Modifier, motion: () -> Float = { 0f }, content: @Composable () -> Unit) {
    val mirror = remember { Mirror() }.also { it.motion = motion }
    CompositionLocalProvider(LocalMirror provides mirror) { Box(modifier.fillMaxSize().mirrorRoot(mirror)) { content() } }
}

/** Clear, Regular, Frosted, and anywhere between. The glass on screen follows the finger. */
@Composable
fun GlassSlider() {
    val haptics = LocalHapticFeedback.current
    val context = LocalContext.current
    val names = listOf("Clear", "Regular", "Frosted")
    val density = androidx.compose.ui.platform.LocalDensity.current.density
    val set = { raw: Float ->
        // The three named stops pull gently, so they are easy to land on.
        val v = raw.coerceIn(0f, 1f).let { x -> listOf(0f, 0.5f, 1f).firstOrNull { abs(it - x) < 0.045f } ?: x }
        if (v != Store.glass && v in setOf(0f, 0.5f, 1f)) haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        Store.glassy(context, v)
    }
    // The pane follows when you pull past the end.
    val jelly = rememberJelly()
    Column(Modifier.fillMaxWidth().graphicsLayer { jelly.shape(this) }.glass(34.dp).padding(22.dp, 18.dp)) {
        T("Glass", 18, weight = 600)
        ThinSlider(
            Store.glass, Modifier.padding(top = 6.dp).semantics { contentDescription = "Glass, " + names[Math.round(Store.glass * 2)]; progressBarRangeInfo = ProgressBarRangeInfo(Store.glass, 0f..1f); setProgress { set(it); true } },
            past = { if (it == 0f) jelly.letGo() else jelly.follow(Offset(it, 0f), 26 * density) }, set = set,
        )
        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) { names.forEachIndexed { i, n -> T(n, 15, weight = if (Math.round(Store.glass * 2) == i) 600 else 400) } }
    }
}
