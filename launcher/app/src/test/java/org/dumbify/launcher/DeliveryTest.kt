package org.dumbify.launcher

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDateTime

class DeliveryTest {
    private val times = listOf(570, 750, 1080) // 9:30, 12:30, 18:00
    private fun at(h: Int, m: Int, day: Int = 30) = LocalDateTime.of(2026, 12, day, h, m)

    @Test fun picksTheNextTimeToday() = assertEquals(at(12, 30), nextDelivery(at(9, 41), times))
    @Test fun skipsATimeThatIsExactlyNow() = assertEquals(at(12, 30), nextDelivery(at(9, 30), times))
    @Test fun rollsOverToTomorrow() = assertEquals(at(9, 30, 31), nextDelivery(at(18, 5), times))
    @Test fun rollsOverTheYear() = assertEquals(LocalDateTime.of(2027, 1, 1, 9, 30), nextDelivery(at(23, 0, 31), times))
    @Test fun orderDoesNotMatter() = assertEquals(at(9, 30), nextDelivery(at(8, 0), times.reversed()))
}
