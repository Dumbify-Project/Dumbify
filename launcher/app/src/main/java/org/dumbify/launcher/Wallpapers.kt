package org.dumbify.launcher

import android.app.WallpaperManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color as Ink
import android.graphics.ImageDecoder
import android.graphics.Paint
import android.graphics.Rect as Box2
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Image
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.dumbify.moving.Moving
import java.io.File
import kotlin.math.max

object Wallpapers {
    class Choice(val id: String, val label: String, val sharp: Int, val soft: Int)
    val built = listOf(
        Choice("ripple", "Ripple", R.drawable.wall_ripple, R.drawable.wall_ripple_soft), Choice("ember", "Ember", R.drawable.wall_ember, R.drawable.wall_ember_soft),
        Choice("moss", "Moss", R.drawable.wall_moss, R.drawable.wall_moss_soft), Choice("ink", "Ink", R.drawable.wall_ink, R.drawable.wall_ink_soft),
    )
    private const val W = 1144
    private const val H = 2150
    private fun photo(context: Context) = File(context.filesDir, "wall.jpg")

    @Volatile private var last: Pair<String, Wall>? = null

    /** Kept, so that Controls over an app opens at once. */
    fun load(context: Context, id: String): Wall = last?.takeIf { it.first == id }?.second ?: read(context, id).also { last = id to it }

    private fun read(context: Context, id: String): Wall {
        Moving.find(id)?.takeIf { Moving.can() }?.let { s -> runCatching { Moving.still(s) }.getOrNull()?.let { return Wall(it, soften(it), context = context, scene = s) } }
        if (id.startsWith("photo")) BitmapFactory.decodeFile(photo(context).path)?.let { return Wall(it, soften(it)) }
        val c = built.firstOrNull { it.id == id } ?: built[0]
        val raw = BitmapFactory.Options().apply { inScaled = false }
        return Wall(BitmapFactory.decodeResource(context.resources, c.sharp, raw), BitmapFactory.decodeResource(context.resources, c.soft, raw), turns = true)
    }

    /** Copies a photo in, cropped to the screen and darkened just enough for white text to stay readable. */
    fun import(context: Context, uri: Uri) {
        val src = ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver, uri)) { d, info, _ ->
            d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            val s = max(W.toFloat() / info.size.width, H.toFloat() / info.size.height)
            if (s < 1f) d.setTargetSize((info.size.width * s).toInt() + 1, (info.size.height * s).toInt() + 1)
        }
        val out = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888)
        val s = max(W.toFloat() / src.width, H.toFloat() / src.height)
        val w = (W / s).toInt(); val h = (H / s).toInt(); val x = (src.width - w) / 2; val y = (src.height - h) / 2
        val canvas = Canvas(out)
        canvas.drawBitmap(src, Box2(x, y, x + w, y + h), Box2(0, 0, W, H), Paint(Paint.FILTER_BITMAP_FLAG))
        val dark = dimFor(light(out))
        if (dark > 0) canvas.drawColor(Ink.argb(dark, 0f, 0.04f, 0.06f))
        photo(context).outputStream().use { out.compress(Bitmap.CompressFormat.JPEG, 92, it) }
    }

    private fun light(b: Bitmap): Float {
        val t = Bitmap.createScaledBitmap(b, 16, 30, true)
        val px = IntArray(480); t.getPixels(px, 0, 16, 0, 0, 16, 30)
        return px.sumOf { Ink.luminance(it).toDouble() }.toFloat() / 480
    }
    /** White text needs a background luminance of about 0.18 or less for a 4.5 to 1 contrast. */
    fun dimFor(light: Float) = if (light <= 0.14f) 0f else (1f - Math.pow(0.14 / light, 1 / 2.2).toFloat()).coerceIn(0f, 0.7f)

    private fun soften(b: Bitmap): Bitmap {
        // Three box blurs on a small copy look the same as a Gaussian, and take a few milliseconds.
        val w = 143; val h = 269
        val px = IntArray(w * h)
        Bitmap.createScaledBitmap(Bitmap.createScaledBitmap(b, w * 3, h * 3, true), w, h, true).getPixels(px, 0, w, 0, 0, w, h)
        repeat(3) { box(px, w, h, 1, w); box(px, h, w, w, 1) }
        return Bitmap.createScaledBitmap(Bitmap.createBitmap(px, w, h, Bitmap.Config.ARGB_8888), W / 2, H / 2, true)
    }
    private fun box(px: IntArray, n: Int, lines: Int, step: Int, next: Int) {
        val r = 3; val line = IntArray(n)
        for (l in 0 until lines) {
            val o = l * next
            for (i in 0 until n) line[i] = px[o + i * step]
            for (i in 0 until n) {
                var a = 0; var g = 0; var c = 0
                for (k in -r..r) { val p = line[(i + k).coerceIn(0, n - 1)]; a += p shr 16 and 255; g += p shr 8 and 255; c += p and 255 }
                px[o + i * step] = Ink.rgb(a / 7, g / 7, c / 7)
            }
        }
    }

    /** Inside Dumbify OS the home screen's picture is Android's too, so the system's own apps and colours match it. Elsewhere it is left alone. */
    fun share(context: Context, wall: Wall, id: String = Store.wall) {
        if (runCatching { context.packageManager.getPackageInfo("org.dumbify.system", 0) }.isFailure) return
        // The lock screen draws one that moves by itself. Every app has the picture of it.
        Os.ask(context, "wall", if (wall.moving != null) id else "")
        // Home and lock together: also behind the fingerprint and the PIN, which are Android's own.
        runCatching { WallpaperManager.getInstance(context).setBitmap(wall.image, Box2(160, 160, W - 160, H - 160), true, WallpaperManager.FLAG_SYSTEM or WallpaperManager.FLAG_LOCK) }
    }

    /** Before, the lock could keep an older picture of its own. */
    fun match(context: Context, wall: Wall) {
        if (runCatching { context.packageManager.getPackageInfo("org.dumbify.system", 0) }.isFailure) return
        if (WallpaperManager.getInstance(context).getWallpaperId(WallpaperManager.FLAG_LOCK) >= 0) share(context, wall)
    }

    fun inOs(context: Context) = runCatching { context.packageManager.getPackageInfo("org.dumbify.system", 0) }.isSuccess

    fun toLockScreen(context: Context, wall: Wall) =
        WallpaperManager.getInstance(context).setBitmap(wall.image, Box2(160, 160, W - 160, H - 160), true, WallpaperManager.FLAG_LOCK)
}

