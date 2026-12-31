package org.dumbify.launcher

import android.Manifest
import android.app.role.RoleManager
import android.bluetooth.BluetoothManager
import android.content.Context
import android.content.Intent
import android.content.pm.LauncherApps
import android.net.Uri
import android.net.wifi.WifiManager
import android.os.Bundle
import android.os.UserHandle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateOffsetAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.widthIn
import androidx.compose.ui.Alignment
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.plus
import androidx.compose.ui.platform.AndroidUiDispatcher
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.concurrent.TimeUnit

enum class Screen { Home, Tools, Held, Focus, Controls, Settings, Weather, Wallpaper, Notify, Hidden, Categories, Sort, Phone, Messages, Chat, CallSetup }

/** Root is the owner's to give. The root manager asks the first time; a no is remembered until the launcher restarts. */
object Root {
    @Volatile private var refused = false
    private val present by lazy { System.getenv("PATH").orEmpty().split(':').any { java.io.File(it, "su").exists() } }
    fun run(command: String): Boolean {
        if (refused || !present) return false
        val ok = runCatching { ProcessBuilder("su", "-c", command).redirectErrorStream(true).start().let { it.outputStream.close(); if (it.waitFor(30, TimeUnit.SECONDS)) it.exitValue() == 0 else { it.destroy(); false } } }.getOrDefault(false)
        if (!ok) refused = true
        return ok
    }
}

@Stable
class Launcher(private val context: Context, private val scope: CoroutineScope) {
    var screen by mutableStateOf(Screen.Home); private set
    var picking by mutableStateOf<Int?>(null); private set
    var sheet by mutableStateOf<Sheet?>(null)
    var dialog: android.app.Dialog? = null
    val drag = Dragging()
    val water = Water()
    /** Counts Home presses while already home. Each one sends a ring up from the dock. */
    var pulse by mutableStateOf(0)
    val drawer = Animatable(0f)
    var wall by mutableStateOf(Wallpapers.load(context, Store.wall)); private set
    var now by mutableStateOf(LocalDateTime.now())
    var apps by mutableStateOf<List<App>>(emptyList()); private set
    var people by mutableStateOf<List<Person>>(emptyList()); private set
    var event by mutableStateOf<Event?>(null); private set
    var sky by mutableStateOf<Sky?>(null)
    var skyFailed by mutableStateOf(false); private set
    var dial by mutableStateOf(""); private set
    var chatting by mutableStateOf<Thread?>(null); private set
    private var skyAt = 0L

    var wifi by mutableStateOf(false); private set
    var bluetooth by mutableStateOf(false); private set
    var flight by mutableStateOf(false); private set
    var torch by mutableStateOf(false)
    var brightness by mutableStateOf(0f)
    var isHome by mutableStateOf(true); private set
    var isDialer by mutableStateOf(false); private set
    var canText by mutableStateOf(false); private set
    var canQuiet by mutableStateOf(false); private set
    var dnd by mutableStateOf(false)

    /** The way back: where each screen was opened from. */
    private val trail = ArrayList<Screen>()
    /** Set where only one page is shown: every other page then opens in the launcher. */
    var elsewhere: ((Screen) -> Unit)? = null
    fun go(to: Screen) { elsewhere?.let { return it(to) }; if (to == Screen.Home) trail.clear() else if (to != screen) trail += screen; show(to) }
    fun back() = show(trail.removeLastOrNull() ?: Screen.Home)
    private fun show(to: Screen) { dialog?.dismiss(); dialog = null; picking = null; sheet = null; screen = to }
    fun pick(slot: Int) { go(Screen.Tools); picking = slot }

