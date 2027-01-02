package id.istiyanto.ridejournal

import android.Manifest
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import android.widget.ImageView
import android.graphics.BitmapFactory
import android.graphics.Bitmap
import android.graphics.Paint
import android.graphics.Typeface
import java.io.FileOutputStream
import androidx.compose.foundation.Image
import androidx.compose.foundation.Canvas
import androidx.compose.ui.draw.clip
import androidx.compose.ui.zIndex
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.graphics.asImageBitmap
import java.io.File
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.ui.viewinterop.AndroidView
import org.osmdroid.config.Configuration
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.Marker
import org.osmdroid.views.overlay.Polyline
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BikeScooter
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Map
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.MenuBook
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.Calendar
import kotlinx.coroutines.delay
import androidx.compose.ui.res.painterResource

private val Ink = Color(0xFF17231F)
private val Green = Color(0xFFB8F36B)
private val Muted = Color(0xFF87918B)
private val Canvas = Color(0xFFF5F7F3)

class MainActivity : ComponentActivity() {
    private var revision by mutableIntStateOf(0)
    private var liveDistance by mutableDoubleStateOf(0.0)
    private var liveDuration by mutableLongStateOf(0L)
    private var livePaused by mutableStateOf(false)
    private var liveGpsAccuracy by mutableFloatStateOf(-1f)
    private var liveSpeedKmh by mutableDoubleStateOf(0.0)

    private val permissionLauncher = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { grants ->
        if (grants[Manifest.permission.ACCESS_FINE_LOCATION] == true || grants[Manifest.permission.ACCESS_COARSE_LOCATION] == true) beginRide()
        else Toast.makeText(this, "Location permission is required to record your ride.", Toast.LENGTH_LONG).show()
    }
    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            liveDistance = intent?.getDoubleExtra(RideTrackingService.KEY_DISTANCE, liveDistance) ?: liveDistance
            liveDuration = intent?.getLongExtra(RideTrackingService.KEY_DURATION, liveDuration) ?: liveDuration
            livePaused = intent?.getBooleanExtra(RideTrackingService.KEY_PAUSED, livePaused) ?: livePaused
            liveGpsAccuracy = intent?.getFloatExtra(RideTrackingService.KEY_GPS_ACCURACY, liveGpsAccuracy) ?: liveGpsAccuracy
            liveSpeedKmh = intent?.getDoubleExtra(RideTrackingService.KEY_SPEED_KMH, liveSpeedKmh) ?: liveSpeedKmh
            revision++
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        ContextCompat.registerReceiver(this, receiver, IntentFilter(RideTrackingService.ACTION_UPDATE), ContextCompat.RECEIVER_NOT_EXPORTED)
        setContent {
            var showIntro by remember { mutableStateOf(true) }
            LaunchedEffect(Unit) { delay(2400); showIntro = false }
            if (showIntro) RideJournalSplash() else {
                val prefs = getSharedPreferences(RideTrackingService.PREFS, MODE_PRIVATE)
                val active = remember(revision) { prefs.getBoolean(RideTrackingService.KEY_ACTIVE, false) }
                val paused = remember(revision) { prefs.getBoolean(RideTrackingService.KEY_PAUSED, livePaused) }
                val distance = remember(revision) { if (active) liveDistance else prefs.getFloat(RideTrackingService.KEY_DISTANCE, 0f).toDouble() }
                val duration = remember(revision) { if (active) liveDuration else prefs.getLong(RideTrackingService.KEY_LAST_DURATION, 0L) }
                val history = remember(revision) { RideStore.history(this) }
                val gpsAccuracy = liveGpsAccuracy
                androidx.compose.runtime.LaunchedEffect(active) {
                    if (active) window.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                    else window.clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                }
                RideJournalApp(active, paused, distance, duration, history, revision, gpsAccuracy, liveSpeedKmh,
                    ::askLocation, ::pauseRide, ::resumeRide, ::endRide, ::refresh)
            }
        }
    }

    private fun refresh() { revision++ }
    private fun askLocation() {
        val needed = mutableListOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
        if (Build.VERSION.SDK_INT >= 33) needed.add(Manifest.permission.POST_NOTIFICATIONS)
        val missing = needed.filter { ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED }
        if (missing.isEmpty()) beginRide() else permissionLauncher.launch(missing.toTypedArray())
    }
    private fun beginRide() {
        liveDistance = 0.0; liveDuration = 0L; livePaused = false
        ContextCompat.startForegroundService(this, Intent(this, RideTrackingService::class.java).setAction(RideTrackingService.ACTION_START))
        revision++
    }
    private fun pauseRide() { startService(Intent(this, RideTrackingService::class.java).setAction(RideTrackingService.ACTION_PAUSE)) }
    private fun resumeRide() { startService(Intent(this, RideTrackingService::class.java).setAction(RideTrackingService.ACTION_RESUME)) }
    private fun endRide() { startService(Intent(this, RideTrackingService::class.java).setAction(RideTrackingService.ACTION_STOP)); revision++ }
    override fun onDestroy() { unregisterReceiver(receiver); super.onDestroy() }
}

@Composable
private fun RideJournalSplash() {
    Box(Modifier.fillMaxSize().background(androidx.compose.ui.graphics.Brush.verticalGradient(listOf(Color(0xFFEAF7F8), Color(0xFFFFF5DF), Color(0xFFFFE6B4)))), contentAlignment = Alignment.Center) {
        Box(Modifier.align(Alignment.BottomStart).offset(x = (-70).dp, y = 10.dp).size(330.dp, 190.dp).background(Color(0xFF75C56B), RoundedCornerShape(topStart = 110.dp, topEnd = 90.dp)))
        Box(Modifier.align(Alignment.BottomEnd).offset(x = 70.dp, y = 18.dp).size(350.dp, 205.dp).background(Color(0xFF48A957), RoundedCornerShape(topStart = 100.dp, topEnd = 120.dp)))
        Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(105.dp).background(Color(0xFF087B50), RoundedCornerShape(topStart = 100.dp, topEnd = 100.dp)))
        Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp).offset(y = (-38).dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Image(painter = painterResource(id = R.drawable.ic_launcher_foreground), contentDescription = "Ride Journal bicycle logo", modifier = Modifier.size(230.dp), contentScale = ContentScale.Fit)
            Text("RIDE JOURNAL", color = Color(0xFF07543B), fontSize = 37.sp, fontWeight = FontWeight.Black, letterSpacing = 1.1.sp, fontFamily = androidx.compose.ui.text.font.FontFamily.SansSerif)
            Text("CYCLING  •  TRACKING  •  MEMORIES", color = Color(0xFF54705F), fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.8.sp, fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace)
            Box(Modifier.padding(top = 8.dp).width(170.dp).height(3.dp).background(Color(0xFF64B84D), RoundedCornerShape(50)))
            Spacer(Modifier.height(8.dp))
            Text("Every Ride Has a Story.", color = Color(0xFF54705F), fontSize = 14.sp, fontWeight = FontWeight.Medium, letterSpacing = .2.sp)
        }
    }
}
@Composable
private fun RideJournalApp(
    active: Boolean, paused: Boolean, distance: Double, duration: Long, history: List<RideRecord>, revision: Int, gpsAccuracy: Float, speedKmh: Double,
    onStart: () -> Unit, onPause: () -> Unit, onResume: () -> Unit, onStop: () -> Unit, refresh: () -> Unit
) {
    var tab by remember { mutableIntStateOf(0) }
    var selectedRide by remember { mutableStateOf<RideRecord?>(null) }
    val context = androidx.compose.ui.platform.LocalContext.current
    val backupLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        if (uri != null) try {
            context.contentResolver.openOutputStream(uri)?.use { RideBackup.write(context, it) }
            Toast.makeText(context, "Backup saved successfully.", Toast.LENGTH_LONG).show()
        } catch (e: Exception) { Toast.makeText(context, "Backup failed: " + e.message, Toast.LENGTH_LONG).show() }
    }
    val restoreLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) try {
            val count = context.contentResolver.openInputStream(uri)?.use { RideBackup.restore(context, it) } ?: 0
            Toast.makeText(context, "Restore completed: " + count + " rides restored.", Toast.LENGTH_LONG).show()
            refresh()
        } catch (e: Exception) { Toast.makeText(context, "Invalid backup file: " + e.message, Toast.LENGTH_LONG).show() }
    }
    val gpxImportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) try {
            val imported = context.contentResolver.openInputStream(uri)?.use { GpxImporter.import(context, it) } ?: false
            if (imported) {
                Toast.makeText(context, "GPX ride imported successfully.", Toast.LENGTH_LONG).show()
                refresh()
            } else {
                Toast.makeText(context, "This GPX file has no usable route. At least two GPS points are required.", Toast.LENGTH_LONG).show()
            }
        } catch (e: Exception) {
            Toast.makeText(context, "Unable to import GPX: " + e.message, Toast.LENGTH_LONG).show()
        }
    }
    MaterialTheme(colorScheme = lightColorScheme(primary = Ink, secondary = Green, background = Canvas, surface = Color.White)) {
        Scaffold(containerColor = Canvas, bottomBar = {
            NavigationBar(containerColor = Color.White, tonalElevation = 6.dp) {
                val mainItems = listOf(
                    Triple("Home", Icons.Default.BikeScooter, 0),
                    Triple("Ride", Icons.Default.History, 2),
                    Triple("Routes", Icons.Default.Map, 1),
                    Triple("Journal", Icons.Default.MenuBook, 3),
                    Triple("More", Icons.Default.MoreHoriz, 4)
                )
                mainItems.forEach { (label, icon, destination) ->
                    NavigationBarItem(
                        selected = if (destination == 4) tab >= 4 else tab == destination,
                        onClick = { tab = destination; selectedRide = null },
                        icon = { Icon(icon, contentDescription = label) },
                        label = { Text(label, fontSize = 10.sp, maxLines = 1, softWrap = false) }
                    )
                }
            }
        }) { padding ->
            if (selectedRide != null) {
                RideDetailScreen(Modifier.padding(padding), selectedRide!!, onBack = { selectedRide = null })
            } else {
                when (tab) {
                    0 -> HomeScreen(Modifier.padding(padding), history, active, distance, onStart, { tab = 2 }, { selectedRide = it })
                    1 -> MapScreen(Modifier.padding(padding), history, active, refresh)
                    2 -> RideScreen(Modifier.padding(padding), active, paused, distance, duration, activeRidePoints(context, revision), gpsAccuracy, speedKmh, onStart, onPause, onResume, onStop)
                    3 -> JournalScreen(Modifier.padding(padding), history, refresh)
                    4 -> MoreScreen(Modifier.padding(padding), onCalendar = { tab = 5 }, onAchievements = { tab = 6 }, onProfile = { tab = 7 })
                    5 -> MoreDestination(Modifier.padding(padding), "Calendar") { CalendarScreen(Modifier.fillMaxSize(), history, { selectedRide = it }) }
                    6 -> MoreDestination(Modifier.padding(padding), "Achievements") { AchievementsScreen(Modifier.fillMaxSize(), history) }
                    else -> MoreDestination(Modifier.padding(padding), "Profile & Data") {
                        ProfileScreen(Modifier.fillMaxSize(), history, { backupLauncher.launch("ride-journal-backup.zip") }, { restoreLauncher.launch(arrayOf("application/zip", "application/octet-stream")) }, { gpxImportLauncher.launch(arrayOf("application/gpx+xml", "application/xml", "text/xml", "application/octet-stream")) })
                    }
                }
            }
        }
    }
}

