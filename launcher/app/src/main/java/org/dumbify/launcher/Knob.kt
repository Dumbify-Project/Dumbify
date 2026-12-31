package org.dumbify.launcher

import android.graphics.RenderEffect
import android.graphics.RuntimeShader
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.min
import kotlin.math.sqrt
import kotlin.math.tanh

/** The same lens as Knob.java in vendor-extra/apps/DumbifyLook. Keep the two alike. */
private const val DROP = """
uniform shader content;
uniform float2 mid; uniform float2 h; uniform float dp; uniform float lift; uniform float small;
float sd(float2 p) {
    float r = min(h.x, h.y);
    float2 q = abs(p) - h + r;
    return min(max(q.x, q.y), 0.0) + length(max(q, 0.0)) - r;
}
// Light through a rounded rim, by Snell's law: it reads nearer the middle, so what lies behind opens out toward the sides. Line for
// line from Glassparency (snellPull in v2/engine). [t] is how far inside the edge, and rim is its width and height.
float pull(float t, float2 rim) {
    if (t >= rim.x) return 0.0;
    float x = clamp(t / rim.x, 0.02, 1.0), a = 1.0 - x, q = max(1.0 - pow(a, 4.0), 1e-5);
    float height = rim.y * pow(q, 0.25), slope = rim.y * pow(q, -0.75) * a * a * a / rim.x, i = atan(slope);
    return height * tan(i - asin(sin(i) / 1.8));
}
// Everything inside a little smaller, squeezed just before the edge and never past it (glassLiveBend there). [r] is 1 at the edge.
float smaller(float r, float k) {
    float knee = 0.88 * k;
    if (r < knee) return r / k;
    float t = (r - knee) / (1.0 - knee);
    return 0.88 + 0.12 * (1.0 - (1.0 - t) * (1.0 - t));
}
half4 main(float2 xy) {
    float2 p = xy - mid;
    float d = sd(p);
    float a = 1.0 - smoothstep(-0.7, 0.7, d);
    float shade = 0.20 * lift * exp(-max(sd(p - float2(0.0, 3.0 * dp)), 0.0) / (5.0 * dp));
    if (a <= 0.0) return half4(0.0, 0.0, 0.0, half(shade));
    float2 e = float2(0.5, 0.0);
    float2 n = float2(sd(p + e.xy) - sd(p - e.xy), sd(p + e.yx) - sd(p - e.yx));
    n /= max(length(n), 0.001);
    float t = clamp(1.0 + d / (12.0 * dp), 0.0, 1.0);
    // The rim opens what is behind it out toward the sides, and inside everything is a little smaller.
    float deep = min(h.x, h.y), r = clamp(1.0 + d / deep, 0.0, 1.0);
    float2 q = p + mid + n * ((smaller(r, 1.0 - small * lift) - r) * deep - pull(-d, float2(min(12.0 * dp, deep * 0.6), 10.0 * dp)) * lift);
    float2 split = n * t * t * 1.1 * dp * lift;
    half4 c = content.eval(q);
    c.r = content.eval(q + split).r;
    c.b = content.eval(q - split).b;
    // Light from the upper left, caught again on the far side.
    float facing = dot(n, float2(-0.5, -0.866));
    facing *= facing;
    c = mix(c, half4(1.0), half(lift * (0.05 + 0.10 * t * t * facing)));
    float line = 1.0 - smoothstep(0.0, 1.0 * dp, abs(d + 0.7 * dp));
    c = mix(c, half4(1.0), half(line * lift * (0.20 + 0.60 * facing)));
    return half4(c.rgb * half(a), c.a * half(a) + half(shade * (1.0 - a)));
}
"""

/**
 * Where the knob of a tab bar is. At rest it is a soft pale pill. Touched, it lifts off the bar as a drop of clear glass, follows the
 * finger, stretches with its speed and bends what is under it, then flies to the nearest page and settles. The numbers come from
 * Glassparency (TabBar.jsx).
 */
class Knob {
    var at by mutableFloatStateOf(Float.NaN); private set
    var speed = 0f; private set
    var lift by mutableFloatStateOf(0f); private set
    var grip by mutableFloatStateOf(0f); private set
    var held by mutableStateOf(false)
    var to by mutableFloatStateOf(0f)

    fun put(x: Float) { at = x; to = x; speed = 0f; lift = 0f; grip = 0f }
    val resting get() = !held && at == to && lift == 0f && grip == 0f

