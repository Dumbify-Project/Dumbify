package org.dumbify.launcher

import androidx.compose.animation.core.animateFloat
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.items
import androidx.compose.animation.togetherWith
import androidx.compose.animation.fadeOut
import androidx.compose.animation.fadeIn
import androidx.compose.animation.AnimatedContent
import android.app.TimePickerDialog
import android.app.role.RoleManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.net.Uri
import android.os.BatteryManager
import android.provider.Settings
import android.text.format.DateFormat
import android.text.format.DateUtils
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.unit.Velocity
import androidx.compose.foundation.layout.imePadding
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.Dp
import androidx.compose.foundation.layout.heightIn
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId

@Composable
fun Field(value: String, hint: String, focus: FocusRequester, done: () -> Unit, change: (String) -> Unit) =
    BasicTextField(
        value, change, Modifier.fillMaxWidth().focusRequester(focus).height(56.dp).glass(28.dp).padding(horizontal = 22.dp), singleLine = true,
        textStyle = TextStyle(color = Color.White, fontSize = 18.sp), cursorBrush = SolidColor(Color.White),
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done), keyboardActions = KeyboardActions(onDone = { done() }),
        decorationBox = { inner -> Box(contentAlignment = Alignment.CenterStart) { if (value.isEmpty()) T(hint, 18); inner() } },
    )

@Composable
fun HeldScreen(state: Launcher) {
    val context = LocalContext.current
    val clock = rememberClock()
    val next = nextDelivery(state.now, Store.times)
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp, 18.dp, 16.dp, 24.dp)) {
        Title("Held for you", Modifier.padding(start = 10.dp))
        T("Calls, alarms and favorites come through right away. The rest waits.", 18, Modifier.padding(12.dp, 10.dp, 30.dp, 24.dp), 500, line = 1.4f)
        if (HoldService.live == null) {
            Column(Modifier.fillMaxWidth().glass(36.dp).padding(24.dp)) {
                T("Quiet delivery is off", 22, weight = 600)
                T("To hold notifications, Dumbify needs to see them. They stay on this phone.", 17, Modifier.padding(top = 8.dp), line = 1.4f)
            }
            Spacer(Modifier.height(16.dp))
            PillButton("Allow access", Modifier.fillMaxWidth()) {
                context.go(Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS).putExtra(Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME, ComponentName(context, HoldService::class.java).flattenToString()))
            }
            return@Column
        }
        Column(Modifier.fillMaxWidth().glass(36.dp)) {
            val held = HoldService.held
            if (held.isEmpty()) T("Nothing is waiting.", 18, Modifier.fillMaxWidth().padding(28.dp), 500, center = true)
            held.forEachIndexed { i, h ->
                if (i > 0) Box(Modifier.fillMaxWidth().height(1.dp).background(Color(0x24FFFFFF)))
                val app = state.apps.firstOrNull { it.id.packageName == h.pkg }
                val name = h.title.ifBlank { app?.label ?: h.pkg }
                Row(
                    Modifier.fillMaxWidth().tap(label = "Open", long = { Store.setInstant(h.pkg, true) }, longLabel = "Always deliver right away") {
                        runCatching { h.open!!.send(context, 0, null, null, null, null, android.app.ActivityOptions.makeBasic().setPendingIntentBackgroundActivityStartMode(android.app.ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED).toBundle()) }.onFailure { if (app != null) Apps.open(context, app) }
                    }.height(88.dp).padding(horizontal = 18.dp),
                    Arrangement.spacedBy(14.dp), Alignment.CenterVertically,
                ) {
                    Avatar(name, 44.dp)
                    Column(Modifier.weight(1f)) { T(name, 17, weight = 600, lines = 1); T(h.text, 16, lines = 1) }
                    T(clock(Instant.ofEpochMilli(h.at).atZone(ZoneId.systemDefault()).toLocalTime()), 14, Modifier.align(Alignment.Top).padding(top = 22.dp), 500)
                }
            }
        }
        if (HoldService.held.isNotEmpty()) T("Hold one down to always get that app right away.", 15, Modifier.padding(12.dp, 12.dp), 500)
        Column(Modifier.fillMaxWidth().padding(12.dp, 32.dp, 12.dp, 28.dp)) {
            T(if (Store.holding) "Next delivery" else "Holding is off", 17, weight = 500)
            if (Store.holding) T(clock(next.toLocalTime()), 54, Modifier.padding(top = 4.dp), 600, tight = -0.03f, line = 1.1f)
            Row(Modifier.padding(top = 14.dp), Arrangement.spacedBy(8.dp)) {
                Store.times.forEach { m ->
                    val t = LocalTime.of(m / 60, m % 60)
                    val isNext = Store.holding && t == next.toLocalTime()
                    Column(Modifier.weight(1f).tap(label = "Change this time") {
                        TimePickerDialog(context, android.R.style.Theme_DeviceDefault_Dialog_Alert, { _, h, min -> Store.deliverAt(Store.times - m + (h * 60 + min)) }, m / 60, m % 60, DateFormat.is24HourFormat(context)).also { state.dialog = it }.show()
                    }) {
                        Box(Modifier.fillMaxWidth().height(4.dp).background(if (isNext) Ember else if (Store.holding && t.isBefore(state.now.toLocalTime())) Color.White else Color(0x66FFFFFF)))
                        T(clock(t) + if (isNext) " next" else "", 15, Modifier.padding(top = 8.dp, bottom = 12.dp), 500, lines = 1)
                    }
                }
            }
        }
        PillButton(if (Store.holding) "Stop holding" else "Hold notifications", Modifier.fillMaxWidth()) { Store.hold(!Store.holding); HoldService.live?.hush() }
        Spacer(Modifier.height(12.dp))
        PillButton("Who may notify", Modifier.fillMaxWidth()) { state.go(Screen.Notify) }
        val names = Store.instant.map { p -> p to (state.apps.firstOrNull { it.id.packageName == p }?.label ?: p) }
        if (names.isNotEmpty()) {
            T("Always right away. Tap to hold again.", 15, Modifier.padding(12.dp, 24.dp, 12.dp, 4.dp), 500)
            names.forEach { (p, n) -> Box(Modifier.fillMaxWidth().tap(label = "Hold again") { Store.setInstant(p, false) }.height(48.dp).padding(horizontal = 12.dp), Alignment.CenterStart) { T(n, 18, weight = 600) } }
        }
    }
}

