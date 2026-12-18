package tech.vladr.aegis.ble

/** What a Bluetooth LE advertisement says about the device that sent it. */
class Advertisement(
    /** Manufacturer specific data by company id, without the id itself. */
    val manufacturerData: Map<Int, ByteArray> = emptyMap(),
    /** Service data by 16-bit service UUID, without the UUID. */
    val serviceData: Map<Int, ByteArray> = emptyMap(),
    /** The 16-bit service UUIDs the advertisement lists. */
    val serviceUuids: Set<Int> = emptySet(),
)

enum class TrackerKind(val label: String) {
    AIRTAG("AirTag"),
    FIND_MY_ACCESSORY("Find My accessory"),
    AIRPODS("AirPods"),
    APPLE_DEVICE("Apple device"),
    GOOGLE_FIND_MY("Find My Device tracker"),
    SMARTTAG("Samsung SmartTag"),
    TILE("Tile"),
    CHIPOLO("Chipolo"),
    PEBBLEBEE("Pebblebee"),
}

/** A device on a finding network: anyone's phone nearby reports where it is to its owner. */
data class Tracker(val kind: TrackerKind, val separated: Boolean? = null)

/** Which tracker sent an advertisement, if any. */
fun recogniseTracker(ad: Advertisement): Tracker? =
    // Apple first, then Google, then the other makers by their service UUID.
    apple(ad.manufacturerData[APPLE])
        ?: google(ad.serviceData[EDDYSTONE])
        ?: when {
            SAMSUNG_TAG in ad.serviceData || SAMSUNG_TAG in ad.serviceUuids -> Tracker(TrackerKind.SMARTTAG)
            TILE in ad.serviceUuids || TILE in ad.serviceData -> Tracker(TrackerKind.TILE)
            CHIPOLO in ad.serviceUuids || CHIPOLO in ad.serviceData -> Tracker(TrackerKind.CHIPOLO)
            PEBBLEBEE in ad.serviceUuids || PEBBLEBEE in ad.serviceData -> Tracker(TrackerKind.PEBBLEBEE)
            else -> null
        }

/** Apple's Find My ("offline finding") message: type 0x12, its length, then a status byte. */
private fun apple(data: ByteArray?): Tracker? {
    if (data == null || data.size < 3 || data[0] != OFFLINE_FINDING) return null
    // Two bits of the status byte say what kind of Apple device it is.
    val kind = when ((data[2].toInt() and 0x30) shr 4) {
        1 -> TrackerKind.AIRTAG
        2 -> TrackerKind.FIND_MY_ACCESSORY
        3 -> TrackerKind.AIRPODS
        else -> TrackerKind.APPLE_DEVICE
    }
    // A longer message means it is away from its owner.
    return Tracker(kind, separated = data[1] == SEPARATED_LENGTH)
}

/** Google's Find My Device Network uses the Eddystone service with frame type 0x40. */
private fun google(data: ByteArray?): Tracker? {
    val frame = data?.firstOrNull()?.toInt()?.and(0xFF) ?: return null
    return when (frame) {
        0x40 -> Tracker(TrackerKind.GOOGLE_FIND_MY, separated = false)
        0x41 -> Tracker(TrackerKind.GOOGLE_FIND_MY, separated = true)
        else -> null
    }
}

private const val APPLE = 0x004C
private const val OFFLINE_FINDING: Byte = 0x12
private const val SEPARATED_LENGTH: Byte = 0x19
private const val EDDYSTONE = 0xFEAA
private const val SAMSUNG_TAG = 0xFD5A
private const val TILE = 0xFEED
private const val CHIPOLO = 0xFE33
private const val PEBBLEBEE = 0xFA25
