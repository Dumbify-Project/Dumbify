package org.dumbify.launcher

import android.Manifest
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.Drawable
import android.net.Uri
import android.provider.AlarmClock
import android.provider.CalendarContract
import android.provider.ContactsContract.CommonDataKinds.Phone
import android.provider.MediaStore
import android.provider.Settings
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.time.LocalDateTime
import java.time.LocalTime
import java.util.Locale

fun Context.can(permission: String) = checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED

class App(val label: String, val id: ComponentName, val game: Boolean, val glyph: String?, val icon: Drawable, val distracting: Boolean, private val guess: Category) {
    val pkg: String get() = id.packageName
    val category get() = Store.sorted[pkg]?.let(Category::named) ?: guess
    /** Good enough for an automatic place on the home screen. Hiding a category only clears the drawer. */
    val offered get() = pkg !in Store.hidden && (!distracting || pkg in Store.shown)
    val visible get() = offered && (category.name !in Store.away || pkg in Store.shown)
    val key: String get() = id.flattenToString()
    val mono: Drawable? = (icon as? AdaptiveIconDrawable)?.monochrome
}

object Apps {
    private fun main(category: String) = Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, category)

    /** What the four home slots, then the first three dock slots, use until the owner picks something else. */
    val defaults = listOf("image", "calendar", "notebook-pen", "clock", "phone", "message-circle", "camera")

    private val intents = mapOf(
        "phone" to Intent(Intent.ACTION_DIAL),
        "message-circle" to main(Intent.CATEGORY_APP_MESSAGING),
        "camera" to Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA),
        "image" to main(Intent.CATEGORY_APP_GALLERY),
        "calendar" to main(Intent.CATEGORY_APP_CALENDAR),
        "clock" to Intent(AlarmClock.ACTION_SHOW_ALARMS),
        "calculator" to main(Intent.CATEGORY_APP_CALCULATOR),
        "users" to main(Intent.CATEGORY_APP_CONTACTS),
        "folder" to main(Intent.CATEGORY_APP_FILES),
        "settings" to Intent(Settings.ACTION_SETTINGS),
    )
    private val names = listOf(
        "note" to "notebook-pen", "voice memo" to "voice", "reminder" to "list", "files" to "folder", "record" to "mic", "weather" to "cloud-rain", "torch" to "flashlight", "flashlight" to "flashlight",
        "chess" to "crown", "solitaire" to "spade", "sudoku" to "grid-3x3", "2048" to "square-stack", "gallery" to "image", "photo" to "image",
        "messag" to "message-circle", "calendar" to "calendar", "contact" to "users", "calculator" to "calculator", "clock" to "clock", "camera" to "camera",
    )

    /** Whichever apps do these are never a distraction, whatever they call themselves. */
    private val reaching = setOf("phone", "message-circle", "users")

    /** Only when that is the whole name: plenty of apps have one of these words in theirs. */
    private val own = mapOf("phone" to "phone", "settings" to "settings", "music" to "music", "audiofx" to "volume-2", "store" to "store")

    fun load(context: Context): List<App> {
        val pm = context.packageManager
        val rules = Rules.get(context)
        val sorter = Sorter.get(context)
        val roles = intents.mapNotNull { (glyph, intent) ->
            pm.resolveActivity(intent, PackageManager.MATCH_DEFAULT_ONLY)?.activityInfo?.packageName?.takeIf { it != "android" }?.let { it to glyph }
        }.groupBy({ it.first }, { it.second })
        return pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
            .filter { it.activityInfo.packageName != context.packageName }
            .map {
                val info = it.activityInfo
                val label = it.loadLabel(pm).toString()
                val low = label.lowercase()
                // One package can hold several apps (phone and contacts often share one), so names go first.
                val glyph = names.firstOrNull { (k, _) -> k in low }?.second ?: roles[info.packageName]?.singleOrNull()
                val icon = glyph ?: own[low] ?: if (info.packageName == "com.android.stk") "sim" else null
                App(label, ComponentName(info.packageName, info.name), info.applicationInfo.category == ApplicationInfo.CATEGORY_GAME, icon, it.loadIcon(pm), roles[info.packageName].orEmpty().none { r -> r in reaching } && rules.distracting(info.packageName, label, info.applicationInfo.category),
                    sorter.sort(info.packageName, label, icon, info.applicationInfo.category, info.applicationInfo.flags and ApplicationInfo.FLAG_SYSTEM != 0))
            }
            .sortedBy { it.label.lowercase() }
    }

    fun open(context: Context, app: App) = context.go(
        Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER).setComponent(app.id).addFlags(Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED),
    )

    fun info(context: Context, app: App) =
        context.go(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", app.id.packageName, null)))
}