@Composable
fun FocusScreen(state: Launcher) {
    val context = LocalContext.current
    val clock = rememberClock()
    val end = Store.focusEnd
    val active = end > System.currentTimeMillis()
    var minutes by remember { mutableStateOf(25) }
    var tick by remember { mutableStateOf(0) }
    LaunchedEffect(end) { while (Store.focusEnd > System.currentTimeMillis()) { kotlinx.coroutines.delay(1000); tick++ }; if (Store.focusEnd != 0L) Focus.end(context) }
    val left = if (active) { tick; ((end - System.currentTimeMillis() + 59_999) / 60_000).toInt() } else minutes
    val target = if (active) ((end - System.currentTimeMillis()) / (Store.focusTotal * 60_000f)).coerceIn(0f, 1f) else 1f
    val part by animateFloatAsState(target, tween(900), label = "ring")
    val music = Tracks.firstOrNull { it.id == Store.focusMusic }
    // The dial takes on the picture of what is picked. The last one stays while it fades away again.
    var stain by remember { mutableStateOf(music) }
    if (music != null) stain = music
    val glow by animateFloatAsState(if (music != null) 1f else 0f, tween(700), label = "glow")
    val sounding = FocusMusic.playing.isNotEmpty()
    // It moves very slowly while there is music, like light on water. At rest nothing is drawn again.
    val sway = remember { androidx.compose.animation.core.Animatable(0f) }
    LaunchedEffect(sounding) { if (sounding && android.animation.ValueAnimator.areAnimatorsEnabled()) while (true) sway.animateTo(sway.value + 6.2832f, tween(26_000, easing = androidx.compose.animation.core.LinearEasing)) }
    // A taste of something ends when the owner leaves without starting.
    androidx.compose.runtime.DisposableEffect(Unit) { onDispose { if (!Focus.active) FocusMusic.stop(context) } }
    val choose = { t: Track? -> Store.focusMusic(t?.id.orEmpty()); if (t == null) FocusMusic.stop(context) else FocusMusic.play(context, t.id, taste = !Focus.active) }
    val words = @Composable {
        Title("Focus")
        val until = if (active) "Quiet until ${clock(Instant.ofEpochMilli(end).atZone(ZoneId.systemDefault()).toLocalTime())}." else "Put the world on hold for a while."
        // On its side there is only room for one line.
        T(if (sideways) until else "$until\nFavorites can still call.", if (sideways) 16 else 18, Modifier.padding(top = if (sideways) 2.dp else 8.dp), 500, center = true, line = 1.35f, lines = 2)
    }
    val ring = @Composable { shape: Modifier, digits: Int ->
        Box(
            shape.aspectRatio(1f).drawBehind {
                val w = 4.dp.toPx(); val s = Size(size.width - w, size.height - w); val o = Offset(w / 2, w / 2)
                drawArc(Color(0x2EFFFFFF), 0f, 360f, false, o, s, style = Stroke(w))
                drawArc(Ember, -90f, 360f * part, false, o, s, style = Stroke(w, cap = StrokeCap.Round))
            }.padding(18.dp).glass(200.dp, Accent.now.glass.copy(alpha = 0.2f)),
            Alignment.Center,
        ) {
            stain?.let { t -> if (glow > 0f) AnimatedContent(t, Modifier.fillMaxSize(), transitionSpec = { fadeIn(tween(700)) togetherWith fadeOut(tween(900)) }, label = "stain") { shown ->
                Box(Modifier.fillMaxSize().graphicsLayer { alpha = glow }.pictured(200.dp, rememberPicture(shown, deep = true), most = 0.30f, drift = { Offset(kotlin.math.cos(sway.value) * 0.05f, kotlin.math.sin(sway.value * 2) * 0.03f) }, amount = { 0.78f }) { 0f })
            } }
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Rolling("$left", digits, tight = -0.05f); T(if (left == 1) "minute" + (if (active) " left" else "") else if (active) "minutes left" else "minutes", 19, weight = 500)
            }
        }
    }
    val buttons = @Composable {
        if (active) {
            PillButton("Add 5 minutes", Modifier.widthIn(max = 260.dp).fillMaxWidth()) { Focus.extend(context, 5) }
            Box(Modifier.padding(top = if (sideways) 0.dp else 10.dp).tap { Focus.end(context) }.height(64.dp).padding(horizontal = 40.dp), Alignment.Center) { T("End early", 19, weight = 600) }
        } else {
            Row(Modifier.padding(bottom = if (sideways) 4.dp else 14.dp)) {
                for (m in listOf(15, 25, 45, 60)) Box(Modifier.tap { minutes = m }.size(68.dp, 48.dp), Alignment.Center) { T("$m", 20, weight = if (m == minutes) 600 else 400, color = if (m == minutes) Peach else Color.White) }
            }
            PillButton("Start", Modifier.widthIn(max = 260.dp).fillMaxWidth()) { Focus.start(context, minutes) }
            if (!state.canQuiet) Box(Modifier.height(if (sideways) 40.dp else 56.dp), Alignment.Center) {
                Box(Modifier.tap { context.go(Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS)) }.height(48.dp).padding(horizontal = 12.dp), Alignment.Center) { T("Allow it to silence the phone", 16, weight = 500) }
            }
        }
    }
    if (sideways) Row(Modifier.fillMaxSize().padding(24.dp, 8.dp), Arrangement.spacedBy(28.dp), Alignment.CenterVertically) {
        ring(Modifier.fillMaxHeight(), 88)
        Column(Modifier.weight(1f), Arrangement.Center, Alignment.CenterHorizontally) { words(); Spacer(Modifier.height(4.dp)); Music(music, sounding, 58.dp, choose); Spacer(Modifier.height(2.dp)); buttons() }
    } else Column(Modifier.fillMaxSize().padding(top = 30.dp, bottom = 22.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        words()
        Box(Modifier.weight(1f).padding(horizontal = 24.dp, vertical = 16.dp), Alignment.Center) { ring(Modifier.widthIn(max = 316.dp), 118) }
        Music(music, sounding, 82.dp, choose)
        // As tall with its buttons as without, so that nothing moves when a session starts.
        Column(Modifier.height(if (state.canQuiet) 156.dp else 200.dp).padding(horizontal = 24.dp), Arrangement.Bottom, Alignment.CenterHorizontally) { buttons() }
    }
}

