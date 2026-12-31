package org.dumbify.launcher

import android.content.Context
import android.graphics.PixelFormat
import android.provider.Settings
import android.os.Build
import android.telecom.VideoProfile
import android.window.TrustedPresentationThresholds
import android.view.Gravity
import android.view.WindowManager
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import kotlinx.coroutines.launch

/** Dumbify's own incoming call banner, drawn over whatever app is open. Needs "Display over other apps". */
class CallBanner(private val context: Context) : SavedStateRegistryOwner {
    private val registry = LifecycleRegistry(this)
    private val saved = SavedStateRegistryController.create(this).also { it.performAttach(); it.performRestore(null) }
    override val lifecycle: Lifecycle get() = registry
    override val savedStateRegistry get() = saved.savedStateRegistry
    private val windows = context.getSystemService(WindowManager::class.java)
    private var view: ComposeView? = null

    /** Some screens, such as Settings, make Android hide every overlay. [hidden] is called if that happens to this one. */
    fun show(name: String, open: () -> Unit, hidden: () -> Unit) {
        if (view != null) return
        val v = ComposeView(context)
        v.setViewTreeLifecycleOwner(this); v.setViewTreeSavedStateRegistryOwner(this)
        v.setContent { Face(name, open, ::hide) }
        val place = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN, PixelFormat.TRANSLUCENT,
        ).apply { gravity = Gravity.TOP; title = "Dumbify call" }
        runCatching { windows.addView(v, place) }.onSuccess {
            view = v; registry.currentState = Lifecycle.State.RESUMED
            if (Build.VERSION.SDK_INT >= 35) v.post {
                var seen = false
                val token = v.windowToken ?: return@post
                windows.registerTrustedPresentationListener(token, TrustedPresentationThresholds(0.5f, 0.2f, 100), context.mainExecutor) { on -> if (on) seen = true }
                v.postDelayed({ if (!seen && view === v) hidden() }, 900)
            }
        }
    }

    fun hide() { view?.let { runCatching { windows.removeView(it) } }; view = null; if (registry.currentState != Lifecycle.State.INITIALIZED) registry.currentState = Lifecycle.State.CREATED }

    companion object { fun allowed(context: Context) = Settings.canDrawOverlays(context) }
}

@Composable
private fun Face(name: String, open: () -> Unit, close: () -> Unit) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val scope = rememberCoroutineScope()
    val metrics = context.resources.displayMetrics
    val wall = remember { Store.init(context); Accent.load(context); Wallpapers.load(context, Store.wall) }
    val y = remember { Animatable(-1f) }
    LaunchedEffect(Unit) { y.animateTo(0f, spring(0.78f, 260f)) }
    val mirror = remember { Mirror() }
    // The glass shows Dumbify's own wallpaper rather than the app underneath, so it stays readable over anything.
    CompositionLocalProvider(LocalWall provides wall, LocalScreen provides Offset(metrics.widthPixels.toFloat(), metrics.heightPixels.toFloat()), LocalWallShift provides { Offset(-40f, 330f) }, LocalMirror provides mirror) {
        Box(
            Modifier.fillMaxWidth().padding(10.dp, 34.dp, 10.dp, 14.dp).graphicsLayer { translationY = y.value * (size.height + 60.dp.toPx()) }
                .pointerInput(Unit) { detectVerticalDragGestures(onDragEnd = { scope.launch { if (y.value < -0.25f) { y.animateTo(-1f); close() } else y.animateTo(0f, spring(0.7f, 400f)) } }) { _, d -> scope.launch { y.snapTo((y.value + d / size.height).coerceAtMost(0f)) } } }
                .mirrorRoot(mirror),
        ) {
            Row(Modifier.fillMaxWidth().tap(34.dp, onClick = { close(); open() }).glass(34.dp, Accent.now.glass.copy(alpha = 0.35f)).height(92.dp).padding(horizontal = 16.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
                Avatar(if (name.firstOrNull()?.isLetter() == true) name else "#", 52.dp, tintFor(name))
                Column(Modifier.weight(1f)) { T(name, 20, weight = 600, lines = 1); T("Incoming call", 15, weight = 500, lines = 1) }
                GlassButton("phone-off", "Decline", 56.dp, Color(0xDBB03028)) { Calls.front?.reject(false, null); close() }
                GlassButton("phone", "Answer", 56.dp, Color(0xDB37775A)) { Calls.front?.answer(VideoProfile.STATE_AUDIO_ONLY); close(); open() }
            }
        }
    }
}
