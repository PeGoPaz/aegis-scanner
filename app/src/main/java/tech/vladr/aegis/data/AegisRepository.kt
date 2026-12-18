package tech.vladr.aegis.data

import androidx.room.withTransaction
import kotlinx.coroutines.flow.Flow
import tech.vladr.aegis.ble.BleDevice
import tech.vladr.aegis.detection.Sensitivity
import tech.vladr.aegis.detection.WINDOW_MS
import tech.vladr.aegis.detection.followingYou
import tech.vladr.aegis.detection.isUnsafeNetwork
import tech.vladr.aegis.scan.WifiNetwork
import tech.vladr.aegis.scan.isPrivateAddress
import tech.vladr.aegis.sensors.Fix

/** What saving a scan needs. */
interface ScanStore {
    fun devices(): Flow<List<Device>>
    suspend fun saveScan(
        networks: List<WifiNetwork>,
        fix: Fix?,
        time: Long,
        alerts: Boolean = true,
        sensitivity: Sensitivity = Sensitivity.NORMAL,
    ): List<Device>

    suspend fun saveBluetooth(devices: List<BleDevice>, fix: Fix?, time: Long, sensitivity: Sensitivity = Sensitivity.NORMAL): List<Device>
}

/** Told when a device starts following you, once its alert is saved. */
fun interface FollowingListener {
    suspend fun startedFollowing(device: Device, places: Int)
}

