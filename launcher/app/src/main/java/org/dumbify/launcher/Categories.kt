package org.dumbify.launcher

import android.content.Context
import android.content.pm.ApplicationInfo
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/** The Play Store's own categories. All games are one, because Android doesn't say which sort a game is. */
enum class Category(val label: String) {
    Art("Art & Design"), Auto("Auto & Vehicles"), Beauty("Beauty"), Books("Books & Reference"), Business("Business"), Comics("Comics"),
    Communication("Communication"), Dating("Dating"), Education("Education"), Entertainment("Entertainment"), Events("Events"), Finance("Finance"),
    Food("Food & Drink"), Games("Games"), Health("Health & Fitness"), House("House & Home"), Libraries("Libraries & Demo"), Lifestyle("Lifestyle"),
    Maps("Maps & Navigation"), Medical("Medical"), Music("Music & Audio"), News("News & Magazines"), Parenting("Parenting"),
    Personalization("Personalization"), Photography("Photography"), Productivity("Productivity"), Shopping("Shopping"), Social("Social"),
    Sports("Sports"), Tools("Tools"), Travel("Travel & Local"), Video("Video Players & Editors"), Weather("Weather"),
    /** Not a Play category: for apps nothing here recognises, until the owner says. */
    Unsorted("Not sorted yet");

    companion object { fun named(name: String) = entries.firstOrNull { it.name == name } }
}

/**
 * Works out an app's category on the phone. Android only knows a few broad kinds, and asking the Play Store would tell
 * Google what is installed, so a list in the project fills in the rest.
 */
class Sorter(text: String) {
    private val packages = HashMap<String, Category>()
    private val words = HashMap<String, Category>()

    init {
        var now = Category.Unsorted
        text.lineSequence().map { it.trim() }.filter { it.isNotEmpty() && it[0] != '#' }.forEach { l ->
            if (l[0] == '[') now = Category.entries.first { it.label == l.trim('[', ']') }
            else if (l[0] == '~') words[l.drop(1).lowercase()] = now else packages[l.lowercase()] = now
        }
    }

    fun sort(pkg: String, label: String, glyph: String? = null, android: Int = ApplicationInfo.CATEGORY_UNDEFINED, system: Boolean = false): Category {
        var part = pkg.lowercase()
        while (true) { packages[part]?.let { return it }; val dot = part.lastIndexOf('.'); if (dot < 0) break; part = part.take(dot) }
        if (Rules.isMessenger(pkg)) return Category.Communication
        if (android == ApplicationInfo.CATEGORY_GAME) return Category.Games
        glyphs[glyph]?.let { return it }
        (label.lowercase().split(SPLIT) + pkg.lowercase().split(SPLIT)).firstNotNullOfOrNull { words[it] }?.let { return it }
        return kinds[android] ?: if (system) Category.Tools else Category.Unsorted
    }

    companion object {
        private val SPLIT = Regex("[^\\p{L}\\p{N}]+")
        private val glyphs = mapOf(
            "phone" to Category.Communication, "message-circle" to Category.Communication, "users" to Category.Communication, "camera" to Category.Photography, "image" to Category.Photography,
            "calendar" to Category.Productivity, "notebook-pen" to Category.Productivity, "clock" to Category.Tools, "calculator" to Category.Tools, "folder" to Category.Tools,
            "settings" to Category.Tools, "flashlight" to Category.Tools, "mic" to Category.Tools, "voice" to Category.Productivity, "list" to Category.Productivity, "store" to Category.Tools, "cloud-rain" to Category.Weather,
            "crown" to Category.Games, "spade" to Category.Games, "grid-3x3" to Category.Games, "square-stack" to Category.Games,
        )
        private val kinds = mapOf(
            ApplicationInfo.CATEGORY_AUDIO to Category.Music, ApplicationInfo.CATEGORY_VIDEO to Category.Video, ApplicationInfo.CATEGORY_IMAGE to Category.Photography,
            ApplicationInfo.CATEGORY_SOCIAL to Category.Social, ApplicationInfo.CATEGORY_NEWS to Category.News, ApplicationInfo.CATEGORY_MAPS to Category.Maps,
            ApplicationInfo.CATEGORY_PRODUCTIVITY to Category.Productivity, ApplicationInfo.CATEGORY_ACCESSIBILITY to Category.Tools,
        )
        @Volatile private var loaded: Sorter? = null
        fun get(context: Context) = loaded ?: Sorter(context.resources.openRawResource(R.raw.categories).bufferedReader().readText()).also { loaded = it }
    }
}

@Composable
fun CategoriesScreen(state: Launcher) = Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp, 18.dp, 16.dp, 24.dp)) {
    Title("Categories", Modifier.padding(start = 10.dp))
    T("Turn one off to keep all its apps out of the drawer. If an app is in the wrong place, hold it in the drawer to move it.", 18, Modifier.padding(12.dp, 10.dp, 30.dp, 18.dp), 500, line = 1.4f)
    val here = state.apps.distinctBy { it.pkg }.groupBy { it.category }
    // The order stays put while switches are flipped.
    val order = remember(state.apps) { Category.entries.partition { it in here } }
    val row = @Composable { c: Category ->
        val apps = here[c].orEmpty()
        // Distractions are counted, never named.
        val plain = apps.filter { !it.distracting || it.pkg in Store.shown }
        val more = apps.size - plain.size
        val sub = when {
            apps.isEmpty() -> null
            plain.isEmpty() -> if (more == 1) "1 app, already hidden" else "$more apps, already hidden"
            else -> plain.take(3).joinToString { it.label } + (if (plain.size > 3) " and ${plain.size - 3} more" else "") + if (more > 0) ". $more already hidden" else ""
        }
        val on = c.name !in Store.away
        Check(c.label, sub, on) { Store.hideCategory(c, on, apps.map { it.pkg }) }
    }
    order.first.forEach { row(it) }
    T("Nothing installed. Turn one off and new apps of that kind stay hidden too.", 16, Modifier.padding(12.dp, 24.dp, 12.dp, 6.dp), 500, Peach, line = 1.35f)
    order.second.filter { it != Category.Unsorted }.forEach { row(it) }
}

@Composable
fun SortScreen(state: Launcher) = Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp, 18.dp, 16.dp, 24.dp)) {
    val app = state.sorting ?: return@Column
    Title(app.label, Modifier.padding(start = 10.dp))
    T("Choose its category.", 18, Modifier.padding(12.dp, 10.dp, 30.dp, 18.dp), 500)
    Category.entries.filter { it != Category.Unsorted }.forEach { c -> Line(if (app.category == c) "check" else "folder", c.label, if (app.category == c) "Now" else null) { Store.sort(app.pkg, c); state.back() } }
}
