package org.dumbify.launcher

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

import android.text.format.DateFormat
import androidx.compose.foundation.Image
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.core.graphics.drawable.toBitmap
import java.time.LocalTime
import java.time.format.DateTimeFormatter

val Coral = Color(0xFFBF5238); val Teal = Color(0xFF1B7585); val Sand = Color(0xFF96692F)
val Indigo = Color(0xFF46609F); val Green = Color(0xFF37775A); val Slate = Color(0xFF4C6470)
/** Small headings, and rings and lines. Both follow the owner's colour in Dumbify OS. */
val Peach get() = Accent.now.light; val Ember get() = Accent.now.mark
private val palette = listOf(Coral, Teal, Sand, Indigo, Green, Slate)
private val glyphTint = mapOf(
    "phone" to Green, "message-circle" to Teal, "camera" to Slate, "image" to Sand, "calendar" to Coral, "notebook-pen" to Indigo,
    "clock" to Teal, "calculator" to Slate, "users" to Green, "cloud-rain" to Indigo, "mic" to Coral, "flashlight" to Sand,
    "folder" to Teal, "settings" to Slate, "crown" to Slate, "spade" to Green, "grid-3x3" to Indigo, "square-stack" to Sand, "layout-grid" to Indigo,
    "music" to Coral, "sim" to Sand, "volume-2" to Indigo, "voice" to Coral, "list" to Green, "store" to Indigo,
)
fun tintFor(name: String) = palette[Math.floorMod(name.hashCode(), palette.size)]

@OptIn(ExperimentalTextApi::class)
val Figtree = FontFamily(listOf(400, 500, 600).map { Font(R.font.figtree, FontWeight(it), variationSettings = FontVariation.Settings(FontVariation.weight(it))) })

@Composable
fun T(text: String, size: Int, modifier: Modifier = Modifier, weight: Int = 400, color: Color = Color.White, lines: Int = Int.MAX_VALUE, center: Boolean = false, tight: Float = 0f, line: Float = 1.25f, /** Shrinks as far as this before it is ever cut off. */ least: Int = size) =
    BasicText(
        text, modifier, maxLines = lines, overflow = TextOverflow.Ellipsis, autoSize = if (least < size) TextAutoSize.StepBased(least.sp, size.sp, 0.5.sp) else null,
        style = TextStyle(
            color = color, fontFamily = Figtree, fontSize = size.sp, fontWeight = FontWeight(weight), letterSpacing = tight.em, lineHeight = line.em,
            textAlign = if (center) TextAlign.Center else TextAlign.Start, shadow = Shadow(Color(0x2E00141E), blurRadius = 16f),
        ),
    )

@Composable
fun Title(text: String, modifier: Modifier = Modifier) = T(text, 44, modifier, 600, tight = -0.02f, line = 1.1f, lines = 1)

@Composable
fun Glyph(name: String, size: Dp, color: Color = Color.White, width: Float = 1.75f) {
    val parts = remember(name) { Glyphs.getValue(name).map { it to PathParser().parsePathString(it.path).toPath() } }
    Spacer(Modifier.size(size).drawBehind {
        scale(this.size.width / 24f, pivot = androidx.compose.ui.geometry.Offset.Zero) {
            for ((part, path) in parts) {
                if (part.fill > 0f) drawPath(path, color, alpha = part.fill)
                if (part.edge) drawPath(path, color, style = Stroke(width, cap = StrokeCap.Round, join = StrokeJoin.Round))
            }
        }
    })
}

/** How far something is pressed in, from 0 to 1. Springs back when let go. */
@Composable
fun rememberPress(source: MutableInteractionSource): () -> Float {
    val down by source.collectIsPressedAsState()
    val press = animateFloatAsState(if (down) 1f else 0f, if (down) tween(90) else spring(0.45f, 420f), label = "press")
    return { press.value }
}

/** Light that follows the shape of the thing being pressed, in place of Android's square highlight. */
fun Modifier.glow(radius: Dp, press: () -> Float) = drawWithContent {
    drawContent()
    val p = press().coerceIn(0f, 1f)
    if (p > 0f) drawRoundRect(Color.White, alpha = 0.16f * p, cornerRadius = CornerRadius(minOf(radius.toPx(), size.minDimension / 2)))
}

fun Modifier.sink(press: () -> Float, by: Float = 0.06f) = graphicsLayer { val s = 1f - by * press(); scaleX = s; scaleY = s }

