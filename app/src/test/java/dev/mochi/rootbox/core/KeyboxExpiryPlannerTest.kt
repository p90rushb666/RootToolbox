package dev.mochi.rootbox.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneId

class KeyboxExpiryPlannerTest {

    private val zone = ZoneId.of("Asia/Shanghai")

    private fun at(y: Int, m: Int, d: Int, h: Int = 0, min: Int = 0): Long =
        LocalDateTime.of(y, m, d, h, min).atZone(zone).toInstant().toEpochMilli()

    @Test
    fun schedulesSevenDayReminderAtNineAm() {
        val expiry = at(2026, 12, 30, 12, 0)
        val now = at(2026, 12, 19, 10, 0)
        val event = KeyboxExpiryPlanner.nextEvent(expiry, setOf(7, 3, 1), now, zone = zone)
        assertEquals(7, event?.daysBefore)
        assertEquals(at(2026, 12, 23, 9, 0), event?.triggerAt)
    }

    @Test
    fun skipsAlreadyNotifiedThresholds() {
        val expiry = at(2026, 12, 30, 12, 0)
        val now = at(2026, 12, 23, 9, 1)
        val event = KeyboxExpiryPlanner.nextEvent(expiry, setOf(7, 3, 1), now, setOf(7), zone = zone)
        assertEquals(3, event?.daysBefore)
        assertEquals(at(2026, 12, 27, 9, 0), event?.triggerAt)
    }

    @Test
    fun firesOnTheDayAtNineAfterEarlierThresholds() {
        val expiry = at(2026, 12, 30, 12, 0)
        val now = at(2026, 12, 29, 9, 5)
        val event = KeyboxExpiryPlanner.nextEvent(expiry, setOf(7, 3, 1), now, setOf(7, 3, 1), zone = zone)
        assertEquals(0, event?.daysBefore)
        assertEquals(at(2026, 12, 30, 9, 0), event?.triggerAt)
    }

    @Test
    fun catchesUpOnExpiryDayWhenNineAmHasPassed() {
        val expiry = at(2026, 12, 30, 12, 0)
        val now = at(2026, 12, 30, 10, 0)
        val event = KeyboxExpiryPlanner.nextEvent(expiry, setOf(7, 3, 1), now, setOf(7, 3, 1), zone = zone)
        assertEquals(0, event?.daysBefore)
        assertEquals(now + 5_000L, event?.triggerAt)
        // 已补发到期当天后不再重排，避免循环。
        assertNull(KeyboxExpiryPlanner.nextEvent(expiry, setOf(7, 3, 1), now + 5_000L, setOf(7, 3, 1, 0), zone = zone))
    }

    @Test
    fun expiredOrUnreadableReturnsNull() {
        val expiry = at(2026, 12, 30, 12, 0)
        assertNull(KeyboxExpiryPlanner.nextEvent(expiry, setOf(7, 3, 1), expiry, zone = zone))
        assertNull(KeyboxExpiryPlanner.nextEvent(expiry, setOf(7, 3, 1), expiry + 60_000L, zone = zone))
    }

    @Test
    fun expiryDayNineIsClampedBeforeActualExpiryMoment() {
        val expiry = at(2026, 12, 30, 8, 0)
        val now = at(2026, 12, 30, 7, 0)
        val event = KeyboxExpiryPlanner.nextEvent(expiry, emptySet(), now, zone = zone)
        assertEquals(0, event?.daysBefore)
        assertEquals(expiry - 60_000L, event?.triggerAt)
    }

    @Test
    fun daysLeftUsesLocalCalendarDates() {
        val expiry = at(2026, 12, 30, 23, 0)
        assertEquals(0L, KeyboxExpiryPlanner.daysLeft(expiry, at(2026, 12, 30, 1, 0), zone))
        assertEquals(1L, KeyboxExpiryPlanner.daysLeft(expiry, at(2026, 12, 29, 23, 59), zone))
        assertEquals(-1L, KeyboxExpiryPlanner.daysLeft(expiry, at(2026, 12, 31, 0, 1), zone))
    }

    @Test
    fun normalizeDaysDropsUnsupportedValues() {
        assertEquals(setOf(7, 3, 1), KeyboxExpiryPlanner.normalizeDays(setOf(7, 3, 1, 5, 0, -2)))
        assertEquals(setOf(30, 14), KeyboxExpiryPlanner.normalizeDays(setOf(30, 14)))
    }
}
