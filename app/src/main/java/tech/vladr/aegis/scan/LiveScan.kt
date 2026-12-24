package tech.vladr.aegis.scan

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import tech.vladr.aegis.ble.BleDevice
import tech.vladr.aegis.ble.BluetoothScanner
import tech.vladr.aegis.data.ScanStore
import tech.vladr.aegis.data.SettingsSource
import tech.vladr.aegis.sensors.Fix
import tech.vladr.aegis.sensors.LocationSource

/** The latest scan, whoever started it: the Scan button or Trip mode. */
data class LastScan(
    val networks: List<WifiNetwork> = emptyList(),
    val scanning: Boolean = false,
    val lastScanAt: Long? = null,
    /** Where the phone was during the last scan, or null without a fix. */
    val fix: Fix? = null,
    /** Why the results may be old, when they are. */
    val notice: String? = null,
    /** Bluetooth devices heard in the last scan, trackers first, then by signal. */
    val bluetooth: List<BleDevice> = emptyList(),
    /** Why there are no Bluetooth results, when Bluetooth could not be scanned. */
    val bluetoothNotice: String? = null,
)

/** Runs one scan at a time and saves it with the phone's location. Shared by Live Scan and Trip mode. */
class LiveScan(
    private val scanner: NetworkScanner,
    private val locator: LocationSource,
    private val repository: ScanStore,
    private val settings: SettingsSource,
    // Where scans run: the app's scope, so a scan goes on when you leave the screen.
    private val scope: CoroutineScope,
    private val clock: () -> Long = System::currentTimeMillis,
    private val bluetooth: BluetoothScanner = BluetoothScanner { emptyList() },
) {
    // The results of the last scan; only this class can change them.
    private val last = MutableStateFlow(LastScan())
    val state: StateFlow<LastScan> = last.asStateFlow()

    /** One scan: Wi-Fi, Bluetooth and GPS at the same time, then save and show the results. */
    fun scan() {
        // Ignore taps while a scan is already running.
        if (last.value.scanning) return
        // The button turns into "Scanning...".
        last.update { it.copy(scanning = true, notice = null) }
        scope.launch {
            coroutineScope {
                // The GPS fix and the two scans take seconds each; they run side by side.
                val fix = async { locator.current() }
                val heard = async { listenForBluetooth() }
                // The Wi-Fi scan waits for Android's broadcast (WifiScanner.kt).
                val outcome = scanner.scan()
                val time = clock()
                // Wait for the GPS and Bluetooth jobs to finish.
                val where = fix.await()
                val (devices, bluetoothNotice) = heard.await()
                // Read the current settings once.
                val choices = settings.settings.first()
                // Save the scan, unless the results are old or there is no location and Settings says skip.
                val notice = when {
                    !outcome.fresh -> THROTTLED
                    where == null && !choices.saveWithoutLocation -> NOT_SAVED
                    else -> {
                        // saveScan also checks for unsafe networks and following (AegisRepository.kt).
                        repository.saveScan(outcome.networks, where, time, alerts = choices.unsafeNetworkAlerts, sensitivity = choices.followingSensitivity)
                        null
                    }
                }
                // Bluetooth results are always new: there is no list from an earlier scan to hand back.
                if (devices.isNotEmpty() && (where != null || choices.saveWithoutLocation)) {
                    repository.saveBluetooth(devices, where, time, sensitivity = choices.followingSensitivity)
                }
                // Put the new results on screen.
                last.update {
                    it.copy(
                        networks = outcome.networks,
                        scanning = false,
                        lastScanAt = time,
                        fix = where,
                        notice = notice,
                        // Trackers first, then by signal.
                        bluetooth = devices.sortedWith(compareByDescending<BleDevice> { it.tracker != null }.thenByDescending { it.rssi }),
                        bluetoothNotice = bluetoothNotice,
                    )
                }
            }
        }
    }

    /** The devices heard, or none and the reason. */
    private suspend fun listenForBluetooth(): Pair<List<BleDevice>, String?> =
        try {
            bluetooth.scan() to null
        } catch (_: SecurityException) {
            emptyList<BleDevice>() to NO_BLUETOOTH_PERMISSION
        } catch (_: IllegalStateException) {
            emptyList<BleDevice>() to BLUETOOTH_OFF
        }

    companion object {
        const val NO_BLUETOOTH_PERMISSION = "Bluetooth trackers are not scanned: Aegis does not have the nearby devices permission."
        const val BLUETOOTH_OFF = "Bluetooth is off, so trackers nearby could not be heard."
        const val THROTTLED = "Android allows four scans every two minutes, so these are the latest results it has. They are not saved again."
        const val NOT_SAVED = "No location fix, so this scan was not saved, as set in Settings."
    }
}
