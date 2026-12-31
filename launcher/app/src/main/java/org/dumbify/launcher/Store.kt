package org.dumbify.launcher

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import org.json.JSONArray
import org.json.JSONObject

/** Everything the owner can change. Saved as plain preferences, shown as Compose state. */
object Store {
    private lateinit var prefs: SharedPreferences

    fun init(context: Context) {
        if (::prefs.isInitialized) return
        prefs = context.applicationContext.getSharedPreferences("dumbify", Context.MODE_PRIVATE)
        holding = prefs.getBoolean("holding", true)
        times = prefs.getString("times", null)?.split(',')?.mapNotNull { it.toIntOrNull() }?.ifEmpty { null } ?: times
        instant = prefs.getStringSet("instant", null)?.toSet() ?: emptySet()
        slots = prefs.getString("slots", null)?.split('|')?.let(::grown) ?: slots
        shown = prefs.getStringSet("shown", null)?.toSet() ?: emptySet()
        hidden = prefs.getStringSet("hidden", null)?.toSet() ?: emptySet()
        notify = prefs.getStringSet("notify", null)?.associate { it.substringBefore('=') to it.endsWith("=1") } ?: emptyMap()
        shelf = runCatching {
            val a = JSONArray(prefs.getString("shelf", "[]"))
            (0 until a.length()).map { i ->
                a.optJSONObject(i)?.let { o -> Folder(o.getString("id"), o.getString("name"), o.getJSONArray("apps").let { k -> (0 until k.length()).map(k::getString) }) } ?: Icon(a.getString(i))
            }
        }.getOrDefault(emptyList())
        glass = prefs.getFloat("glass", 0.5f)
        showTime = prefs.getBoolean("showTime", true)
        showPeople = prefs.getBoolean("showPeople", true)
        showWeather = prefs.getBoolean("showWeather", true)
        showEvent = prefs.getBoolean("showEvent", true)
        ripple = prefs.getBoolean("ripple", true)
        away = prefs.getStringSet("away", null)?.toSet() ?: emptySet()
        sorted = prefs.getStringSet("sorted", null)?.associate { it.substringBefore('=') to it.substringAfter('=') } ?: emptyMap()
        filter = prefs.getBoolean("filter", true)
        dropped = prefs.getInt("dropped", 0)
        wall = prefs.getString("wall", "ripple")!!
        cards = prefs.getString("cards", null)?.split(',')?.takeIf { it.toSet() == cards.toSet() } ?: cards
        order = prefs.getString("order", null)?.split('|') ?: emptyList()
        place = prefs.getString("place", "")!!
        latLon = prefs.getString("latLon", "")!!
        askedPhone = prefs.getBoolean("askedPhone", false)
        focusEnd = prefs.getLong("focusEnd", 0)
        focusTotal = prefs.getInt("focusTotal", 25)
        focusMusic = prefs.getString("focusMusic", "")!!.takeIf { id -> Tracks.any { it.id == id } } ?: ""
    }

    var holding by mutableStateOf(true); private set
    /** Delivery times, in minutes after midnight. */
    var times by mutableStateOf(listOf(9 * 60 + 30, 12 * 60 + 30, 18 * 60)); private set
    /** Packages that are never held. */
    var instant by mutableStateOf(emptySet<String>()); private set
    /** Chosen apps as package/class: a row on the home screen, the dock, then the second row, which came later. Blank means automatic. */
    var slots by mutableStateOf(grown(List(TOOLS_AT) { "" })!!); private set
    /** Packages the owner brought back from, or added to, the hidden apps. */
    var shown by mutableStateOf(emptySet<String>()); private set
    var hidden by mutableStateOf(emptySet<String>()); private set
    /** The owner's own answer to "may this app notify?", where they gave one. */
    var notify by mutableStateOf(emptyMap<String, Boolean>()); private set
    /** The drawer's order and folders. Empty means the default order. */
    var shelf by mutableStateOf(emptyList<Entry>()); private set
    /** 0 is clear, 0.5 regular, 1 frosted. */
    var glass by mutableStateOf(0.5f); private set
    var showTime by mutableStateOf(true); private set
    var showPeople by mutableStateOf(true); private set
    /** The two cards. */
    var showWeather by mutableStateOf(true); private set
    var showEvent by mutableStateOf(true); private set
    /** Rings in the wallpaper where it is touched. */
    var ripple by mutableStateOf(true); private set
    /** Whole categories kept out of the drawer, by [Category] name. */
    var away by mutableStateOf(emptySet<String>()); private set
    /** Packages the owner moved to another category. */
    var sorted by mutableStateOf(emptyMap<String, String>()); private set
    var filter by mutableStateOf(true); private set
    var dropped by mutableStateOf(0); private set
    var wall by mutableStateOf("ripple"); private set
    var cards by mutableStateOf(listOf("weather", "event")); private set
    /** Favourite people, by name, in the order they were dragged into. */
    var order by mutableStateOf(emptyList<String>()); private set
    var place by mutableStateOf(""); private set
    var latLon by mutableStateOf(""); private set
    var focusEnd by mutableStateOf(0L); private set
    var focusTotal by mutableStateOf(25); private set
    /** What plays while focusing: a [Track.id], or nothing for silence. */
    var focusMusic by mutableStateOf(""); private set
    fun focusMusic(id: String) { focusMusic = id; prefs.edit().putString("focusMusic", id).apply() }

