package org.dumbify.launcher

import android.app.WallpaperManager
import android.content.Context
import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * The owner's colour in Dumbify OS, chosen in its Settings, Screen. The rules match Accent.java in vendor-extra/apps/DumbifyLook,
 * so the launcher and the system's own apps agree. On other phones the setting doesn't exist and nothing here changes.
 */
object Accent {
    private const val SETTING = "dumbify_accent"

    /** [main] is for switches, [light] for small headings, [mark] for rings and lines, [mine] for the owner's own messages. */
    class Shades(val main: Color, val light: Color, val glass: Color, val ink: Color, val mark: Color, val mine: Color)
    val ours = Shades(Color(0xFF2C94A6), Color(0xFFFFD0BC), Color(0xFF082230), Color(0xFF0A5C6B), Color(0xFFE98A6C), Color(0xFFB24B32))
    var now by mutableStateOf(ours); private set
    private var run: Job? = null

    private fun mix(a: Shades, b: Shades, t: Float) = Shades(lerp(a.main, b.main, t), lerp(a.light, b.light, t), lerp(a.glass, b.glass, t), lerp(a.ink, b.ink, t), lerp(a.mark, b.mark, t), lerp(a.mine, b.mine, t))

    private fun chosen(context: Context) = Settings.Secure.getString(context.contentResolver, SETTING).orEmpty()

    /** Right away, for screens that are about to appear. */
    fun load(context: Context) { now = shades(context) }

    /** From now on, flows to each new choice until the returned function is called. */
    fun watch(context: Context, scope: CoroutineScope): () -> Unit {
        load(context)
        val change = {
            run?.cancel()
            run = scope.launch {
                val from = now; val to = withContext(Dispatchers.IO) { shades(context) }
                animate(0f, 1f, animationSpec = tween(520, easing = FastOutSlowInEasing)) { t, _ -> now = mix(from, to, t) }
            }
        }
        val main = Handler(Looper.getMainLooper())
        val seen = object : ContentObserver(main) { override fun onChange(self: Boolean) = change() }
        val walls = WallpaperManager.getInstance(context)
        val colours = WallpaperManager.OnColorsChangedListener { _, which -> if (which and WallpaperManager.FLAG_SYSTEM != 0 && chosen(context) == "wallpaper") change() }
        context.contentResolver.registerContentObserver(Settings.Secure.getUriFor(SETTING), false, seen)
        walls.addOnColorsChangedListener(colours, main)
        return { context.contentResolver.unregisterContentObserver(seen); walls.removeOnColorsChangedListener(colours) }
    }

    private fun shades(context: Context): Shades = runCatching {
        val s = chosen(context)
        val picked = if (s == "wallpaper") WallpaperManager.getInstance(context).getWallpaperColors(WallpaperManager.FLAG_SYSTEM)?.let { w ->
            liveliest(listOfNotNull(w.primaryColor, w.secondaryColor, w.tertiaryColor).map { Color(it.toArgb()) })
        } else parse(s)
        picked?.let(::from)
    }.getOrNull() ?: ours

    fun parse(s: String): Color? = if (Regex("#[0-9A-Fa-f]{6}").matches(s)) Color(0xFF000000 or s.drop(1).toLong(16)) else null

    /** The first colour covers most of the picture, so it counts a little more. */
    fun liveliest(all: List<Color>): Color? = all.withIndex().maxByOrNull { (i, c) -> hsv(c).let { it[1] * (0.35f + it[2]) * (1 - 0.12f * i) } }?.value

    fun from(color: Color): Shades {
        val (hue, s) = hsv(color)
        val grey = s < 0.1f
        val much = if (grey) s else s.coerceIn(0.4f, 0.76f)
        // Dark enough for white writing, as our own teal is.
        var bright = 0.92f
        while (bright > 0.2f && 1.05f / (Color.hsv(hue, much, bright).luminance() + 0.05f) < 3.5f) bright -= 0.01f
        val main = Color.hsv(hue, much, bright)
        return Shades(main, Color.hsv(hue, if (grey) 0f else 0.24f, 1f), Color.hsv(hue, if (grey) 0.1f else 0.72f, 0.19f), Color.hsv(hue, (much * 1.2f).coerceAtMost(0.9f), 0.42f), Color.hsv(hue, if (grey) 0f else 0.45f, 0.95f), main)
    }

    private fun hsv(c: Color): FloatArray {
        val max = maxOf(c.red, c.green, c.blue); val d = max - minOf(c.red, c.green, c.blue)
        val h = when { d == 0f -> 0f; max == c.red -> 60 * (((c.green - c.blue) / d + 6) % 6); max == c.green -> 60 * ((c.blue - c.red) / d + 2); else -> 60 * ((c.red - c.green) / d + 4) }
        return floatArrayOf(h.coerceIn(0f, 360f), if (max == 0f) 0f else d / max, max)
    }
}
