package org.dumbify.launcher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class JellyTest {
    @Test fun followsCloselyAtFirst() = assertEquals(0.98f, rubber(1f, 50f), 0.01f)
    @Test fun neverPassesItsLimit() = assertTrue(rubber(5000f, 50f) < 50f && rubber(-5000f, 50f) > -50f)
    @Test fun keepsGrowing() = assertTrue(rubber(40f, 50f) < rubber(80f, 50f))
}