@Composable
private fun MoreScreen(modifier: Modifier, onCalendar: () -> Unit, onAchievements: () -> Unit, onProfile: () -> Unit) {
    Column(modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Text("MORE", color = Muted, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 2.sp)
        Text("Explore Ride Journal", color = Ink, fontSize = 25.sp, fontWeight = FontWeight.Bold)
        Text("Your rides, progress, bike and app data — all in one place.", color = Muted, fontSize = 13.sp)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            MoreFeatureCard("Calendar", "Your ride history", Icons.Default.CalendarMonth, onCalendar, Modifier.weight(1f))
            MoreFeatureCard("Achievements", "Goals and badges", Icons.Default.Star, onAchievements, Modifier.weight(1f))
        }
        MoreFeatureCard("Profile & Data", "Statistics, bike garage, GPX import, backup and restore", Icons.Default.Person, onProfile, Modifier.fillMaxWidth())
        Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = Color.White), shape = RoundedCornerShape(18.dp)) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Text("RIDE JOURNAL", color = Ink, fontWeight = FontWeight.Bold)
                Text("Every Ride Has a Story. Capture the Journey, Keep the Memories.", color = Muted, fontSize = 12.sp)
                Text("VERSION 1.2.0", color = Muted, fontSize = 10.sp, fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
private fun MoreFeatureCard(title: String, description: String, icon: androidx.compose.ui.graphics.vector.ImageVector, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Card(modifier = modifier.heightIn(min = 116.dp).clickable(onClick = onClick), colors = CardDefaults.cardColors(containerColor = Color.White), shape = RoundedCornerShape(18.dp), elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)) {
        Column(Modifier.fillMaxWidth().padding(15.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
            Box(Modifier.size(38.dp).background(Color(0xFFEAF5E4), CircleShape), contentAlignment = Alignment.Center) {
                Icon(icon, contentDescription = null, tint = Color(0xFF287747))
            }
            Text(title, color = Ink, fontWeight = FontWeight.Bold, fontSize = 14.sp)
            Text(description, color = Muted, fontSize = 11.sp, lineHeight = 15.sp)
        }
    }
}

@Composable
private fun MoreDestination(modifier: Modifier, title: String, content: @Composable () -> Unit) {
    Column(modifier.fillMaxSize()) {
        Text(title, color = Ink, fontSize = 18.sp, fontWeight = FontWeight.Bold, modifier = Modifier.fillMaxWidth().background(Color.White).padding(horizontal = 20.dp, vertical = 15.dp))
        Box(Modifier.weight(1f)) { content() }
    }
}

@Composable
private fun HomeScreen(modifier: Modifier, history: List<RideRecord>, active: Boolean, distance: Double, onStart: () -> Unit, openRide: () -> Unit, onRideClick: (RideRecord) -> Unit) {
    val totalKm = history.sumOf { it.distanceMeters } / 1000.0
    val totalHours = history.sumOf { it.durationSeconds } / 3600.0
    val averageKm = if (history.isEmpty()) 0.0 else totalKm / history.size
    val bestRide = history.maxByOrNull { it.distanceMeters }
    val monthStart = Calendar.getInstance().apply {
        set(Calendar.DAY_OF_MONTH, 1); set(Calendar.HOUR_OF_DAY, 0)
        set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
    }.timeInMillis
    val monthRides = history.filter { it.startedAt >= monthStart }
    val monthKm = monthRides.sumOf { it.distanceMeters } / 1000.0
    Column(modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(22.dp), verticalArrangement = Arrangement.spacedBy(18.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Column {
                Text("RIDE JOURNAL", color = Muted, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 2.sp)
                Text("Good day, rider.", color = Ink, fontSize = 25.sp, fontWeight = FontWeight.Bold)
            }
            Box(Modifier.size(44.dp).background(Green, CircleShape), Alignment.Center) { Icon(Icons.Default.BikeScooter, null, tint = Ink) }
        }
        Column(Modifier.fillMaxWidth().background(Ink, RoundedCornerShape(24.dp)).padding(22.dp)) {
            Text("TOTAL DISTANCE", color = Color.LightGray, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.5.sp)
            Text(String.format(Locale.US, "%.2f", totalKm), color = Color.White, fontSize = 48.sp, fontWeight = FontWeight.Bold)
            Text("KM RECORDED", color = Green, fontSize = 11.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(20.dp)); HorizontalDivider(color = Color.White.copy(alpha = .18f)); Spacer(Modifier.height(15.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Metric("TOTAL RIDES", history.size.toString())
                Metric("LAST RIDE", if (history.isEmpty()) "—" else String.format(Locale.US, "%.1f km", history.first().distanceMeters / 1000))
                Metric("STATUS", if (active) "Active" else "Ready")
            }
        }
        Text("YOUR CYCLING STATISTICS", color = Ink, fontSize = 15.sp, fontWeight = FontWeight.Bold, letterSpacing = .7.sp)
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                MetricCard("TOTAL TIME", String.format(Locale.US, "%.1f hr", totalHours), Modifier.weight(1f))
                MetricCard("AVG. DISTANCE", String.format(Locale.US, "%.1f km", averageKm), Modifier.weight(1f))
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                MetricCard("THIS MONTH", String.format(Locale.US, "%.1f km", monthKm), Modifier.weight(1f))
                MetricCard("MONTH RIDES", monthRides.size.toString(), Modifier.weight(1f))
            }
        }
        Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = Color.White), shape = RoundedCornerShape(18.dp)) {
            Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("PERSONAL BEST", color = Muted, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
                    Text(if (bestRide == null) "No ride recorded yet" else String.format(Locale.US, "%.2f km", bestRide.distanceMeters / 1000), color = Ink, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                    Text(if (bestRide == null) "Your longest ride will appear here." else dateLabel(bestRide.startedAt), color = Muted, fontSize = 12.sp)
                }
                Icon(Icons.Default.BikeScooter, null, tint = Color(0xFF36854A), modifier = Modifier.size(30.dp))
            }
        }
        Text(if (active) "Your ride is in progress" else "Ready for your next ride?", color = Ink, fontSize = 20.sp, fontWeight = FontWeight.Bold)
        Text("Track your route, save ride history, and write your cycling journal on your device.", color = Muted, fontSize = 14.sp)
        Button(onClick = if (active) openRide else onStart, modifier = Modifier.fillMaxWidth().height(56.dp),
            colors = ButtonDefaults.buttonColors(containerColor = Green, contentColor = Ink), shape = RoundedCornerShape(16.dp)) {
            Icon(Icons.Default.BikeScooter, null); Spacer(Modifier.width(10.dp)); Text(if (active) "OPEN ACTIVE RIDE" else "START A RIDE", fontWeight = FontWeight.Bold)
        }
        Text("RECENT RIDES", color = Ink, fontWeight = FontWeight.Bold, fontSize = 13.sp, letterSpacing = 1.sp)
        if (history.isEmpty()) Text("No rides saved yet.", color = Muted)
        else history.take(3).forEach { RideRow(it) { onRideClick(it) } }
    }
}