    fun step(dt: Float, near: Float) {
        val stiff = if (held) 900f else 260f
        val damp = 2 * (if (held) 0.9f else 0.62f) * sqrt(stiff)
        var x = at; var left = dt
        while (left > 0f) { val t = min(0.002f, left); speed += ((to - x) * stiff - speed * damp) * t; x += speed * t; left -= 0.002f }
        // It stays glass until it has nearly landed.
        val up = held || abs(x - to) > near
        lift += ((if (up) 1f else 0f) - lift) * (1f - exp(-dt / (if (up) 0.05f else 0.09f)))
        grip += ((if (held) 1f else 0f) - grip) * (1f - exp(-dt / 0.07f))
        if (!held && abs(x - to) < 0.3f && abs(speed) < 6f && lift < 0.004f && grip < 0.004f) put(to) else at = x
    }
}

/** Keeps a knob moving for as long as it has somewhere to go. */
@Composable
private fun Move(knob: Knob, still: Boolean) {
    val density = LocalDensity.current.density
    LaunchedEffect(knob.held, knob.to) {
        if (knob.at.isNaN()) return@LaunchedEffect
        if (still) { knob.put(knob.to); return@LaunchedEffect }
        var last = 0L
        while (!knob.resting) withFrameNanos { knob.step(if (last == 0L) 0.008f else ((it - last) / 1e9f).coerceAtMost(0.05f), 4 * density); last = it }
    }
}

/**
 * Draws what follows it twice: as it is outside the knob, and, with [inside] set, the way it looks through the knob.
 * [wider] and [taller] are its size while held, against [rest].
 */
@Composable
private fun Modifier.knob(knob: Knob, inside: BooleanArray, wider: Float, taller: Float, small: Float, /** It lies on a pane, not on the page. */ pane: Boolean = false, rest: androidx.compose.ui.graphics.drawscope.DrawScope.() -> Size): Modifier {
    val lens = remember { RuntimeShader(DROP) }
    val layer = rememberGraphicsLayer()
    val behind = rememberWallpaper()
    val path = remember { Path() }
    var spot by remember { mutableStateOf(Offset.Zero) }
    val tint = Tint
    return onGloballyPositioned { spot = it.positionInWindow() }.drawWithContent {
        if (knob.at.isNaN()) { drawContent(); return@drawWithContent }
        val at = knob.at; val lift = knob.lift; val still = rest()
        val grow = min(0.55f, abs(knob.speed) / density * 0.0009f * (0.4f + 0.6f * lift) * 0.1f); val s = 1f + 0.1f * lift
        val w = still.width * s * (1f + (wider / 1.1f - 1f) * knob.grip) * (1f + grow)
        val h = still.height * s * (1f + (taller / 1.1f - 1f) * knob.grip) / sqrt(1f + grow)
        val box = Rect(Offset(at - w / 2, (size.height - h) / 2), Size(w, h))
        path.reset(); path.addRoundRect(RoundRect(box, CornerRadius(min(w, h) / 2)))
        clipPath(path, ClipOp.Difference) { this@drawWithContent.drawContent() }
        val seen = { inside[0] = true; this@drawWithContent.drawContent(); inside[0] = false }
        if (lift < 0.004f) clipPath(path) { seen() }
        else {
            val room = 24.dp.toPx(); val left = floor(box.left - room); val top = floor(box.top - room)
            val sheet = Size(ceil(w + 2 * room) + 1, ceil(h + 2 * room) + 1)
            layer.record(IntSize(sheet.width.toInt(), sheet.height.toInt())) {
                behind(this@drawWithContent, spot + Offset(left, top), sheet)
                if (pane) {
                    // What the pane adds to the wallpaper (PANE in Glass.kt): its tint, and past the middle its milk.
                    val milk = (Store.glass * 2f - 1f).coerceIn(0f, 1f)
                    this@drawWithContent.drawRect(tint, Offset.Zero, sheet)
                    if (milk > 0f) this@drawWithContent.drawRect(Color(0.38f, 0.48f, 0.52f), Offset.Zero, sheet, alpha = 0.38f * milk)
                }
                this@drawWithContent.translate(-left, -top) { seen() }
            }
            lens.setFloatUniform("mid", at - left, size.height / 2 - top)
            lens.setFloatUniform("h", w / 2, h / 2)
            lens.setFloatUniform("dp", density)
            lens.setFloatUniform("lift", lift)
            lens.setFloatUniform("small", small)
            layer.renderEffect = RenderEffect.createRuntimeShaderEffect(lens, "content").asComposeRenderEffect()
            translate(left, top) { drawLayer(layer) }
        }
    }
}

