package org.dumbify.launcher

import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.compose.ui.platform.AndroidUiDispatcher
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.plus
import java.time.LocalDateTime

/**
 * The Controls page over whatever app is open. The very same page as the one above the home screen, so there is only one.
 * Dumbify OS opens it when its status bar is pulled down, and from a banner's Reply.
 */
class ControlsActivity : ComponentActivity() {
    private lateinit var state: Launcher
    private var unwatch = {}
    private var answer by mutableStateOf<String?>(null)
    private var leaving by mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val clear = SystemBarStyle.dark(0)
        enableEdgeToEdge(clear, clear)
        window.isNavigationBarContrastEnforced = false
        overrideActivityTransition(OVERRIDE_TRANSITION_OPEN, 0, 0)
        overrideActivityTransition(OVERRIDE_TRANSITION_CLOSE, 0, 0)
        Store.init(this)
        answer = intent.getStringExtra(ANSWER)
        state = Launcher(applicationContext, lifecycleScope)
        state.go(Screen.Controls)
        // Any other page opens in the launcher itself.
        state.elsewhere = { to -> startActivity(MainActivity.page(this, to)); finish() }
        lifecycleScope.launch { repeatOnLifecycle(Lifecycle.State.RESUMED) { state.reload(); while (true) { state.now = LocalDateTime.now(); delay(60_000 - System.currentTimeMillis() % 60_000 + 20) } } }
        unwatch = Accent.watch(applicationContext, lifecycleScope + AndroidUiDispatcher.Main)
        setContent {
            val open = remember { Animatable(0f) }
            val scope = rememberCoroutineScope()
            var tall by remember { mutableStateOf(1f) }
            LaunchedEffect(leaving) { open.animateTo(if (leaving) 0f else 1f, spring(0.9f, 340f)) { if (leaving && value < 0.02f) finish() }; if (leaving) finish() }
            BackHandler { leaving = true }
            val lift = { d: Float -> scope.launch { open.snapTo((open.value + d / (tall * 0.55f)).coerceIn(0f, 1f)) }; Unit }
            val drop = { v: Float -> if (v < -700f || (open.value < 0.6f && v < 700f)) leaving = true else scope.launch { open.animateTo(1f, spring(0.86f, 320f)) }; Unit }
            Box(Modifier.fillMaxSize().graphicsLayer { tall = size.height; alpha = (open.value * 1.7f).coerceIn(0f, 1f) }) {
                Stage(state.wall, water = state.water) {
                    Box(
                        Modifier.fillMaxSize().graphicsLayer { translationY = -(1f - open.value) * size.height * 0.4f }
                            .draggable(rememberDraggableState(lift), Orientation.Vertical, onDragStopped = { drop(it) }), Alignment.TopCenter,
                    ) { Box((if (sideways) Modifier else Modifier.widthIn(max = 620.dp)).fillMaxSize()) { Layer(motion = { open.value }) { Controls(state, true, answer, lift, drop) { leaving = true } } } }
                }
            }
        }
    }

    override fun dispatchTouchEvent(e: android.view.MotionEvent): Boolean { if (::state.isInitialized) state.wall.moving?.stir(); return super.dispatchTouchEvent(e) }
    override fun onNewIntent(intent: Intent) { super.onNewIntent(intent); setIntent(intent); answer = intent.getStringExtra(ANSWER); leaving = false }
    /** Another app or the lock came in front. Next time it starts afresh. */
    override fun onStop() { super.onStop(); if (!isChangingConfigurations) finish() }
    override fun onDestroy() { unwatch(); super.onDestroy() }

    companion object {
        /** The key of a notification to answer. */
        const val ANSWER = "answer"
    }
}
