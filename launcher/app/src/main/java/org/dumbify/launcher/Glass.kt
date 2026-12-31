package org.dumbify.launcher

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Matrix
import android.graphics.RenderEffect
import android.graphics.RuntimeShader
import android.graphics.Shader
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.toSize
import androidx.compose.ui.platform.LocalDensity

/**
 * The glass is cheap on purpose. The launcher draws its own wallpaper, so each panel samples
 * that image (and a copy blurred ahead of time) instead of capturing and blurring the screen.
 */
class Wall(val image: Bitmap, blurred: Bitmap, /** Patterns turn with the phone. Photos have a right way up. */ val turns: Boolean = false, context: android.content.Context? = null, scene: org.dumbify.moving.Moving.Scene? = null) {
    var sharp = shader(image, 1144f / image.width); private set
    var soft = shader(blurred, 1144f / blurred.width); private set
    /** Changes with every new picture. Whatever reads it while drawing is drawn again. */
    var beat by androidx.compose.runtime.mutableIntStateOf(0); private set
    val moving = if (context != null && scene != null) org.dumbify.moving.Moving(context, scene, ::next) else null

    private fun next() {
        val m = moving ?: return; val a = m.clear() ?: return; val b = m.hazy() ?: return
        sharp = shader(a, 1144f / a.width); soft = shader(b, 1144f / b.width); beat++
    }