/** On and off. The knob can be tapped or pulled across, and the color follows it. */
@Composable
fun Switch(on: Boolean, flip: () -> Unit) {
    val knob = remember { Knob() }
    val haptics = LocalHapticFeedback.current
    val still = remember { !android.animation.ValueAnimator.areAnimatorsEnabled() }
    val inside = remember { booleanArrayOf(false) }
    val now by rememberUpdatedState(on)
    val change by rememberUpdatedState(flip)
    val density = LocalDensity.current.density
    val lo = 20.25f * density; val hi = (63 - 20.25f) * density
    LaunchedEffect(on, knob.held) { if (!knob.held) { if (knob.at.isNaN()) knob.put(if (on) hi else lo) else knob.to = if (on) hi else lo } }
    Move(knob, still)
    val main = Accent.now.main
    Box(
        Modifier.size(63.dp, 32.dp).pointerInput(density) {
            awaitEachGesture {
                val down = awaitFirstDown(); down.consume()
                val from = knob.at; var moved = false; var ok = false
                knob.to = from; knob.held = true
                while (true) {
                    val c = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                    if (!c.pressed) { ok = !c.isConsumed; c.consume(); break }
                    val d = c.position - down.position
                    // Up or down is the page's.
                    if (!moved && (c.isConsumed || abs(d.y) > viewConfiguration.touchSlop && abs(d.y) > abs(d.x))) break
                    if (abs(d.x) > 4 * density) moved = true
                    if (moved) { knob.to = band(from + d.x, lo, hi, density); c.consume() }
                }
                val to = if (!ok) now else if (moved) knob.at > (lo + hi) / 2 else !now
                knob.held = false
                if (to != now) { haptics.performHapticFeedback(if (to) HapticFeedbackType.ToggleOn else HapticFeedbackType.ToggleOff); change() }
            }
        }.knob(knob, inside, 1.6f, 1.6f, 0.25f) { Size(36.5f * density, 24 * density) }.drawWithContent {
            val x = if (knob.at.isNaN()) (if (now) 1f else 0f) else ((knob.at - lo) / (hi - lo)).coerceIn(0f, 1f)
            val high = 28.dp.toPx()
            drawRoundRect(androidx.compose.ui.graphics.lerp(Color(0x33FFFFFF), main, x), Offset(0f, (size.height - high) / 2), Size(size.width, high), CornerRadius(high / 2))
            if (inside[0] && knob.lift < 1f) drawRect(Color.White, Offset(-size.width, -size.height), size * 3f, alpha = 1f - knob.lift)
        },
    )
}

/** A thin line with a glass knob. [past] hears how far the finger is beyond an end, and 0 when it is back or gone. */
@Composable
fun ThinSlider(value: Float, modifier: Modifier = Modifier, past: (Float) -> Unit = {}, set: (Float) -> Unit) {
    val knob = remember { Knob() }
    val still = remember { !android.animation.ValueAnimator.areAnimatorsEnabled() }
    val inside = remember { booleanArrayOf(false) }
    val now by rememberUpdatedState(value)
    val change by rememberUpdatedState(set)
    val beyond by rememberUpdatedState(past)
    val density = LocalDensity.current.density
    var wide by remember { mutableFloatStateOf(0f) }
    val half = 18 * density
    val light = Accent.now.light
    fun x(v: Float) = half + v * (wide - 2 * half)
    LaunchedEffect(value, wide, knob.held) { if (wide > 0f && !knob.held) { if (knob.at.isNaN()) knob.put(x(value)) else knob.to = x(value) } }
    Move(knob, still)
    Box(
        modifier.fillMaxWidth().height(44.dp).onSizeChanged { wide = it.width.toFloat() }.pointerInput(density) {
            awaitEachGesture {
                val down = awaitFirstDown(); down.consume()
                // Taken where it is, or it comes to the finger.
                val from = if (abs(down.position.x - knob.at) <= half) knob.at else down.position.x
                var ours = false; var ok = false
                knob.to = from; knob.held = true
                val move = { to: Float -> change(((to - half) / (wide - 2 * half)).coerceIn(0f, 1f)); knob.to = band(to, x(0f), x(1f), density); beyond(if (to < 0f) to else if (to > wide) to - wide else 0f) }
                while (true) {
                    val c = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                    if (!c.pressed) { ok = !c.isConsumed; c.consume(); break }
                    val d = c.position - down.position
                    if (!ours && (c.isConsumed || abs(d.y) > viewConfiguration.touchSlop && abs(d.y) > abs(d.x))) break
                    if (abs(d.x) > 4 * density) ours = true
                    if (ours) { move(from + d.x); c.consume() }
                }
                if (ok && !ours) move(from)
                beyond(0f); knob.held = false; knob.to = x(now)
            }
        }.knob(knob, inside, 1.58f, 1.58f, 0f, pane = true) { Size(36 * density, 24 * density) }.drawWithContent {
            val r = 3 * density; val y = size.height / 2
            drawRoundRect(Color(0x4DFFFFFF), Offset(0f, y - r), Size(size.width, 2 * r), CornerRadius(r))
            drawRoundRect(light, Offset(0f, y - r), Size((if (knob.at.isNaN()) x(now) else knob.at).coerceIn(2 * r, size.width), 2 * r), CornerRadius(r))
            if (inside[0] && knob.lift < 1f) drawRect(Color.White, Offset(-size.width, -size.height), size * 3f, alpha = 1f - knob.lift)
        },
    )
}

