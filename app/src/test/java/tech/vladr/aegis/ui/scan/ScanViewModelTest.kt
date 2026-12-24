package tech.vladr.aegis.ui.scan

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import tech.vladr.aegis.ble.BleDevice
import tech.vladr.aegis.ble.BluetoothScanner
import tech.vladr.aegis.ble.Tracker
import tech.vladr.aegis.ble.TrackerKind
import tech.vladr.aegis.data.Device
import tech.vladr.aegis.data.DeviceKind
import tech.vladr.aegis.data.DeviceStatus
import tech.vladr.aegis.data.ScanStore
import tech.vladr.aegis.data.Security
import tech.vladr.aegis.data.Settings
import tech.vladr.aegis.data.SettingsSource
import tech.vladr.aegis.detection.Sensitivity
import tech.vladr.aegis.scan.NetworkScanner
import tech.vladr.aegis.scan.ScanOutcome
import tech.vladr.aegis.scan.Trip
import tech.vladr.aegis.scan.TripEvery
import tech.vladr.aegis.scan.WifiNetwork
import tech.vladr.aegis.sensors.Fix
import tech.vladr.aegis.sensors.MotionSource

/** The Live Scan logic with a fake Wi-Fi, a fixed location and a store in memory. */
@OptIn(ExperimentalCoroutinesApi::class)
class ScanViewModelTest {
    private val cafe = WifiNetwork(ssid = "Cafe", bssid = "aa:bb:cc:dd:ee:01", security = Security.WPA2, rssi = -60, frequencyMhz = 2412)
    private val hidden = WifiNetwork(ssid = "", bssid = "aa:bb:cc:dd:ee:02", security = Security.WPA2, rssi = -70, frequencyMhz = 5180)
    private val here = Fix(53.3498, -6.2603, 8f)

    /** Remembers every save; its devices are whatever a test puts in. */
    private class MemoryStore : ScanStore {
        val saves = mutableListOf<Triple<List<WifiNetwork>, Fix?, Boolean>>()
        val sensitivities = mutableListOf<Sensitivity>()
        val known = MutableStateFlow<List<Device>>(emptyList())
        override fun devices(): Flow<List<Device>> = known
        override suspend fun saveScan(networks: List<WifiNetwork>, fix: Fix?, time: Long, alerts: Boolean, sensitivity: Sensitivity): List<Device> {
            saves += Triple(networks, fix, alerts)
            sensitivities += sensitivity
            return emptyList()
        }

        val bluetoothSaves = mutableListOf<Pair<List<BleDevice>, Fix?>>()
        override suspend fun saveBluetooth(devices: List<BleDevice>, fix: Fix?, time: Long, sensitivity: Sensitivity): List<Device> {
            bluetoothSaves += devices to fix
            sensitivities += sensitivity
            return emptyList()
        }
    }

    private val watch = BleDevice(address = "c4:11:22:33:44:55", name = "Watch", rssi = -50, tracker = null)
    private val airtag = BleDevice(address = "da:a1:19:7c:30:02", name = "", rssi = -78, tracker = Tracker(TrackerKind.AIRTAG, separated = true))

    private class FixedSettings(value: Settings) : SettingsSource {
        override val settings = MutableStateFlow(value)
    }

    private val store = MemoryStore()

    private fun viewModel(
        outcome: ScanOutcome = ScanOutcome(listOf(cafe, hidden), fresh = true),
        fix: Fix? = here,
        settings: Settings = Settings(),
        scanner: NetworkScanner = object : NetworkScanner { override suspend fun scan() = outcome },
        bluetooth: BluetoothScanner = BluetoothScanner { emptyList() },
        motion: MotionSource = MotionSource { emptyFlow() },
    ) = ScanViewModel(scanner, { fix }, store, FixedSettings(settings), clock = { 1_000L }, bluetooth = bluetooth, motion = motion)

    @Before
    fun main() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @After
    fun reset() = Dispatchers.resetMain()