    /** Whether the owner was already asked to make Dumbify the phone app. Once is enough: Settings has it too. */
    var askedPhone = false; private set
    fun askedPhone() { askedPhone = true; prefs.edit().putBoolean("askedPhone", true).apply() }

    fun hold(on: Boolean) { holding = on; prefs.edit().putBoolean("holding", on).apply() }
    fun deliverAt(list: List<Int>) { times = list.distinct().sorted(); prefs.edit().putString("times", times.joinToString(",")).apply() }
    fun setInstant(pkg: String, on: Boolean) { instant = if (on) instant + pkg else instant - pkg; prefs.edit().putStringSet("instant", instant).apply() }
    fun setSlot(i: Int, app: String) { slots = slots.toMutableList().also { it[i] = app }; prefs.edit().putString("slots", slots.joinToString("|")).apply() }
    fun swapSlots(a: Int, b: Int, defaults: (Int) -> String) {
        // An automatic slot means "the calendar app here", so pin both down before moving them.
        val next = slots.mapIndexed { i, s -> if ((i == a || i == b) && s.isEmpty()) defaults(i) else s }.toMutableList()
        next[a] = next[b].also { next[b] = next[a] }
        slots = next; prefs.edit().putString("slots", slots.joinToString("|")).apply()
    }
    fun show(pkg: String, on: Boolean) {
        shown = if (on) shown + pkg else shown - pkg; hidden = if (on) hidden - pkg else hidden + pkg
        prefs.edit().putStringSet("shown", shown).putStringSet("hidden", hidden).apply()
    }
    fun setNotify(pkg: String, on: Boolean) { notify = notify + (pkg to on); prefs.edit().putStringSet("notify", notify.map { "${it.key}=${if (it.value) 1 else 0}" }.toSet()).apply() }
    fun arrangeShelf(list: List<Entry>) {
        shelf = list
        val a = JSONArray()
        list.forEach { if (it is Folder) a.put(JSONObject().put("id", it.id).put("name", it.name).put("apps", JSONArray(it.keys))) else a.put(it.id) }
        prefs.edit().putString("shelf", a.toString()).apply()
    }
    fun glassy(context: Context, v: Float) { glass = v; prefs.edit().putFloat("glass", v).apply(); Os.glass(context.applicationContext, v) }
    fun showTime(on: Boolean) { showTime = on; prefs.edit().putBoolean("showTime", on).apply() }
    fun showPeople(on: Boolean) { showPeople = on; prefs.edit().putBoolean("showPeople", on).apply() }
    fun showWeather(on: Boolean) { showWeather = on; prefs.edit().putBoolean("showWeather", on).apply() }
    fun showEvent(on: Boolean) { showEvent = on; prefs.edit().putBoolean("showEvent", on).apply() }
    fun ripple(on: Boolean) { ripple = on; prefs.edit().putBoolean("ripple", on).apply() }
    /** Hiding a category hides all of it, including apps brought back one at a time before. */
    fun hideCategory(c: Category, on: Boolean, packages: List<String>) {
        away = if (on) away + c.name else away - c.name
        if (on) shown = shown - packages.toSet()
        prefs.edit().putStringSet("away", away).putStringSet("shown", shown).apply()
    }
    fun sort(pkg: String, c: Category) { sorted = sorted + (pkg to c.name); prefs.edit().putStringSet("sorted", sorted.map { "${it.key}=${it.value}" }.toSet()).apply() }
    fun filter(on: Boolean) { filter = on; prefs.edit().putBoolean("filter", on).apply() }
    fun countDropped() { dropped++; prefs.edit().putInt("dropped", dropped).apply() }
    fun setWallpaper(name: String) { wall = name; prefs.edit().putString("wall", name).apply() }
    fun swapCards() { cards = cards.reversed(); prefs.edit().putString("cards", cards.joinToString(",")).apply() }
    fun arrange(people: List<String>) { order = people; prefs.edit().putString("order", people.joinToString("|")).apply() }
    fun setPlace(name: String, at: String) { place = name; latLon = at; prefs.edit().putString("place", name).putString("latLon", at).apply() }
    fun setFocus(end: Long, total: Int) { focusEnd = end; focusTotal = total; prefs.edit().putLong("focusEnd", end).putInt("focusTotal", total).apply() }

    // When each held notification is due, so it isn't held again on arrival.
    fun dueAt(key: String) = prefs.getLong("due:$key", 0)
    fun setDue(key: String, at: Long) = prefs.edit().apply { if (at == 0L) remove("due:$key") else putLong("due:$key", at) }.apply()

    const val SLOTS = 12
    /** The last place in the dock holds the drawer, until the owner changes it. */
    const val TOOLS_AT = 7
    val first = 0..3
    val dock = 4..7
    /** The second row. It is only there while something is in it, and is offered once the rest is full. Nothing goes there by itself. */
    val more = 8..11
    /** Choices saved before there was a drawer in the dock, or a second row, keep their places. */
    fun grown(old: List<String>): List<String>? = when (old.size) { TOOLS_AT -> grown(old + TOOLS); TOOLS_AT + 1 -> old + List(4) { "" }; SLOTS -> old; else -> null }
    const val TOOLS = "tools"
}
