package org.dumbify.launcher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ContactsTest {
    private val all = listOf(Contact(1, "Zoë Hart", listOf("Mobile" to "(555) 010-2233"), true), Contact(2, "Ana-Maria Lopez", listOf("Work" to "+1 555 777 8899"), false), Contact(3, "Hank", listOf("Home" to "0123"), false))
    private fun found(s: String) = Contacts.find(all, s).map { it.id }

    @Test fun `names match from the start of any part, whatever the accents`() {
        assertEquals(listOf(1L), found("zoe")); assertEquals(listOf(1L, 3L), found("ha")); assertEquals(listOf(2L), found("maria lo")); assertTrue(found("oe").isEmpty())
    }
    @Test fun `numbers match in any piece, however they are written`() { assertEquals(listOf(1L), found("0102")); assertEquals(listOf(2L), found("777-88")) }
    @Test fun `nothing typed shows everyone`() = assertEquals(3, found(" ").size)
    @Test fun `the knob lands exactly, then rests`() {
        val k = Knob(); k.put(100f); k.held = true; k.to = 300f
        repeat(30) { k.step(0.008f, 12f) }
        assertTrue(k.lift > 0.9f && k.at > 200f)
        k.held = false; k.to = 500f
        repeat(400) { if (!k.resting) k.step(0.008f, 12f) }
        assertTrue(k.resting); assertEquals(500f, k.at, 0f)
    }
}