@Composable
private fun RideDetailScreen(modifier: Modifier, ride: RideRecord, onBack: () -> Unit) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val gpxLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/gpx+xml")) { uri ->
        if (uri != null) {
            val track = ride.points.joinToString("\n") { p ->
                "<trkpt lat=\"${p.lat}\" lon=\"${p.lon}\"><ele>${p.altitude}</ele><time>${java.time.Instant.ofEpochMilli(p.time)}</time></trkpt>"
            }
            val gpx = "<?xml version=\"1.0\" encoding=\"UTF-8\"?><gpx version=\"1.1\" creator=\"Ride Journal\" xmlns=\"http://www.topografix.com/GPX/1/1\"><trk><name>Ride Journal</name><trkseg>$track</trkseg></trk></gpx>"
            context.contentResolver.openOutputStream(uri)?.use { it.write(gpx.toByteArray()) }
        }
    }
    val shareText = "Ride Journal • ${dateLabel(ride.startedAt)}\nDistance: ${String.format(Locale.US, "%.2f km", ride.distanceMeters / 1000)}\nDuration: ${formatDuration(ride.durationSeconds)}\nAverage speed: ${String.format(Locale.US, "%.1f km/h", ride.averageSpeedKmh)}\nGPS points: ${ride.points.size}\n\nTracked with Ride Journal."
    val stats = calculateRideStats(ride)
    Column(modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(22.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        TextButton(onClick = onBack) { Text("← Back to rides") }
        Text("RIDE DETAILS", color = Muted, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 2.sp)
        Text(dateLabel(ride.startedAt), color = Ink, fontSize = 21.sp, fontWeight = FontWeight.Bold)
        Card(colors = CardDefaults.cardColors(containerColor = Ink), modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(22.dp)) {
                Text("TOTAL DISTANCE", color = Color.LightGray, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                Text(String.format(Locale.US, "%.2f km", ride.distanceMeters / 1000), color = Green, fontSize = 42.sp, fontWeight = FontWeight.Bold)
                Text("Ride saved", color = Color.White.copy(alpha = .75f), fontSize = 12.sp)
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            MetricCard("MOVING TIME", formatDuration(stats.movingSeconds), Modifier.weight(1f))
            MetricCard("ELAPSED TIME", formatDuration(stats.elapsedSeconds), Modifier.weight(1f))
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            MetricCard("AVG. SPEED", String.format(Locale.US, "%.1f km/h", stats.averageSpeedKmh), Modifier.weight(1f))
            MetricCard("MAX SPEED", String.format(Locale.US, "%.1f km/h", stats.maxSpeedKmh), Modifier.weight(1f))
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            MetricCard("ELEVATION GAIN", String.format(Locale.US, "%.0f m", stats.elevationGainMeters), Modifier.weight(1f))
            MetricCard("GPS POINTS", ride.points.size.toString(), Modifier.weight(1f))
        }
        Text("SPEED PROFILE", color = Ink, fontWeight = FontWeight.Bold, fontSize = 13.sp)
        RideLineChart(stats.segmentSpeedsKmh, Color(0xFF16834A), "km/h")
        Text("ELEVATION PROFILE", color = Ink, fontWeight = FontWeight.Bold, fontSize = 13.sp)
        RideLineChart(stats.elevationsMeters, Color(0xFFE39A27), "m")
        Text("GPS ROUTE", color = Ink, fontWeight = FontWeight.Bold)
        Text(if (ride.points.isEmpty()) "No GPS points were recorded for this ride." else "${ride.points.size} GPS points saved and available for GPX export.", color = Muted, fontSize = 13.sp)
        if (ride.points.size >= 2) {
            Card(Modifier.fillMaxWidth().height(250.dp), shape = RoundedCornerShape(18.dp)) {
                AndroidView(
                    modifier = Modifier.fillMaxSize(),
                    factory = { ctx ->
                        Configuration.getInstance().load(ctx, android.preference.PreferenceManager.getDefaultSharedPreferences(ctx))
                        Configuration.getInstance().userAgentValue = "RideJournal/1.1.0 (" + ctx.packageName + ")"
                        Configuration.getInstance().isMapViewHardwareAccelerated = true
                        Configuration.getInstance().tileFileSystemCacheMaxBytes = 100L * 1024L * 1024L
                        Configuration.getInstance().tileFileSystemCacheTrimBytes = 80L * 1024L * 1024L
                        MapView(ctx).apply {
                            setTileSource(TileSourceFactory.MAPNIK)
                            setUseDataConnection(true)
                            minZoomLevel = 3.0
                            maxZoomLevel = 19.0
                            setMultiTouchControls(true)
                            isTilesScaledToDpi = false
                        }
                    },
                    update = { map ->
                        map.overlays.clear()
                        val route = ride.points.map { GeoPoint(it.lat, it.lon) }
                        map.overlays.add(Polyline(map).apply {
                            setPoints(route)
                            outlinePaint.color = android.graphics.Color.rgb(22, 131, 74)
                            outlinePaint.strokeWidth = 9f
                        })
                        map.overlays.add(Marker(map).apply {
                            position = route.first()
                            title = "Start"
                            setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_BOTTOM)
                        })
                        map.overlays.add(Marker(map).apply {
                            position = route.last()
                            title = "Finish"
                            setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_BOTTOM)
                        })
                        val bounds = org.osmdroid.util.BoundingBox(
                            route.maxOf { it.latitude }, route.maxOf { it.longitude },
                            route.minOf { it.latitude }, route.minOf { it.longitude }
                        )
                        map.post { map.zoomToBoundingBox(bounds, true, 48) }
                        map.invalidate()
                    }
                )
            }
        }
        OutlinedButton(onClick = { gpxLauncher.launch("ride-journal-${ride.startedAt}.gpx") }, modifier = Modifier.fillMaxWidth().height(52.dp)) {
            Text("EXPORT GPX FILE")
        }
        Button(onClick = {
            try {
                val card = createRideShareCard(context, ride)
                val shareUri = FileProvider.getUriForFile(context, context.packageName + ".fileprovider", card)
                val intent = Intent(Intent.ACTION_SEND).apply {
                    type = "image/png"
                    putExtra(Intent.EXTRA_STREAM, shareUri)
                    putExtra(Intent.EXTRA_TEXT, shareText)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                context.startActivity(Intent.createChooser(intent, "Share your ride card"))
            } catch (e: Exception) {
                Toast.makeText(context, "Unable to create share card: " + e.message, Toast.LENGTH_LONG).show()
            }
        }, modifier = Modifier.fillMaxWidth().height(54.dp), colors = ButtonDefaults.buttonColors(containerColor = Green, contentColor = Ink)) {
            Text("SHARE RIDE CARD", fontWeight = FontWeight.Bold)
        }
    }
}


private data class RideStats(
    val movingSeconds: Long, val elapsedSeconds: Long, val averageSpeedKmh: Double, val maxSpeedKmh: Double,
    val elevationGainMeters: Double, val segmentSpeedsKmh: List<Float>, val elevationsMeters: List<Float>
)

private fun calculateRideStats(ride: RideRecord): RideStats {
    var movingSeconds = 0L
    var maxSpeed = 0.0
    val speeds = mutableListOf<Float>()
    val elevations = ride.points.map { it.altitude.toFloat() }.filter { it.isFinite() && it > -500f && it < 9000f }
    var gain = 0.0
    for (i in 1 until ride.points.size) {
        val a = ride.points[i - 1]
        val b = ride.points[i]
        val seconds = (b.time - a.time) / 1000.0
        if (seconds <= 0.0 || seconds > 60.0) continue
        val result = FloatArray(1)
        android.location.Location.distanceBetween(a.lat, a.lon, b.lat, b.lon, result)
        val speed = result[0].toDouble() / seconds * 3.6
        if (speed.isFinite() && speed <= 90.0) {
            speeds.add(speed.toFloat())
            if (speed > maxSpeed) maxSpeed = speed
            if (speed >= 3.0) movingSeconds += seconds.toLong()
        }
        val climb = b.altitude - a.altitude
        if (a.altitude > -100.0 && b.altitude > -100.0 && climb > 1.0 && climb < 30.0) gain += climb
    }
    val average = if (movingSeconds > 0) ride.distanceMeters / 1000.0 / (movingSeconds / 3600.0) else 0.0
    val elapsed = if (ride.points.size >= 2) ((ride.points.last().time - ride.points.first().time) / 1000L).coerceAtLeast(ride.durationSeconds) else ride.durationSeconds
    return RideStats(movingSeconds, elapsed, average, maxSpeed, gain, speeds, elevations)
}

@Composable
private fun RideLineChart(values: List<Float>, lineColor: Color, unit: String) {
    val safe = values.filter { it.isFinite() }
    if (safe.size < 2) {
        Text("Not enough GPS samples to draw this chart yet.", color = Muted, fontSize = 12.sp)
        return
    }
    val low = safe.minOrNull() ?: 0f
    val high = safe.maxOrNull() ?: 1f
    val range = (high - low).coerceAtLeast(1f)
    Card(Modifier.fillMaxWidth().height(150.dp), colors = CardDefaults.cardColors(containerColor = Color.White), shape = RoundedCornerShape(16.dp)) {
        Column(Modifier.fillMaxSize().padding(12.dp), verticalArrangement = Arrangement.SpaceBetween) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(String.format(Locale.US, "%.1f %s", high, unit), color = Ink, fontSize = 10.sp, fontWeight = FontWeight.SemiBold)
                Text(String.format(Locale.US, "%.1f %s", low, unit), color = Muted, fontSize = 10.sp)
            }
            Canvas(Modifier.fillMaxWidth().weight(1f)) {
                val points = safe.mapIndexed { index, value ->
                    androidx.compose.ui.geometry.Offset(
                        2f + (size.width - 4f) * index / (safe.size - 1).toFloat(),
                        size.height - 5f - ((value - low) / range) * (size.height - 10f)
                    )
                }
                for (i in 0 until points.lastIndex) drawLine(lineColor, points[i], points[i + 1], strokeWidth = 4f)
            }
        }
    }
}

@Composable
private fun RideMetricCard(label: String, value: String, modifier: Modifier = Modifier) {
    Card(modifier.height(82.dp), colors = CardDefaults.cardColors(containerColor = Color.White), shape = RoundedCornerShape(15.dp)) {
        Column(Modifier.fillMaxSize().padding(horizontal = 8.dp, vertical = 10.dp), verticalArrangement = Arrangement.Center) {
            Text(label, color = Muted, fontSize = 9.sp, fontWeight = FontWeight.Bold, letterSpacing = .3.sp, maxLines = 1)
            Text(value, color = Ink, fontSize = 16.sp, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false)
        }
    }
}