/** Put this before .glass() or .tile(), so the whole surface moves. [radius] shapes the highlight. */
@Composable
fun Modifier.tap(radius: Dp? = null, label: String? = null, long: (() -> Unit)? = null, longLabel: String? = null, onClick: () -> Unit): Modifier {
    val source = remember { MutableInteractionSource() }
    val press = rememberPress(source)
    return (if (radius == null) Modifier else Modifier.jelly()).let { this.then(it) }.sink(press, if (radius == null) 0.04f else 0.05f)
        .then(if (radius == null) Modifier.graphicsLayer { alpha = 1f - 0.3f * press().coerceIn(0f, 1f) } else Modifier.glow(radius, press))
        .combinedClickable(source, null, onClickLabel = label, role = Role.Button, onLongClick = long, onLongClickLabel = longLabel, onClick = onClick)
}

@Composable
fun GlassButton(glyph: String, label: String, size: Dp = 52.dp, tint: Color = Tint, ink: Color = Color.White, onClick: () -> Unit) =
    Box(Modifier.size(size).tap(size / 2, onClick = onClick).says(label).glass(size / 2, tint), Alignment.Center) { Glyph(glyph, size * 0.38f, ink) }

/** A label for screen readers. */
fun Modifier.says(text: String) = semantics { contentDescription = text }

@Composable
fun PillButton(text: String, modifier: Modifier = Modifier, onClick: () -> Unit) =
    Box(modifier.height(64.dp).tap(32.dp, onClick = onClick).glass(32.dp), Alignment.Center) { T(text, 19, weight = 600) }

@Composable
fun Tile(glyph: String, size: Dp, color: Color = glyphTint[glyph] ?: Slate) =
    Box(Modifier.size(size).tile(size * 0.3f, color), Alignment.Center) { Glyph(glyph, size * 0.46f) }

@Composable
fun AppTile(app: App, size: Dp, press: () -> Float = { 0f }) = Box(Modifier.sink(press, 0.1f).glow(size * 0.3f, press)) { AppFace(app, size) }

@Composable
private fun AppFace(app: App, size: Dp) {
    if (app.glyph != null) return Tile(app.glyph, size)
    val px = 192
    if (app.mono != null) {
        val image = remember(app.key) { app.mono.toBitmap(px, px).asImageBitmap() }
        Box(Modifier.size(size).tile(size * 0.3f, tintFor(app.key)), Alignment.Center) {
            Image(image, null, Modifier.size(size * 1.25f), colorFilter = ColorFilter.tint(Color.White))
        }
    } else {
        val image = remember(app.key) { app.icon.toBitmap(px, px).asImageBitmap() }
        val average = remember(app.key) { Color(android.graphics.Bitmap.createScaledBitmap(app.icon.toBitmap(16, 16), 1, 1, true).getPixel(0, 0)).copy(alpha = 1f) }
        Image(image, null, Modifier.size(size).seen(size * 0.3f, average).clip(RoundedCornerShape(size * 0.3f)))
    }
}

@Composable
fun AppCell(app: App, size: Dp, modifier: Modifier = Modifier, label: Boolean = true, quiet: Boolean = false, long: (() -> Unit)? = null, longLabel: String = "", onClick: () -> Unit) {
    val source = remember { MutableInteractionSource() }
    val press = rememberPress(source)
    Column(
        modifier.combinedClickable(source, null, onClickLabel = "Open", role = Role.Button, onLongClick = long, onLongClickLabel = longLabel, onClick = onClick)
            .then(if (label) Modifier else Modifier.says(app.label)),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        AppTile(app, size, press)
        if (label) {
            // The dock has no labels, so an icon loses its own on the way in.
            val show by animateFloatAsState(if (quiet) 0f else 1f, tween(140), label = "name")
            Spacer(Modifier.height(7.dp)); T(app.label, 14, Modifier.graphicsLayer { alpha = show }, weight = 500, lines = 1, center = true, least = 11)
        }
    }
}

@Composable
fun Avatar(name: String, size: Dp, color: Color = tintFor(name)) =
    Box(Modifier.size(size).tile(size / 2, color).clearAndSetSemantics {}, Alignment.Center) {
        T(name.trim().take(1).uppercase(), (size.value * 0.42f).toInt(), weight = 600)
    }

