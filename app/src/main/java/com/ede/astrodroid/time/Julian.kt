package com.ede.astrodroid.time

import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneOffset

const val J2000_Julian = 2451545.0
private const val UNIX_EPOCH_JULIAN = 2440587.5

data class Julian(val julianDate: Double) {
    /** Interprets [date] as UTC. */
    constructor(date: LocalDateTime) : this(date.toInstant(ZoneOffset.UTC))
    constructor(instant: Instant) : this(
        UNIX_EPOCH_JULIAN + instant.epochSecond / SECONDS_IN_DAY + instant.nano / (SECONDS_IN_DAY * 1_000_000_000.0)
    )

    override fun toString(): String {
        return "$julianDate"
    }
}