/** The one place the screens go to for data. */
class AegisRepository(
    private val db: AegisDatabase,
    private val following: FollowingListener = FollowingListener { _, _ -> },
) : ScanStore {

    // Flows from Room send a new list every time the table changes.
    override fun devices(): Flow<List<Device>> = db.devices().observeAll()

    /** Sightings with a location, oldest first: what the map is drawn from. */
    fun locatedSightings(): Flow<List<Sighting>> = db.sightings().observeLocated()

    fun device(id: Long): Flow<Device?> = db.devices().observe(id)

    /** One device's history, newest first. */
    fun sightings(deviceId: Long): Flow<List<Sighting>> = db.sightings().observeForDevice(deviceId)

    /** Marking a device as yours also settles its alerts: yours never alert. */
    suspend fun setStatus(deviceId: Long, status: DeviceStatus) = db.withTransaction {
        db.devices().setStatus(deviceId, status)
        if (status == DeviceStatus.TRUSTED || status == DeviceStatus.HOME) db.alerts().dismissFor(deviceId)
    }

    /** A blank name goes back to the network's own. */
    suspend fun rename(deviceId: Long, name: String) = db.devices().rename(deviceId, name.trim().ifEmpty { null })

    suspend fun clearHistory(deviceId: Long) = db.sightings().deleteForDevice(deviceId)

    /** Your trusted and home devices, trusted first. */
    fun ownDevices(): Flow<List<Device>> = db.devices().observeWithStatus(listOf(DeviceStatus.TRUSTED, DeviceStatus.HOME))

    /** Adds a device of yours by hand, by its address. */
    suspend fun addOwnDevice(address: String, name: String, status: DeviceStatus, time: Long) = db.withTransaction {
        val normalised = address.trim().lowercase()
        val known = db.devices().findByAddress(normalised)
        if (known == null) {
            db.devices().insert(
                Device(address = normalised, name = name.trim(), kind = DeviceKind.WIFI_AP, status = status, firstSeen = time, lastSeen = time),
            )
        } else {
            db.devices().update(known.copy(customName = name.trim().ifEmpty { null } ?: known.customName, status = status))
            db.alerts().dismissFor(known.id)
        }
    }

    /** Forgets everything Aegis has saved: devices, sightings and alerts. */
    suspend fun deleteEverything() = db.clearAllTables()

    suspend fun deleteDevice(deviceId: Long) = db.devices().delete(deviceId)

    /** Saves a scan: each network becomes a device the first time it is seen and gets a sighting. */
    override suspend fun saveScan(networks: List<WifiNetwork>, fix: Fix?, time: Long, alerts: Boolean, sensitivity: Sensitivity): List<Device> {
        // Devices that started following you, to notify about after saving.
        val raised = mutableListOf<Pair<Device, Int>>()
        // One transaction: the whole scan is saved, or nothing.
        val saved = db.withTransaction {
            networks.map { network ->
                // Already saved? Look it up by its BSSID.
                val known = db.devices().findByAddress(network.bssid)
                val device = if (known == null) {
                    // First time seen: make a new device.
                    val fresh = Device(
                        address = network.bssid,
                        name = network.ssid,
                        kind = DeviceKind.WIFI_AP,
                        security = network.security,
                        firstSeen = time,
                        lastSeen = time,
                    )
                    fresh.copy(id = db.devices().insert(fresh))
                } else {
                    // A network can change its name or protection; keep what it says now.
                    known.copy(name = network.ssid, security = network.security, lastSeen = time).also { db.devices().update(it) }
                }
                // Every scan adds one sighting: where, when, how strong.
                db.sightings().insert(
                    Sighting(
                        deviceId = device.id,
                        latitude = fix?.latitude,
                        longitude = fix?.longitude,
                        accuracy = fix?.accuracyMetres,
                        rssi = network.rssi,
                        timestamp = time,
                    ),
                )
                // Open or WEP network: one alert, only the first time it is seen.
                if (alerts && isUnsafeNetwork(device) && db.alerts().countAll(device.id, AlertKind.UNSAFE_NETWORK) == 0) {
                    db.alerts().insert(Alert(deviceId = device.id, kind = AlertKind.UNSAFE_NETWORK, createdAt = time))
                }
                // A network can follow you too: the hotspot of a phone in someone's bag.
                if (isPrivateAddress(device.address)) alertIfFollowing(device, time, sensitivity)?.let { raised += device to it }
                device
            }
        }
        tell(raised)
        return saved
    }

    /** Saves the Bluetooth devices heard in a scan, the same way as networks. */
    override suspend fun saveBluetooth(devices: List<BleDevice>, fix: Fix?, time: Long, sensitivity: Sensitivity): List<Device> {
        // Devices that started following you, to notify about after saving.
        val raised = mutableListOf<Pair<Device, Int>>()
        // One transaction: the whole scan is saved, or nothing.
        val saved = db.withTransaction {
            devices.map { heard ->
                // Already saved? Look it up by its address.
                val known = db.devices().findByAddress(heard.address)
                val device = if (known == null) {
                    // First time heard: make a new device.
                    val fresh = Device(
                        address = heard.address,
                        name = heard.name,
                        kind = DeviceKind.BLE,
                        tracker = heard.tracker?.kind,
                        firstSeen = time,
                        lastSeen = time,
                    )
                    fresh.copy(id = db.devices().insert(fresh))
                } else {
                    known.copy(name = heard.name.ifEmpty { known.name }, tracker = heard.tracker?.kind ?: known.tracker, lastSeen = time)
                        .also { db.devices().update(it) }
                }
                // Every scan adds one sighting: where, when, how strong.
                db.sightings().insert(
                    Sighting(
                        deviceId = device.id,
                        latitude = fix?.latitude,
                        longitude = fix?.longitude,
                        accuracy = fix?.accuracyMetres,
                        rssi = heard.rssi,
                        timestamp = time,
                    ),
                )
                // Has this device been following you?
                alertIfFollowing(device, time, sensitivity)?.let { raised += device to it }
                device
            }
        }
        tell(raised)
        return saved
    }

    /** Raises a "following you" alert when a device's sightings say it has moved with you. */
    private suspend fun alertIfFollowing(device: Device, time: Long, sensitivity: Sensitivity): Int? {
        // It already has an open alert: do not raise another.
        if (db.alerts().countActive(device.id, AlertKind.FOLLOWING) > 0) return null
        val lastDismissed = db.alerts().lastDismissed(device.id, AlertKind.FOLLOWING)
        // Only the hours the rule looks at: before, it read the device's whole history every scan.
        val since = maxOf(time - WINDOW_MS, lastDismissed?.plus(1) ?: Long.MIN_VALUE)
        // The rule itself is in FollowingRule.kt.
        val following = followingYou(device, db.sightings().forDeviceSince(device.id, since), sensitivity.thresholds) ?: return null
        db.alerts().insert(Alert(deviceId = device.id, kind = AlertKind.FOLLOWING, places = following.places, createdAt = time))
        return following.places
    }

    /** Sends the notifications, once the transaction has finished. */
    private suspend fun tell(raised: List<Pair<Device, Int>>) = raised.forEach { (device, places) -> following.startedFollowing(device, places) }

    fun activeAlerts(): Flow<List<AlertWithDevice>> = db.alerts().observeActive()

    fun activeAlertCount(): Flow<Int> = db.alerts().observeActiveCount()

    suspend fun dismissAlert(alertId: Long) = db.alerts().dismiss(alertId)
}
