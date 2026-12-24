package tech.vladr.aegis.scan

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import tech.vladr.aegis.data.Settings
import tech.vladr.aegis.data.SettingsSource
import tech.vladr.aegis.sensors.MotionSource

/** Trip mode on its own, and how it measures the battery. */
@OptIn(ExperimentalCoroutinesApi::class)
class TripTest {
    private val settings = object : SettingsSource { override val settings = MutableStateFlow(Settings()) }
    private val minute = 60_000L

    @Test
    fun theBatteryIsShownOnlyAfterAQuarterOfAnHour() {
        var now = 0L
        var percent = 80
        val meter = BatteryMeter({ percent }, { now })
        now = 10 * minute
        percent = 79
        assertNull(meter.reading())
        now = 90 * minute
        percent = 77
        assertEquals(BatteryUse(3, 90), meter.reading())
        assertEquals(2.0, meter.reading()!!.perHour, 0.001)
    }

    @Test
    fun chargingStartsTheMeasureAgain() {
        var now = 0L
        var percent: Int? = 50
        val meter = BatteryMeter({ percent }, { now })
        now = 30 * minute
        // Plugged in: nothing to measure.
        percent = null
        assertNull(meter.reading())
        // Unplugged at 60%: counted from here.
        percent = 60
        assertNull(meter.reading())
        now = 60 * minute
        percent = 59
        assertEquals(BatteryUse(1, 30), meter.reading())
    }

    @Test
    fun aHigherLevelThanAtTheStartMeansItWasCharged() {
        var now = 0L
        var percent = 40
        val meter = BatteryMeter({ percent }, { now })
        now = 20 * minute
        percent = 45
        assertNull(meter.reading())
        now = 40 * minute
        percent = 44
        assertEquals(BatteryUse(1, 20), meter.reading())
    }

    @Test
    fun batteryInWords() {
        assertEquals("Battery: 3% in 1 h 30 min, about 2% an hour", batteryWords(BatteryUse(3, 90)))
        assertEquals("Battery: 0% in 20 min, under 1% an hour", batteryWords(BatteryUse(0, 20)))
        assertEquals("Battery: 5% in 2 h, about 3% an hour", batteryWords(BatteryUse(5, 120)))
    }

    @Test
    fun tripInWords() {
        assertEquals("Scans by itself every two minutes while you walk", tripWords(Trip.OFF, TripEvery.TWO_MINUTES))
        assertEquals("Walking: scanning every minute", tripWords(Trip.WALKING, TripEvery.ONE_MINUTE))
        assertEquals("This phone has no accelerometer", tripWords(Trip.NO_SENSOR, TripEvery.ONE_MINUTE))
    }

    @Test
    fun turningItOnTwiceRunsItOnce() = runTest {
        var scans = 0
        val trip = TripMode(MotionSource { MutableStateFlow(true) }, settings, backgroundScope.plusUnconfined(this)) { scans += 1 }
        trip.start()
        trip.start()
        runCurrent()
        assertEquals(Trip.WALKING, trip.state.value)
        assertEquals(1, scans)
        advanceTimeBy(minute)
        runCurrent()
        assertEquals(2, scans)
        trip.stop()
        assertEquals(Trip.OFF, trip.state.value)
    }

    @Test
    fun withoutAnAccelerometerItSaysSoAndStaysThatWay() = runTest {
        val trip = TripMode(MotionSource { emptyFlow() }, settings, backgroundScope.plusUnconfined(this)) {}
        trip.start()
        runCurrent()
        assertEquals(Trip.NO_SENSOR, trip.state.value)
    }

    @Test
    fun theBatteryUseComesWithTheScans() = runTest {
        var percent = 90
        val trip = TripMode(
            MotionSource { MutableStateFlow(true) },
            settings,
            backgroundScope.plusUnconfined(this),
            level = { percent },
            clock = { testScheduler.currentTime },
        ) { percent -= 1 }
        trip.start()
        runCurrent()
        assertNull(trip.battery.value)
        // A scan a minute, each one taking 1%, for 20 minutes.
        advanceTimeBy(20 * minute)
        runCurrent()
        assertEquals(BatteryUse(21, 20), trip.battery.value)
        trip.stop()
        // On again: measured from the start once more.
        trip.start()
        assertNull(trip.battery.value)
        trip.stop()
    }

    // The test's background scope, on a dispatcher that runs a launch at once, on the test clock.
    private fun CoroutineScope.plusUnconfined(test: TestScope) = CoroutineScope(coroutineContext + UnconfinedTestDispatcher(test.testScheduler))
}
