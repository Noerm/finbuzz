package com.normans.financetracker.core.time

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.YearMonth
import java.time.ZoneId

class TimeTest {
    private val kl = ZoneId.of("Asia/Kuala_Lumpur")

    @Test fun monthRangeCoversFirstToLastDayInclusive() {
        val range = YearMonth.of(2026, 12).epochDays()
        assertEquals(LocalDate.of(2026, 12, 1).toEpochDay(), range.first)
        assertEquals(LocalDate.of(2026, 12, 31).toEpochDay(), range.last)
    }

    @Test fun leapFebruaryHas29Days() {
        val range = YearMonth.of(2028, 2).epochDays()
        assertEquals(29, (range.last - range.first + 1).toInt())
        assertEquals(28, YearMonth.of(2026, 2).epochDays().let { (it.last - it.first + 1).toInt() })
    }

    @Test fun occurrenceStoresInstantOffsetAndLocalDate() {
        val o = occurrenceOf(LocalDate.of(2026, 12, 8), LocalTime.of(18, 42), kl)
        assertEquals(480, o.utcOffsetMinutes)
        assertEquals(LocalDate.of(2026, 12, 8), o.localDate)
        assertEquals(LocalDateTime.of(2026, 12, 8, 18, 42), o.localDateTimeAtEntry())
    }

    @Test fun lateEveningStaysOnItsLocalDate() {
        // 23:30 local is 15:30 UTC the same day; the stored local date must be the local one.
        val o = occurrenceOf(LocalDate.of(2026, 12, 31), LocalTime.of(23, 30), kl)
        assertEquals(LocalDate.of(2026, 12, 31), o.localDate)
        assertEquals(YearMonth.of(2026, 12), o.localDate.yearMonth())
    }

    @Test fun dstGapShiftsForwardOnTheSameDate() {
        val berlin = ZoneId.of("Europe/Berlin")
        val o = occurrenceOf(LocalDate.of(2026, 3, 29), LocalTime.of(2, 30), berlin)
        assertEquals(LocalDate.of(2026, 3, 29), o.localDate)
        assertEquals(LocalTime.of(3, 30), o.localDateTimeAtEntry().toLocalTime())
    }

    @Test fun changingThePhoneDateDoesNotChangeAStoredOccurrence() {
        val clock = FixedTimeSource.at(LocalDateTime.of(2026, 12, 9, 11, 43))
        val stored = occurrenceOf(LocalDate.of(2026, 11, 30), LocalTime.of(9, 0), clock.zone())
        clock.setLocal(LocalDateTime.of(2027, 1, 15, 8, 0)) // the person changes the phone date
        assertEquals(YearMonth.of(2027, 1), clock.currentMonth())
        assertEquals(YearMonth.of(2026, 11), stored.localDate.yearMonth())
    }
}