/** The ones that move, moving. */
@Composable
private fun Living() {
    T("Moving", 16, Modifier.padding(start = 12.dp), 600, Peach)
    var time by remember { androidx.compose.runtime.mutableFloatStateOf(Moving.STILL) }
    if (android.animation.ValueAnimator.areAnimatorsEnabled()) androidx.compose.runtime.LaunchedEffect(Unit) {
        val began = android.os.SystemClock.uptimeMillis()
        while (true) { androidx.compose.runtime.withFrameMillis { time = Moving.STILL + (android.os.SystemClock.uptimeMillis() - began) / 1000f }; kotlinx.coroutines.delay(24) }
    }
    Moving.ALL.chunked(2).forEach { pair ->
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            pair.forEach { s ->
                val on = Store.wall == s.id
                val ring by animateFloatAsState(if (on) 1f else 0f, label = "ring")
                val shader = remember(s) { Moving.shader(s) }
                Box(
                    Modifier.weight(1f).aspectRatio(0.82f).tap(32.dp) { Store.setWallpaper(s.id) }.semantics { selected = on }.clip(RoundedCornerShape(32.dp)).drawBehind {
                        // The middle of it, as wide as the screen would show it.
                        shader.setLocalMatrix(android.graphics.Matrix().apply { setTranslate(-80f / 412f * size.width, -300f / 412f * size.width) })
                        Moving.set(shader, 412f / size.width, time)
                        drawRect(androidx.compose.ui.graphics.ShaderBrush(shader))
                    }.border((2.5f * ring).dp, Color.White.copy(alpha = ring), RoundedCornerShape(32.dp)), Alignment.BottomStart,
                ) { T(s.name(), 18, Modifier.padding(20.dp), 600) }
            }
        }
    }
}

@Composable
fun WallpaperScreen(state: Launcher) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var note by remember { mutableStateOf("") }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) scope.launch {
            withContext(Dispatchers.IO) { runCatching { Wallpapers.import(context, uri) } }
                .onSuccess { Store.setWallpaper("photo" + System.currentTimeMillis()); note = "" }.onFailure { note = "That picture could not be opened." }
        }
    }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp, 18.dp, 16.dp, 24.dp), Arrangement.spacedBy(14.dp)) {
        Title("Wallpaper", Modifier.padding(start = 10.dp, bottom = 10.dp))
        if (Moving.can()) { Living(); T("Pictures", 16, Modifier.padding(start = 12.dp, top = 12.dp), 600, Peach) }
        Wallpapers.built.chunked(2).forEach { pair ->
            Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                pair.forEach { c ->
                    val on = Store.wall == c.id
                    val ring by animateFloatAsState(if (on) 1f else 0f, label = "ring")
                    val image = remember(c.id) { BitmapFactory.decodeResource(context.resources, c.sharp, BitmapFactory.Options().apply { inScaled = false; inSampleSize = 3 }).asImageBitmap() }
                    Box(Modifier.weight(1f).aspectRatio(0.82f).tap(32.dp) { Store.setWallpaper(c.id) }.clip(RoundedCornerShape(32.dp)).border((2.5f * ring).dp, Color.White.copy(alpha = ring), RoundedCornerShape(32.dp)), Alignment.BottomStart) {
                        Image(image, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                        T(c.label, 18, Modifier.padding(20.dp), 600)
                    }
                }
            }
        }
        Spacer(Modifier.height(2.dp))
        PillButton("Choose a photo", Modifier.fillMaxWidth()) { pick.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
        if (!Wallpapers.inOs(context)) PillButton("Use on the lock screen too", Modifier.fillMaxWidth()) {
            scope.launch { note = if (withContext(Dispatchers.IO) { runCatching { Wallpapers.toLockScreen(context, state.wall) } }.isSuccess) "Your lock screen now matches." else "This phone wouldn't change its lock screen." }
        }
        T(note.ifEmpty { if (Wallpapers.inOs(context)) "It goes everywhere: home, lock screen and every app. One that moves rests when nobody touches the phone, and stands still inside apps. Bright photos are darkened a little so text stays readable." else "Bright photos are darkened a little so text stays readable." }, 16, Modifier.padding(12.dp, 2.dp), 500, line = 1.4f)
    }
}
