package tech.vladr.aegis.scan

import android.Manifest
import android.app.Notification
import android.content.Intent
import android.hardware.Sensor
import android.hardware.SensorManager
import android.os.BatteryManager
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ServiceController
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowPowerManager
import org.robolectric.shadows.ShadowSensor
import tech.vladr.aegis.AegisApplication

/** Trip mode's foreground service, against Robolectric's notifications and wake locks. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36])
class TripServiceTest {
    private val app = ApplicationProvider.getApplicationContext<AegisApplication>()

    @Before
    fun phone() {
        shadowOf(app).grantPermissions(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.POST_NOTIFICATIONS)
        // An accelerometer that has not sent anything yet: Trip mode waits for movement.
        @Suppress("DEPRECATION")
        shadowOf(app.getSystemService(SensorManager::class.java)).addSensor(ShadowSensor.newInstance(Sensor.TYPE_ACCELEROMETER))
    }

    // Every service a test starts, so it is ended afterwards and stops reading the settings.
    private val services = mutableListOf<ServiceController<TripService>>()

    @After
    fun end() {
        app.trip.stop()
        services.forEach { it.destroy() }
    }

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()

    // Trip mode on, and the service it asked for started.
    private fun started(): ServiceController<TripService> {
        app.trip.start()
        idle()
        return Robolectric.buildService(TripService::class.java).create().startCommand(0, 1).also {
            services += it
            idle()
        }
    }

    @Test
    fun turningTripModeOnStartsTheService() {
        app.trip.start()
        idle()
        assertEquals(TripService::class.java.name, shadowOf(app).nextStartedService.component!!.className)
        assertEquals(Trip.WAITING, app.trip.state.value)
        app.trip.stop()
    }

    @Test
    fun theServiceShowsWhatTripModeIsDoingAndKeepsThePhoneAwake() {
        val service = started().get()

        val notification = shadowOf(service).lastForegroundNotification
        assertEquals("Trip mode is on", notification.extras.getString(Notification.EXTRA_TITLE))
        assertEquals("Feeling for movement...", notification.extras.getString(Notification.EXTRA_TEXT))
        assertEquals("Stop", notification.actions.single().title)
        assertTrue(ShadowPowerManager.getLatestWakeLock().isHeld)
        app.trip.stop()
    }

    @Test
    fun stopInTheNotificationTurnsTripModeOff() {
        val controller = started()
        controller.get().onStartCommand(Intent(app, TripService::class.java).setAction(TripService.ACTION_STOP), 0, 2)
        idle()
        assertEquals(Trip.OFF, app.trip.state.value)
        assertTrue(shadowOf(controller.get()).isStoppedBySelf)
    }

    @Test
    fun turningTripModeOffStopsTheService() {
        val controller = started()
        app.trip.stop()
        idle()
        assertTrue(shadowOf(controller.get()).isStoppedBySelf)
        services -= controller
        controller.destroy()
        assertFalse(ShadowPowerManager.getLatestWakeLock().isHeld)
    }

    @Test
    fun theServiceEndingAnotherWayEndsTripMode() {
        val controller = started()
        services -= controller
        controller.destroy()
        assertEquals(Trip.OFF, app.trip.state.value)
    }

    @Test
    fun theBatteryLevelIsReadOnlyWhenNotCharging() {
        val battery = shadowOf(app.getSystemService(BatteryManager::class.java))
        battery.setIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY, 80)
        battery.setIsCharging(false)
        assertEquals(80, PhoneBattery(app).percent())
        battery.setIsCharging(true)
        assertNull(PhoneBattery(app).percent())
    }
}
