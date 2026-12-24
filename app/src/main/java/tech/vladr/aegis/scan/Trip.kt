package tech.vladr.aegis.scan

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.onEmpty
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.transformLatest
import kotlinx.coroutines.launch
import tech.vladr.aegis.data.SettingsSource
import tech.vladr.aegis.sensors.MotionSource
import kotlin.math.roundToInt

/** Trip mode: off, waiting for the accelerometer, still, walking, or no accelerometer at all. */
enum class Trip { OFF, WAITING, STILL, WALKING, NO_SENSOR }

/** Turns Trip mode on and off, and says what it is doing. */
interface TripControl {
    val state: StateFlow<Trip>
    /** Battery used since Trip mode was turned on, once there is enough to tell. */
    val battery: StateFlow<BatteryUse?>
    /** How often it scans while you walk, as Settings said at the last scan. */
    val every: StateFlow<TripEvery>
    fun start()
    fun stop()
}

/** While walking: scan, wait the time chosen in Settings, repeat. Still: wait until you walk. */
@OptIn(ExperimentalCoroutinesApi::class)
fun tripStates(motion: MotionSource, every: suspend () -> Long, scan: () -> Unit): Flow<Trip> =
    motion.moving()
        // transformLatest stops the old loop as soon as walking or still changes.
        .transformLatest { moving ->
            emit(if (moving) Trip.WALKING else Trip.STILL)
            while (moving) {
                scan()
                delay(every())
            }
        }
        // No accelerometer: the flow ends without sending anything.
        .onEmpty { emit(Trip.NO_SENSOR) }
        // Before the first reading: "Feeling for movement...".
        .onStart { emit(Trip.WAITING) }

/** Scans by itself while you walk, until stopped. In the app it runs in the app's scope, kept alive by TripService. */
class TripMode(
    private val motion: MotionSource,
    private val settings: SettingsSource,
    private val scope: CoroutineScope,
    private val level: BatteryLevel = BatteryLevel { null },
    private val clock: () -> Long = System::currentTimeMillis,
    private val scan: () -> Unit,
) : TripControl {
    private val trip = MutableStateFlow(Trip.OFF)
    override val state: StateFlow<Trip> = trip.asStateFlow()
    private val use = MutableStateFlow<BatteryUse?>(null)
    override val battery: StateFlow<BatteryUse?> = use.asStateFlow()
    private val interval = MutableStateFlow(TripEvery.ONE_MINUTE)
    override val every: StateFlow<TripEvery> = interval.asStateFlow()
    private var job: Job? = null

    override fun start() {
        // Already on: nothing to do.
        if (job?.isActive == true) return
        use.value = null
        // On at once, so the switch and the service do not wait for the first sensor reading.
        trip.value = Trip.WAITING
        // The battery is measured from now.
        val meter = BatteryMeter(level, clock)
        job = scope.launch {
            tripStates(motion, { settings.settings.first().tripEvery.also { interval.value = it }.ms }) {
                scan()
                use.value = meter.reading()
            }.collect { trip.value = it }
        }
    }

    override fun stop() {
        job?.cancel()
        job = null
        trip.value = Trip.OFF
    }
}

/** What Trip mode is doing, in words: under the switch and in its notification. */
fun tripWords(trip: Trip, every: TripEvery): String = when (trip) {
    Trip.OFF -> "Scans by itself ${every.words} while you walk"
    Trip.WAITING -> "Feeling for movement..."
    Trip.STILL -> "Still: waiting until you walk"
    Trip.WALKING -> "Walking: scanning ${every.words}"
    Trip.NO_SENSOR -> "This phone has no accelerometer"
}

/** The battery's charge in percent, or null while it charges or when the phone does not say. */
fun interface BatteryLevel {
    fun percent(): Int?
}

/** How much of the battery went, in how long. */
data class BatteryUse(val percent: Int, val minutes: Long) {
    /** Percent per hour. */
    val perHour: Double get() = percent * 60.0 / minutes
}

/** Measures the battery from the moment it is made; a charge in between starts it again. */
class BatteryMeter(private val level: BatteryLevel, private val clock: () -> Long) {
    private var startPercent: Int? = level.percent()
    private var startAt: Long = clock()

    /** Use so far, or null while charging or before [MIN_MINUTES] have passed. */
    fun reading(): BatteryUse? {
        val now = level.percent()
        val start = startPercent
        // Charging: nothing to measure.
        if (now == null) {
            startPercent = null
            return null
        }
        // Just unplugged, or charged in between: start again from here.
        if (start == null || now > start) {
            startPercent = now
            startAt = clock()
            return null
        }
        val minutes = (clock() - startAt) / 60_000
        // A percent or two in a few minutes says nothing yet.
        if (minutes < MIN_MINUTES) return null
        return BatteryUse(start - now, minutes)
    }
}

/** Shorter than this, the battery reading is too rough to show. */
const val MIN_MINUTES = 15L

/** "Battery: 3% in 1 h 20 min, about 2% an hour". */
fun batteryWords(use: BatteryUse): String {
    val hours = use.minutes / 60
    val minutes = use.minutes % 60
    val took = if (hours == 0L) "$minutes min" else if (minutes == 0L) "$hours h" else "$hours h $minutes min"
    val perHour = use.perHour
    // Under 1% an hour, a rounded 0 would say it uses nothing.
    val rate = if (perHour < 1) "under 1%" else "about ${perHour.roundToInt()}%"
    return "Battery: ${use.percent}% in $took, $rate an hour"
}
