package tech.vladr.aegis.ui.scan

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.stateIn
import tech.vladr.aegis.AegisApplication
import tech.vladr.aegis.ble.BleDevice
import tech.vladr.aegis.ble.BluetoothScanner
import tech.vladr.aegis.data.Device
import tech.vladr.aegis.data.ScanStore
import tech.vladr.aegis.data.SettingsSource
import tech.vladr.aegis.scan.BatteryUse
import tech.vladr.aegis.scan.LiveScan
import tech.vladr.aegis.scan.NetworkScanner
import tech.vladr.aegis.scan.Trip
import tech.vladr.aegis.scan.TripControl
import tech.vladr.aegis.scan.TripEvery
import tech.vladr.aegis.scan.TripMode
import tech.vladr.aegis.scan.WifiNetwork
import tech.vladr.aegis.sensors.Fix
import tech.vladr.aegis.sensors.LocationSource
import tech.vladr.aegis.sensors.MotionSource

/** What the Live Scan screen shows. */
data class ScanUiState(
    val networks: List<WifiNetwork> = emptyList(),
    val scanning: Boolean = false,
    val lastScanAt: Long? = null,
    /** Where the phone was during the last scan, or null without a fix. */
    val fix: Fix? = null,
    /** Why the results may be old, when they are. */
    val notice: String? = null,
    /** What the database knows about each network, by BSSID: its status, a name you gave it. */
    val known: Map<String, Device> = emptyMap(),
    /** Bluetooth devices heard in the last scan, trackers first, then by signal. */
    val bluetooth: List<BleDevice> = emptyList(),
    /** Why there are no Bluetooth results, when Bluetooth could not be scanned. */
    val bluetoothNotice: String? = null,
    val trip: Trip = Trip.OFF,
    /** How often Trip mode scans, from Settings. */
    val tripEvery: TripEvery = TripEvery.ONE_MINUTE,
    /** Battery used since Trip mode was turned on, once there is enough to tell. */
    val battery: BatteryUse? = null,
)

/** The Live Scan screen: the latest scan, saved devices and Trip mode. */
class ScanViewModel(
    scanner: NetworkScanner,
    locator: LocationSource,
    repository: ScanStore,
    settings: SettingsSource,
    clock: () -> Long = System::currentTimeMillis,
    bluetooth: BluetoothScanner = BluetoothScanner { emptyList() },
    motion: MotionSource = MotionSource { emptyFlow() },
    // The app passes the scanner and Trip mode it shares with TripService; a test gets its own, run by this ViewModel.
    sharedScan: LiveScan? = null,
    sharedTrip: TripControl? = null,
) : ViewModel() {
    private val live = sharedScan ?: LiveScan(scanner, locator, repository, settings, viewModelScope, clock, bluetooth)
    private val trip = sharedTrip ?: TripMode(motion, settings, viewModelScope, clock = clock) { live.scan() }

    // The screen state: last scan, saved devices, settings and Trip mode joined into one.
    val state: StateFlow<ScanUiState> = combine(live.state, repository.devices(), settings.settings, trip.state, trip.battery) { last, devices, settings, trip, battery ->
        ScanUiState(
            // Hide networks without a name if Settings says so.
            networks = if (settings.showHiddenNetworks) last.networks else last.networks.filter { it.ssid.isNotEmpty() },
            scanning = last.scanning,
            lastScanAt = last.lastScanAt,
            fix = last.fix,
            notice = last.notice,
            // Saved devices by address, so a row can show HOME or TRUSTED and open its page.
            known = devices.associateBy { it.address },
            bluetooth = last.bluetooth,
            bluetoothNotice = last.bluetoothNotice,
            trip = trip,
            tripEvery = settings.tripEvery,
            battery = battery,
        )
    // Keeps running 5 s after the screen goes away, so a rotation does not restart it.
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ScanUiState())

    /** Called by the Trip mode switch. Trip mode goes on when you leave the screen, until you turn it off. */
    fun setTripMode(on: Boolean) {
        if (on) trip.start() else trip.stop()
    }

    /** One scan: Wi-Fi, Bluetooth and GPS at the same time, then save and show the results (LiveScan.kt). */
    fun scan() = live.scan()

    companion object {
        const val NO_BLUETOOTH_PERMISSION = LiveScan.NO_BLUETOOTH_PERMISSION
        const val BLUETOOTH_OFF = LiveScan.BLUETOOTH_OFF
        const val THROTTLED = LiveScan.THROTTLED
        const val NOT_SAVED = LiveScan.NOT_SAVED

        // Gives the ViewModel the app's scanner and Trip mode from AegisApplication; tests pass fakes instead.
        val Factory = viewModelFactory {
            initializer {
                val app = this[APPLICATION_KEY] as AegisApplication
                ScanViewModel(app.scanner, app.locator, app.repository, app.settings, bluetooth = app.bluetooth, motion = app.motion, sharedScan = app.liveScan, sharedTrip = app.trip)
            }
        }
    }
}
