package tech.vladr.aegis.ui.scan

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.onEmpty
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.transformLatest
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import tech.vladr.aegis.AegisApplication
import tech.vladr.aegis.ble.BleDevice
import tech.vladr.aegis.ble.BluetoothScanner
import tech.vladr.aegis.data.Device
import tech.vladr.aegis.data.ScanStore
import tech.vladr.aegis.data.SettingsSource
import tech.vladr.aegis.scan.NetworkScanner
import tech.vladr.aegis.scan.TripEvery
import tech.vladr.aegis.scan.WifiNetwork
import tech.vladr.aegis.sensors.Fix
import tech.vladr.aegis.sensors.LocationSource
import tech.vladr.aegis.sensors.MotionSource

/** Trip mode: off, waiting for the accelerometer, still, walking, or no accelerometer at all. */
enum class Trip { OFF, WAITING, STILL, WALKING, NO_SENSOR }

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
)

/** Runs scans for the Live Scan screen, saves them with the phone's location. */
class ScanViewModel(
    private val scanner: NetworkScanner,
    private val locator: LocationSource,
    private val repository: ScanStore,
    private val settings: SettingsSource,
    private val clock: () -> Long = System::currentTimeMillis,
    private val bluetooth: BluetoothScanner = BluetoothScanner { emptyList() },
    private val motion: MotionSource = MotionSource { emptyFlow() },
) : ViewModel() {
    // The results of the last scan; only this class can change them.
    private val scan = MutableStateFlow(ScanUiState())
    // Is the Trip mode switch on?
    private val tripOn = MutableStateFlow(false)

    // Runs only while the screen collects state, so Trip mode stops when you leave it.
    @OptIn(ExperimentalCoroutinesApi::class)
    private val trip: Flow<Trip> = tripOn.flatMapLatest { on ->
        // Switch off: nothing to do.
        if (!on) {
            flowOf(Trip.OFF)
        } else {
            // Switch on: listen to the accelerometer, walking or still.
            motion.moving()
                // transformLatest stops the old loop as soon as walking or still changes.
                .transformLatest { moving ->
                    emit(if (moving) Trip.WALKING else Trip.STILL)
                    // While walking: scan, wait the time chosen in Settings, repeat.
                    while (moving) {
                        scan()
                        delay(settings.settings.first().tripEvery.ms)
                    }
                }
                // No accelerometer: the flow ends without sending anything.
                .onEmpty { emit(Trip.NO_SENSOR) }
                // Before the first reading: "Feeling for movement...".
                .onStart { emit(Trip.WAITING) }
        }
    }

    // The screen state: last scan, saved devices, settings and Trip mode joined into one.
    val state: StateFlow<ScanUiState> = combine(scan, repository.devices(), settings.settings, trip) { state, devices, settings, trip ->
        state.copy(
            // Hide networks without a name if Settings says so.
            networks = if (settings.showHiddenNetworks) state.networks else state.networks.filter { it.ssid.isNotEmpty() },
            // Saved devices by address, so a row can show HOME or TRUSTED and open its page.
            known = devices.associateBy { it.address },
            trip = trip,
            tripEvery = settings.tripEvery,
        )
    // Keeps running 5 s after the screen goes away, so a rotation does not restart it.
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ScanUiState())

    /** Called by the Trip mode switch. */
    fun setTripMode(on: Boolean) {
        tripOn.value = on
    }

    /** One scan: Wi-Fi, Bluetooth and GPS at the same time, then save and show the results. */
    fun scan() {
        // Ignore taps while a scan is already running.
        if (scan.value.scanning) return
        // The button turns into "Scanning...".
        scan.update { it.copy(scanning = true, notice = null) }
        // Runs in the background; cancelled if the ViewModel is cleared.
        viewModelScope.launch {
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
                scan.update {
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

        // Gives the ViewModel the real scanners from AegisApplication; tests pass fakes instead.
        val Factory = viewModelFactory {
            initializer {
                val app = this[APPLICATION_KEY] as AegisApplication
                ScanViewModel(app.scanner, app.locator, app.repository, app.settings, bluetooth = app.bluetooth, motion = app.motion)
            }
        }
    }
}
