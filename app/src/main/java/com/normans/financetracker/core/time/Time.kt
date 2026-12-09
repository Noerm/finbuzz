package com.normans.financetracker.core.time

import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.YearMonth
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

/** The phone's clock. The app takes "now" and the zone from here only (review decision 2026-12-09). */
interface TimeSource {
    fun now(): Instant
    fun zone(): ZoneId
    // LocalDate.ofInstant needs API 34; atZone works from API 26 (minSdk).
    fun today(): LocalDate = now().atZone(zone()).toLocalDate()
    fun currentMonth(): YearMonth = YearMonth.from(today())
}

object SystemTimeSource : TimeSource {
    override fun now(): Instant = Instant.now()
    override fun zone(): ZoneId = ZoneId.systemDefault()
}

/**
 * When a transaction happened: the UTC instant, the UTC offset at entry, and the local calendar
 * date derived from both (PRD §8.5 Clock). Months group by [localDate], never by "today".
 */
data class Occurrence(val instant: Instant, val utcOffsetMinutes: Int, val localDate: LocalDate) {
    /** The wall-clock time at entry, using the stored offset. */
    fun localDateTimeAtEntry(): LocalDateTime =
        LocalDateTime.ofInstant(instant, ZoneOffset.ofTotalSeconds(utcOffsetMinutes * 60))
}

/** Builds an [Occurrence] from a date and time picked in [zone]. DST gaps shift forward. */
fun occurrenceOf(date: LocalDate, time: LocalTime, zone: ZoneId): Occurrence {
    val zdt = ZonedDateTime.of(date, time, zone)
    return Occurrence(zdt.toInstant(), zdt.offset.totalSeconds / 60, zdt.toLocalDate())
}

/** First and last day of the month as epoch days, inclusive, for the month queries. */
fun YearMonth.epochDays(): LongRange = atDay(1).toEpochDay()..atEndOfMonth().toEpochDay()

fun LocalDate.yearMonth(): YearMonth = YearMonth.from(this)

/** Display helpers. Times show in the phone's current zone (PRD §8.5). */
class DateDisplay(private val locale: Locale, private val zone: () -> ZoneId) {
    private val monthTitle = DateTimeFormatter.ofPattern("MMMM yyyy", locale)
    private val rowDate = DateTimeFormatter.ofPattern("EEE d MMM", locale)
    private val fullDate = DateTimeFormatter.ofPattern("EEE d MMM yyyy", locale)
    private val dateTime = DateTimeFormatter.ofPattern("EEE d MMM yyyy, HH:mm", locale)
    private val shortDateTime = DateTimeFormatter.ofPattern("d MMM, HH:mm", locale)
    private val dayMonth = DateTimeFormatter.ofPattern("d MMM", locale)
    private val dayMonthYear = DateTimeFormatter.ofPattern("d MMM yyyy", locale)
    private val spokenDate = DateTimeFormatter.ofPattern("d MMMM", locale)
    private val monthName = DateTimeFormatter.ofPattern("MMMM", locale)
    private val monthShort = DateTimeFormatter.ofPattern("MMM yyyy", locale)
    private val time = DateTimeFormatter.ofPattern("HH:mm", locale)

    fun month(ym: YearMonth): String = monthTitle.format(ym)
    fun monthName(ym: YearMonth): String = monthName.format(ym)
    fun monthShort(ym: YearMonth): String = monthShort.format(ym)
    fun rowDate(date: LocalDate): String = rowDate.format(date)
    fun fullDate(date: LocalDate): String = fullDate.format(date)
    fun dayMonth(date: LocalDate): String = dayMonth.format(date)
    fun dayMonthYear(date: LocalDate): String = dayMonthYear.format(date)
    fun spokenDate(date: LocalDate): String = spokenDate.format(date)
    fun dateTime(instant: Instant): String = dateTime.format(instant.atZone(zone()))
    fun shortDateTime(instant: Instant): String = shortDateTime.format(instant.atZone(zone()))
    fun dayMonthYear(instant: Instant): String = dayMonthYear.format(instant.atZone(zone()))
    fun formDate(date: LocalDate): String = rowDate.format(date)
    fun formTime(value: LocalTime): String = time.format(value)
    fun localTime(instant: Instant): LocalTime = instant.atZone(zone()).toLocalTime()
}
