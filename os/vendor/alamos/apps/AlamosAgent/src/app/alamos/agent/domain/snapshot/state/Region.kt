package app.alamos.agent.domain.snapshot.state

import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime

data class Region(val locale: String, val timeZone: String) {
    fun at(epochMillis: Long): ZonedDateTime =
        Instant.ofEpochMilli(epochMillis).atZone(ZoneId.of(timeZone, ZoneId.SHORT_IDS))
}