@Composable
fun rememberClock(bare: Boolean = false): (LocalTime) -> String {
    val context = LocalContext.current
    val day = DateFormat.is24HourFormat(context)
    return remember(day, bare) { DateTimeFormatter.ofPattern(if (day) "H:mm" else if (bare) "h:mm" else "h:mm a").let { f -> { t: LocalTime -> f.format(t).lowercase() } } }
}

/** Each digit rolls on its own when it changes. */
@Composable
fun Rolling(text: String, size: Int, modifier: Modifier = Modifier, tight: Float = 0f) = Row(modifier.clearAndSetSemantics { contentDescription = text }) {
    text.forEachIndexed { i, c ->
        AnimatedContent(c, transitionSpec = {
            (slideInVertically(spring(0.8f, 300f)) { it / 3 } + fadeIn(tween(220))) togetherWith (slideOutVertically(tween(180)) { -it / 3 } + fadeOut(tween(140))) using SizeTransform(false)
        }, label = "digit$i") { T(it.toString(), size, weight = 600, tight = tight, line = 1f, lines = 1) }
    }
}

/** Fades and floats in once, slightly later for each step. */
@Composable
fun Modifier.arrive(step: Int): Modifier {
    val p = remember { Animatable(0f) }
    LaunchedEffect(Unit) { delay(35L * step); p.animateTo(1f, spring(0.9f, 220f)) }
    return graphicsLayer { alpha = p.value.coerceIn(0f, 1f); translationY = (1 - p.value) * 22.dp.toPx() }
}

class Action(val glyph: String, val title: String, val run: () -> Unit)
class Sheet(val title: String, val actions: List<Action>)

/** The dimming fades in place while the panel slides up from below the screen. Drag it down, or tap outside, to close. */
@Composable
fun SheetHost(sheet: Sheet?, below: GraphicsLayer, cover: (Boolean, Boolean) -> Unit, close: () -> Unit) {
    var last by remember { mutableStateOf(sheet) }
    if (sheet != null) last = sheet
    val dim by animateFloatAsState(if (sheet != null) 1f else 0f, tween(if (sheet != null) 260 else 200), label = "dim")
    val rise = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(sheet != null) { rise.animateTo(if (sheet != null) 1f else 0f, if (sheet != null) spring(0.82f, 330f) else tween(220)) }
    val s = last
    val up = s != null && !(sheet == null && dim == 0f && rise.value <= 0f)
    SideEffect { cover(up, sheet != null) }
    if (s == null || !up) return
    val wide = sideways
    BackHandler(sheet != null, close)
    Box(Modifier.fillMaxSize().drawBehind { drawRect(Color(0xFF04161E), alpha = 0.32f * dim) }.then(if (sheet != null) Modifier.pointerInput(Unit) { detectTapGestures { close() } } else Modifier))
    Box(Modifier.fillMaxSize(), Alignment.BottomCenter) {
        val mirror = remember { Mirror() }.also { it.motion = { rise.value } }
        CompositionLocalProvider(LocalMirror provides mirror, LocalBelow provides below, LocalBelowAt provides androidx.compose.ui.geometry.Offset.Zero) {
            Column(
                Modifier.graphicsLayer { translationY = (1f - rise.value) * (size.height + 24.dp.toPx()) }.mirrorRoot(mirror).padding(16.dp).navigationBarsPadding().widthIn(max = 480.dp).fillMaxWidth()
                    .pointerInput(Unit) { detectTapGestures { } }
                    .pointerInput(Unit) {
                        val back = { scope.launch { rise.animateTo(1f, spring(0.8f, 400f)) }; Unit }
                        detectVerticalDragGestures(onDragEnd = { if (rise.value < 0.7f) close() else back() }, onDragCancel = back) { c, d -> c.consume(); scope.launch { rise.snapTo((rise.value - d / size.height).coerceIn(0f, 1f)) } }
                    }
                    .glass(36.dp, Accent.now.glass.copy(alpha = 0.6f)).padding(vertical = 14.dp),
            ) {
                T(s.title, 20, Modifier.padding(24.dp, 10.dp), 600, lines = 1)
                s.actions.forEach { a ->
                    Row(Modifier.fillMaxWidth().tap(20.dp) { close(); a.run() }.height(if (wide) 48.dp else 58.dp).padding(horizontal = 24.dp), Arrangement.spacedBy(18.dp), Alignment.CenterVertically) { Glyph(a.glyph, 22.dp); T(a.title, 18, weight = 500) }
                }
            }
        }
    }
}
