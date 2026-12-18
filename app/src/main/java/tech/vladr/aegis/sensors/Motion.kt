package tech.vladr.aegis.sensors

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import kotlin.math.sqrt
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emptyFlow

/** Something that says whether the phone is moving. */
fun interface MotionSource {
    fun moving(): Flow<Boolean>
}

/** True when the acceleration shakes more than it does while standing still. */
fun isMoving(magnitudes: List<Float>): Boolean {
    if (magnitudes.size < WINDOW) return false
    // Standard deviation of the acceleration: big when walking, small when still.
    val mean = magnitudes.average()
    val spread = sqrt(magnitudes.sumOf { (it - mean) * (it - mean) } / magnitudes.size)
    return spread >= WALKING_SPREAD
}

/** How strongly the phone is accelerated, gravity included, in m/s². */
fun magnitude(x: Float, y: Float, z: Float): Float = sqrt(x * x + y * y + z * z)

/** Walking or still, from the accelerometer, while someone listens. */
class Motion(context: Context) : MotionSource {
    private val sensors = context.getSystemService(SensorManager::class.java)

    override fun moving(): Flow<Boolean> {
        val sensor = sensors.getDefaultSensor(Sensor.TYPE_ACCELEROMETER) ?: return emptyFlow()
        return callbackFlow {
            val recent = ArrayDeque<Float>()
            val listener = object : SensorEventListener {
                override fun onSensorChanged(event: SensorEvent) {
                    // Keep the last 15 readings, about 3 seconds.
                    recent.addLast(magnitude(event.values[0], event.values[1], event.values[2]))
                    if (recent.size > WINDOW) recent.removeFirst()
                    if (recent.size == WINDOW) trySend(isMoving(recent.toList()))
                }

                override fun onAccuracyChanged(sensor: Sensor, accuracy: Int) = Unit
            }
            // Start listening; awaitClose stops it when nobody collects any more.
            sensors.registerListener(listener, sensor, SensorManager.SENSOR_DELAY_NORMAL)
            awaitClose { sensors.unregisterListener(listener) }
        }.distinctUntilChanged()
    }
}

/** About three seconds of readings at the normal sensor rate. */
const val WINDOW = 15

/** Standing still stays well under this; walking is about 1 to 3 m/s². */
const val WALKING_SPREAD = 0.8
