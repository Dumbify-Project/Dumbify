package org.dumbify.launcher

import java.time.LocalDateTime

/** The next delivery strictly after [now]. [times] are minutes after midnight, and must not be empty. */
fun nextDelivery(now: LocalDateTime, times: List<Int>): LocalDateTime {
    val midnight = now.toLocalDate().atStartOfDay()
    val today = times.sorted().map { now.toLocalDate().atTime(it / 60, it % 60) }.firstOrNull { it.isAfter(now) }
    return today ?: midnight.plusDays(1).toLocalDate().atTime(times.min() / 60, times.min() % 60)
}
