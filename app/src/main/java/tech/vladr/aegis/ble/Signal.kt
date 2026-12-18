package tech.vladr.aegis.ble

// Hotter and colder, from the signal strength of one device.

/** One advertisement heard from the device being followed. */
data class Reading(val rssi: Int, val at: Long)

/** Getting closer to the device, further away, or neither for sure. */
enum class Trend { WARMER, COLDER, SAME }

/** The signal level at [now]. */
fun levelAt(readings: List<Reading>, now: Long): Int? {
    // Median of the last 4 seconds, so one odd reading does not move the meter.
    val recent = readings.filter { it.at in (now - WINDOW_MS)..now }.map { it.rssi }.sorted()
    if (recent.isEmpty()) return null
    val middle = recent.size / 2
    return if (recent.size % 2 == 1) recent[middle] else (recent[middle - 1] + recent[middle]) / 2
}

/** Whether the signal at [now] is stronger or weaker than one window earlier. */
fun trendAt(readings: List<Reading>, now: Long): Trend? {
    val current = levelAt(readings, now) ?: return null
    val before = levelAt(readings, now - WINDOW_MS) ?: return null
    return when {
        current - before >= MARGIN_DB -> Trend.WARMER
        before - current >= MARGIN_DB -> Trend.COLDER
        else -> Trend.SAME
    }
}

/** Only the readings [levelAt] and [trendAt] can still look at: two windows back from [now]. */
fun keepRecent(readings: List<Reading>, now: Long): List<Reading> = readings.filter { it.at >= now - 2 * WINDOW_MS }

/** 4 seconds: long enough to hear an AirTag away from its owner at least once. */
const val WINDOW_MS = 4_000L

/** The signal jumps about 4 dB even when nothing moves, so less than that counts as "same". */
const val MARGIN_DB = 4
