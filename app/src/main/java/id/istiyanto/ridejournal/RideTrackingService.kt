package id.istiyanto.ridejournal

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import kotlin.math.roundToInt

class RideTrackingService : Service(), LocationListener {
    private lateinit var locationManager: LocationManager
    private var lastLocation: Location? = null
    private var distanceMeters = 0.0
    private var startedAt = 0L

    override fun onCreate() { super.onCreate(); locationManager = getSystemService(LOCATION_SERVICE) as LocationManager; createChannel() }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) { finishRide(); return START_NOT_STICKY }
        startRide()
        return START_STICKY
    }

    private fun startRide() {
        val prefs = getSharedPreferences(PREFS, MODE_PRIVATE)
        if (startedAt == 0L) {
            startedAt = prefs.getLong(KEY_STARTED, 0L).takeIf { prefs.getBoolean(KEY_ACTIVE, false) } ?: System.currentTimeMillis()
            distanceMeters = prefs.getFloat(KEY_DISTANCE, 0f).toDouble()
            prefs.edit().putBoolean(KEY_ACTIVE, true).putLong(KEY_STARTED, startedAt).apply()
        }
        startForeground(NOTIFICATION_ID, notification("Recording your ride"))
        try {
            if (checkSelfPermission(android.Manifest.permission.ACCESS_FINE_LOCATION) != android.content.pm.PackageManager.PERMISSION_GRANTED &&
                checkSelfPermission(android.Manifest.permission.ACCESS_COARSE_LOCATION) != android.content.pm.PackageManager.PERMISSION_GRANTED) { stopSelf(); return }
            locationManager.requestLocationUpdates(LocationManager.GPS_PROVIDER, 4000L, 3f, this)
            locationManager.requestLocationUpdates(LocationManager.NETWORK_PROVIDER, 6000L, 5f, this)
        } catch (_: Exception) { stopSelf() }
    }

    override fun onLocationChanged(location: Location) {
        if (location.hasAccuracy() && location.accuracy > 35f) return
        lastLocation?.let { previous ->
            val delta = previous.distanceTo(location).toDouble()
            if (delta in 3.0..100.0) distanceMeters += delta
        }
        lastLocation = location
        getSharedPreferences(PREFS, MODE_PRIVATE).edit().putFloat(KEY_DISTANCE, distanceMeters.toFloat()).apply()
        sendBroadcast(Intent(ACTION_UPDATE).setPackage(packageName).putExtra(KEY_DISTANCE, distanceMeters))
        (getSystemService(NOTIFICATION_SERVICE) as NotificationManager).notify(NOTIFICATION_ID,
            notification("Distance: ${(distanceMeters / 10.0).roundToInt() / 100.0} km"))
    }

    private fun finishRide() {
        try { locationManager.removeUpdates(this) } catch (_: Exception) {}
        val prefs = getSharedPreferences(PREFS, MODE_PRIVATE)
        prefs.edit().putBoolean(KEY_ACTIVE, false).putFloat(KEY_DISTANCE, distanceMeters.toFloat())
            .putLong(KEY_LAST_DURATION, if (startedAt > 0) (System.currentTimeMillis() - startedAt) / 1000 else 0)
            .putLong(KEY_LAST_RIDE_AT, System.currentTimeMillis())
            .putInt(KEY_RIDE_COUNT, prefs.getInt(KEY_RIDE_COUNT, 0) + 1).apply()
        sendBroadcast(Intent(ACTION_UPDATE).setPackage(packageName).putExtra(KEY_FINISHED, true))
        stopForeground(STOP_FOREGROUND_REMOVE); stopSelf()
    }

    private fun notification(message: String): Notification = NotificationCompat.Builder(this, CHANNEL_ID)
        .setContentTitle("Ride Journal").setContentText(message)
        .setSmallIcon(android.R.drawable.ic_menu_mylocation).setOngoing(true).setOnlyAlertOnce(true).build()

    private fun createChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            (getSystemService(NOTIFICATION_SERVICE) as NotificationManager).createNotificationChannel(
                NotificationChannel(CHANNEL_ID, "Ride tracking", NotificationManager.IMPORTANCE_LOW))
        }
    }
    override fun onDestroy() { try { locationManager.removeUpdates(this) } catch (_: Exception) {}; super.onDestroy() }
    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        const val ACTION_START = "id.istiyanto.ridejournal.START"
        const val ACTION_STOP = "id.istiyanto.ridejournal.STOP"
        const val ACTION_UPDATE = "id.istiyanto.ridejournal.UPDATE"
        const val PREFS = "ride_journal"
        const val KEY_ACTIVE = "active"
        const val KEY_STARTED = "started"
        const val KEY_DISTANCE = "distance"
        const val KEY_LAST_DURATION = "last_duration"
        const val KEY_LAST_RIDE_AT = "last_ride_at"
        const val KEY_RIDE_COUNT = "ride_count"
        const val KEY_FINISHED = "finished"
        const val CHANNEL_ID = "ride_tracking"
        const val NOTIFICATION_ID = 101
    }
}
