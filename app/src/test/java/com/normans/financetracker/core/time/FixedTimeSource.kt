package com.normans.financetracker.core.time

import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId

/** A settable clock for tests. */
class FixedTimeSource(
    var instant: Instant,
    var zoneId: ZoneId = ZoneId.of("Asia/Kuala_Lumpur"),
) : TimeSource {
    override fun now(): Instant = instant
    override fun zone(): ZoneId = zoneId

    fun setLocal(dateTime: LocalDateTime) {
        instant = dateTime.atZone(zoneId).toInstant()
    }

    companion object {
        fun at(dateTime: LocalDateTime, zone: ZoneId = ZoneId.of("Asia/Kuala_Lumpur")) =
            FixedTimeSource(dateTime.atZone(zone).toInstant(), zone)
    }
}