    fun slot(i: Int): App? {
        val chosen = Store.slots[i]
        if (chosen == Store.TOOLS) return null
        if (chosen.isNotEmpty()) return apps.firstOrNull { it.key == chosen }
        val usual = Apps.defaults.getOrNull(i) ?: return null
        return apps.firstOrNull { it.glyph == usual && it.offered }?.takeIf { it.key !in Store.slots }              // not twice
    }
    /** Something is in the second row. Until the apps are known, what was chosen counts. */
    val second get() = Store.more.any { Store.slots[it].isNotEmpty() && (apps.isEmpty() || slot(it) != null) }
    private val full get() = (Store.first + Store.dock).all { Store.slots[it] == Store.TOOLS || slot(it) != null }
    /** The rows as they lie on the screen, from the top. */
    val rows get() = if (second) listOf(Store.first, Store.more, Store.dock) else listOf(Store.first, Store.dock)
    /** Where a carried app can go. A home screen that is full grows a second row for it, unless it is only changing places. */
    fun places(app: String?) = if (second || full && (Store.first + Store.dock).none { slot(it)?.key == app }) listOf(Store.first, Store.more, Store.dock) else listOf(Store.first, Store.dock)

    fun open(app: App) {
        if (app.glyph == "phone" && isDialer) phone("") else if (app.glyph == "message-circle" && canText && Rules.isMessenger(app.pkg) && app.pkg == android.provider.Telephony.Sms.getDefaultSmsPackage(context)) go(Screen.Messages) else Apps.open(context, app)
    }
    fun manage(app: App, first: Action? = null) {
        sheet = Sheet(app.label, listOfNotNull(
            first,
            Action("moon", "Hide from the drawer") { Store.show(app.pkg, false) }, Action("folder", "Category: ${app.category.label}") { sorting = app; go(Screen.Sort) }, Action("settings", "App info") { Apps.info(context, app) },
            Action("folder", "Uninstall") { context.go(Intent(Intent.ACTION_DELETE, Uri.fromParts("package", app.pkg, null))) },
        ))
    }
    /** The app being given another category. */
    var sorting by mutableStateOf<App?>(null); private set
    fun phone(number: String) { dial = number; go(Screen.Phone) }
    fun call(number: String) = Calls.place(context, number)
    fun chat(thread: Thread) { chatting = thread; Texts.note = ""; go(Screen.Chat) }
    fun chat(number: String, name: String) { if (canText) chat(Thread(-1, name, listOf(number), "", 0, false)) else context.go(Intent(Intent.ACTION_SENDTO, Uri.fromParts("smsto", number, null))) }

    /** Flips a radio directly in Dumbify OS, or if root was granted. Otherwise opens Android's own switch. */
    fun radio(what: String, on: Boolean, command: String, fallback: Intent) {
        scope.launch {
            if (withContext(Dispatchers.IO) { Os.ask(context, what, if (on) "1" else "0") || Root.run(command) }) {
                // Shown at once, as the phone needs a moment. What it then says counts.
                when (what) { "wifi" -> wifi = on; "bluetooth" -> bluetooth = on; "flight" -> flight = on }
                settling = System.currentTimeMillis() + 4000
                delay(4100); radios()
            } else context.go(fallback)
        }
    }

    private var settling = 0L
    private fun radios() {
        if (System.currentTimeMillis() < settling) return
        wifi = context.getSystemService(WifiManager::class.java).isWifiEnabled
        bluetooth = context.getSystemService(BluetoothManager::class.java)?.adapter?.isEnabled == true
        flight = Settings.Global.getInt(context.contentResolver, Settings.Global.AIRPLANE_MODE_ON, 0) == 1
    }

    suspend fun loadWall(id: String) {
        val next = withContext(Dispatchers.IO) { Wallpapers.load(context, id) }
        wall = next
        scope.launch(Dispatchers.IO) { Wallpapers.share(context, next, id) }
        water.drop(Offset(context.resources.displayMetrics.widthPixels / 2f, context.resources.displayMetrics.heightPixels / 2f))
    }

