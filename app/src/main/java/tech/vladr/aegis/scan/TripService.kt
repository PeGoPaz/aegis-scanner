package tech.vladr.aegis.scan

import android.Manifest
import android.app.Notification
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.BatteryManager
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationChannelCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import tech.vladr.aegis.AegisApplication
import tech.vladr.aegis.MainActivity
import tech.vladr.aegis.R

/** Trip mode in the app: the loop runs in the app's scope, and TripService keeps it going with the screen off. */
class BackgroundTrip(private val context: Context, private val mode: TripMode) : TripControl by mode {
    override fun start() {
        mode.start()
        // Started from the screen, while the app is in front: Android allows that for a location service.
        ContextCompat.startForegroundService(context, Intent(context, TripService::class.java))
    }

    // The service sees Trip mode go off and stops itself.
    override fun stop() = mode.stop()
}

/** The phone's battery, from BatteryManager. */
class PhoneBattery(context: Context) : BatteryLevel {
    private val manager = context.getSystemService(BatteryManager::class.java)

    override fun percent(): Int? {
        // While charging, the level says nothing about what Trip mode uses.
        if (manager.isCharging) return null
        return manager.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY).takeIf { it in 0..100 }
    }
}

/** Keeps Trip mode scanning with the screen off, with a notification that says so and can stop it. */
class TripService : Service() {
    private val scope = MainScope()
    private var watching: Job? = null
    private var wakeLock: PowerManager.WakeLock? = null
    // Set when the service stops because Trip mode went off.
    private var endedWithTrip = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val app = application as AegisApplication
        // The Stop button in the notification.
        if (intent?.action == ACTION_STOP) {
            app.trip.stop()
            stopSelf()
            return START_NOT_STICKY
        }
        // Android wants the notification on screen within seconds of the start.
        try {
            ServiceCompat.startForeground(this, NOTIFICATION_ID, notification(this, tripWords(app.trip.state.value, TripEvery.ONE_MINUTE)), ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION)
        } catch (_: RuntimeException) {
            // No location permission, or Android does not allow the start: no Trip mode then.
            app.trip.stop()
            stopSelf()
            return START_NOT_STICKY
        }
        // The phone would otherwise fall asleep with the screen off and the timer between scans with it.
        if (wakeLock == null) {
            wakeLock = getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "aegis:trip").apply {
                setReferenceCounted(false)
                acquire(MAX_TRIP_MS)
            }
        }
        if (watching == null) {
            watching = scope.launch {
                // Stop with Trip mode: turned off, or nothing to do without an accelerometer.
                launch {
                    app.trip.state.first { it == Trip.OFF || it == Trip.NO_SENSOR }
                    endedWithTrip = true
                    stopSelf()
                }
                // Keep the notification up to date: what Trip mode is doing, and the battery it has used.
                combine(app.trip.state, app.trip.battery, app.trip.every) { trip, use, every ->
                    // Without the notifications permission Android hides it anyway.
                    val allowed = ContextCompat.checkSelfPermission(this@TripService, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
                    if (allowed && trip != Trip.OFF && trip != Trip.NO_SENSOR) {
                        val text = listOfNotNull(tripWords(trip, every), use?.let(::batteryWords)).joinToString(". ")
                        NotificationManagerCompat.from(this@TripService).notify(NOTIFICATION_ID, notification(this@TripService, text))
                    }
                }.collect {}
            }
        }
        // Killed by Android: Trip mode ends, rather than coming back without anyone asking.
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        // Ended some other way: Trip mode ends with it, as without the service it would stop with the screen.
        // Not when Trip mode ended first: it may already be on again, with a new service on the way.
        if (!endedWithTrip) (application as AegisApplication).trip.stop()
        scope.cancel()
        wakeLock?.takeIf { it.isHeld }?.release()
        wakeLock = null
        super.onDestroy()
    }

    companion object {
        const val ACTION_STOP = "tech.vladr.aegis.STOP_TRIP"
        const val CHANNEL = "trip"
        const val NOTIFICATION_ID = 1

        /** A long walk at most; the wake lock lets go by itself after it. */
        const val MAX_TRIP_MS = 6 * 60 * 60 * 1000L

        /** The ongoing notification: what Trip mode is doing, a tap opens Aegis, Stop turns it off. */
        fun notification(context: Context, text: String): Notification {
            val manager = NotificationManagerCompat.from(context)
            // Low importance: shown in the shade without a sound.
            manager.createNotificationChannel(
                NotificationChannelCompat.Builder(CHANNEL, NotificationManagerCompat.IMPORTANCE_LOW)
                    .setName("Trip mode")
                    .setDescription("Shown while Trip mode scans with the screen off")
                    .build(),
            )
            val open = PendingIntent.getActivity(context, 0, Intent(context, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
            val stop = PendingIntent.getService(
                context, 0, Intent(context, TripService::class.java).setAction(ACTION_STOP), PendingIntent.FLAG_IMMUTABLE,
            )
            return NotificationCompat.Builder(context, CHANNEL)
                .setSmallIcon(R.drawable.ic_shield)
                .setContentTitle("Trip mode is on")
                .setContentText(text)
                .setStyle(NotificationCompat.BigTextStyle().bigText(text))
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setCategory(NotificationCompat.CATEGORY_SERVICE)
                .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
                .setContentIntent(open)
                .addAction(0, "Stop", stop)
                .build()
        }
    }
}