    @Test
    fun aFreshScanIsSavedWithTheLocation() = runTest {
        val vm = viewModel()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.state.collect {} }
        vm.scan()
        assertEquals(listOf(Triple(listOf(cafe, hidden), here, true)), store.saves)
        val state = vm.state.value
        assertEquals(listOf(cafe, hidden), state.networks)
        assertEquals(1_000L, state.lastScanAt)
        assertEquals(here, state.fix)
        assertFalse(state.scanning)
        assertNull(state.notice)
    }

    @Test
    fun oldResultsAreShownButNotSavedAgain() = runTest {
        val vm = viewModel(outcome = ScanOutcome(listOf(cafe), fresh = false))
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.state.collect {} }
        vm.scan()
        assertTrue(store.saves.isEmpty())
        assertEquals(listOf(cafe), vm.state.value.networks)
        assertEquals(ScanViewModel.THROTTLED, vm.state.value.notice)
    }

    @Test
    fun withoutALocation_theSettingDecidesWhetherItIsSaved() = runTest {
        val strict = viewModel(fix = null, settings = Settings(saveWithoutLocation = false))
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { strict.state.collect {} }
        strict.scan()
        assertTrue(store.saves.isEmpty())
        assertEquals(ScanViewModel.NOT_SAVED, strict.state.value.notice)

        val lenient = viewModel(fix = null)
        lenient.scan()
        assertEquals(listOf<Fix?>(null), store.saves.map { it.second })
    }

    @Test
    fun alertsCanBeTurnedOff() = runTest {
        viewModel(settings = Settings(unsafeNetworkAlerts = false)).scan()
        assertEquals(listOf(false), store.saves.map { it.third })
    }

    @Test
    fun theChosenSensitivityGoesWithBothSaves() = runTest {
        viewModel(settings = Settings(followingSensitivity = Sensitivity.LOW), bluetooth = { listOf(airtag) }).scan()
        assertEquals(listOf(Sensitivity.LOW, Sensitivity.LOW), store.sensitivities)
    }

    @Test
    fun hiddenNetworksAreLeftOutWhenSet() = runTest {
        val vm = viewModel(settings = Settings(showHiddenNetworks = false))
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.state.collect {} }
        vm.scan()
        assertEquals(listOf(cafe), vm.state.value.networks)
        // Hidden networks are still saved: the setting only changes what is listed.
        assertEquals(listOf(cafe, hidden), store.saves.single().first)
    }

    @Test
    fun whatTheDatabaseKnowsIsShownByAddress() = runTest {
        val vm = viewModel()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.state.collect {} }
        val mine = Device(id = 3, address = cafe.bssid, name = "Cafe", kind = DeviceKind.WIFI_AP, status = DeviceStatus.HOME, firstSeen = 0, lastSeen = 0)
        store.known.value = listOf(mine)
        assertEquals(DeviceStatus.HOME, vm.state.value.known[cafe.bssid]?.status)
    }

    @Test
    fun aSecondPressWhileScanningIsIgnored() = runTest {
        val release = CompletableDeferred<Unit>()
        var scans = 0
        val slow = object : NetworkScanner {
            override suspend fun scan(): ScanOutcome {
                scans += 1
                release.await()
                return ScanOutcome(listOf(cafe), fresh = true)
            }
        }
        val vm = viewModel(scanner = slow)
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.state.collect {} }
        vm.scan()
        assertTrue(vm.state.value.scanning)
        vm.scan()
        release.complete(Unit)
        assertEquals(1, scans)
        assertEquals(1, store.saves.size)
        assertFalse(vm.state.value.scanning)
    }

    @Test
    fun bluetoothDevicesAreShownTrackersFirstAndSavedWithTheLocation() = runTest {
        val vm = viewModel(bluetooth = { listOf(watch, airtag) })
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.state.collect {} }
        vm.scan()
        assertEquals(listOf(airtag, watch), vm.state.value.bluetooth)
        assertEquals(listOf(listOf(watch, airtag) to here), store.bluetoothSaves)
        assertNull(vm.state.value.bluetoothNotice)
    }

    @Test
    fun withoutBluetoothWifiIsScannedAsUsual() = runTest {
        val denied = viewModel(bluetooth = { throw SecurityException("no permission") })
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { denied.state.collect {} }
        denied.scan()
        assertEquals(listOf(cafe, hidden), denied.state.value.networks)
        assertEquals(ScanViewModel.NO_BLUETOOTH_PERMISSION, denied.state.value.bluetoothNotice)
        assertEquals(1, store.saves.size)
        assertTrue(store.bluetoothSaves.isEmpty())

        val off = viewModel(bluetooth = { throw IllegalStateException("Bluetooth is off") })
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { off.state.collect {} }
        off.scan()
        assertEquals(ScanViewModel.BLUETOOTH_OFF, off.state.value.bluetoothNotice)
    }

    @Test
    fun bluetoothFollowsTheSettingForScansWithoutALocation() = runTest {
        viewModel(fix = null, settings = Settings(saveWithoutLocation = false), bluetooth = { listOf(airtag) }).scan()
        assertTrue(store.bluetoothSaves.isEmpty())
        viewModel(fix = null, settings = Settings(saveWithoutLocation = true), bluetooth = { listOf(airtag) }).scan()
        assertEquals(listOf(listOf(airtag) to null), store.bluetoothSaves)
    }

    @Test
    fun throttledWifiDoesNotStopBluetoothBeingSaved() = runTest {
        viewModel(outcome = ScanOutcome(listOf(cafe), fresh = false), bluetooth = { listOf(watch) }).scan()
        assertTrue(store.saves.isEmpty())
        assertEquals(listOf(listOf(watch) to here), store.bluetoothSaves)
    }

    // Trip mode, on the test clock.

    @Test
    fun tripModeScansEveryMinuteWhileWalking() = runTest {
        Dispatchers.setMain(UnconfinedTestDispatcher(testScheduler))
        val walking = MutableStateFlow(false)
        val vm = viewModel(motion = MotionSource { walking })
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.state.collect {} }

        vm.setTripMode(true)
        runCurrent()
        assertEquals(Trip.STILL, vm.state.value.trip)
        assertTrue(store.saves.isEmpty())

        walking.value = true
        runCurrent()
        assertEquals(Trip.WALKING, vm.state.value.trip)
        assertEquals(1, store.saves.size)

        advanceTimeBy(TripEvery.ONE_MINUTE.ms)
        runCurrent()
        assertEquals(2, store.saves.size)

        walking.value = false
        advanceTimeBy(5 * TripEvery.ONE_MINUTE.ms)
        runCurrent()
        assertEquals(Trip.STILL, vm.state.value.trip)
        assertEquals(2, store.saves.size)
    }

    @Test
    fun turnedOffTripModeStopsScanning() = runTest {
        Dispatchers.setMain(UnconfinedTestDispatcher(testScheduler))
        val vm = viewModel(motion = MotionSource { MutableStateFlow(true) })
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.state.collect {} }

        vm.setTripMode(true)
        runCurrent()
        vm.setTripMode(false)
        advanceTimeBy(5 * TripEvery.ONE_MINUTE.ms)
        runCurrent()
        assertEquals(Trip.OFF, vm.state.value.trip)
        assertEquals(1, store.saves.size)
    }

    @Test
    fun withoutAnAccelerometerTripModeSaysSo() = runTest {
        Dispatchers.setMain(UnconfinedTestDispatcher(testScheduler))
        val vm = viewModel()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.state.collect {} }

        vm.setTripMode(true)
        runCurrent()
        assertEquals(Trip.NO_SENSOR, vm.state.value.trip)
    }

    @Test
    fun leavingTheScreenKeepsTripModeScanning() = runTest {
        Dispatchers.setMain(UnconfinedTestDispatcher(testScheduler))
        val vm = viewModel(motion = MotionSource { MutableStateFlow(true) })
        val screen = launch(UnconfinedTestDispatcher(testScheduler)) { vm.state.collect {} }

        vm.setTripMode(true)
        runCurrent()
        screen.cancel()
        advanceTimeBy(5 * TripEvery.ONE_MINUTE.ms)
        runCurrent()
        // One scan when it went on, then one a minute: it does not wait for the screen.
        assertEquals(6, store.saves.size)
        vm.setTripMode(false)
    }

    @Test
    fun tripModeScansAsOftenAsSettingsSay() = runTest {
        Dispatchers.setMain(UnconfinedTestDispatcher(testScheduler))
        val vm = viewModel(settings = Settings(tripEvery = TripEvery.FIVE_MINUTES), motion = MotionSource { MutableStateFlow(true) })
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.state.collect {} }

        vm.setTripMode(true)
        runCurrent()
        advanceTimeBy(4 * TripEvery.ONE_MINUTE.ms)
        runCurrent()
        assertEquals(1, store.saves.size)

        advanceTimeBy(TripEvery.ONE_MINUTE.ms)
        runCurrent()
        assertEquals(2, store.saves.size)
        // Off, or the test would wait for it to end.
        vm.setTripMode(false)
    }
}
