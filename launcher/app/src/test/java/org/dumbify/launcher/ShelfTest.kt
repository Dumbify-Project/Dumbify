package org.dumbify.launcher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class ShelfTest {
    private fun ids(list: List<Entry>) = list.map { it.id }
    private val abcd = listOf("a", "b", "c", "d").map { Icon(it) }
    private val folder = Folder("f", "Games", listOf("b", "c"))

    @Test fun startsInTheGivenOrder() = assertEquals(listOf("a", "b"), ids(Shelf.show(emptyList(), listOf("a", "b"))))
    @Test fun newAppsGoLastAndGoneAppsLeave() = assertEquals(listOf("c", "a", "z"), ids(Shelf.show(listOf(Icon("c"), Icon("gone"), Icon("a")), listOf("a", "c", "z"))))
    @Test fun moves() { assertEquals(listOf("b", "c", "a", "d"), ids(Shelf.move(abcd, "a", 2))); assertEquals(listOf("d", "a", "b", "c"), ids(Shelf.move(abcd, "d", 0))) }

    @Test fun twoAppsMakeAFolderInPlace() {
        val out = Shelf.merge(abcd, "a", "c", "f", "Folder")
        assertEquals(listOf("b", "f", "d"), ids(out)); assertEquals(listOf("c", "a"), (out[1] as Folder).keys)
    }
    @Test fun joinsAFolder() = assertEquals(listOf("b", "c", "a"), (Shelf.merge(listOf(Icon("a"), folder), "a", "f", "x", "x").single() as Folder).keys)
    @Test fun foldersDoNotNest() = assertFalse(Shelf.canMerge(listOf(folder, Icon("a")), "f", "a"))

    @Test fun takingOutLeavesNoFolderOfOne() = assertEquals(listOf<Entry>(Icon("a"), Icon("c"), Icon("b")), Shelf.takeOut(listOf(Icon("a"), folder), "f", "b", 2))
    @Test fun aHiddenAppShrinksItsFolderButIsNotLost() {
        val saved = listOf(Icon("a"), folder)
        assertEquals(listOf<Entry>(Icon("a"), Icon("c")), Shelf.show(saved, listOf("a", "c")))
        assertEquals(saved, Shelf.show(saved, listOf("a", "b", "c")))
    }
    @Test fun neverLosesOrRepeatsAnApp() {
        var list: List<Entry> = ('a'..'h').map { Icon("$it") }
        list = Shelf.merge(list, "a", "b", "folder:1", "F"); list = Shelf.merge(list, "c", "folder:1", "x", "x"); list = Shelf.move(list, "folder:1", 5); list = Shelf.takeOut(list, "folder:1", "b", 0)
        assertEquals(('a'..'h').map { "$it" }, list.flatMap { if (it is Folder) it.keys else listOf(it.id) }.sorted())
    }
    @Test fun reordersInsideAFolder() = assertEquals(listOf("b", "c", "a"), Shelf.reorder(listOf("a", "b", "c"), "a", 2))
}