    fun reload() {
        radios()
        brightness = Settings.System.getInt(context.contentResolver, Settings.System.SCREEN_BRIGHTNESS, 128) / 255f
        context.getSystemService(RoleManager::class.java).let { isHome = it.isRoleHeld(RoleManager.ROLE_HOME); isDialer = it.isRoleHeld(RoleManager.ROLE_DIALER) }
        // The first time home is Dumbify and calls aren't: offer it, once.
        if (elsewhere == null && isHome && !isDialer && !Store.askedPhone && screen == Screen.Home) go(Screen.CallSetup)
        canText = context.can(Manifest.permission.READ_SMS) && context.can(Manifest.permission.SEND_SMS)
        canQuiet = Focus.canQuiet(context); dnd = Focus.isQuiet(context)
        scope.launch {
            val list = withContext(Dispatchers.IO) { Triple(Apps.load(context), People.load(context), nextEvent(context)) }
            apps = list.first; people = list.second; event = list.third
        }
        loadSky()
    }

    fun loadSky(force: Boolean = false) {
        if (Store.latLon.isEmpty() || (!force && sky != null && System.currentTimeMillis() - skyAt < 30 * 60_000)) return
        scope.launch {
            val clock = DateTimeFormatter.ofPattern(if (android.text.format.DateFormat.is24HourFormat(context)) "H:mm" else "h a")
            val result = withContext(Dispatchers.IO) { runCatching { Weather.load(Store.latLon) { t: LocalTime -> clock.format(t) } } }
            result.onSuccess { sky = it; skyAt = System.currentTimeMillis() }
            skyFailed = result.isFailure
        }
    }
}

class MainActivity : ComponentActivity() {
    private lateinit var state: Launcher
    private var unwatch = {}
    private val changes = object : LauncherApps.Callback() {
        override fun onPackageRemoved(p: String?, u: UserHandle?) = state.reload()
        override fun onPackageAdded(p: String?, u: UserHandle?) = state.reload()
        override fun onPackageChanged(p: String?, u: UserHandle?) = state.reload()
        override fun onPackagesAvailable(p: Array<out String>?, u: UserHandle?, r: Boolean) = state.reload()
        override fun onPackagesUnavailable(p: Array<out String>?, u: UserHandle?, r: Boolean) = state.reload()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val clear = SystemBarStyle.dark(0)
        enableEdgeToEdge(clear, clear)
        window.isNavigationBarContrastEnforced = false
        Store.init(this)
        state = Launcher(applicationContext, lifecycleScope)
        Os.glass(applicationContext, Store.glass)
        lifecycleScope.launch(Dispatchers.IO) { Wallpapers.match(applicationContext, state.wall) }
        getSystemService(LauncherApps::class.java).registerCallback(changes)
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.RESUMED) {
                state.reload()
                while (true) { state.now = LocalDateTime.now(); delay(60_000 - System.currentTimeMillis() % 60_000 + 20) }
            }
        }
        unwatch = Accent.watch(applicationContext, lifecycleScope + AndroidUiDispatcher.Main)
        setContent { App(state) }
        // Android starts this again for some changes. Then the page is the one it was, not home.
        val was = savedInstanceState?.getString(PAGE)?.let { n -> Screen.entries.firstOrNull { it.name == n } }
        if (was != null) { if (was !in setOf(Screen.Home, Screen.Chat)) state.go(was) } else route(intent)
    }

    override fun onSaveInstanceState(out: Bundle) { super.onSaveInstanceState(out); out.putString(PAGE, state.screen.name) }

    private fun route(intent: Intent): Boolean {
        val number = intent.data?.takeIf { it.scheme == "tel" }?.schemeSpecificPart
        when {
            intent.hasExtra(PAGE) -> Screen.entries.firstOrNull { it.name == intent.getStringExtra(PAGE) }?.let { state.go(Screen.Home); state.go(it) }
            intent.hasExtra(CHAT) -> intent.getStringExtra(CHAT)!!.let { n -> state.reload(); state.chat(n, Calls.nameFor(this, n) ?: n) }
            intent.action == Intent.ACTION_DIAL || number != null -> state.phone(number.orEmpty())
            else -> return false
        }
        return true
    }

    override fun dispatchTouchEvent(e: android.view.MotionEvent): Boolean { if (::state.isInitialized) state.wall.moving?.stir(); return super.dispatchTouchEvent(e) }
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (route(intent)) return
        val fresh = state.screen == Screen.Home && state.sheet == null
        state.go(Screen.Home)
        if (fresh) state.pulse++
    }
    override fun onDestroy() { unwatch(); getSystemService(LauncherApps::class.java).unregisterCallback(changes); super.onDestroy() }

    override fun onResume() { super.onResume(); inFront = true }
    override fun onPause() { inFront = false; super.onPause() }

    companion object {
        var inFront = false; private set
        private const val CHAT = "chat"
        private const val PAGE = "page"
        fun page(context: Context, screen: Screen) = Intent(context, MainActivity::class.java).putExtra(PAGE, screen.name).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        fun phone(context: Context, number: String) = Intent(context, MainActivity::class.java).setAction(Intent.ACTION_DIAL).setData(if (number.isEmpty()) null else Uri.fromParts("tel", number, null))
        fun chat(context: Context, number: String) = Intent(context, MainActivity::class.java).putExtra(CHAT, number)
    }
}

