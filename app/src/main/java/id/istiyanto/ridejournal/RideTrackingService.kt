package id.istiyanto.ridejournal

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import org.json.JSONArray
import org.json.JSONObject
import android.os.Build
import android.os.IBinder
import android.os.Handler
import android.os.Looper
import androidx.core.app.NotificationCompat

class RideTrackingService : Service(), LocationListener {
    private lateinit var locationManager: LocationManager
    private var lastLocation: Location? = null
    private var points = mutableListOf<RidePoint>()
    private var distanceMeters = 0.0
    private var startedAt = 0L
    private var accumulatedSeconds = 0L
    private var segmentStartedAt = 0L
    private var paused = false
    private var pendingDistanceMeters = 0.0
    private var currentSpeedKmh = 0.0
    private var lastSpeedUpdateAt = 0L
    private val ticker = Handler(Looper.getMainLooper())
    private val tick = object : Runnable {
        override fun run() {
            if (startedAt > 0L) {
                if (System.currentTimeMillis() - lastSpeedUpdateAt > SPEED_STALE_MS) currentSpeedKmh = 0.0
                broadcastUpdate()
                ticker.postDelayed(this, 1000L)
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        locationManager = getSystemService(LOCATION_SERVICE) as LocationManager
        createChannel()
        restoreActiveRide()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> finishRide()
            ACTION_PAUSE -> pauseRide()
            ACTION_RESUME -> resumeRide()
            ACTION_START -> startRide()
            null -> if (startedAt > 0L) {
                if (!paused) {
                    segmentStartedAt = System.currentTimeMillis()
                    startForeground(NOTIFICATION_ID, notification("Restoring ride tracking…"))
                    requestLocations()
                    ticker.removeCallbacks(tick); ticker.postDelayed(tick, 1000L)
                    broadcastUpdate()
                } else {
                    startForeground(NOTIFICATION_ID, notification("Ride paused"))
                    broadcastUpdate()
                }
            }
        }
        return START_STICKY
    }

    private fun startRide() {
        val prefs = getSharedPreferences(PREFS, MODE_PRIVATE)
        if (startedAt == 0L) {
            startedAt = System.currentTimeMillis()
            distanceMeters = 0.0
            accumulatedSeconds = 0L
            points.clear()
            lastLocation = null
            prefs.edit().putBoolean(KEY_ACTIVE, true).putBoolean(KEY_PAUSED, false)
                .putLong(KEY_STARTED, startedAt).putFloat(KEY_DISTANCE, 0f).apply()
        }
        paused = false
        segmentStartedAt = System.currentTimeMillis()
        startForeground(NOTIFICATION_ID, notification("Preparing GPS…"))
        requestLocations()
        ticker.removeCallbacks(tick); ticker.postDelayed(tick, 1000L)
        saveActiveRide()
        broadcastUpdate()
    }

    private fun requestLocations() {
        try {
            val fine = checkSelfPermission(android.Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
            val coarse = checkSelfPermission(android.Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
            if (!fine && !coarse) { stopForeground(STOP_FOREGROUND_REMOVE); stopSelf(); return }
            // Prefer GPS when fine location is available. Do not mix GPS and
            // network fixes in the same ride: provider hand-offs can create
            // artificial jumps and inconsistent distance measurements.
            val gpsAvailable = fine && locationManager.isProviderEnabled(LocationManager.GPS_PROVIDER)
            if (gpsAvailable) {
                locationManager.requestLocationUpdates(LocationManager.GPS_PROVIDER, 1000L, 1f, this)
            } else if (locationManager.isProviderEnabled(LocationManager.NETWORK_PROVIDER)) {
                // Coarse-only permission or GPS disabled: use network as a fallback.
                locationManager.requestLocationUpdates(LocationManager.NETWORK_PROVIDER, 3000L, 3f, this)
            } else {
                pauseRide()
            }
        } catch (_: SecurityException) { pauseRide() }
    }

    private fun pauseRide() {
        if (startedAt == 0L || paused) return
        accumulatedSeconds += ((System.currentTimeMillis() - segmentStartedAt) / 1000L).coerceAtLeast(0)
        paused = true
        currentSpeedKmh = 0.0
        ticker.removeCallbacks(tick)
        try { locationManager.removeUpdates(this) } catch (_: Exception) {}
        getSharedPreferences(PREFS, MODE_PRIVATE).edit().putBoolean(KEY_PAUSED, true).commit()
        saveActiveRide()
        (getSystemService(NOTIFICATION_SERVICE) as NotificationManager).notify(NOTIFICATION_ID, notification("Ride paused"))
        broadcastUpdate()
    }

    private fun resumeRide() {
        if (startedAt == 0L) { startRide(); return }
        if (!paused) return
        paused = false
        segmentStartedAt = System.currentTimeMillis()
        lastLocation = null
        pendingDistanceMeters = 0.0
        ticker.removeCallbacks(tick); ticker.postDelayed(tick, 1000L)
        getSharedPreferences(PREFS, MODE_PRIVATE).edit().putBoolean(KEY_PAUSED, false).commit()
        saveActiveRide()
        requestLocations()
        broadcastUpdate()
    }

    override fun onLocationChanged(location: Location) {
        if (paused) return

        // Reject stale or low-quality fixes before they can distort the route.
        val ageMs = System.currentTimeMillis() - location.time
        if (ageMs > MAX_LOCATION_AGE_MS || ageMs < -5_000L) return
        if (!location.hasAccuracy() || location.accuracy > MAX_ACCURACY_METERS) return

        val previous = lastLocation
        var acceptedDistance = 0.0
        if (previous != null) {
            val elapsedMs = location.time - previous.time
            if (elapsedMs <= 0L) return

            val delta = previous.distanceTo(location).toDouble()
            val elapsedSeconds = elapsedMs / 1000.0
            val allowedMeters = MAX_CYCLING_SPEED_MPS * elapsedSeconds + GPS_JUMP_TOLERANCE_METERS
            if (delta > allowedMeters || delta > MAX_SINGLE_JUMP_METERS) {
                // Keep the previous good fix so a one-off GPS spike is not added to distance.
                return
            }
            // Accumulate small movements so they are not discarded on every GPS fix.
            pendingDistanceMeters += delta
            if (pendingDistanceMeters >= MIN_DISTANCE_STEP_METERS) {
                acceptedDistance = pendingDistanceMeters
                pendingDistanceMeters = 0.0
            }
        }

        lastLocation = Location(location)
        distanceMeters += acceptedDistance
        currentSpeedKmh = when {
            location.hasSpeed() && location.speed.isFinite() && location.speed >= 0f ->
                (location.speed * 3.6).coerceAtMost(MAX_CYCLING_SPEED_MPS * 3.6)
            previous != null && location.time > previous.time ->
                (previous.distanceTo(location) / ((location.time - previous.time) / 1000.0) * 3.6).coerceIn(0.0, MAX_CYCLING_SPEED_MPS * 3.6)
            else -> 0.0
        }
        lastSpeedUpdateAt = System.currentTimeMillis()

        // Keep useful route points and reduce stationary GPS jitter.
        if (previous == null || (acceptedDistance >= MIN_DISTANCE_STEP_METERS &&
                (acceptedDistance >= ROUTE_POINT_DISTANCE_METERS || location.time - previous.time >= ROUTE_POINT_INTERVAL_MS))) {
            points.add(RidePoint(location.latitude, location.longitude, location.time,
                if (location.hasAltitude()) location.altitude else 0.0))
        }

        getSharedPreferences(PREFS, MODE_PRIVATE).edit()
            .putFloat(KEY_DISTANCE, distanceMeters.toFloat()).apply()
        saveActiveRide()
        broadcastUpdate()
        (getSystemService(NOTIFICATION_SERVICE) as NotificationManager).notify(
            NOTIFICATION_ID, notification("Distance " + (distanceMeters / 1000.0).format(2) + " km"))
    }

    private fun broadcastUpdate() {
        val elapsed = accumulatedSeconds + if (!paused && segmentStartedAt > 0) ((System.currentTimeMillis() - segmentStartedAt) / 1000L) else 0L
        sendBroadcast(Intent(ACTION_UPDATE).setPackage(packageName)
            .putExtra(KEY_DISTANCE, distanceMeters).putExtra(KEY_DURATION, elapsed)
            .putExtra(KEY_PAUSED, paused).putExtra(KEY_POINT_COUNT, points.size)
            .putExtra(KEY_GPS_ACCURACY, lastLocation?.accuracy ?: -1f)
            .putExtra(KEY_SPEED_KMH, currentSpeedKmh))
    }

    private fun finishRide() {
        if (startedAt == 0L) { stopForeground(STOP_FOREGROUND_REMOVE); stopSelf(); return }
        if (!paused) accumulatedSeconds += ((System.currentTimeMillis() - segmentStartedAt) / 1000L).coerceAtLeast(0)
        try { locationManager.removeUpdates(this) } catch (_: Exception) {}
        ticker.removeCallbacks(tick)
        currentSpeedKmh = 0.0
        val avg = if (accumulatedSeconds > 0) (distanceMeters / 1000.0) / (accumulatedSeconds / 3600.0) else 0.0
        if (points.isNotEmpty() && distanceMeters > 0) {
            RideStore.save(this, RideRecord(startedAt, startedAt, accumulatedSeconds, distanceMeters, avg, points.toList()))
        }
        val prefs = getSharedPreferences(PREFS, MODE_PRIVATE)
        prefs.edit().putBoolean(KEY_ACTIVE, false).putBoolean(KEY_PAUSED, false)
            .putFloat(KEY_DISTANCE, distanceMeters.toFloat()).putLong(KEY_LAST_DURATION, accumulatedSeconds)
            .putLong(KEY_LAST_RIDE_AT, System.currentTimeMillis())
            .putInt(KEY_RIDE_COUNT, prefs.getInt(KEY_RIDE_COUNT, 0) + if (points.isNotEmpty() && distanceMeters > 0) 1 else 0).apply()
        prefs.edit().remove(KEY_ACTIVE_RIDE).commit()
        sendBroadcast(Intent(ACTION_UPDATE).setPackage(packageName).putExtra(KEY_FINISHED, true))
        stopForeground(STOP_FOREGROUND_REMOVE)
        startedAt = 0L
        stopSelf()
    }


    // Keep an active ride snapshot so Android process recreation does not erase GPS points.
    private fun saveActiveRide() {
        if (startedAt <= 0L) return
        val snapshot = JSONObject()
            .put("startedAt", startedAt)
            .put("distance", distanceMeters)
            .put("accumulatedSeconds", accumulatedSeconds)
            .put("paused", paused)
            .put("points", JSONArray().apply {
                points.forEach { p -> put(JSONObject().put("lat", p.lat).put("lon", p.lon)
                    .put("time", p.time).put("altitude", p.altitude)) }
            })
        getSharedPreferences(PREFS, MODE_PRIVATE).edit().putString(KEY_ACTIVE_RIDE, snapshot.toString()).commit()
    }

    private fun restoreActiveRide() {
        val prefs = getSharedPreferences(PREFS, MODE_PRIVATE)
        val raw = prefs.getString(KEY_ACTIVE_RIDE, null) ?: return
        try {
            val snapshot = JSONObject(raw)
            startedAt = snapshot.optLong("startedAt")
            if (startedAt <= 0L) return
            distanceMeters = snapshot.optDouble("distance")
            accumulatedSeconds = snapshot.optLong("accumulatedSeconds")
            paused = snapshot.optBoolean("paused")
            val savedPoints = snapshot.optJSONArray("points") ?: JSONArray()
            points.clear()
            for (i in 0 until savedPoints.length()) {
                val p = savedPoints.optJSONObject(i) ?: continue
                points.add(RidePoint(p.optDouble("lat"), p.optDouble("lon"),
                    p.optLong("time"), p.optDouble("altitude")))
            }
            lastLocation = null
            segmentStartedAt = if (paused) 0L else System.currentTimeMillis()
            prefs.edit().putBoolean(KEY_ACTIVE, true).putBoolean(KEY_PAUSED, paused)
                .putLong(KEY_STARTED, startedAt).putFloat(KEY_DISTANCE, distanceMeters.toFloat()).commit()
        } catch (_: Exception) {
            prefs.edit().remove(KEY_ACTIVE_RIDE).commit()
            startedAt = 0L
        }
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

    override fun onDestroy() {
        try { locationManager.removeUpdates(this) } catch (_: Exception) {}
        ticker.removeCallbacks(tick)
        super.onDestroy()
    }
    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        const val ACTION_START = "id.istiyanto.ridejournal.START"
        const val ACTION_STOP = "id.istiyanto.ridejournal.STOP"
        const val ACTION_PAUSE = "id.istiyanto.ridejournal.PAUSE"
        const val ACTION_RESUME = "id.istiyanto.ridejournal.RESUME"
        const val ACTION_UPDATE = "id.istiyanto.ridejournal.UPDATE"
        const val PREFS = "ride_journal"
        const val KEY_ACTIVE = "active"
        const val KEY_PAUSED = "paused"
        const val KEY_STARTED = "started"
        const val KEY_ACTIVE_RIDE = "active_ride_snapshot"
        const val KEY_DISTANCE = "distance"
        const val KEY_DURATION = "duration"
        const val KEY_LAST_DURATION = "last_duration"
        const val KEY_LAST_RIDE_AT = "last_ride_at"
        const val KEY_RIDE_COUNT = "ride_count"
        const val KEY_POINT_COUNT = "point_count"
        const val KEY_GPS_ACCURACY = "gps_accuracy"
        const val KEY_SPEED_KMH = "speed_kmh"
        const val KEY_FINISHED = "finished"
        const val CHANNEL_ID = "ride_tracking"
        const val NOTIFICATION_ID = 101
        private const val MAX_ACCURACY_METERS = 25f
        private const val MAX_LOCATION_AGE_MS = 20_000L
        private const val MAX_CYCLING_SPEED_MPS = 12.0
        private const val GPS_JUMP_TOLERANCE_METERS = 12.0
        private const val MAX_SINGLE_JUMP_METERS = 250.0
        private const val MIN_DISTANCE_STEP_METERS = 1.5
        private const val ROUTE_POINT_DISTANCE_METERS = 4.0
        private const val ROUTE_POINT_INTERVAL_MS = 5_000L
        private const val SPEED_STALE_MS = 5_000L
    }
}

private fun Double.format(digits: Int) = String.format(java.util.Locale.US, "%." + digits + "f", this)