/** Past either end it follows ever less. */
private fun band(x: Float, lo: Float, hi: Float, density: Float): Float {
    val far = 18 * density; val slack = 40 * density
    return if (x < lo) lo - far * tanh((lo - x) / slack) else if (x > hi) hi + far * tanh((x - hi) / slack) else x
}

class Tab(val glyph: String, val name: String)

/** The pages of one screen, side by side at the bottom, where a thumb reaches them. */
@Composable
fun TabBar(tabs: List<Tab>, picked: Int, modifier: Modifier = Modifier, pick: (Int) -> Unit) {
    val knob = remember { Knob() }
    val haptics = LocalHapticFeedback.current
    val density = LocalDensity.current.density
    val choose by rememberUpdatedState(pick)
    val now by rememberUpdatedState(picked)
    val still = remember { !android.animation.ValueAnimator.areAnimatorsEnabled() }
    var wide by remember { mutableFloatStateOf(0f) }
    fun middle(i: Int) = (i + 0.5f) * wide / tabs.size
    LaunchedEffect(picked, wide) { if (wide > 0f && !knob.held) { if (knob.at.isNaN() || still) knob.put(middle(picked)) else knob.to = middle(picked) } }
    Move(knob, still)

    val inside = remember { booleanArrayOf(false) }
    val ink = remember { Paint() }
    val light = Accent.now.light
    Box(
        modifier.fillMaxWidth().height(64.dp).onSizeChanged { wide = it.width.toFloat() }
            .pointerInput(tabs.size) {
                awaitEachGesture {
                    val down = awaitFirstDown(); down.consume()
                    fun follow(x: Float) { knob.to = band(x, middle(0), middle(tabs.size - 1), density) }
                    fun over() = (knob.to * tabs.size / wide).toInt().coerceIn(tabs.indices)
                    follow(down.position.x); knob.held = true
                    var near = over(); var ok = false
                    while (true) {
                        val c = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                        if (!c.pressed) { ok = true; c.consume(); break }
                        if (c.positionChange() != Offset.Zero) { follow(c.position.x); c.consume() }
                        if (over() != near) { near = over(); haptics.performHapticFeedback(HapticFeedbackType.SegmentTick) }
                    }
                    knob.held = false
                    val to = if (ok) over() else now
                    knob.to = middle(to)
                    if (ok) choose(to)
                }
            }
            .graphicsLayer { val s = 1f + 0.018f * knob.grip; scaleX = s; scaleY = s }
            .knob(knob, inside, 1.17f, 1.42f, 0.10f) { Size(size.width / tabs.size - 8.dp.toPx(), size.height - 8.dp.toPx()) }
            .glass(32.dp)
            .drawWithContent {
                if (!inside[0]) { drawContent(); return@drawWithContent }
                drawRoundRect(Color.White, alpha = 0.20f - 0.14f * knob.lift, cornerRadius = CornerRadius(size.height / 2))
                // The accent is exactly where the knob is, even halfway across a sign.
                ink.colorFilter = ColorFilter.tint(light)
                drawContext.canvas.saveLayer(Rect(Offset.Zero, size), ink)
                drawContent()
                drawContext.canvas.restore()
            },
    ) {
        Row(Modifier.fillMaxSize()) {
            tabs.forEachIndexed { i, t ->
                Column(
                    Modifier.weight(1f).fillMaxHeight().clearAndSetSemantics { contentDescription = t.name; role = Role.Tab; selected = i == picked; onClick { choose(i); true } },
                    Arrangement.Center, Alignment.CenterHorizontally,
                ) { Glyph(t.glyph, 23.dp); T(t.name, 13, weight = 600, lines = 1) }
            }
        }
    }
}