private val pictures = HashMap<String, Pictured>()

@Composable
private fun rememberPicture(t: Track, deep: Boolean = false): Pictured {
    val res = LocalContext.current.resources
    return remember(t, deep) { pictures.getOrPut("${t.id} $deep") { Pictured(android.graphics.BitmapFactory.decodeResource(res, t.picture), android.graphics.BitmapFactory.decodeResource(res, if (deep) t.soft else t.hint)) } }
}

/** What to hear while focusing. Each is a piece of glass stained by its picture; the one that is picked comes into focus. */
@Composable
private fun Music(picked: Track?, sounding: Boolean, side: Dp, choose: (Track?) -> Unit) {
    val scroll = androidx.compose.foundation.lazy.rememberLazyListState(initialFirstVisibleItemIndex = (Tracks.indexOf(picked)).coerceAtLeast(0))
    androidx.compose.foundation.lazy.LazyRow(Modifier.fillMaxWidth(), scroll, androidx.compose.foundation.layout.PaddingValues(horizontal = 20.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        items(listOf<Track?>(null) + Tracks, key = { it?.id ?: "none" }) { t ->
            val on = t == picked
            val clear by animateFloatAsState(if (on) 1f else 0f, spring(0.9f, 90f), label = "clear")
            val swell by animateFloatAsState(if (on) 1f else 0f, spring(0.55f, 320f), label = "swell")
            Column(Modifier.width(side).semantics(mergeDescendants = true) { selected = on; role = androidx.compose.ui.semantics.Role.RadioButton }, horizontalAlignment = Alignment.CenterHorizontally) {
                val corner = side * 0.28f
                Box(
                    Modifier.size(side).graphicsLayer { val s = 0.93f + 0.07f * swell; scaleX = s; scaleY = s }.drawBehind {
                        // A fine line around the picked one, in the owner's color.
                        if (swell > 0.01f) { val o = 3.5.dp.toPx() * swell; drawRoundRect(Peach, Offset(-o, -o), Size(size.width + 2 * o, size.height + 2 * o), androidx.compose.ui.geometry.CornerRadius(corner.toPx() + o), Stroke(1.6.dp.toPx()), alpha = swell.coerceIn(0f, 1f)) }
                    }.tap(corner, label = "Choose") { choose(t) }.then(if (t == null) Modifier.glass(corner) else Modifier.pictured(corner, rememberPicture(t)) { clear }),
                    Alignment.Center,
                ) { if (t == null) Glyph("volume-off", side * 0.36f) else if (on) Bars(sounding) }
                T(t?.name ?: "No music", 13, Modifier.padding(top = 8.dp), if (on) 650 else 500, if (on) Peach else Color.White, lines = 1, center = true, least = 10)
            }
        }
    }
}

/** Three small bars that dance while it sounds, and lie still when it doesn't. */
@Composable
private fun Bars(on: Boolean) {
    val up by animateFloatAsState(if (on) 1f else 0f, tween(300), label = "bars")
    if (up <= 0.01f) return
    val time = androidx.compose.animation.core.rememberInfiniteTransition(label = "bars").animateFloat(0f, 6.2832f, androidx.compose.animation.core.infiniteRepeatable(tween(1500, easing = androidx.compose.animation.core.LinearEasing)), label = "time")
    Box(Modifier.size(38.dp).graphicsLayer { alpha = up }.clip(CircleShape).background(Color(0x66000A10)).drawBehind {
        val w = 3.4.dp.toPx()
        for (i in 0..2) { val h = size.height * (0.16f + 0.14f * (1 + kotlin.math.sin(time.value * (1 + i % 2) + i * 2.1f)) * up); val x = size.width / 2 + (i - 1) * 7.dp.toPx(); drawRoundRect(Color.White, Offset(x - w / 2, size.height / 2 - h / 2), Size(w, h), androidx.compose.ui.geometry.CornerRadius(w / 2)) }
    })
}

/**
 * Pulled down from the home screen, and in Dumbify OS from the top of any app: what you flip or slide, and below it what is waiting.
 * Once the list can't scroll further, [lift] and [drop] let the same finger push the whole page back up.
 */
@Composable
fun Controls(state: Launcher, open: Boolean, answer: String?, lift: (Float) -> Unit, drop: (Float) -> Unit, close: () -> Unit) {
    val context = LocalContext.current
    val audio = remember { context.getSystemService(AudioManager::class.java) }
    val max = remember { audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC).toFloat() }
    val cameras = remember { context.getSystemService(CameraManager::class.java) }
    val lamp = remember { runCatching { cameras.cameraIdList.firstOrNull { cameras.getCameraCharacteristics(it).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true } }.getOrNull() }
    val battery = remember(state.now) { context.getSystemService(BatteryManager::class.java).getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY) }
    // [each] is what a row of two gets: its own height, or on its side a share of the screen, so that everything fits.
    val switches = @Composable { each: Modifier, tile: Modifier ->
        Row(each, Arrangement.spacedBy(12.dp)) {
            Toggle("wifi", "Wi-Fi", state.wifi, tile.weight(1f)) { state.radio("wifi", !state.wifi, "svc wifi ${if (state.wifi) "disable" else "enable"}", Intent(Settings.Panel.ACTION_WIFI)) }
            Toggle("bluetooth", "Bluetooth", state.bluetooth, tile.weight(1f)) { state.radio("bluetooth", !state.bluetooth, "svc bluetooth ${if (state.bluetooth) "disable" else "enable"}", Intent(Settings.ACTION_BLUETOOTH_SETTINGS)) }
        }
        Row(each, Arrangement.spacedBy(12.dp)) {
            Toggle("plane", "Airplane", state.flight, tile.weight(1f)) { state.radio("flight", !state.flight, "cmd connectivity airplane-mode ${if (state.flight) "disable" else "enable"}", Intent(Settings.ACTION_AIRPLANE_MODE_SETTINGS)) }
            Toggle("flashlight", "Flashlight", state.torch, tile.weight(1f), lamp != null) { runCatching { cameras.setTorchMode(lamp!!, !state.torch); state.torch = !state.torch } }
        }
    }
    val calm = @Composable { shape: Modifier ->
        Column(shape, Arrangement.spacedBy(12.dp)) {
            Toggle("hourglass", "Focus", Focus.active, Modifier.fillMaxWidth().weight(1f), sub = if (Focus.active) "${(Store.focusEnd - System.currentTimeMillis() + 59_999) / 60_000} min left" else null) { state.go(Screen.Focus) }
            Toggle("moon", "Quiet", state.dnd, Modifier.fillMaxWidth().weight(1f)) {
                if (!state.canQuiet) context.go(Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS))
                else { if (state.dnd && Focus.active) Focus.end(context) else Focus.quiet(context, !state.dnd); state.dnd = !state.dnd }
            }
        }
    }
    val sliders = @Composable { shape: Modifier ->
        Row(shape, Arrangement.spacedBy(10.dp)) {
            Slider("sun", "Brightness", state.brightness, Modifier.weight(1f)) {
                if (Settings.System.canWrite(context)) {
                    Settings.System.putInt(context.contentResolver, Settings.System.SCREEN_BRIGHTNESS_MODE, Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL)
                    Settings.System.putInt(context.contentResolver, Settings.System.SCREEN_BRIGHTNESS, (it * 255).toInt().coerceIn(3, 255)); state.brightness = it; true
                } else { context.go(Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, Uri.parse("package:${context.packageName}"))); false }
            }
            Slider("volume-2", "Volume", audio.getStreamVolume(AudioManager.STREAM_MUSIC) / max, Modifier.weight(1f)) { audio.setStreamVolume(AudioManager.STREAM_MUSIC, Math.round(it * max), 0); true }
        }
    }
    // Every switch is the same size. The two sliders share the space of one, so they stand beside Focus and Quiet.
    val panel = @Composable { each: Dp ->
        Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp)) {
            switches(Modifier.height(each), Modifier.fillMaxHeight())
            Row(Modifier.height(each * 2 + 12.dp), Arrangement.spacedBy(12.dp)) { sliders(Modifier.weight(1f)); calm(Modifier.weight(1f).fillMaxHeight()) }
        }
    }
    val scroll = rememberScrollState()
    var lifting by remember { mutableStateOf(false) }
    val push = remember(lift, drop) {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (!lifting || source != NestedScrollSource.UserInput) return Offset.Zero
                lift(available.y); return Offset(0f, available.y) // once it moves, it follows the finger both ways
            }
            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                if (source != NestedScrollSource.UserInput || available.y >= 0f) return Offset.Zero
                lifting = true; lift(available.y); return Offset(0f, available.y)
            }
            override suspend fun onPreFling(available: Velocity): Velocity {
                if (!lifting) return Velocity.Zero
                lifting = false; drop(available.y); return available
            }
        }
    }
    val side = sideways
    if (open) Still()
    Column(Modifier.fillMaxSize().padding(0.dp, if (side) 4.dp else 18.dp, 0.dp, 10.dp), Arrangement.spacedBy(if (side) 6.dp else 12.dp)) {
        val inside = Modifier.padding(horizontal = 16.dp)
        if (side) Row(Modifier.weight(1f), Arrangement.spacedBy(16.dp)) {
            BoxWithConstraints(inside.weight(1f).fillMaxHeight()) { panel((maxHeight - 36.dp) / 4) }
            Column(Modifier.weight(1f).nestedScroll(push).verticalScroll(scroll).imePadding()) { Waiting(state, answer, close) }
        } else Column(Modifier.weight(1f).nestedScroll(push).verticalScroll(scroll).imePadding(), Arrangement.spacedBy(12.dp)) {
            Row(inside.fillMaxWidth().padding(10.dp, 0.dp, 10.dp, 6.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) { Title("Controls"); T("$battery% battery", 16, weight = 500) }
            Box(inside) { panel(84.dp) }
            Waiting(state, answer, close)
        }
        Box(Modifier.align(Alignment.CenterHorizontally).size(44.dp, 5.dp).clip(CircleShape).background(Color(0x80FFFFFF)))
    }
}

