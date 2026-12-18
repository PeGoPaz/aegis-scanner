package tech.vladr.aegis.ui.map

import tech.vladr.aegis.data.Device
import tech.vladr.aegis.data.DeviceKind
import tech.vladr.aegis.data.Sighting

/** Which kind of device the map shows. */
enum class KindFilter(val label: String) {
    ALL("All"),
    WIFI("Wi-Fi"),
    BLUETOOTH("Bluetooth"),
    TRACKERS("Trackers"),
}

/** How far back the map goes: the last day, the last week, or everything kept. */
enum class Period(val label: String, val millis: Long?) {
    DAY("24 h", 24 * HOUR),
    WEEK("7 days", 7 * 24 * HOUR),
    ALL("All time", null),
}

private const val HOUR = 3_600_000L

/** The two choices above the map. Everything, at first. */
data class MapFilter(val kind: KindFilter = KindFilter.ALL, val period: Period = Period.ALL)

/** What a filter leaves: the devices it lets through, and the sightings within its period. */
data class Filtered(val devices: List<Device>, val sightings: List<Sighting>)

/** Applies [filter] at [now]. */
fun applyFilter(devices: List<Device>, sightings: List<Sighting>, filter: MapFilter, now: Long): Filtered {
    // The oldest time to keep, or null for all time.
    val since = filter.period.millis?.let { now - it }
    // Keep the devices of the chosen kind.
    val kept = devices.filter { device ->
        when (filter.kind) {
            KindFilter.ALL -> true
            KindFilter.WIFI -> device.kind == DeviceKind.WIFI_AP
            KindFilter.BLUETOOTH -> device.kind == DeviceKind.BLE
            KindFilter.TRACKERS -> device.tracker != null
        }
    }
    return Filtered(kept, if (since == null) sightings else sightings.filter { it.timestamp >= since })
}