@Composable
private fun RideScreen(modifier: Modifier, active: Boolean, paused: Boolean, distance: Double, duration: Long, livePoints: List<RidePoint>, gpsAccuracy: Float, speedKmh: Double,
                       onStart: () -> Unit, onPause: () -> Unit, onResume: () -> Unit, onStop: () -> Unit) {
    var autoFollow by remember { mutableStateOf(true) }
    var mapView by remember { mutableStateOf<MapView?>(null) }
    val latestPoint = livePoints.lastOrNull()
    Column(modifier.fillMaxSize().padding(horizontal = 14.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text("LIVE RIDE", color = Ink, fontSize = 21.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = .4.sp)
                Text(if (!active) "Ready when you are" else if (paused) "Tracking paused" else "GPS tracking active", color = Muted, fontSize = 12.sp)
            }
            Surface(shape = RoundedCornerShape(20.dp), color = if (active && !paused) Color(0xFFE5F4E9) else Color(0xFFECEFEB)) {
                Row(Modifier.padding(horizontal = 11.dp, vertical = 7.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Box(Modifier.size(7.dp).background(if (active && !paused) Color(0xFF25834B) else Muted, CircleShape))
                    Text(if (!active) "READY" else if (paused) "PAUSED" else "RECORDING", color = Ink, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
            RideMetricCard("DISTANCE", String.format(Locale.US, "%.2f km", distance / 1000), Modifier.weight(1f))
            RideMetricCard("DURATION", formatDuration(duration), Modifier.weight(1f))
            RideMetricCard("SPEED", String.format(Locale.US, "%.1f km/h", if (active && !paused) speedKmh else 0.0), Modifier.weight(1f))
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
            val gpsLabel = when {
                !active -> "GPS ready"
                gpsAccuracy < 0f -> "Searching GPS…"
                gpsAccuracy <= 10f -> "GPS strong · ±${gpsAccuracy.toInt()} m"
                gpsAccuracy <= 25f -> "GPS fair · ±${gpsAccuracy.toInt()} m"
                else -> "GPS weak · ±${gpsAccuracy.toInt()} m"
            }
            Text(gpsLabel, color = when { gpsAccuracy < 0f -> Muted; gpsAccuracy <= 10f -> Color(0xFF25834B); gpsAccuracy <= 25f -> Color(0xFFB07820); else -> Color(0xFFC34C42) }, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
            Text(if (autoFollow) "AUTO FOLLOW ON" else "MAP MANUAL", color = Muted, fontSize = 9.sp, fontWeight = FontWeight.Bold)
        }
        Box(Modifier.fillMaxWidth().weight(1f).clip(RoundedCornerShape(18.dp)).background(Color.White)) {
            AndroidView(
                factory = { ctx ->
                    Configuration.getInstance().load(ctx, android.preference.PreferenceManager.getDefaultSharedPreferences(ctx))
                        Configuration.getInstance().userAgentValue = "RideJournal/1.1.0 (" + ctx.packageName + ")"
                        Configuration.getInstance().isMapViewHardwareAccelerated = true
                    MapView(ctx).apply {
                        setTileSource(TileSourceFactory.MAPNIK)
                            setUseDataConnection(true)
                            minZoomLevel = 3.0
                            maxZoomLevel = 19.0
                        setMultiTouchControls(true)
                        isTilesScaledToDpi = false
                        controller.setZoom(15.0)
                        controller.setCenter(GeoPoint(-7.7956, 110.3695))
                        setOnTouchListener { _, event ->
                            if (event.action == android.view.MotionEvent.ACTION_MOVE) autoFollow = false
                            false
                        }
                        mapView = this
                    }
                },
                update = { map ->
                    mapView = map
                    map.overlays.clear()
                    val route = livePoints.map { GeoPoint(it.lat, it.lon) }
                    if (route.size >= 2) map.overlays.add(Polyline(map).apply {
                        setPoints(route)
                        outlinePaint.color = android.graphics.Color.rgb(22, 131, 74)
                        outlinePaint.strokeWidth = 9f
                    })
                    if (route.isNotEmpty()) {
                        map.overlays.add(Marker(map).apply {
                            position = route.last()
                            title = "Current position"
                            setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
                        })
                        if (autoFollow) map.controller.animateTo(route.last())
                    }
                    map.invalidate()
                },
                modifier = Modifier.fillMaxSize()
            )
            Surface(Modifier.align(Alignment.TopStart).padding(10.dp), shape = RoundedCornerShape(12.dp), color = Color.White.copy(alpha = .94f)) {
                Text("${livePoints.size} GPS points", Modifier.padding(horizontal = 10.dp, vertical = 6.dp), color = Ink, fontSize = 10.sp, fontWeight = FontWeight.SemiBold)
            }
            FilledTonalIconButton(onClick = {
                autoFollow = true
                latestPoint?.let { mapView?.controller?.animateTo(GeoPoint(it.lat, it.lon)) }
            }, modifier = Modifier.align(Alignment.TopEnd).padding(10.dp).size(42.dp)) {
                Icon(Icons.Default.MyLocation, contentDescription = "Recenter map")
            }
            Text("© OpenStreetMap", color = Ink, fontSize = 9.sp, modifier = Modifier.align(Alignment.BottomEnd).padding(9.dp).background(Color.White.copy(alpha = .85f), RoundedCornerShape(6.dp)).padding(horizontal = 6.dp, vertical = 3.dp))
        }
        if (!active) {
            Button(onClick = onStart, modifier = Modifier.fillMaxWidth().height(56.dp), colors = ButtonDefaults.buttonColors(containerColor = Green, contentColor = Ink), shape = RoundedCornerShape(16.dp)) { Text("START RECORDING", fontWeight = FontWeight.Bold) }
        } else {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedButton(onClick = if (paused) onResume else onPause, modifier = Modifier.weight(1f).height(56.dp), shape = RoundedCornerShape(16.dp)) { Text(if (paused) "RESUME" else "PAUSE", fontWeight = FontWeight.Bold) }
                Button(onClick = onStop, modifier = Modifier.weight(1f).height(56.dp), colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFE85D5D)), shape = RoundedCornerShape(16.dp)) { Text("FINISH RIDE", color = Color.White, fontWeight = FontWeight.Bold) }
            }
        }
    }
}
private fun activeRidePoints(context: Context, revision: Int): List<RidePoint> {
    val raw = context.getSharedPreferences(RideTrackingService.PREFS, Context.MODE_PRIVATE)
        .getString(RideTrackingService.KEY_ACTIVE_RIDE, null) ?: return emptyList()
    return try {
        val points = org.json.JSONObject(raw).optJSONArray("points") ?: return emptyList()
        (0 until points.length()).mapNotNull { index ->
            val p = points.optJSONObject(index) ?: return@mapNotNull null
            RidePoint(p.optDouble("lat"), p.optDouble("lon"), p.optLong("time"), p.optDouble("altitude"))
        }
    } catch (_: Exception) { emptyList() }
}
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MapScreen(modifier: Modifier, history: List<RideRecord>, active: Boolean, refresh: () -> Unit) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val routes = remember(history) { history.filter { it.points.size >= 2 } }
    val prefs = remember { context.getSharedPreferences("ride_route_library", Context.MODE_PRIVATE) }
    var favoriteIds by remember { mutableStateOf(prefs.getStringSet("favorite_route_ids", emptySet())?.toSet() ?: emptySet()) }
    var plannedId by remember { mutableStateOf(prefs.getLong("planned_route_id", -1L).takeIf { it > 0L }) }
    var selectedId by remember(routes, plannedId) {
        mutableStateOf(routes.firstOrNull { it.id == plannedId }?.id ?: routes.firstOrNull()?.id)
    }
    val ride = routes.firstOrNull { it.id == selectedId } ?: routes.firstOrNull()
    val favorites = routes.filter { favoriteIds.contains(it.id.toString()) }
    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) try {
            val imported = context.contentResolver.openInputStream(uri)?.use { GpxImporter.import(context, it) } ?: false
            Toast.makeText(context, if (imported) "GPX route imported into your route library." else "The GPX file does not contain enough route points.", Toast.LENGTH_LONG).show()
            if (imported) refresh()
        } catch (e: Exception) {
            Toast.makeText(context, "Unable to read GPX: " + e.message, Toast.LENGTH_LONG).show()
        }
    }
    val gpxLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/gpx+xml")) { uri ->
        if (uri != null && ride != null) {
            try {
                val track = ride.points.joinToString("\n") { p ->
                    "<trkpt lat=\"${p.lat}\" lon=\"${p.lon}\"><ele>${p.altitude}</ele><time>${java.time.Instant.ofEpochMilli(p.time)}</time></trkpt>"
                }
                val gpx = "<?xml version=\"1.0\" encoding=\"UTF-8\"?><gpx version=\"1.1\" creator=\"Ride Journal\" xmlns=\"http://www.topografix.com/GPX/1/1\"><trk><name>${ride.title.ifBlank { "Ride Journal route" }}</name><trkseg>$track</trkseg></trk></gpx>"
                context.contentResolver.openOutputStream(uri)?.use { it.write(gpx.toByteArray()) }
                Toast.makeText(context, "GPX route exported.", Toast.LENGTH_SHORT).show()
            } catch (e: Exception) { Toast.makeText(context, "GPX export failed: " + e.message, Toast.LENGTH_LONG).show() }
        }
    }
    val routePoints = remember(ride) { ride?.points?.map { GeoPoint(it.lat, it.lon) } ?: emptyList() }
    Column(modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text("ROUTE LIBRARY", color = Ink, fontSize = 22.sp, fontWeight = FontWeight.Bold)
            TextButton(onClick = { importLauncher.launch(arrayOf("application/gpx+xml", "application/gpx", "application/octet-stream", "text/xml")) }) { Text("IMPORT GPX") }
        }
        Text("Choose a previous ride, keep it as a favorite, or set it as your next ride plan.", color = Muted, fontSize = 12.sp)
        if (routes.isNotEmpty()) {
            Text("AVAILABLE ROUTES", color = Ink, fontSize = 11.sp, fontWeight = FontWeight.Bold)
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                routes.forEach { item ->
                    FilterChip(
                        selected = selectedId == item.id,
                        onClick = { selectedId = item.id },
                        label = { Text(item.title.ifBlank { dateLabel(item.startedAt).substringBefore(" •") }, maxLines = 1) }
                    )
                }
            }
        }
        if (favorites.isNotEmpty()) {
            Text("FAVORITE ROUTES", color = Ink, fontSize = 11.sp, fontWeight = FontWeight.Bold)
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                favorites.forEach { item ->
                    AssistChip(onClick = { selectedId = item.id }, label = { Text(item.title.ifBlank { dateLabel(item.startedAt).substringBefore(" •") }) })
                }
            }
        }
        if (active) Text("GPS is recording. The route shown below is a saved route preview.", color = Color(0xFF36854A), fontSize = 12.sp)
        AndroidView(
            factory = { ctx ->
                Configuration.getInstance().load(ctx, android.preference.PreferenceManager.getDefaultSharedPreferences(ctx))
                        Configuration.getInstance().userAgentValue = "RideJournal/1.0.8 (" + ctx.packageName + ")"
                        Configuration.getInstance().isMapViewHardwareAccelerated = true
                MapView(ctx).apply {
                    setTileSource(TileSourceFactory.MAPNIK)
                            setUseDataConnection(true)
                            minZoomLevel = 3.0
                            maxZoomLevel = 19.0
                    setMultiTouchControls(true)
                    controller.setZoom(13.0)
                    controller.setCenter(GeoPoint(-7.7956, 110.3695))
                    isTilesScaledToDpi = false
                }
            },
            update = { map ->
                map.overlays.clear()
                if (routePoints.size >= 2) {
                    map.overlays.add(Polyline(map).apply {
                        setPoints(routePoints)
                        outlinePaint.color = android.graphics.Color.rgb(22, 131, 74)
                        outlinePaint.strokeWidth = 10f
                    })
                    map.overlays.add(Marker(map).apply { position = routePoints.first(); title = "Start"; setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_BOTTOM) })
                    map.overlays.add(Marker(map).apply { position = routePoints.last(); title = "Finish"; setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_BOTTOM) })
                    val bounds = org.osmdroid.util.BoundingBox(routePoints.maxOf { it.latitude }, routePoints.maxOf { it.longitude }, routePoints.minOf { it.latitude }, routePoints.minOf { it.longitude })
                    map.post { map.zoomToBoundingBox(bounds, true, 42) }
                } else {
                    map.controller.setCenter(GeoPoint(-7.7956, 110.3695))
                    map.controller.setZoom(13.0)
                }
                map.invalidate()
            },
            modifier = Modifier.fillMaxWidth().weight(1f).background(Color.White, RoundedCornerShape(16.dp))
        )
        if (ride != null) {
            Text(ride.title.ifBlank { dateLabel(ride.startedAt) }, color = Ink, fontWeight = FontWeight.Bold)
            Text(String.format(Locale.US, "%.2f km • %d GPS points", ride.distanceMeters / 1000, ride.points.size), color = Muted, fontSize = 12.sp)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = {
                        val key = ride.id.toString()
                        favoriteIds = if (favoriteIds.contains(key)) favoriteIds - key else favoriteIds + key
                        prefs.edit().putStringSet("favorite_route_ids", favoriteIds).apply()
                    },
                    modifier = Modifier.weight(1f)
                ) { Text(if (favoriteIds.contains(ride.id.toString())) "★ FAVORITED" else "☆ FAVORITE") }
                Button(
                    onClick = {
                        plannedId = ride.id
                        prefs.edit().putLong("planned_route_id", ride.id).apply()
                        Toast.makeText(context, "Route saved as your next ride plan.", Toast.LENGTH_SHORT).show()
                    },
                    modifier = Modifier.weight(1f),
                    colors = ButtonDefaults.buttonColors(containerColor = Green, contentColor = Ink)
                ) { Text(if (plannedId == ride.id) "✓ PLANNED" else "USE THIS ROUTE") }
            }
            OutlinedButton(onClick = { gpxLauncher.launch("ride-journal-${ride.startedAt}.gpx") }, modifier = Modifier.fillMaxWidth()) { Text("EXPORT GPX ROUTE") }
        } else {
            Text("No saved GPS routes yet. Record a ride or import a GPX file to build your route library.", color = Muted, fontSize = 13.sp)
        }
        Text("Route previews use recorded GPS points. A planned route is a saved reference; turn-by-turn navigation is not provided.", color = Muted, fontSize = 10.sp)
    }
}