/**
 * While this is shown, swiping up from the bottom belongs to the page. Android's way home starts in the very same place, and takes
 * the finger first, unless its bar is out of sight. A second swipe still goes home, so nobody can get stuck.
 */
@Composable
private fun Still() {
    val view = androidx.compose.ui.platform.LocalView.current
    val window = (view.context as? android.app.Activity)?.window ?: return
    androidx.compose.runtime.DisposableEffect(window) {
        val bars = window.insetsController
        bars?.systemBarsBehavior = android.view.WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        bars?.hide(android.view.WindowInsets.Type.navigationBars())
        onDispose { bars?.show(android.view.WindowInsets.Type.navigationBars()) }
    }
}

/** Everything about Dumbify that isn't a control. */
@Composable
fun SettingsScreen(state: Launcher) {
    val context = LocalContext.current
    val role = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { state.reload() }
    val texts = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { state.reload() }
    val roles = remember { context.getSystemService(RoleManager::class.java) }
    val head = @Composable { t: String -> T(t, 16, Modifier.padding(24.dp, 18.dp, 24.dp, 2.dp), 600, Peach) }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp, 18.dp, 16.dp, 24.dp)) {
        Title("Settings", Modifier.padding(start = 10.dp, bottom = 18.dp))
        GlassSlider()
        head("Home screen")
        Check("Time and date", null, Store.showTime, 24.dp) { Store.showTime(!Store.showTime) }
        Check("Weather", null, Store.showWeather, 24.dp) { Store.showWeather(!Store.showWeather) }
        Check("Next event", null, Store.showEvent, 24.dp) { Store.showEvent(!Store.showEvent) }
        Check("Starred contacts", null, Store.showPeople, 24.dp) { Store.showPeople(!Store.showPeople) }
        Check("Ripple when touched", null, Store.ripple, 24.dp) { Store.ripple(!Store.ripple) }
        head("Look")
        Line("image", "Wallpaper", null) { state.go(Screen.Wallpaper) }
        Line("cloud-rain", "Weather", Store.place.ifEmpty { "Off" }) { state.go(Screen.Weather) }
        head("Peace")
        Line("message-circle", "Who may notify", if (Store.filter) "Phone, Messages and Utilities" else "Every app") { state.go(Screen.Notify) }
        Line("hourglass", "Quiet delivery", if (HoldService.live == null) "Not set up yet" else if (!Store.holding) "Off" else if (HoldService.held.isEmpty()) "On" else "On, ${HoldService.held.size} held") { state.go(Screen.Held) }
        Line("lock-keyhole", "Hidden apps", "Distractions stay out of the drawer") { state.go(Screen.Hidden) }
        Line("layout-grid", "App categories", if (Store.away.isEmpty()) "Hide a whole kind of app at once" else if (Store.away.size == 1) "1 category hidden" else "${Store.away.size} categories hidden") { state.go(Screen.Categories) }
        head("Phone")
        if (!state.isHome) Line("layout-grid", "Make this your home screen", "Android will ask you to confirm") { role.launch(roles.createRequestRoleIntent(RoleManager.ROLE_HOME)) }
        if (!state.isDialer) Line("phone", "Use Dumbify for calls", "Emergency calls keep Android's own screen") { role.launch(roles.createRequestRoleIntent(RoleManager.ROLE_DIALER)) }
        if (state.isDialer && !CallBanner.allowed(context)) Line("phone", "Use Dumbify's call banner", "Needs \"Display over other apps\"") { context.go(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${context.packageName}"))) }
        if (!state.canText) Line("message-circle", "Read and send texts here", "Your current messages app keeps working") { texts.launch(Texts.needs) }
        Line("settings", "Android settings", null) { context.go(Intent(Settings.ACTION_SETTINGS)) }
    }
}

@Composable
fun Line(glyph: String, title: String, sub: String?, onClick: () -> Unit) =
    Row(Modifier.fillMaxWidth().tap(onClick = onClick).height(68.dp).padding(horizontal = 24.dp), Arrangement.spacedBy(18.dp), Alignment.CenterVertically) {
        Glyph(glyph, 26.dp); Column { T(title, 18, weight = 600); if (sub != null) T(sub, 15, weight = 500) }
    }

@Composable
private fun Toggle(glyph: String, label: String, on: Boolean, modifier: Modifier, there: Boolean = true, sub: String? = null, onClick: () -> Unit) =
    Row(modifier.height(84.dp).tap(30.dp, onClick = onClick).glass(30.dp).padding(horizontal = 14.dp), Arrangement.spacedBy(11.dp), Alignment.CenterVertically) {
        val fill by animateColorAsState(if (on) Color.White else Color(0x2EFFFFFF), tween(260), label = "fill")
        val ink by animateColorAsState(if (on) Accent.now.ink else Color.White, tween(260), label = "ink")
        Box(Modifier.size(48.dp).clip(CircleShape).background(fill), Alignment.Center) { Glyph(glyph, 24.dp, ink) }
        Column { T(label, 16, weight = 600, lines = 1, least = 11); T(sub ?: if (!there) "Not available" else if (on) "On" else "Off", 14, weight = 500, lines = 1, least = 11) }
    }

@Composable
private fun Slider(glyph: String, label: String, start: Float, modifier: Modifier, set: (Float) -> Boolean) {
    var level by remember(start) { mutableFloatStateOf(start) }
    val move = { v: Float -> v.coerceIn(0f, 1f).let { if (set(it)) level = it } }
    val drawn by animateFloatAsState(level, spring(0.8f, 900f), label = "level")
    val jelly = rememberJelly()
    // Inside its range the bar only leans with the finger. Past either end it stretches after it.
    val lean = { c: androidx.compose.ui.input.pointer.PointerInputChange, h: Int, limit: Float ->
        val past = if (c.position.y < 0) c.position.y else if (c.position.y > h) c.position.y - h else 0f
        jelly.follow(Offset(0f, past + (c.position.y - c.previousPosition.y) * 1.6f), limit)
    }
    Box(
        modifier.fillMaxHeight().graphicsLayer { jelly.shape(this, 0.38f) }.glass(44.dp).clip(RoundedCornerShape(44.dp))
            .semantics { contentDescription = label; progressBarRangeInfo = ProgressBarRangeInfo(level, 0f..1f); setProgress { move(it); true } }
            .pointerInput(Unit) { detectTapGestures { move(1 - it.y / size.height) } }
            .pointerInput(Unit) { detectDragGestures(onDragEnd = jelly::letGo, onDragCancel = jelly::letGo) { c, _ -> c.consume(); move(1 - c.position.y / size.height); lean(c, size.height, 30.dp.toPx()) } }
            .drawBehind {
                // Light standing in glass, as in Parts.Slider of the system's apps: brighter toward its edge, with a thin shine on it.
                val end = size.height * (1 - drawn); val deep = 26.dp.toPx()
                drawRect(Color(0xC2E9F4F4), Offset(0f, end), Size(size.width, size.height - end))
                if (drawn > 0.01f && drawn < 0.995f) {
                    drawRect(androidx.compose.ui.graphics.Brush.verticalGradient(listOf(Color(0x73FFFFFF), Color(0x00FFFFFF)), end, end + deep), Offset(0f, end), Size(size.width, deep))
                    drawRect(Color(0xE6FFFFFF), Offset(0f, end), Size(size.width, 1.5.dp.toPx()))
                }
            },
        Alignment.BottomCenter,
    ) { Box(Modifier.offset(y = (-26).dp)) { Glyph(glyph, 28.dp, if (level > 0.2f) Color(0xFF06303D) else Color.White, 2.1f) } }
}

@Composable
fun WeatherScreen(state: Launcher) {
    val scope = rememberCoroutineScope()
    val focus = remember { FocusRequester() }
    var town by remember { mutableStateOf(Store.place) }
    var note by remember { mutableStateOf("") }
    val save = {
        if (town.isBlank()) { Store.setPlace("", ""); state.sky = null; state.go(Screen.Home) }
        else {
            note = "Looking it up"
            scope.launch {
                val hit = withContext(Dispatchers.IO) { runCatching { Weather.find(town.trim()) } }
                hit.getOrNull()?.let { (n, at) -> Store.setPlace(n, at); state.sky = null; state.loadSky(true); state.go(Screen.Home) }
                    ?: run { note = if (hit.isFailure) "Could not reach the weather service." else "No town by that name." }
            }
            Unit
        }
    }
    Column(Modifier.fillMaxSize().padding(16.dp, 18.dp), Arrangement.spacedBy(18.dp)) {
        Title("Weather", Modifier.padding(start = 10.dp))
        T("Type a town. Dumbify never asks for your location. Open-Meteo provides the forecast and will see the town and your IP address.", 17, Modifier.padding(horizontal = 12.dp), 500, line = 1.4f)
        LaunchedEffect(Unit) { focus.requestFocus() }
        Field(town, "Town", focus, save) { town = it }
        PillButton(if (town.isBlank()) "Turn weather off" else "Use this town", Modifier.fillMaxWidth(), save)
        if (note.isNotEmpty()) T(note, 17, Modifier.padding(horizontal = 12.dp), 500)
    }
}

@Composable
fun HiddenScreen(state: Launcher) = Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp, 18.dp, 16.dp, 24.dp)) {
    Title("Hidden apps", Modifier.padding(start = 10.dp))
    T("Still installed, just out of sight. Tap one to bring it back to the drawer.", 18, Modifier.padding(12.dp, 10.dp, 30.dp, 18.dp), 500, line = 1.4f)
    val list = state.apps.filter { !it.visible }.distinctBy { it.pkg }
    if (list.isEmpty()) T("Nothing is hidden.", 18, Modifier.padding(12.dp), 500)
    list.forEach { a -> Line("layout-grid", a.label, if (a.pkg in Store.hidden) "Hidden by you" else if (a.distracting) "Distraction" else "Hidden with ${a.category.label}") { Store.show(a.pkg, true) } }
}