@Composable
private fun App(state: Launcher) {
    var first by remember { mutableStateOf(true) }
    LaunchedEffect(Store.wall) { if (first) first = false else state.loadWall(Store.wall) }
    val screen = LocalScreen.current
    LaunchedEffect(state.pulse) { if (state.pulse > 0) state.water.drop(Offset(screen.x / 2, screen.y * 0.98f)) }
    // On the focus screen the ripple drifts behind the lens. Opening the drawer lifts it slightly.
    val drift by animateOffsetAsState(if (state.screen == Screen.Focus) Offset(-66f, -50f) else Offset.Zero, spring(1f, 60f), label = "drift")
    Stage(state.wall, { Offset(drift.x, drift.y - 26f * state.drawer.value) }, state.water, over = { below, cover -> SheetHost(state.sheet, below, cover) { state.sheet = null } }) {
        BackHandler { state.back() }
        AnimatedContent(
            if (state.screen == Screen.Tools || state.screen == Screen.Controls) Screen.Home else state.screen,
            transitionSpec = { (fadeIn(tween(240, 60)) + scaleIn(spring(0.9f, 380f), 0.95f)) togetherWith (fadeOut(tween(150)) + scaleOut(tween(200), 0.98f)) }, label = "screen",
        ) {
            Layer {
                // On its side, a page of text or keys stays a comfortable width.
                Box(Modifier.fillMaxSize(), Alignment.TopCenter) { Box(if (it in setOf(Screen.Home, Screen.Phone, Screen.Focus) || !sideways) Modifier.fillMaxSize() else Modifier.widthIn(max = 620.dp).fillMaxSize()) { when (it) {
                    Screen.Home, Screen.Tools, Screen.Controls -> HomeStack(state)
                    Screen.Held -> HeldScreen(state)
                    Screen.Focus -> FocusScreen(state)
                    Screen.Settings -> SettingsScreen(state)
                    Screen.Weather -> WeatherScreen(state)
                    Screen.Wallpaper -> WallpaperScreen(state)
                    Screen.Notify -> NotifyScreen(state)
                    Screen.Hidden -> HiddenScreen(state)
                    Screen.Categories -> CategoriesScreen(state)
                    Screen.Sort -> SortScreen(state)
                    Screen.Phone -> PhoneScreen(state)
                    Screen.Messages -> MessagesScreen(state)
                    Screen.Chat -> ChatScreen(state)
                    Screen.CallSetup -> CallSetupScreen(state)
                } } }
            }
        }
    }
}