@Composable
private fun CalendarScreen(modifier: Modifier, history: List<RideRecord>, onRideClick: (RideRecord) -> Unit) {
    var monthOffset by remember { mutableIntStateOf(0) }
    val month = remember(monthOffset) { Calendar.getInstance().apply { set(Calendar.DAY_OF_MONTH, 1); add(Calendar.MONTH, monthOffset) } }
    val year = month.get(Calendar.YEAR)
    val monthIndex = month.get(Calendar.MONTH)
    val firstDay = month.get(Calendar.DAY_OF_WEEK)
    val daysInMonth = month.getActualMaximum(Calendar.DAY_OF_MONTH)
    val monthTitle = SimpleDateFormat("MMMM yyyy", Locale.US).format(month.time)
    val ridesByDay = remember(history) { history.groupBy { ride ->
        Calendar.getInstance().apply { timeInMillis = ride.startedAt }.let { "${it.get(Calendar.YEAR)}-${it.get(Calendar.MONTH)}-${it.get(Calendar.DAY_OF_MONTH)}" }
    } }
    val monthRides = history.filter { ride -> Calendar.getInstance().apply { timeInMillis = ride.startedAt }.let { it.get(Calendar.YEAR) == year && it.get(Calendar.MONTH) == monthIndex } }
    Column(modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(18.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Text("CYCLING CALENDAR", color = Ink, fontSize = 22.sp, fontWeight = FontWeight.Bold)
        Text("Your rides, remembered day by day.", color = Muted, fontSize = 13.sp)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { monthOffset-- }) { Text("‹", fontSize = 28.sp, color = Ink) }
            Text(monthTitle, color = Ink, fontSize = 18.sp, fontWeight = FontWeight.Bold)
            IconButton(onClick = { monthOffset++ }) { Text("›", fontSize = 28.sp, color = Ink) }
        }
        Card(colors = CardDefaults.cardColors(containerColor = Color.White), modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(Modifier.fillMaxWidth()) { listOf("Sun","Mon","Tue","Wed","Thu","Fri","Sat").forEach { Text(it, modifier = Modifier.weight(1f), textAlign = androidx.compose.ui.text.style.TextAlign.Center, color = Muted, fontSize = 11.sp, fontWeight = FontWeight.Bold) } }
                val cells = (List(firstDay - 1) { 0 } + (1..daysInMonth).toList())
                cells.chunked(7).forEach { week ->
                    Row(Modifier.fillMaxWidth()) {
                        week.forEach { day ->
                            val key = "${year}-${monthIndex}-${day}"
                            val count = if (day == 0) 0 else ridesByDay[key]?.size ?: 0
                            Box(Modifier.weight(1f).aspectRatio(1f).padding(2.dp).background(if (count > 0) Green else Color.Transparent, RoundedCornerShape(9.dp)), contentAlignment = Alignment.Center) {
                                if (day > 0) Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    Text(day.toString(), color = Ink, fontSize = 12.sp, fontWeight = if (count > 0) FontWeight.Bold else FontWeight.Normal)
                                    if (count > 0) Box(Modifier.size(5.dp).background(Ink, CircleShape))
                                }
                            }
                        }
                        repeat(7-week.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(Modifier.weight(1f)) { MetricCard("RIDES THIS MONTH", monthRides.size.toString()) }
            Box(Modifier.weight(1f)) { MetricCard("DISTANCE", String.format(Locale.US, "%.1f km", monthRides.sumOf { it.distanceMeters } / 1000)) }
        }
        Text("RIDES THIS MONTH", color = Ink, fontWeight = FontWeight.Bold)
        if (monthRides.isEmpty()) Text("No rides recorded in this month yet. Your cycling days will appear here.", color = Muted, fontSize = 13.sp)
        else monthRides.forEach { ride -> RideRow(ride) { onRideClick(ride) } }
    }
}


@Composable
private fun AchievementsScreen(modifier: Modifier, history: List<RideRecord>) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val prefs = remember { context.getSharedPreferences("ride_achievements", Context.MODE_PRIVATE) }
    var weekly by remember { mutableStateOf(prefs.getFloat("weekly_goal", 50f).toString()) }
    var monthly by remember { mutableStateOf(prefs.getFloat("monthly_goal", 200f).toString()) }
    val now = Calendar.getInstance()
    val weekStart = (now.clone() as Calendar).apply { firstDayOfWeek = Calendar.MONDAY; set(Calendar.DAY_OF_WEEK, Calendar.MONDAY); set(Calendar.HOUR_OF_DAY,0); set(Calendar.MINUTE,0); set(Calendar.SECOND,0); set(Calendar.MILLISECOND,0) }.timeInMillis
    val monthStart = (now.clone() as Calendar).apply { set(Calendar.DAY_OF_MONTH,1); set(Calendar.HOUR_OF_DAY,0); set(Calendar.MINUTE,0); set(Calendar.SECOND,0); set(Calendar.MILLISECOND,0) }.timeInMillis
    val weekKm = history.filter { it.startedAt >= weekStart }.sumOf { it.distanceMeters } / 1000.0
    val monthKm = history.filter { it.startedAt >= monthStart }.sumOf { it.distanceMeters } / 1000.0
    val wGoal = weekly.toDoubleOrNull()?.coerceAtLeast(1.0) ?: 50.0
    val mGoal = monthly.toDoubleOrNull()?.coerceAtLeast(1.0) ?: 200.0
    val totalKm = history.sumOf { it.distanceMeters } / 1000.0
    val longest = history.maxByOrNull { it.distanceMeters }
    val fastest = history.maxByOrNull { it.averageSpeedKmh }
    val days = history.map { r -> Calendar.getInstance().apply { timeInMillis = r.startedAt }.let { String.format(Locale.US,"%04d-%02d-%02d",it.get(Calendar.YEAR),it.get(Calendar.MONTH)+1,it.get(Calendar.DAY_OF_MONTH)) } }.toSet()
    Column(modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(18.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Text("CYCLING ACHIEVEMENTS", color=Ink, fontSize=22.sp, fontWeight=FontWeight.ExtraBold)
        Card(Modifier.fillMaxWidth(), colors=CardDefaults.cardColors(containerColor=Color.White)) {
            Column(Modifier.padding(16.dp), verticalArrangement=Arrangement.spacedBy(9.dp)) {
                Text("DISTANCE GOALS", color=Ink, fontWeight=FontWeight.Bold)
                OutlinedTextField(weekly,{weekly=it.filter { x -> x.isDigit() || x=='.' }},Modifier.fillMaxWidth(),label={Text("Weekly target (km)")},singleLine=true)
                OutlinedTextField(monthly,{monthly=it.filter { x -> x.isDigit() || x=='.' }},Modifier.fillMaxWidth(),label={Text("Monthly target (km)")},singleLine=true)
                Button(onClick={prefs.edit().putFloat("weekly_goal",wGoal.toFloat()).putFloat("monthly_goal",mGoal.toFloat()).apply();Toast.makeText(context,"Goals saved",Toast.LENGTH_SHORT).show()},Modifier.fillMaxWidth()){Text("SAVE GOALS")}
                Text(String.format(Locale.US,"This week %.1f / %.0f km",weekKm,wGoal),color=Ink,fontSize=12.sp)
                LinearProgressIndicator(progress={(weekKm/wGoal).toFloat().coerceIn(0f,1f)},Modifier.fillMaxWidth())
                Text(String.format(Locale.US,"This month %.1f / %.0f km",monthKm,mGoal),color=Ink,fontSize=12.sp)
                LinearProgressIndicator(progress={(monthKm/mGoal).toFloat().coerceIn(0f,1f)},Modifier.fillMaxWidth())
            }
        }
        Card(Modifier.fillMaxWidth(),colors=CardDefaults.cardColors(containerColor=Color.White)){Column(Modifier.padding(16.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){
            Text("ACHIEVEMENT BADGES",color=Ink,fontWeight=FontWeight.Bold)
            val badges=listOf(Triple("FIRST RIDE","Complete one ride",history.isNotEmpty()),Triple("10 KM CLUB","Reach 10 km total",totalKm>=10),Triple("50 KM CLUB","Reach 50 km total",totalKm>=50),Triple("CENTURY RIDER","Reach 100 km total",totalKm>=100),Triple("LONG DISTANCE","One ride of 25 km",(longest?.distanceMeters?:0.0)>=25000),Triple("GOAL CRUSHER","Reach monthly goal",monthKm>=mGoal),Triple("WEEKLY HERO","Reach weekly goal",weekKm>=wGoal))
            badges.forEach { b -> Row(Modifier.fillMaxWidth().background(if(b.third) Color(0xFFE8F4E9) else Color(0xFFF2F3F0),RoundedCornerShape(12.dp)).padding(10.dp),verticalAlignment=Alignment.CenterVertically){Icon(Icons.Default.Star,null,tint=if(b.third) Color(0xFFB67A16) else Muted);Column(Modifier.weight(1f).padding(start=10.dp)){Text(b.first,color=Ink,fontWeight=FontWeight.Bold,fontSize=12.sp);Text(b.second,color=Muted,fontSize=10.sp)};Text(if(b.third)"UNLOCKED" else "LOCKED",color=if(b.third) Green else Muted,fontSize=9.sp,fontWeight=FontWeight.Bold)} }
        }}
        Card(Modifier.fillMaxWidth(),colors=CardDefaults.cardColors(containerColor=Color.White)){Column(Modifier.padding(16.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){
            Text("CONSISTENCY CALENDAR",color=Ink,fontWeight=FontWeight.Bold)
            Text("Green days indicate a recorded ride.",color=Muted,fontSize=11.sp)
            val yr=now.get(Calendar.YEAR); val mo=now.get(Calendar.MONTH); val first=Calendar.getInstance().apply{set(yr,mo,1)}
            val offset=(first.get(Calendar.DAY_OF_WEEK)-Calendar.MONDAY+7)%7
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceAround){listOf("M","T","W","T","F","S","S").forEach{Text(it,color=Muted,fontSize=10.sp)}}
            val cells=(0 until offset).map{0}+(1..first.getActualMaximum(Calendar.DAY_OF_MONTH)).toList()
            cells.chunked(7).forEach{row->Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceAround){row.forEach{day->val key=if(day==0) "" else String.format(Locale.US,"%04d-%02d-%02d",yr,mo+1,day);val ridden=key in days;Box(Modifier.size(32.dp).background(if(ridden) Color(0xFFBFE5C6) else Color(0xFFF2F3F0),CircleShape),contentAlignment=Alignment.Center){if(day>0)Text(day.toString(),color=if(ridden) Ink else Muted,fontSize=10.sp)}}}}
        }}
        Card(Modifier.fillMaxWidth(),colors=CardDefaults.cardColors(containerColor=Color.White)){Column(Modifier.padding(16.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){
            Text("PERSONAL RECORDS",color=Ink,fontWeight=FontWeight.Bold)
            MetricCard("LONGEST RIDE",if(longest==null)"—" else String.format(Locale.US,"%.2f km",longest.distanceMeters/1000))
            MetricCard("FASTEST RIDE AVG.",if(fastest==null)"—" else String.format(Locale.US,"%.1f km/h",fastest.averageSpeedKmh))
            MetricCard("TOTAL DISTANCE",String.format(Locale.US,"%.1f km",totalKm))
            MetricCard("TOTAL RIDES",history.size.toString())
        }}
    }
}

@Composable
private fun JournalScreen(modifier: Modifier, history: List<RideRecord>, refresh: () -> Unit) {
    val context = androidx.compose.ui.platform.LocalContext.current
    var selected by remember { mutableStateOf<RideRecord?>(null) }
    var note by remember(selected) { mutableStateOf(selected?.note ?: "") }
    var title by remember(selected) { mutableStateOf(selected?.title ?: "") }
    var place by remember(selected) { mutableStateOf(selected?.place ?: "") }
    var tagsText by remember(selected) { mutableStateOf(selected?.tags?.joinToString(", ") ?: "") }
    var weather by remember(selected) { mutableStateOf(selected?.weather ?: "") }
    var roadCondition by remember(selected) { mutableStateOf(selected?.roadCondition ?: "") }
    var photos by remember(selected) { mutableStateOf(selected?.photoPaths ?: emptyList()) }
    var cameraOutputPath by remember { mutableStateOf<String?>(null) }
    var previewPhoto by remember { mutableStateOf<String?>(null) }
    var showDeleteRideConfirm by remember { mutableStateOf(false) }
    val cameraLauncher = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { success ->
        val path = cameraOutputPath
        if (success && path != null) photos = (photos + path).distinct()
        else if (path != null) File(path).delete()
        cameraOutputPath = null
    }
    fun capturePhoto() {
        try {
            val dir = File(context.filesDir, "ride_photos").apply { mkdirs() }
            val photo = File(dir, "ride_camera_" + System.currentTimeMillis() + ".jpg")
            cameraOutputPath = photo.absolutePath
            val uri = FileProvider.getUriForFile(context, context.packageName + ".fileprovider", photo)
            cameraLauncher.launch(uri)
        } catch (e: Exception) {
            Toast.makeText(context, "Unable to open camera: " + e.message, Toast.LENGTH_LONG).show()
        }
    }
    val photoPicker = rememberLauncherForActivityResult(ActivityResultContracts.GetMultipleContents()) { uris ->
        val copied = uris.mapNotNull { uri ->
            try {
                val dir = File(context.filesDir, "ride_photos").apply { mkdirs() }
                val target = File(dir, "ride_" + (selected?.id ?: System.currentTimeMillis()) + "_" + System.nanoTime() + ".jpg")
                context.contentResolver.openInputStream(uri)?.use { input -> target.outputStream().use { input.copyTo(it) } }
                target.absolutePath
            } catch (_: Exception) { null }
        }
        photos = (photos + copied).distinct()
    }
    Column(modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (selected == null) {
            Text("MEMORIES", color = Ink, fontSize = 23.sp, fontWeight = FontWeight.Bold)
            Text("A gallery of the roads, places, and moments you have collected.", color = Muted, fontSize = 13.sp)
            val photoCount = history.sumOf { it.photoPaths.size }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Card(Modifier.weight(1f), colors = CardDefaults.cardColors(containerColor = Color.White)) {
                    Column(Modifier.padding(12.dp)) {
                        Text(history.size.toString(), color = Ink, fontSize = 21.sp, fontWeight = FontWeight.Bold)
                        Text("RIDES", color = Muted, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                    }
                }
                Card(Modifier.weight(1f), colors = CardDefaults.cardColors(containerColor = Color.White)) {
                    Column(Modifier.padding(12.dp)) {
                        Text(photoCount.toString(), color = Ink, fontSize = 21.sp, fontWeight = FontWeight.Bold)
                        Text("PHOTOS", color = Muted, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
            if (history.isEmpty()) {
                Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = Color.White)) {
                    Column(Modifier.padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("📷", fontSize = 34.sp)
                        Text("Your memories start here", color = Ink, fontWeight = FontWeight.Bold)
                        Text("Complete a ride, then add photos and a story to build your personal cycling gallery.", color = Muted, fontSize = 13.sp)
                    }
                }
            } else {
                history.chunked(2).forEach { pair ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.Top) {
                        pair.forEach { ride ->
                            Card(Modifier.weight(1f).clickable { selected = ride }, colors = CardDefaults.cardColors(containerColor = Color.White), shape = RoundedCornerShape(16.dp)) {
                                Column {
                                    if (ride.photoPaths.isNotEmpty()) {
                                        AndroidView(factory = { ctx -> ImageView(ctx).apply { scaleType = ImageView.ScaleType.CENTER_CROP } },
                                            update = { view -> view.setImageURI(android.net.Uri.fromFile(File(ride.photoPaths.first()))) },
                                            modifier = Modifier.fillMaxWidth().height(142.dp).clip(RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp)))
                                    } else {
                                        Box(Modifier.fillMaxWidth().height(142.dp).background(Color(0xFFE7EEE7)), contentAlignment = Alignment.Center) {
                                            Text("🚲", fontSize = 38.sp)
                                        }
                                    }
                                    Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                        Text(if (ride.title.isBlank()) "Untitled ride" else ride.title, color = Ink, fontWeight = FontWeight.Bold, maxLines = 2, fontSize = 13.sp)
                                        Text(dateLabel(ride.startedAt), color = Muted, fontSize = 10.sp, maxLines = 1)
                                        if (ride.place.isNotBlank()) Text(ride.place, color = Muted, fontSize = 11.sp, maxLines = 1)
                                        Text(String.format(Locale.US, "%.1f km • %d photos", ride.distanceMeters / 1000, ride.photoPaths.size), color = Ink, fontSize = 10.sp, fontWeight = FontWeight.SemiBold)
                                    }
                                }
                            }
                        }
                        if (pair.size == 1) Spacer(Modifier.weight(1f))
                    }
                }
            }
        } else {
            TextButton(onClick = { selected = null }) { Text("← Back to memories") }
            if (selected!!.points.size >= 2) {
                Text("RIDE ROUTE", color = Ink, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                Card(Modifier.fillMaxWidth().height(190.dp), shape = RoundedCornerShape(16.dp)) {
                    AndroidView(modifier = Modifier.fillMaxSize(), factory = { ctx ->
                        Configuration.getInstance().load(ctx, android.preference.PreferenceManager.getDefaultSharedPreferences(ctx))
                        Configuration.getInstance().userAgentValue = "RideJournal/1.0.8 (" + ctx.packageName + ")"
                        Configuration.getInstance().isMapViewHardwareAccelerated = true
                        MapView(ctx).apply { setTileSource(TileSourceFactory.MAPNIK)
                            setUseDataConnection(true)
                            minZoomLevel = 3.0
                            maxZoomLevel = 19.0; setMultiTouchControls(true); isTilesScaledToDpi = false }
                    }, update = { map ->
                        map.overlays.clear()
                        val route = selected!!.points.map { GeoPoint(it.lat, it.lon) }
                        map.overlays.add(Polyline(map).apply { setPoints(route); outlinePaint.color = android.graphics.Color.rgb(22, 131, 74); outlinePaint.strokeWidth = 8f })
                        val bounds = org.osmdroid.util.BoundingBox(route.maxOf { it.latitude }, route.maxOf { it.longitude }, route.minOf { it.latitude }, route.minOf { it.longitude })
                        map.post { map.zoomToBoundingBox(bounds, true, 36) }
                        map.invalidate()
                    })
                }
            }
            Text("RIDE STORY", fontWeight = FontWeight.Bold, color = Ink, fontSize = 20.sp)
            Text(dateLabel(selected!!.startedAt), fontWeight = FontWeight.Bold, color = Muted)
            OutlinedTextField(value = title, onValueChange = { title = it }, modifier = Modifier.fillMaxWidth(), label = { Text("Ride title") }, placeholder = { Text("e.g. Morning ride to Breksi Cliff") })
            OutlinedTextField(value = place, onValueChange = { place = it }, modifier = Modifier.fillMaxWidth(), label = { Text("Location / destination") }, placeholder = { Text("e.g. Sleman, Yogyakarta") })
            OutlinedTextField(value = tagsText, onValueChange = { tagsText = it }, modifier = Modifier.fillMaxWidth(), label = { Text("Tags (comma-separated)") }, placeholder = { Text("solo, group, touring") })
            OutlinedTextField(value = weather, onValueChange = { weather = it }, modifier = Modifier.fillMaxWidth(), label = { Text("Weather") }, placeholder = { Text("Sunny, cloudy, light rain") })
            OutlinedTextField(value = roadCondition, onValueChange = { roadCondition = it }, modifier = Modifier.fillMaxWidth(), label = { Text("Road condition") }, placeholder = { Text("Dry asphalt, wet road, gravel") })
            OutlinedTextField(value = note, onValueChange = { note = it }, modifier = Modifier.fillMaxWidth().heightIn(min = 130.dp),
                label = { Text("Your ride story") }, placeholder = { Text("Describe the route, scenery, riding companions, or memorable moments…") })
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text("RIDE PHOTOS (${photos.size})", fontWeight = FontWeight.Bold, color = Ink, fontSize = 12.sp)
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) { TextButton(onClick = { photoPicker.launch("image/*") }) { Text("GALLERY") }; TextButton(onClick = { capturePhoto() }) { Text("CAMERA") } }
            }
            if (photos.isEmpty()) {
                Box(Modifier.fillMaxWidth().height(100.dp).background(Color.White, RoundedCornerShape(12.dp)), contentAlignment = Alignment.Center) {
                    Text("No photos yet. Choose photos from your gallery or camera.", color = Muted, fontSize = 12.sp)
                }
            } else {
                Row(
                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    photos.forEachIndexed { index, path ->
                        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Box {
                                AndroidView(
                                    factory = { ctx -> ImageView(ctx).apply { scaleType = ImageView.ScaleType.CENTER_CROP } },
                                    update = { view -> view.setImageURI(android.net.Uri.fromFile(File(path))) },
                                    modifier = Modifier.size(116.dp).clip(RoundedCornerShape(12.dp)).clickable { previewPhoto = path }
                                )
                                Surface(
                                    modifier = Modifier.align(Alignment.TopEnd).padding(4.dp).size(26.dp).clickable {
                                        photos = photos.filterIndexed { i, _ -> i != index }
                                    },
                                    shape = CircleShape,
                                    color = Color.Black.copy(alpha = 0.68f)
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Text("×", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                                    }
                                }
                            }
                            Text("Photo ${index + 1}", color = Muted, fontSize = 11.sp)
                        }
                    }
                }
                Text("Tap a photo to view it full screen. Tap × to remove it.", color = Muted, fontSize = 11.sp)
            }
            OutlinedButton(onClick = {
                val shareText = buildString {
                    append("RIDE JOURNAL")
                    append("\n").append(dateLabel(selected!!.startedAt))
                    if (title.isNotBlank()) append("\n\n").append(title)
                    if (place.isNotBlank()) append("\n📍 ").append(place)
                    if (weather.isNotBlank()) append("\nWeather: ").append(weather)
                    if (roadCondition.isNotBlank()) append("\nRoad: ").append(roadCondition)
                    val cleanTags = tagsText.split(",").map { it.trim() }.filter { it.isNotBlank() }
                    if (cleanTags.isNotEmpty()) append("\n\nTags: ").append(cleanTags.joinToString(" • "))
                    if (note.isNotBlank()) append("\n\n").append(note)
                    append("\n\nEvery Ride Has a Story. — Ride Journal")
                }
                try {
                    val photoUris = photos.mapIndexedNotNull { index, path ->
                        runCatching {
                            val source = File(path)
                            if (!source.exists() || !source.isFile) return@runCatching null
                            val shareDir = File(context.cacheDir, "ride_share").apply { mkdirs() }
                            val extension = source.extension.ifBlank { "jpg" }
                            val copy = File(shareDir, "journal-photo-$index.$extension")
                            source.copyTo(copy, overwrite = true)
                            FileProvider.getUriForFile(context, context.packageName + ".fileprovider", copy)
                        }.getOrNull()
                    }
                    val shareIntent = if (photoUris.isNotEmpty()) {
                        Intent(Intent.ACTION_SEND_MULTIPLE).apply {
                            type = "image/*"
                            putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(photoUris))
                            putExtra(Intent.EXTRA_TEXT, shareText)
                            putExtra(Intent.EXTRA_SUBJECT, if (title.isBlank()) "My Ride Journal" else title)
                            photoUris.forEach { uri ->
                                clipData = if (clipData == null) android.content.ClipData.newUri(context.contentResolver, "Journal photo", uri)
                                else clipData!!.apply { addItem(android.content.ClipData.Item(uri)) }
                            }
                            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        }
                    } else {
                        Intent(Intent.ACTION_SEND).apply {
                            type = "text/plain"
                            putExtra(Intent.EXTRA_SUBJECT, if (title.isBlank()) "My Ride Journal" else title)
                            putExtra(Intent.EXTRA_TEXT, shareText)
                        }
                    }
                    context.startActivity(Intent.createChooser(shareIntent, "Share your journal"))
                } catch (e: Exception) {
                    Toast.makeText(context, "Unable to share journal: " + e.message, Toast.LENGTH_LONG).show()
                }
            }, modifier = Modifier.fillMaxWidth().height(48.dp)) { Text("SHARE JOURNAL") }
            Button(onClick = {
                RideStore.updateJournal(context, selected!!.id, title, place, note, tagsText.split(","), photos, weather, roadCondition)
                refresh()
                selected = null
            }, modifier = Modifier.fillMaxWidth().height(50.dp)) { Text("SAVE JOURNAL") }
            OutlinedButton(
                onClick = { showDeleteRideConfirm = true },
                modifier = Modifier.fillMaxWidth().height(48.dp),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = Color(0xFFB3261E))
            ) { Text("DELETE RIDE & JOURNAL") }
            if (showDeleteRideConfirm) {
                AlertDialog(
                    onDismissRequest = { showDeleteRideConfirm = false },
                    title = { Text("Delete this ride?") },
                    text = { Text("This permanently removes the ride record, its journal details, and its route from Ride Journal. Photos stored for this ride will also be deleted.") },
                    confirmButton = {
                        TextButton(onClick = {
                            val rideToDelete = selected
                            if (rideToDelete != null) {
                                RideStore.delete(context, rideToDelete.id)
                                rideToDelete.photoPaths.forEach { path -> runCatching { File(path).delete() } }
                                refresh()
                            }
                            showDeleteRideConfirm = false
                            selected = null
                            Toast.makeText(context, "Ride and journal deleted.", Toast.LENGTH_SHORT).show()
                        }) { Text("DELETE", color = Color(0xFFB3261E)) }
                    },
                    dismissButton = {
                        TextButton(onClick = { showDeleteRideConfirm = false }) { Text("CANCEL") }
                    }
                )
            }
        }
    }
    previewPhoto?.let { path ->
        Dialog(onDismissRequest = { previewPhoto = null }) {
            Box(
                Modifier.fillMaxWidth().fillMaxHeight(0.82f)
                    .background(Color.Black, RoundedCornerShape(16.dp))
                    .clickable { previewPhoto = null },
                contentAlignment = Alignment.Center
            ) {
                AndroidView(
                    factory = { ctx -> ImageView(ctx).apply { scaleType = ImageView.ScaleType.FIT_CENTER } },
                    update = { view -> view.setImageURI(android.net.Uri.fromFile(File(path))) },
                    modifier = Modifier.fillMaxWidth().fillMaxHeight()
                )
                Text(
                    "TAP ANYWHERE TO CLOSE",
                    color = Color.White.copy(alpha = 0.75f),
                    fontSize = 10.sp,
                    modifier = Modifier.align(Alignment.BottomCenter).padding(12.dp)
                )
            }
        }
    }
}

