package org.dumbify.launcher

/** One place in the drawer: an app, or a folder of apps. Apps are named by their package/class key. */
sealed class Entry { abstract val id: String }
data class Icon(val key: String) : Entry() { override val id get() = key }
data class Folder(override val id: String, val name: String, val keys: List<String>) : Entry()

/** The drawer's order and folders. Plain list work, so it can be tested without a phone. */
object Shelf {
    const val FOLDER_MAX = 24

    /** What to show: the saved order, minus apps that are gone or hidden, plus new ones at the end. */
    fun show(saved: List<Entry>, apps: List<String>): List<Entry> {
        val here = apps.toSet()
        val kept = saved.mapNotNull { e ->
            when (e) {
                is Icon -> e.takeIf { it.key in here }
                is Folder -> tidy(e.copy(keys = e.keys.filter { it in here }))
            }
        }
        val placed = kept.flatMap { if (it is Folder) it.keys else listOf((it as Icon).key) }.toSet()
        return kept + apps.filter { it !in placed }.map { Icon(it) }
    }

    /** A folder of one is just that app, and a folder of none is nothing. */
    private fun tidy(f: Folder): Entry? = when (f.keys.size) { 0 -> null; 1 -> Icon(f.keys[0]); else -> f }

    fun move(list: List<Entry>, id: String, to: Int): List<Entry> {
        val item = list.firstOrNull { it.id == id } ?: return list
        val rest = list.filter { it.id != id }
        return rest.toMutableList().also { it.add(to.coerceIn(0, rest.size), item) }
    }

    fun canMerge(list: List<Entry>, id: String, into: String): Boolean {
        val target = list.firstOrNull { it.id == into } ?: return false
        return id != into && list.any { it.id == id && it is Icon } && (target !is Folder || target.keys.size < FOLDER_MAX)
    }

    /** Drops one app onto another to start a folder, or onto a folder to join it. */
    fun merge(list: List<Entry>, id: String, into: String, folder: String, name: String): List<Entry> {
        if (!canMerge(list, id, into)) return list
        return list.filter { it.id != id }.map { e ->
            if (e.id != into) e else if (e is Folder) e.copy(keys = e.keys + id) else Folder(folder, name, listOf(into, id))
        }
    }

    /** Takes an app out and puts it at [to]. */
    fun takeOut(list: List<Entry>, folder: String, key: String, to: Int): List<Entry> {
        if (list.none { it is Folder && it.id == folder && key in it.keys }) return list
        val rest = list.mapNotNull { if (it is Folder && it.id == folder) tidy(it.copy(keys = it.keys - key)) else it }
        return rest.toMutableList().also { it.add(to.coerceIn(0, rest.size), Icon(key)) }
    }

    fun edit(list: List<Entry>, folder: String, change: (Folder) -> Folder) = list.map { if (it is Folder && it.id == folder) change(it) else it }
    fun reorder(keys: List<String>, key: String, to: Int) = (keys - key).toMutableList().also { it.add(to.coerceIn(0, it.size), key) }.toList()
}