fun Context.go(intent: Intent): Boolean = runCatching { startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess

class Person(val name: String, val number: String)

object People {
    @Volatile private var names: Set<String>? = null

    fun load(context: Context): List<Person> {
        if (!context.can(Manifest.permission.READ_CONTACTS)) return emptyList()
        val found = LinkedHashMap<Long, Person>()
        context.contentResolver.query(
            Phone.CONTENT_URI, arrayOf(Phone.CONTACT_ID, Phone.DISPLAY_NAME, Phone.NUMBER), "${Phone.STARRED}=1", null,
            "${Phone.IS_SUPER_PRIMARY} DESC, ${Phone.DISPLAY_NAME}",
        )?.use { c -> while (c.moveToNext()) found.putIfAbsent(c.getLong(0), Person(c.getString(1) ?: c.getString(2), c.getString(2))) }
        names = found.values.map { it.name }.toSet()
        return found.values.toList()
    }

    fun isFavourite(context: Context, name: String) = name in (names ?: load(context).map { it.name }.toSet())
}

/** Someone in the phone's contacts, with every number they have. */
class Contact(val id: Long, val name: String, val numbers: List<Pair<String, String>>, val starred: Boolean)

object Contacts {
    val uri: android.net.Uri get() = Phone.CONTENT_URI

    fun load(context: Context): List<Contact> {
        if (!context.can(Manifest.permission.READ_CONTACTS)) return emptyList()
        class Row(val name: String, val star: Boolean) { val numbers = ArrayList<Pair<String, String>>() }
        val found = LinkedHashMap<Long, Row>()
        context.contentResolver.query(uri, arrayOf(Phone.CONTACT_ID, Phone.DISPLAY_NAME, Phone.NUMBER, Phone.TYPE, Phone.LABEL, Phone.STARRED), null, null, "${Phone.SORT_KEY_PRIMARY}, ${Phone.IS_SUPER_PRIMARY} DESC")
            ?.use { c -> while (c.moveToNext()) {
                val number = c.getString(2) ?: continue
                val row = found.getOrPut(c.getLong(0)) { Row(c.getString(1) ?: number, c.getInt(5) == 1) }
                // The same number often comes from two accounts.
                if (row.numbers.none { digits(it.second) == digits(number) }) row.numbers += Phone.getTypeLabel(context.resources, c.getInt(3), c.getString(4)).toString() to number
            } }
        return found.map { (id, r) -> Contact(id, r.name, r.numbers, r.star) }
    }

    private fun digits(s: String) = s.filter { it.isDigit() || it == '+' }

    private fun plain(s: String) = java.text.Normalizer.normalize(s, java.text.Normalizer.Form.NFD).filter { Character.getType(it) != Character.NON_SPACING_MARK.toInt() }.lowercase()

    /** By the start of any part of the name, whatever the accents, or by any piece of a number. */
    fun find(all: List<Contact>, what: String): List<Contact> {
        val words = plain(what).split(' ').filter { it.isNotBlank() }
        if (words.isEmpty()) return all
        val number = what.filter { it.isDigit() }
        val asNumber = number.length >= 2 && what.none { it.isLetter() }
        return all.filter { c ->
            if (asNumber) c.numbers.any { number in digits(it.second) }
            else plain(c.name).split(' ', '-').let { parts -> words.all { w -> parts.any { it.startsWith(w) } } }
        }
    }
}

class Event(val title: String, val begin: Long, val id: Long)

fun nextEvent(context: Context): Event? {
    if (!context.can(Manifest.permission.READ_CALENDAR)) return null
    val now = System.currentTimeMillis()
    val uri = CalendarContract.Instances.CONTENT_URI.buildUpon().appendPath("$now").appendPath("${now + 24 * 3_600_000L}").build()
    return context.contentResolver.query(
        uri, arrayOf(CalendarContract.Instances.TITLE, CalendarContract.Instances.BEGIN, CalendarContract.Instances.EVENT_ID),
        "${CalendarContract.Instances.ALL_DAY}=0 AND ${CalendarContract.Instances.BEGIN}>=$now", null, CalendarContract.Instances.BEGIN,
    )?.use { if (it.moveToFirst()) Event(it.getString(0) ?: "Untitled", it.getLong(1), it.getLong(2)) else null }
}

class Sky(val temperature: Int, val line: String, val wet: Boolean)

/** Open-Meteo: no account, no key. It sees the typed town, rounded coordinates and the phone's IP address. */
object Weather {
    private val fahrenheit get() = Locale.getDefault().country in setOf("US", "LR", "MM")

    fun find(town: String): Pair<String, String>? {
        val hit = get("https://geocoding-api.open-meteo.com/v1/search?count=1&name=" + URLEncoder.encode(town, "UTF-8")).optJSONArray("results")?.optJSONObject(0) ?: return null
        return hit.getString("name") to "%.2f,%.2f".format(Locale.ROOT, hit.getDouble("latitude"), hit.getDouble("longitude"))
    }

    fun load(latLon: String, format: (LocalTime) -> String): Sky {
        val (lat, lon) = latLon.split(',')
        val j = get("https://api.open-meteo.com/v1/forecast?latitude=$lat&longitude=$lon&current=temperature_2m,weather_code&hourly=precipitation&forecast_hours=12&timezone=auto" + if (fahrenheit) "&temperature_unit=fahrenheit" else "")
        val now = j.getJSONObject("current")
        val hours = j.getJSONObject("hourly")
        val rain = hours.getJSONArray("precipitation")
        val code = now.getInt("weather_code")
        val first = (0 until rain.length()).firstOrNull { rain.optDouble(it, 0.0) >= 0.2 }
        val line = when {
            code >= 51 -> describe(code)
            first != null -> "Rain from " + format(LocalDateTime.parse(hours.getJSONArray("time").getString(first)).toLocalTime())
            else -> describe(code)
        }
        return Sky(Math.round(now.getDouble("temperature_2m")).toInt(), line, code >= 51 || first != null)
    }

    private fun describe(code: Int) = when (code) {
        0, 1 -> "Clear"
        2 -> "Some cloud"
        3 -> "Cloudy"
        45, 48 -> "Fog"
        in 71..77, 85, 86 -> "Snow"
        in 95..99 -> "Storms"
        else -> "Raining"
    }

    private fun get(url: String): JSONObject {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 8000; c.readTimeout = 8000
        try { return JSONObject(c.inputStream.bufferedReader().readText()) } finally { c.disconnect() }
    }
}