@Composable
private fun ProfileScreen(modifier: Modifier, history: List<RideRecord>, onBackup: () -> Unit, onRestore: () -> Unit, onImportGpx: () -> Unit) {
    val now = System.currentTimeMillis()
    val monthStart = Calendar.getInstance().apply { timeInMillis = now; set(Calendar.DAY_OF_MONTH, 1); set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0) }.timeInMillis
    val weekStart = Calendar.getInstance().apply {
        timeInMillis = now
        set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
        val day = get(Calendar.DAY_OF_WEEK)
        add(Calendar.DAY_OF_YEAR, -((day + 5) % 7))
    }.timeInMillis
    val totalKm = history.sumOf { it.distanceMeters } / 1000
    val totalSeconds = history.sumOf { it.durationSeconds }
    val weekRides = history.filter { it.startedAt >= weekStart }
    val monthRides = history.filter { it.startedAt >= monthStart }
    val longest = history.maxByOrNull { it.distanceMeters }
    val fastest = history.maxByOrNull { it.averageSpeedKmh }
    val longestRide = history.maxByOrNull { it.durationSeconds }
    val highest = history.maxOfOrNull { r -> r.points.maxOfOrNull { it.altitude } ?: 0.0 } ?: 0.0
    val activeDays = history.map { SimpleDateFormat("yyyyMMdd", Locale.US).format(Date(it.startedAt)) }.distinct().size
    val achievements = listOf(
        Triple("First Ride", "Complete your first ride", history.isNotEmpty()),
        Triple("10 KM Club", "Reach a total distance of 10 km", totalKm >= 10),
        Triple("Century Rider", "Reach a total distance of 100 km", totalKm >= 100),
        Triple("Five Active Days", "Ride on 5 different days", activeDays >= 5)
    )
    val context = androidx.compose.ui.platform.LocalContext.current
    val bikePrefs = remember { context.getSharedPreferences("bike_profile", Context.MODE_PRIVATE) }
    var bikeName by remember { mutableStateOf(bikePrefs.getString("name", "") ?: "") }
    var bikeType by remember { mutableStateOf(bikePrefs.getString("type", "Road Bike") ?: "Road Bike") }
    var serviceInterval by remember { mutableStateOf(bikePrefs.getString("interval", "500") ?: "500") }
    var serviceAtKm by remember { mutableStateOf(bikePrefs.getFloat("service_at_km", 0f).toString()) }
    var bikeSaved by remember { mutableStateOf(false) }
    val intervalKm = serviceInterval.toDoubleOrNull()?.coerceAtLeast(1.0) ?: 500.0
    val lastService = serviceAtKm.toDoubleOrNull()?.coerceAtLeast(0.0) ?: 0.0
    val kmSinceService = (totalKm - lastService).coerceAtLeast(0.0)
    val remainingService = intervalKm - kmSinceService
    Column(modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("STATS & ACHIEVEMENTS", color = Ink, fontSize = 22.sp, fontWeight = FontWeight.Bold)
        Text("Your cycling activity at a glance.", color = Muted, fontSize = 13.sp)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Column(Modifier.weight(1f)) {
                MetricCard("TOTAL RIDES", history.size.toString())
                Spacer(Modifier.height(8.dp))
                MetricCard("TOTAL DISTANCE", String.format(Locale.US, "%.1f km", totalKm))
            }
            Column(Modifier.weight(1f)) {
                MetricCard("THIS WEEK", String.format(Locale.US, "%.1f km", weekRides.sumOf { it.distanceMeters } / 1000))
                Spacer(Modifier.height(8.dp))
                MetricCard("THIS MONTH", String.format(Locale.US, "%.1f km", monthRides.sumOf { it.distanceMeters } / 1000))
            }
        }
        MetricCard("TOTAL RIDE TIME", formatDuration(totalSeconds))
        Text("THIS MONTH'S ACTIVITY", color = Ink, fontWeight = FontWeight.Bold)
        Text(monthRides.size.toString() + " rides • " + String.format(Locale.US, "%.1f km", monthRides.sumOf { it.distanceMeters } / 1000) + " • " + formatDuration(monthRides.sumOf { it.durationSeconds }), color = Muted, fontSize = 12.sp)
        Text("PERSONAL BEST", color = Ink, fontWeight = FontWeight.Bold)
        MetricCard("LONGEST RIDE", longest?.let { String.format(Locale.US, "%.2f km", it.distanceMeters / 1000) } ?: "—")
        MetricCard("HIGHEST AVG. SPEED", fastest?.let { String.format(Locale.US, "%.1f km/h", it.averageSpeedKmh) } ?: "—")
        MetricCard("LONGEST DURATION", longestRide?.let { formatDuration(it.durationSeconds) } ?: "—")
        MetricCard("HIGHEST ELEVATION", if (highest > 0) String.format(Locale.US, "%.0f m", highest) else "—")
        Text("ACHIEVEMENTS", color = Ink, fontWeight = FontWeight.Bold)
        achievements.forEach { item ->
            Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = Color.White)) {
                Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(if (item.third) "🏅" else "🔒", fontSize = 23.sp)
                    Column(Modifier.weight(1f)) {
                        Text(item.first, color = Ink, fontWeight = FontWeight.Bold)
                        Text(item.second, color = Muted, fontSize = 12.sp)
                    }
                    Text(if (item.third) "UNLOCKED" else "LOCKED", color = if (item.third) Color(0xFF25834B) else Muted, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
        Text("BIKE GARAGE & MAINTENANCE", color = Ink, fontWeight = FontWeight.Bold)
        Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = Color.White)) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                OutlinedTextField(value = bikeName, onValueChange = { bikeName = it }, modifier = Modifier.fillMaxWidth(), label = { Text("Bike name") }, placeholder = { Text("e.g. Polygon Strattos") }, singleLine = true)
                OutlinedTextField(value = bikeType, onValueChange = { bikeType = it }, modifier = Modifier.fillMaxWidth(), label = { Text("Bike type") }, singleLine = true)
                OutlinedTextField(value = serviceInterval, onValueChange = { serviceInterval = it.filter(Char::isDigit) }, modifier = Modifier.fillMaxWidth(), label = { Text("Service interval (km)") }, singleLine = true)
                Text("Distance since last service: " + String.format(Locale.US, "%.1f km", kmSinceService), color = Muted, fontSize = 12.sp)
                Text(if (remainingService <= 0) "Reminder: your bike is due for maintenance." else "Next service in " + String.format(Locale.US, "%.1f km", remainingService), color = if (remainingService <= 0) Color(0xFFB3261E) else Color(0xFF25834B), fontWeight = FontWeight.SemiBold, fontSize = 12.sp)
                Button(onClick = {
                    bikePrefs.edit().putString("name", bikeName).putString("type", bikeType).putString("interval", serviceInterval)
                        .putFloat("service_at_km", lastService.toFloat()).apply()
                    bikeSaved = true
                }, modifier = Modifier.fillMaxWidth()) { Text(if (bikeSaved) "BIKE PROFILE SAVED" else "SAVE BIKE PROFILE") }
                OutlinedButton(onClick = {
                    serviceAtKm = totalKm.toString()
                    bikePrefs.edit().putFloat("service_at_km", totalKm.toFloat()).apply()
                    bikeSaved = false
                }, modifier = Modifier.fillMaxWidth()) { Text("MARK BIKE AS SERVICED") }
            }
        }
        Text("BACKUP & RESTORE", color = Ink, fontWeight = FontWeight.Bold)
        Button(onClick = onBackup, modifier = Modifier.fillMaxWidth()) { Text("CREATE BACKUP (.ZIP)") }
        OutlinedButton(onClick = onRestore, modifier = Modifier.fillMaxWidth()) { Text("RESTORE FROM BACKUP") }
        Text("Backup includes ride history, GPS points, notes, and journal photos.", color = Muted, fontSize = 12.sp)
        Text("IMPORT GPS ROUTE", color = Ink, fontWeight = FontWeight.Bold)
        OutlinedButton(onClick = onImportGpx, modifier = Modifier.fillMaxWidth()) { Text("IMPORT GPX FILE") }
        Text("Import a GPX track from another cycling app or GPS device. The imported route will appear in your ride history.", color = Muted, fontSize = 12.sp)
        Spacer(Modifier.height(12.dp))
        Text("RIDE JOURNAL  •  VERSION 1.1.1", color = Muted, fontSize = 11.sp, modifier = Modifier.fillMaxWidth(), textAlign = androidx.compose.ui.text.style.TextAlign.Center)
    }
}