/** Home, with the drawer waiting below the screen and the controls above it. Swiping moves them with the finger. */
@Composable
private fun HomeStack(state: Launcher) {
    val scope = rememberCoroutineScope()
    val haptics = LocalHapticFeedback.current
    // 1 is the drawer, 0 is home, -1 is the controls.
    val p = state.drawer
    val screen by rememberUpdatedState(state.screen)
    fun place(s: Screen) = when (s) { Screen.Tools -> 1f; Screen.Controls -> -1f; else -> 0f }
    var tall by remember { mutableStateOf(1f) }
    var ready by remember { mutableStateOf(state.screen != Screen.Home) }
    LaunchedEffect(Unit) { delay(500); ready = true }
    LaunchedEffect(state.screen) { if (state.screen in setOf(Screen.Home, Screen.Tools, Screen.Controls)) p.animateTo(place(state.screen), spring(0.86f, 320f)) }
    val move = { d: Float ->
        ready = true
        val range = when (screen) { Screen.Tools -> 0f..1f; Screen.Controls -> -1f..0f; else -> -1f..1f }
        scope.launch { p.snapTo((p.value - d / (tall * 0.55f)).coerceIn(range)) }
        Unit
    }
    val let = { v: Float ->
            val at = p.value
            // A flick goes one step the way it was thrown. Otherwise whichever is nearer wins.
            val to = when {
                v < -700f -> if (screen == Screen.Controls || at < 0f) Screen.Home else Screen.Tools
                v > 700f -> if (screen == Screen.Tools || at > 0f) Screen.Home else Screen.Controls
                at > 0.4f -> Screen.Tools
                at < -0.4f -> Screen.Controls
                else -> Screen.Home
            }
            if (to != screen) { haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove); state.go(to) }
            else scope.launch { p.animateTo(place(to), spring(0.86f, 320f), -v / (tall * 0.55f)) }
            Unit
    }
    val swipe = Modifier.draggable(rememberDraggableState(move), Orientation.Vertical, onDragStopped = { let(it) })
    // Each panel redraws its glass only while it is the one moving.
    val rising by remember { derivedStateOf { p.value.coerceAtLeast(0f) } }
    val falling by remember { derivedStateOf { p.value.coerceAtMost(0f) } }
    val away = state.screen != Screen.Home
    Box(Modifier.fillMaxSize().then(swipe)) {
        Box(
            Modifier.fillMaxSize().graphicsLayer { val v = p.value; val a = kotlin.math.abs(v); alpha = (1f - a * 1.7f).coerceIn(0f, 1f); translationY = -v * 70.dp.toPx(); scaleX = 1f - a * 0.04f; scaleY = scaleX }
                .then(if (away) Modifier.clearAndSetSemantics { } else Modifier)
                .pointerInput(Unit) {
                    detectTapGestures(
                        onTap = { scope.launch { state.water.drop(it) } },
                        onLongPress = { haptics.performHapticFeedback(HapticFeedbackType.LongPress); state.sheet = Sheet("Home screen", listOf(Action("image", "Change the wallpaper") { state.go(Screen.Wallpaper) }, Action("settings", "Settings") { state.go(Screen.Settings) })) },
                    )
                },
        ) { Layer(motion = { p.value }) { Carry(state.drag) { Home(state) } } }
        if (ready) {
            val open = state.screen == Screen.Tools
            Box(
                Modifier.fillMaxSize().graphicsLayer { tall = size.height; val v = p.value.coerceAtLeast(0f); translationY = (1f - v) * size.height; alpha = (v * 1.6f - 0.3f).coerceIn(0f, 1f) }
                    .then(if (open) Modifier else Modifier.clearAndSetSemantics { }).then(swipe),
            ) { Layer(motion = { rising }) { Drawer(state, open) } }
            val down = state.screen == Screen.Controls
            Box(
                Modifier.fillMaxSize().graphicsLayer { val v = (-p.value).coerceAtLeast(0f); translationY = -(1f - v) * size.height; alpha = (v * 1.6f - 0.3f).coerceIn(0f, 1f) }
                    .then(if (down) Modifier else Modifier.clearAndSetSemantics { }).then(swipe),
            ) { Layer(motion = { falling }) { Controls(state, down, null, move, let) { state.go(Screen.Home) } } }
        }
    }
}
