package tech.vladr.aegis

import android.app.Application
import android.hardware.display.DisplayManager
import android.view.Display
import android.view.Surface
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.MainScope
import tech.vladr.aegis.ble.BleScanner
import tech.vladr.aegis.data.AegisDatabase
import tech.vladr.aegis.data.AegisRepository
import tech.vladr.aegis.data.SettingsStore
import tech.vladr.aegis.notify.FollowingNotifier
import tech.vladr.aegis.scan.BackgroundTrip
import tech.vladr.aegis.scan.LiveScan
import tech.vladr.aegis.scan.PhoneBattery
import tech.vladr.aegis.scan.TripControl
import tech.vladr.aegis.scan.TripMode
import tech.vladr.aegis.scan.WifiScanner
import tech.vladr.aegis.sensors.Compass
import tech.vladr.aegis.sensors.Locator
import tech.vladr.aegis.sensors.Motion

/** Created by Android once, before any screen; holds the objects all screens share. */
class AegisApplication : Application() {
    // by lazy: each object is made the first time something asks for it.
    val database: AegisDatabase by lazy { AegisDatabase.create(this) }
    // The one place screens read and save data through.
    val repository: AegisRepository by lazy { AegisRepository(database, FollowingNotifier(this, settings)) }
    // Wi-Fi and Bluetooth scanners.
    val scanner: WifiScanner by lazy { WifiScanner(this) }
    val bluetooth: BleScanner by lazy { BleScanner(this) }
    // GPS location, and the accelerometer for Trip mode.
    val locator: Locator by lazy { Locator(this) }
    val motion: Motion by lazy { Motion(this) }
    // The screen's rotation from the display itself, not from an activity.
    val compass: Compass by lazy {
        Compass(this) { getSystemService(DisplayManager::class.java).getDisplay(Display.DEFAULT_DISPLAY)?.rotation ?: Surface.ROTATION_0 }
    }
    // Settings saved with DataStore.
    val settings: SettingsStore by lazy { SettingsStore(this) }
    // Where scans and Trip mode run: for as long as the app does, not as long as a screen.
    val scope: CoroutineScope by lazy { MainScope() }
    // One scan at a time, from the Scan button or Trip mode; Live Scan shows the latest.
    val liveScan: LiveScan by lazy { LiveScan(scanner, locator, repository, settings, scope, bluetooth = bluetooth) }
    // Trip mode, kept going with the screen off by TripService.
    val trip: TripControl by lazy { BackgroundTrip(this, TripMode(motion, settings, scope, PhoneBattery(this)) { liveScan.scan() }) }
}
