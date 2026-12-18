package tech.vladr.aegis.ble

import tech.vladr.aegis.sensors.normalise

// Which way a device is, from one person turning slowly on the spot.

/** One reading during a sweep. */
data class Sample(val heading: Float, val rssi: Int, val at: Long)

/** Where the signal was strongest. */
data class Bearing(val degrees: Float, val contrastDb: Int)

/** The bearing of the device from a sweep's [samples], or null when they cannot say yet. */
fun bearingOf(samples: List<Sample>): Bearing? {
    // Put each reading in one of 12 slices by direction; take the median of each slice.
    val sectors = samples
        .groupBy { (normalise(it.heading) / SECTOR_DEGREES).toInt() % SECTORS }
        .mapValues { (_, inSector) -> median(inSector.map { it.rssi }) }
    if (sectors.size < MIN_SECTORS) return null
    // The strongest slice, compared with the median of the others.
    val best = sectors.maxBy { it.value }
    val rest = median(sectors.filterKeys { it != best.key }.values.toList())
    val contrast = best.value - rest
    if (contrast < MIN_CONTRAST_DB) return null
    return Bearing(best.key * SECTOR_DEGREES + SECTOR_DEGREES / 2, contrast)
}

/** Only the samples of the last [SWEEP_MS]. */
fun keepSweep(samples: List<Sample>, now: Long): List<Sample> = samples.filter { it.at >= now - SWEEP_MS }

private fun median(values: List<Int>): Int {
    val sorted = values.sorted()
    val middle = sorted.size / 2
    return if (sorted.size % 2 == 1) sorted[middle] else (sorted[middle - 1] + sorted[middle]) / 2
}

/** The circle is cut into 12 slices of 30°, like the hours on a clock. */
const val SECTOR_DEGREES = 30f
private const val SECTORS = 12

/** Readings from at least 8 of the 12 slices: two thirds of a full turn. */
const val MIN_SECTORS = 8

/** The best slice must be 5 dB stronger: your body blocks about 5 to 15 dB. */
const val MIN_CONTRAST_DB = 5

/** Long enough for a slow full turn, short enough to forget the last spot after walking on. */
const val SWEEP_MS = 20_000L
