package org.dumbify.launcher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SlotsTest {
    private val eight = listOf("a", "", "c", "", "p", "", "", Store.TOOLS)
    @Test fun `what was chosen before the second row keeps its place`() { val now = Store.grown(eight)!!; assertEquals(12, now.size); assertEquals(eight, now.take(8)); assertEquals(List(4) { "" }, now.drop(8)) }
    @Test fun `older ones still get the drawer in the dock`() = assertEquals(Store.TOOLS, Store.grown(eight.take(7))!![Store.TOOLS_AT])
    @Test fun `twelve stay as they are, and nonsense is ignored`() { val all = List(12) { "$it" }; assertEquals(all, Store.grown(all)); assertNull(Store.grown(listOf("x"))) }
    @Test fun `every place is on the screen once`() = assertEquals((0 until Store.SLOTS).toList(), listOf(Store.first, Store.more, Store.dock).flatten().sorted())
}