@Composable
fun NotifyScreen(state: Launcher) {
    val context = LocalContext.current
    val list = remember(state.apps) { state.apps.distinctBy { it.pkg }.map { it to Rules.kind(context, it.pkg) }.sortedBy { it.second.ordinal } }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp, 18.dp, 16.dp, 24.dp)) {
        Title("Who may notify", Modifier.padding(start = 10.dp))
        T("Phone, Messages and Utilities are on. Everything else is off until you turn it on.", 18, Modifier.padding(12.dp, 10.dp, 30.dp, 18.dp), 500, line = 1.4f)
        if (HoldService.live == null) { PillButton("Allow access first", Modifier.fillMaxWidth()) { state.go(Screen.Held) }; Spacer(Modifier.height(12.dp)) }
        Check("Filter notifications", "${Store.dropped} turned away so far", Store.filter) { Store.filter(!Store.filter); HoldService.live?.hush() }
        for (kind in Kind.entries) {
            // Hidden apps appear only as a count, so this page doesn't become a list of distractions.
            val group = list.filter { it.second == kind && it.first.visible }
            if (group.isEmpty()) continue
            T(kind.label, 17, Modifier.padding(12.dp, 22.dp, 12.dp, 4.dp), 600, Peach)
            group.forEach { (app, k) -> val on = mayNotify(k, Store.notify[app.pkg]); Check(app.label, null, on) { Store.setNotify(app.pkg, !on) } }
        }
        val away = list.count { !it.first.visible && !mayNotify(it.second, Store.notify[it.first.pkg]) }
        if (away > 0) T("Hidden apps are also off ($away).", 16, Modifier.padding(12.dp, 20.dp), 500)
    }
}

@Composable
fun Check(title: String, sub: String?, on: Boolean, inset: Dp = 12.dp, flip: () -> Unit) =
    Row(Modifier.fillMaxWidth().tap(label = if (on) "Turn off" else "Turn on", onClick = flip).heightIn(min = 60.dp).padding(inset, 6.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) { T(title, 18, weight = 500, lines = 1); if (sub != null) T(sub, 15, lines = 2) }
        Box(Modifier.semantics { contentDescription = if (on) "On" else "Off" }) { Switch(on, flip) }
    }