@Composable
private fun MetricCard(label: String, value: String, modifier: Modifier = Modifier) {
    Card(colors = CardDefaults.cardColors(containerColor = Color.White), modifier = modifier.fillMaxWidth()) {
        Column(Modifier.padding(18.dp)) { Text(label, color = Muted, fontSize = 10.sp, fontWeight = FontWeight.Bold); Text(value, color = Ink, fontSize = 24.sp, fontWeight = FontWeight.Bold) }
    }
}

@Composable
private fun Metric(label: String, value: String) {
    Column { Text(label, color = Color.LightGray, fontSize = 8.sp, fontWeight = FontWeight.Bold, letterSpacing = .5.sp); Spacer(Modifier.height(5.dp)); Text(value, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold) }
}

@Composable
private fun RideRow(ride: RideRecord, onClick: () -> Unit) {
    Card(Modifier.fillMaxWidth().clickable(onClick = onClick), colors = CardDefaults.cardColors(containerColor = Color.White)) {
        Row(Modifier.padding(15.dp).fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Column { Text(dateLabel(ride.startedAt), color = Ink, fontWeight = FontWeight.SemiBold); Text(formatDuration(ride.durationSeconds), color = Muted, fontSize = 12.sp) }
            Text(String.format(Locale.US, "%.2f km", ride.distanceMeters / 1000), color = Ink, fontWeight = FontWeight.Bold)
        }
    }
}