    private fun shader(bitmap: Bitmap, scale: Float) = BitmapShader(bitmap, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply {
        filterMode = BitmapShader.FILTER_MODE_LINEAR
        setLocalMatrix(Matrix().apply { setScale(scale, scale) })
    }
}

/** Rings that spread slowly through the wallpaper from a touch. Draws only while they move, and the owner can turn it off. */
class Water {
    var at by mutableStateOf(Offset.Zero); private set
    val age = Animatable(1f)
    suspend fun drop(where: Offset) { if (!Store.ripple) return; at = where; age.snapTo(0f); age.animateTo(1f, tween(3800, easing = CubicBezierEasing(0.25f, 0.4f, 0.7f, 0.9f))) }
}
val LocalWater = staticCompositionLocalOf { Water() }

val LocalWall = staticCompositionLocalOf<Wall> { error("no wallpaper") }
/** Moves the ripple centre, in design units (the screen is 412 x 915). */
val LocalWallShift = staticCompositionLocalOf<() -> Offset> { { Offset.Zero } }

// The image is 1144 x 2150 px: a 412 x 915 screen at 2x with an 80-unit margin on each side.
private const val MAP = "uniform float2 origin; uniform float2 center; uniform float k; uniform float2 shift; uniform float turn; uniform float4 drop; uniform float shine;" +
    "float2 toImage(float2 p) {" +
    " if (drop.w > 0.0) { float2 v = p - drop.xy; float l = max(length(v), 0.001); float x = (l - drop.z) * k / 74.0;" +
    " p += v / l * sin(x * 6.2832) * exp(-x * x * 0.9) * drop.w; }" +
    " float2 q = (p - center) * k; if (turn > 0.5) q = float2(-q.y, q.x);" +
    " return (q + float2(286.0, 537.5) - shift) * 2.0; }" +
    // Each ring has a lit side and a shaded side, as if the light came from above.
    "half3 crest(half3 c, float2 p) {" +
    " if (shine <= 0.0) return c;" +
    " float2 v = p - drop.xy; float l = max(length(v), 0.001); float x = (l - drop.z) * k / 74.0;" +
    " float s = cos(x * 6.2832) * exp(-x * x * 0.9) * shine * (0.72 - 0.28 * v.y / l);" +
    " return s > 0.0 ? c + (c * 0.75 + half3(0.10, 0.115, 0.12)) * half(s) : c * half(1.0 + 0.5 * s); }"

private const val WALL = "uniform shader wall; $MAP half4 main(float2 xy) { half4 c = wall.eval(toImage(xy + origin)); return half4(crest(c.rgb, xy + origin), 1.0); }"

/** Shared by glass and solid tiles: the shape, its edge normal, and what the edge mirrors. */
private const val EDGE = """
uniform shader soft; $MAP
uniform float2 size; uniform float radius; uniform float dp;
layout(color) uniform half4 tint;
uniform float4 nearBox[8]; uniform float4 nearColor[8]; uniform float nearRadius[8]; uniform float nearGain[8];
float sd(float2 p) {
    float2 q = abs(p) - size * 0.5 + radius;
    return min(max(q.x, q.y), 0.0) + length(max(q, 0.0)) - radius;
}
float2 normal(float2 p) {
    float2 e = float2(0.5, 0.0);
    float2 n = float2(sd(p + e.xy) - sd(p - e.xy), sd(p + e.yx) - sd(p - e.yx));
    return n / max(length(n), 0.001);
}
// Light through a rounded rim, by Snell's law: it reads nearer the middle, so what lies behind opens out toward the sides. Line for
// line from Glassparency (snellPull in v2/engine). [t] is how far inside the edge, and rim is its width and height.
float pull(float t, float2 rim) {
    if (t >= rim.x) return 0.0;
    float x = clamp(t / rim.x, 0.02, 1.0), a = 1.0 - x, q = max(1.0 - pow(a, 4.0), 1e-5);
    float height = rim.y * pow(q, 0.25), slope = rim.y * pow(q, -0.75) * a * a * a / rim.x, i = atan(slope);
    return height * tan(i - asin(sin(i) / 1.8));
}
/** Panels: a soft hint of what is nearby. */
half3 glow(half3 c, float2 at, float2 n, float t) {
    for (int i = 0; i < 8; i++) {
        if (nearColor[i].a > 0.0) {
            float2 h = nearBox[i].zw * 0.5;
            float2 mid = nearBox[i].xy + h;
            float2 q = at - mid;
            float2 near = clamp(q, -h + nearRadius[i], h - nearRadius[i]);
            float2 v = near - q;
            float len = max(length(v), 0.001);
            float w = t * t * abs(dot(n, v / len)) * exp(-max(len - nearRadius[i], 0.0) / (24.0 * dp));
            half3 light = nearColor[i].a > 0.75 ? half3(nearColor[i].rgb) : soft.eval(toImage(mid + near)).rgb * 1.35;
            c = mix(c, light, half(min(w * 1.15, 0.8) * nearGain[i]));
        }
    }
    return c;
}
float boxAt(float2 p, float2 h, float r) { float2 q = abs(p) - h + r; return min(max(q.x, q.y), 0.0) + length(max(q, 0.0)) - r; }
/**
 * Icons: a reflection, not a glow. A soft line right at the edge, brightest where they touch, fading into a dimmer blur. Half strength.
 * Each neighbour shows up as its own outline, softer the further away it is.
 */
half3 mirror(half3 c, float2 at, float2 n, float depth) {
    float line = 1.0 - smoothstep(0.6 * dp, 3.0 * dp, depth);
    float s = max(depth - 1.0 * dp, 0.0) / (3.4 * dp);
    float shine = 0.5 * max(line, 0.6 * exp(-s * s));
    if (shine < 0.01) return c;
    for (int i = 0; i < 8; i++) {
        if (nearColor[i].a > 0.0) {
            float2 h = nearBox[i].zw * 0.5;
            float2 mid = nearBox[i].xy + h;
            float2 q = at + n * depth - mid;
            float r = nearRadius[i];
            float2 near = clamp(q, -h + r, h - r);
            float2 v = near - q;
            float len = max(length(v), 0.001);
            float gap = len - r;
            // Look straight out from the edge and see whether this neighbour is there.
            float ahead = dot(v, n);
            float edge = (3.0 + 0.3 * max(gap, 0.0) / dp) * dp;
            float there = ahead <= 0.0 ? 0.0 : 1.0 - smoothstep(-edge, edge, boxAt(q + n * ahead, h, r));
            float w = there * exp(-max(gap, 0.0) / (34.0 * dp)) * shine;
            // Solid neighbours give their colour, glass ones the light passing through them.
            half3 light = nearColor[i].a > 0.75 ? half3(nearColor[i].rgb) * 1.3 + 0.10 : soft.eval(toImage(mid + near)).rgb * 1.35;
            c = mix(c, light, half(w * nearGain[i]));
        }
    }
    return c;
}
"""

/**
 * Glass with a picture in it. Away from the light it is only a blurred stain of color. As [clear] rises the picture comes into focus.
 * The thin rim folds it over and lets the wallpaper through, and the edges catch what is beside them, as with every other icon.
 */
private const val PICTURE = """
uniform shader wall;
$EDGE
uniform shader pic; uniform shader blur; uniform float side; uniform float2 drift; uniform float clear; uniform float amount; uniform float most;
half4 main(float2 xy) {
    float2 p = xy - size * 0.5;
    float d = sd(p);
    float band = min(14.0 * dp, size.x * 0.17);
    float t = clamp(1.0 + d / band, 0.0, 1.0);
    float2 n = normal(p);
    float up = 1.0 - xy.y / size.y;
    // A slight bulge, and at the rim the picture bends back on itself.
    float2 uv = (p * (0.90 - 0.04 * clear) + n * t * t * t * size.x * -0.20) / size + 0.5 + drift;
    half3 stain = blur.eval(uv * side).rgb;
    half3 seen = mix(stain, pic.eval(uv * side).rgb, half(clear * (1.0 - 0.75 * t * t)));
    half3 luma = half3(0.3, 0.59, 0.11);
    // Bright pictures are held back, so that white words and signs stay readable where there are any.
    seen *= half(min(1.0, most / max(float(dot(stain, luma)), 0.02)));
    half3 behind = soft.eval(toImage(xy + origin - n * pull(-d, float2(band, 18.0 * dp)))).rgb * 1.25;
    half3 c = mix(behind, seen, half(amount * (1.0 - 0.55 * t * t)));
    c += half3(0.05 + 0.09 * up) * half(0.6 + 0.4 * t);
    float facing = dot(n, float2(-0.5, -0.866)); facing *= facing;
    float line = 1.0 - smoothstep(0.0, 1.0 * dp, abs(d + 0.6 * dp));
    c = mix(c, half3(1.0), half(line * (0.16 + 0.42 * facing) + 0.10 * t * t * facing));
    c = mirror(c, xy + origin, n, -d);
    float a = 1.0 - smoothstep(-0.7, 0.7, d);
    return half4(min(c, half3(1.0)) * half(a), half(a));
}
"""

/** A picture for [pictured]: as it is, blurred, and the one color its neighbors see. */
class Pictured(clear: Bitmap, soft: Bitmap) {
    private fun shader(b: Bitmap) = BitmapShader(b, Shader.TileMode.MIRROR, Shader.TileMode.MIRROR).apply { filterMode = BitmapShader.FILTER_MODE_LINEAR; setLocalMatrix(Matrix().apply { setScale(SIDE / b.width, SIDE / b.height) }) }
    val sharp = shader(clear); val blurred = shader(soft)
    val color = Color(Bitmap.createScaledBitmap(soft, 1, 1, true).getPixel(0, 0))
    companion object { const val SIDE = 420f }
}

/** @param clear 0 is a stain in the glass, 1 the picture itself. @param amount how much of it there is. @param most how bright it may get */
@Composable
fun Modifier.pictured(radius: Dp, picture: Pictured, most: Float = 1f, drift: () -> Offset = { Offset.Zero }, amount: () -> Float = { 0.92f }, clear: () -> Float): Modifier {
    val wall = LocalWall.current; val shift = LocalWallShift.current; val screen = LocalScreen.current; val mirror = LocalMirror.current; val water = LocalWater.current
    val self = remember { Any() }
    val shader = remember(wall, picture) { RuntimeShader(PICTURE).apply { setInputShader("soft", wall.soft); setInputShader("wall", wall.sharp); setInputShader("pic", picture.sharp); setInputShader("blur", picture.blurred) } }
    val corner = with(LocalDensity.current) { radius.toPx() }
    DisposableEffect(mirror) { onDispose { mirror.bodies.remove(self) } }
    return onGloballyPositioned {
        val root = mirror.root?.takeIf { r -> r.isAttached }
        val box = Rect(root?.localPositionOf(it, Offset.Zero) ?: it.positionInWindow(), it.size.toSize())
        if (mirror.bodies[self]?.box != box) mirror.bodies[self] = Body(box, minOf(corner, box.minDimension / 2), picture.color, true)
    }.drawBehind {
        mirror.motion()
        val base = mirror.root?.takeIf { it.isAttached }?.positionInWindow() ?: Offset.Zero
        shader.place(wall, (mirror.bodies[self]?.box?.topLeft ?: Offset.Zero) + base, screen.x, screen.y, shift(), water)
        shader.reflect(mirror, self, 48.dp.toPx(), base)
        shader.setFloatUniform("size", size.width, size.height)
        shader.setFloatUniform("radius", minOf(corner, size.minDimension / 2))
        shader.setFloatUniform("dp", 1.dp.toPx())
        shader.setFloatUniform("side", Pictured.SIDE)
        drift().let { shader.setFloatUniform("drift", it.x, it.y) }
        shader.setFloatUniform("clear", clear().coerceIn(0f, 1f)); shader.setFloatUniform("amount", amount().coerceIn(0f, 1f)); shader.setFloatUniform("most", most)
        drawRect(ShaderBrush(shader))
    }
}

/** What the glass looks through to. Resting glass only ever has the wallpaper behind it. */
private const val STILL = """
uniform shader wall;
$EDGE
half3 clearAt(float2 at) { return crest(wall.eval(toImage(at)).rgb, at); }
half3 hazyAt(float2 at) { return crest(soft.eval(toImage(at)).rgb, at); }
"""

/** Glass being carried over the home screen also bends, and blurs, everything it passes over. */
private const val CARRIED = """
uniform shader wall; uniform shader below; uniform float margin; uniform float sheet;
$EDGE
// The scene arrives as two halves side by side: sharp on the left, blurred on the right.
float2 place(float2 at) { return clamp(at - origin + margin, float2(1.0), float2(sheet - 1.0, size.y + 2.0 * margin - 1.0)); }
half3 clearAt(float2 at) { half4 c = below.eval(place(at)); return c.rgb + wall.eval(toImage(at)).rgb * (1.0 - c.a); }
half3 hazyAt(float2 at) {
    half4 c = below.eval(place(at) + float2(sheet, 0.0));
    return c.rgb + soft.eval(toImage(at)).rgb * (1.0 - c.a);
}
"""

private const val PANE = """
uniform float frost;
half4 pane(float2 xy) {
    float2 p = xy - size * 0.5;
    float d = sd(p);
    float band = min(13.0 * dp, min(size.x, size.y) * 0.2);
    float t = clamp(1.0 + d / band, 0.0, 1.0);
    float2 n = normal(p);
    // The edge is a lens.
    float milk = clamp(frost * 2.0 - 1.0, 0.0, 1.0);
    float2 q = xy + origin - n * pull(-d, float2(min(16.0 * dp, min(size.x, size.y) * 0.3), mix(24.0, 6.0, milk) * dp));
    float haze = clamp(frost * 2.0, 0.0, 1.0);
    // Panels keep a clear rim to bend light with. On something as small as a folder icon the rim would be all
    // there is, and the glass setting would hardly show, so small pieces are even throughout.
    float rim = t * (1.0 - milk) * smoothstep(70.0 * dp, 150.0 * dp, max(size.x, size.y));
    half3 c = mix(clearAt(q), hazyAt(q), half(haze * (1.0 - rim)));
    // Solid colours (a red button, say) keep their strength at every setting.
    float solid = step(0.8, float(tint.a));
    c = mix(c, tint.rgb, half(float(tint.a) * mix(mix(0.62, 1.0, haze), 1.0, solid) * (1.0 - 0.45 * t * (1.0 - solid) * (1.0 - milk))));
    // Frosted: a pale, even body that only hints at what is behind it.
    half3 body = mix(c, half3(dot(c, half3(0.3, 0.5, 0.2))), 0.25) * 0.55 + half3(0.17, 0.215, 0.235);
    c = mix(c, body, half(milk * 0.85 * (1.0 - solid)));
    c = glow(c, xy + origin, n, t);
    float line = 1.0 - smoothstep(0.0, 0.9 * dp, abs(d + 0.6 * dp));
    c = mix(c, half3(1.0), half(line * mix(0.24, 0.13, milk)));
    float a = 1.0 - smoothstep(-0.7, 0.7, d);
    return half4(c * half(a), half(a));
}
"""

private const val GLASS = "$STILL $PANE half4 main(float2 xy) { return pane(xy); }"
private const val LENS = "$CARRIED $PANE half4 main(float2 xy) { return pane(xy - margin); }"

/**
 * Icons and people are tinted glass. Light from behind passes through and loses the colours the glass absorbs,
 * so the wallpaper stays visible inside each icon, deeper in the thick middle and paler at the thin rim.
 */
private const val CHIP = """
uniform float frost;
half4 chip(float2 xy) {
    float2 p = xy - size * 0.5;
    float d = sd(p);
    float t = clamp(1.0 + d / min(9.0 * dp, size.x * 0.16), 0.0, 1.0);
    float2 n = normal(p);
    float up = 1.0 - xy.y / size.y;
    half3 pass = tint.rgb / max(max(tint.r, tint.g), max(tint.b, 0.01));
    half3 luma = half3(0.3, 0.59, 0.11);
    // A slight bulge in the middle, a stronger bend at the rim.
    float hazy = clamp(frost * 2.0, 0.0, 1.0);
    float milk = clamp(frost * 2.0 - 1.0, 0.0, 1.0);
    float2 q = xy + origin - p * mix(0.16, 0.05, hazy) - n * pull(-d, float2(min(9.0 * dp, size.x * 0.16), mix(16.0, 4.0, milk) * dp));
    half3 behind = mix(clearAt(q), hazyAt(q), half(hazy));
    // Mostly neutral light, so the tint decides the colour and the wallpaper decides the shape.
    behind = mix(half3(dot(behind, luma)), behind, 0.30);
    // Clear glass adds almost no light of its own, so what is behind it stays plainly visible.
    float glowing = mix(0.055, 0.20, hazy);
    half3 lit = behind * mix(1.7, 1.25, hazy) + half3(glowing + 0.09 * up * mix(0.5, 1.0, hazy));
    half3 c = lit * pow(pass, half3(mix(1.0, 0.5, t * t)));
    // Expose each icon as a whole, so white symbols read on any wallpaper without flattening what shows through.
    half3 mid = hazyAt(origin + size * 0.5);
    half3 usual = (mix(half3(dot(mid, luma)), mid, 0.30) * mix(1.7, 1.25, hazy) + half3(glowing + 0.045)) * pass;
    float expose = clamp(dot(tint.rgb, luma) / max(dot(usual, luma), 0.02), 0.5, 2.6);
    c *= mix(pow(expose, 0.45), expose, hazy);
    // Frosted glass is an even, milky body with only a hint of what is behind.
    c = mix(c, tint.rgb * 0.80 + half3(0.15), half(milk * 0.74));
    c = min(c, half3(1.0));
    float line = 1.0 - smoothstep(0.0, 0.9 * dp, abs(d + 0.6 * dp));
    c = mix(c, half3(1.0), half(line * mix(0.10, 0.26, up)));
    c = mirror(c, xy + origin, n, -d);
    float a = 1.0 - smoothstep(-0.7, 0.7, d);
    return half4(c * half(a), half(a));
}
"""
private const val TILE = "$STILL $CHIP half4 main(float2 xy) { return chip(xy); }"
private const val TILE_LENS = "$CARRIED $CHIP half4 main(float2 xy) { return chip(xy - margin); }"

/**
 * Something on screen that nearby edges can reflect. A null colour means clear glass.
 *
 * There are two layers. Containers (glass) sit behind and reflect whatever surrounds them, but never what
 * they hold. Content (icons, people) sits in front and reflects only other content.
 */
class Body(val box: Rect, val radius: Float, val color: Color?, val content: Boolean)

/** Where everything is, so each element can find its neighbours. One per screen. */
class Mirror {
    val bodies = mutableStateMapOf<Any, Body>()
    var root: LayoutCoordinates? = null
    /** Read while drawing, so the glass keeps up when its whole layer moves. */
    var motion: () -> Float = { 0f }
}
fun Modifier.mirrorRoot(mirror: Mirror) = onGloballyPositioned { mirror.root = it }
val LocalMirror = staticCompositionLocalOf { Mirror() }

private fun gap(a: Rect, b: Rect) = maxOf(b.left - a.right, a.left - b.right, b.top - a.bottom, a.top - b.bottom)
private fun Rect.holds(b: Rect) = left <= b.left + 1 && top <= b.top + 1 && right >= b.right - 1 && bottom >= b.bottom - 1

/** Which bodies [me] reflects, and how strongly. Overlapping things fade, since one is then behind the other. */
fun reflections(me: Body, all: List<Body>, reach: Float): List<Pair<Body, Float>> = all
    .filter { it !== me && (it.content || !me.content) && gap(me.box, it.box) < reach && !me.box.holds(it.box) && !it.box.holds(me.box) }
    .sortedBy { gap(me.box, it.box) }.take(8).map { b ->
        val over = if (me.box.overlaps(b.box)) me.box.intersect(b.box).let { it.width * it.height } else 0f
        b to (1f - over / minOf(me.box.width * me.box.height, b.box.width * b.box.height)).coerceIn(0f, 1f)
    }

private fun RuntimeShader.reflect(mirror: Mirror, self: Any, reach: Float, base: Offset) {
    val box = FloatArray(32); val color = FloatArray(32); val radius = FloatArray(8); val gain = FloatArray(8)
    val me = mirror.bodies[self]
    if (me != null) reflections(me, mirror.bodies.values.toList(), reach).forEachIndexed { i, (b, g) ->
            box[i * 4] = b.box.left + base.x; box[i * 4 + 1] = b.box.top + base.y; box[i * 4 + 2] = b.box.width; box[i * 4 + 3] = b.box.height
            val c = b.color ?: Color.Black
            color[i * 4] = c.red; color[i * 4 + 1] = c.green; color[i * 4 + 2] = c.blue; color[i * 4 + 3] = if (b.color == null) 0.5f else 1f
            radius[i] = b.radius; gain[i] = g
        }
    setFloatUniform("nearBox", box); setFloatUniform("nearColor", color); setFloatUniform("nearRadius", radius); setFloatUniform("nearGain", gain)
}

private fun RuntimeShader.place(wall: Wall, origin: Offset, w: Float, h: Float, shift: Offset, water: Water, /** Whether it looks at the blurred one too. */ both: Boolean = true) {
    if (wall.moving != null && wall.beat > 0) { setInputShader("wall", wall.sharp); if (both) setInputShader("soft", wall.soft) }
    val wide = w > h
    val turn = wide && wall.turns
    setFloatUniform("origin", origin.x, origin.y)
    setFloatUniform("center", w / 2, h / 2)
    // A sideways photo would only show a narrow strip, so it may use its margins too.
    setFloatUniform("k", if (turn) minOf(412f / h, 915f / w) else if (wide) 556f / w else minOf(412f / w, 915f / h))
    setFloatUniform("turn", if (turn) 1f else 0f)
    setFloatUniform("shift", shift.x, shift.y)
    val age = water.age.value
    val left = Math.pow((1.0 - age).coerceIn(0.0, 1.0), 0.9).toFloat() * (age * 9f).coerceAtMost(1f)
    val long = maxOf(w, h)
    // The ring takes the whole time to reach the farthest corner, wherever it began.
    val reach = Offset(maxOf(water.at.x, w - water.at.x), maxOf(water.at.y, h - water.at.y)).getDistance() * 1.08f
    if (age < 1f) setFloatUniform("drop", water.at.x, water.at.y, age * reach, left * long * 0.020f) else setFloatUniform("drop", 0f, 0f, 0f, 0f)
    setFloatUniform("shine", if (age < 1f) left * 0.62f else 0f)
}

val Tint get() = Accent.now.glass.copy(alpha = 0.28f)

@Composable
fun Modifier.wallpaper(): Modifier {
    val wall = LocalWall.current
    val shift = LocalWallShift.current
    val water = LocalWater.current
    val shader = remember(wall) { RuntimeShader(WALL).apply { setInputShader("wall", wall.sharp) } }
    // A new wallpaper fades in over the last one.
    val shown = remember { ArrayList<Pair<Wall, RuntimeShader>>() }
    val fade = remember(wall) { shown += wall to shader; while (shown.size > 2) shown.removeAt(0); Animatable(if (shown.size < 2) 1f else 0f) }
    LaunchedEffect(wall) { fade.animateTo(1f, tween(700)); while (shown.size > 1) shown.removeAt(0) }
    return drawBehind {
        if (fade.value < 1f) shown.firstOrNull()?.let { (w, s) -> s.place(w, Offset.Zero, size.width, size.height, shift(), water, both = false); drawRect(ShaderBrush(s)) }
        shader.place(wall, Offset.Zero, size.width, size.height, shift(), water, both = false)
        drawRect(ShaderBrush(shader), alpha = fade.value)
    }
}

/** Draws the piece of the wallpaper that lies at a place in the window, for a lens that has to redraw what is behind it. */
@Composable
fun rememberWallpaper(): (androidx.compose.ui.graphics.drawscope.DrawScope, Offset, androidx.compose.ui.geometry.Size) -> Unit {
    val wall = LocalWall.current
    val shift = LocalWallShift.current
    val water = LocalWater.current
    val screen = LocalScreen.current
    val shader = remember(wall) { RuntimeShader(WALL).apply { setInputShader("wall", wall.sharp) } }
    return { on, at, size -> shader.place(wall, at, screen.x, screen.y, shift(), water, both = false); on.drawRect(ShaderBrush(shader), Offset.Zero, size) }
}

/** Clear glass that bends the wallpaper at its edges. */
@Composable
fun Modifier.glass(radius: Dp, tint: Color = Tint, /** Never clearer than this, whatever the owner chose. For what lies over a page full of things. */ least: Float = 0f) = surface(if (LocalBelow.current != null) LENS else GLASS, radius, tint, if (tint.alpha > 0.8f) tint.copy(alpha = 1f) else null, false, least)

/** Everything under the item being carried, or null for anything at rest. */
val LocalBelow = staticCompositionLocalOf<GraphicsLayer?> { null }
/** Where that recording starts in the window, for glass whose own layer moves separately from it. */
val LocalBelowAt = staticCompositionLocalOf<Offset?> { null }
/** True for the empty place an item leaves while it is carried. It draws nothing and reflects nowhere. */
val LocalAbsent = compositionLocalOf { false }

/** Coloured glass for icons and people. Its edges catch its neighbours. */
@Composable
fun Modifier.tile(radius: Dp, color: Color) = surface(if (LocalBelow.current != null) TILE_LENS else TILE, radius, color, color, true)

/** For content that draws itself, like a full-colour app icon: neighbours see it as this colour. */
@Composable
fun Modifier.seen(radius: Dp, color: Color): Modifier {
    val mirror = LocalMirror.current
    val absent = LocalAbsent.current
    val self = remember { Any() }
    val corner = with(LocalDensity.current) { radius.toPx() }
    DisposableEffect(mirror, absent) { onDispose { mirror.bodies.remove(self) } }
    return onGloballyPositioned {
        val root = mirror.root?.takeIf { r -> r.isAttached }
        val box = Rect(root?.localPositionOf(it, Offset.Zero) ?: it.positionInWindow(), it.size.toSize())
        if (!absent && mirror.bodies[self]?.box != box) mirror.bodies[self] = Body(box, corner, color, true)
    }
}

@Composable
private fun Modifier.surface(source: String, radius: Dp, tint: Color, shows: Color?, content: Boolean, least: Float = 0f): Modifier {
    val wall = LocalWall.current
    val shift = LocalWallShift.current
    val screen = LocalScreen.current
    val mirror = LocalMirror.current
    val water = LocalWater.current
    val self = remember { Any() }
    val absent = LocalAbsent.current
    val below = LocalBelow.current
    val belowAt = LocalBelowAt.current
    val lens = if (below != null) rememberGraphicsLayer() else null
    val haze = if (below != null) rememberGraphicsLayer() else null
    val mist = if (below != null) rememberGraphicsLayer() else null
    val shader = remember(wall, source) {
        RuntimeShader(source).apply { setInputShader("soft", wall.soft); setInputShader("wall", wall.sharp) }
    }
    val corner = with(LocalDensity.current) { radius.toPx() }
    DisposableEffect(mirror, absent) { onDispose { mirror.bodies.remove(self) } }
    return onGloballyPositioned {
        if (absent) return@onGloballyPositioned
        val root = mirror.root?.takeIf { r -> r.isAttached }
        val box = Rect(root?.localPositionOf(it, Offset.Zero) ?: it.positionInWindow(), it.size.toSize())
        val old = mirror.bodies[self]
        if (old?.box != box || old.color != shows) mirror.bodies[self] = Body(box, minOf(corner, box.minDimension / 2), shows, content)
    }.drawBehind {
        if (absent) return@drawBehind
        mirror.motion()
        val base = mirror.root?.takeIf { it.isAttached }?.positionInWindow() ?: Offset.Zero
        shader.place(wall, (mirror.bodies[self]?.box?.topLeft ?: Offset.Zero) + base, screen.x, screen.y, shift(), water)
        shader.reflect(mirror, self, 48.dp.toPx(), base)
        shader.setFloatUniform("size", size.width, size.height)
        shader.setFloatUniform("frost", maxOf(Store.glass, least))
        shader.setFloatUniform("radius", minOf(corner, size.minDimension / 2))
        shader.setFloatUniform("dp", 1.dp.toPx())
        shader.setColorUniform("tint", android.graphics.Color.argb(tint.alpha, tint.red, tint.green, tint.blue))
        if (lens == null || below == null) drawRect(ShaderBrush(shader))
        else {
            // Redraw what is underneath, with room to bend light in from outside the panel, and run the glass over it.
            val m = 60.dp.toPx(); val p = (mirror.bodies[self]?.box?.topLeft ?: Offset.Zero) + (if (belowAt == null) Offset.Zero else base - belowAt)
            shader.setFloatUniform("margin", m)
            val w = kotlin.math.ceil(size.width + 2 * m); val h = kotlin.math.ceil(size.height + 2 * m)
            shader.setFloatUniform("sheet", w)
            haze!!.record(this, layoutDirection, IntSize(w.toInt(), h.toInt())) { translate(m - p.x, m - p.y) { drawLayer(below) } }
            haze.renderEffect = BlurEffect(11.dp.toPx(), 11.dp.toPx(), TileMode.Decal)
            if (least > 0f) {
                // Even the clear half is a little out of focus. Mixing blur into a sharp picture would leave its outlines standing.
                mist!!.record(this, layoutDirection, IntSize(w.toInt(), h.toInt())) { translate(m - p.x, m - p.y) { drawLayer(below) } }
                mist.renderEffect = BlurEffect(least * 20.dp.toPx(), least * 20.dp.toPx(), TileMode.Decal)
            }
            lens.record(this, layoutDirection, IntSize((2 * w).toInt(), h.toInt())) {
                clipRect(0f, 0f, w, h) { if (least > 0f) drawLayer(mist!!) else translate(m - p.x, m - p.y) { drawLayer(below) } }
                clipRect(w, 0f, 2 * w, h) { translate(w, 0f) { drawLayer(haze) } }
            }
            lens.renderEffect = RenderEffect.createRuntimeShaderEffect(shader, "below").asComposeRenderEffect()
            translate(-m, -m) { drawLayer(lens) }
        }
    }
}

/** Window size in pixels. */
val LocalScreen = staticCompositionLocalOf { Offset(1080f, 2400f) }
