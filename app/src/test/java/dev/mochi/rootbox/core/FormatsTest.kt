package dev.mochi.rootbox.core

import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class FormatsTest {

    private val utc = ZoneId.of("UTC")

    private fun epoch(year: Int, month: Int, day: Int, hour: Int, minute: Int, second: Int, ms: Int = 0): Long =
        java.time.LocalDateTime.of(year, month, day, hour, minute, second, ms * 1_000_000)
            .atZone(utc).toInstant().toEpochMilli()

    @Test
    fun dateAndDateTimePatterns() {
        val at = epoch(2026, 12, 19, 21, 23, 5, 123)
        assertEquals("2026-12-19", Formats.date(at, utc))
        assertEquals("2026-12-19 21:23", Formats.dateTime(at, utc))
        assertEquals("2026-12-19 21:23:05", Formats.dateTimeSeconds(at, utc))
        assertEquals("21:23:05.123", Formats.clockTime(at, utc))
    }

    @Test
    fun fileStampSecondsAndMinutesRoundTrip() {
        val at = epoch(2026, 12, 19, 21, 23, 5)
        assertEquals("20261219-212305", Formats.fileStampSeconds(at, utc))
        assertEquals("20261219-2123", Formats.fileStampMinutes(at, utc))
        assertEquals(at, Formats.parseFileStamp("20261219-212305", utc))
        assertEquals(epoch(2026, 12, 19, 21, 23, 0), Formats.parseFileStamp("20261219-2123", utc))
        assertNull(Formats.parseFileStamp("not-a-stamp", utc))
    }

    @Test
    fun byteCountUsesSingleConsistentPrecision() {
        assertEquals("0B", Formats.byteCount(0))
        assertEquals("512B", Formats.byteCount(512))
        assertEquals("1.5KB", Formats.byteCount(1536))
        assertEquals("5.0MB", Formats.byteCount(5L * 1024 * 1024))
    }
}