private fun createRideShareCard(context: Context, ride: RideRecord): File {
    val width = 1080
    val height = 1350
    val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
    val canvas = android.graphics.Canvas(bitmap)
    canvas.drawColor(android.graphics.Color.rgb(23, 35, 31))
    val photo = ride.photoPaths.firstOrNull()?.let { path -> runCatching { BitmapFactory.decodeFile(path) }.getOrNull() }
    if (photo != null) {
        val scale = maxOf(width.toFloat() / photo.width, 620f / photo.height)
        val srcW = (width / scale).toInt().coerceAtMost(photo.width)
        val srcH = (620 / scale).toInt().coerceAtMost(photo.height)
        val src = android.graphics.Rect((photo.width-srcW)/2, (photo.height-srcH)/2, (photo.width+srcW)/2, (photo.height+srcH)/2)
        canvas.drawBitmap(photo, src, android.graphics.Rect(0, 0, width, 620), Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG))
        photo.recycle()
    } else {
        val accent = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = android.graphics.Color.rgb(184, 243, 107); textSize = 150f; typeface = Typeface.DEFAULT_BOLD }
        canvas.drawText("RIDE", 72f, 340f, accent)
        canvas.drawText("JOURNAL", 72f, 500f, accent)
    }
    val green = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = android.graphics.Color.rgb(184, 243, 107) }
    val white = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = android.graphics.Color.WHITE }
    val muted = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = android.graphics.Color.rgb(190, 200, 193) }
    val bold = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = android.graphics.Color.WHITE; textSize = 54f; typeface = Typeface.DEFAULT_BOLD }
    canvas.drawRect(0f, 620f, width.toFloat(), 1350f, Paint().apply { color = android.graphics.Color.rgb(23, 35, 31) })
    canvas.drawText("EVERY RIDE HAS A STORY", 72f, 710f, green.apply { textSize = 30f; typeface = Typeface.DEFAULT_BOLD })
    val title = (ride.title.ifBlank { "My Cycling Ride" }).take(30)
    canvas.drawText(title, 72f, 800f, bold)
    canvas.drawText(dateLabel(ride.startedAt), 72f, 860f, muted.apply { textSize = 27f })
    canvas.drawText(String.format(Locale.US, "%.2f", ride.distanceMeters / 1000), 72f, 1050f, green.apply { textSize = 112f; typeface = Typeface.DEFAULT_BOLD })
    canvas.drawText("KILOMETERS", 76f, 1100f, muted.apply { textSize = 25f })
    canvas.drawText("DURATION", 600f, 970f, muted.apply { textSize = 25f })
    canvas.drawText(formatDuration(ride.durationSeconds), 600f, 1035f, white.apply { textSize = 48f; typeface = Typeface.DEFAULT_BOLD })
    if (ride.place.isNotBlank()) canvas.drawText(ride.place.take(42), 72f, 1190f, white.apply { textSize = 34f })
    canvas.drawText(String.format(Locale.US, "AVG SPEED  %.1f KM/H", ride.averageSpeedKmh), 600f, 1100f, muted.apply { textSize = 24f; typeface = Typeface.DEFAULT_BOLD })
    val meta = listOf(ride.weather, ride.roadCondition).filter { it.isNotBlank() }.joinToString(" • ")
    if (meta.isNotBlank()) canvas.drawText(meta.take(48), 72f, 1220f, muted.apply { textSize = 25f })
    canvas.drawText("TRACKED WITH RIDE JOURNAL", 72f, 1290f, muted.apply { textSize = 24f; typeface = Typeface.DEFAULT_BOLD })
    val dir = File(context.cacheDir, "ride_share").apply { mkdirs() }
    val output = File(dir, "ride-card-${ride.id}.png")
    FileOutputStream(output).use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    bitmap.recycle()
    return output
}

private fun formatDuration(seconds: Long): String {
    val h = seconds / 3600; val m = (seconds % 3600) / 60; val s = seconds % 60
    return if (h > 0) String.format(Locale.US, "%02d:%02d:%02d", h, m, s) else String.format(Locale.US, "%02d:%02d", m, s)
}
private fun dateLabel(time: Long) = SimpleDateFormat("EEE, dd MMM yyyy • HH:mm", Locale.US).format(Date(time))

