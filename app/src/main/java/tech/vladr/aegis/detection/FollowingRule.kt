package tech.vladr.aegis.detection

import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt
import tech.vladr.aegis.ble.TrackerKind
import tech.vladr.aegis.data.Device
import tech.vladr.aegis.data.DeviceStatus
import tech.vladr.aegis.data.Sighting

/** Why a device looks as if it is following you. */
data class Following(val places: Int, val from: Long, val to: Long)

/** Whether a device keeps turning up where you go. */
fun followingYou(
    device: Device,
    sightings: List<Sighting>,
    thresholds: FollowingThresholds = Sensitivity.NORMAL.thresholds,
): Following? {
    // Your own devices never alert.
    if (device.status == DeviceStatus.TRUSTED || device.status == DeviceStatus.HOME) return null
    // Only sightings with a location good to 100 m, oldest first.
    val located = sightings
        .filter { it.latitude != null && it.longitude != null && (it.accuracy ?: 0f) <= MAX_ACCURACY_M }
        .sortedBy { it.timestamp }
    val latest = located.lastOrNull() ?: return null
    // Only the last 12 hours.
    val recent = located.filter { latest.timestamp - it.timestamp <= WINDOW_MS }

    // Each place is where the device was first seen there.
    val places = mutableListOf<Sighting>()
    for (sighting in recent) {
        if (places.none { metresBetween(it, sighting) < thresholds.placeRadiusMetres }) places += sighting
    }
    val from = recent.first().timestamp
    // Enough different places over enough time? Then it is following you.
    if (places.size < thresholds.places || latest.timestamp - from < thresholds.minSpanMs) return null
    return Following(places.size, from, latest.timestamp)
}

/** The distance between two located sightings along the Earth's surface (haversine). */
fun metresBetween(a: Sighting, b: Sighting): Double {
    val lat1 = Math.toRadians(a.latitude!!)
    val lat2 = Math.toRadians(b.latitude!!)
    val dLat = lat2 - lat1
    val dLon = Math.toRadians(b.longitude!! - a.longitude!!)
    // Haversine formula: the distance between two points on a sphere.
    val h = sin(dLat / 2).pow(2) + cos(lat1) * cos(lat2) * sin(dLon / 2).pow(2)
    return 2 * EARTH_RADIUS_M * asin(sqrt(h))
}

const val MAX_ACCURACY_M = 100f
const val WINDOW_MS = 12 * 60 * 60 * 1000L
private const val EARTH_RADIUS_M = 6_371_000.0

/** What a "following you" alert says, in words: what was seen, and what to do about it. */
fun followingReason(places: Int, tracker: TrackerKind?): String {
    val what = if (tracker != null) "This ${tracker.label}" else "This device"
    val check = when (tracker) {
        TrackerKind.AIRTAG, TrackerKind.FIND_MY_ACCESSORY -> " Apple's Tracker Detect app can make it play a sound so you can find it."
        null -> ""
        else -> " Its maker's app can make it play a sound to find it."
    }
    return "$what was seen in $places places as you moved. If it is not yours or someone's with you, " +
        "it may be travelling with you: check your bag, pockets and car.$check"
}
