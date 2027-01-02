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
import androidx.compose.foundation.Image
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.graphics.asImageBitmap
import java.io.File
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.ui.viewinterop.AndroidView
import android.webkit.WebView
import android.webkit.WebViewClient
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
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.MenuBook
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.core.content.FileProvider
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.Calendar

private val Ink = Color(0xFF17231F)
private val Green = Color(0xFFB8F36B)
private val Muted = Color(0xFF87918B)
private val Canvas = Color(0xFFF5F7F3)

class MainActivity : ComponentActivity() {
    private var revision by mutableIntStateOf(0)
    private var liveDistance by mutableDoubleStateOf(0.0)
    private var liveDuration by mutableLongStateOf(0L)
    private var livePaused by mutableStateOf(false)

    private val permissionLauncher = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { grants ->
        if (grants[Manifest.permission.ACCESS_FINE_LOCATION] == true || grants[Manifest.permission.ACCESS_COARSE_LOCATION] == true) beginRide()
        else Toast.makeText(this, "Location permission is required to record your ride.", Toast.LENGTH_LONG).show()
    }
    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            liveDistance = intent?.getDoubleExtra(RideTrackingService.KEY_DISTANCE, liveDistance) ?: liveDistance
            liveDuration = intent?.getLongExtra(RideTrackingService.KEY_DURATION, liveDuration) ?: liveDuration
            livePaused = intent?.getBooleanExtra(RideTrackingService.KEY_PAUSED, livePaused) ?: livePaused
            revision++
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        ContextCompat.registerReceiver(this, receiver, IntentFilter(RideTrackingService.ACTION_UPDATE), ContextCompat.RECEIVER_NOT_EXPORTED)
        setContent {
            val prefs = getSharedPreferences(RideTrackingService.PREFS, MODE_PRIVATE)
            val active = remember(revision) { prefs.getBoolean(RideTrackingService.KEY_ACTIVE, false) }
            val paused = remember(revision) { prefs.getBoolean(RideTrackingService.KEY_PAUSED, livePaused) }
            val distance = remember(revision) { if (active) liveDistance else prefs.getFloat(RideTrackingService.KEY_DISTANCE, 0f).toDouble() }
            val duration = remember(revision) { if (active) liveDuration else prefs.getLong(RideTrackingService.KEY_LAST_DURATION, 0L) }
            val history = remember(revision) { RideStore.history(this) }
            RideJournalApp(active, paused, distance, duration, history,
                ::askLocation, ::pauseRide, ::resumeRide, ::endRide, ::refresh)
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
private fun RideJournalApp(
    active: Boolean, paused: Boolean, distance: Double, duration: Long, history: List<RideRecord>,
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
        } catch (e: Exception) { Toast.makeText(context, "File backup tidak valid: " + e.message, Toast.LENGTH_LONG).show() }
    }
    MaterialTheme(colorScheme = lightColorScheme(primary = Ink, secondary = Green, background = Canvas, surface = Color.White)) {
        Scaffold(containerColor = Canvas, bottomBar = {
            NavigationBar(containerColor = Color.White) {
                val labels = listOf("Home", "Map", "Ride", "Journal", "Profile")
                val icons = listOf(Icons.Default.BikeScooter, Icons.Default.Map, Icons.Default.BikeScooter, Icons.Default.MenuBook, Icons.Default.Person)
                labels.forEachIndexed { i, label ->
                    NavigationBarItem(selected = tab == i, onClick = { tab = i; selectedRide = null }, icon = { Icon(icons[i], label) }, label = { Text(label, fontSize = 10.sp) })
                }
            }
        }) { padding ->
            if (selectedRide != null) {
                RideDetailScreen(Modifier.padding(padding), selectedRide!!, onBack = { selectedRide = null })
            } else {
                when (tab) {
                    0 -> HomeScreen(Modifier.padding(padding), history, active, distance, onStart, { tab = 2 }, { selectedRide = it })
                    1 -> MapScreen(Modifier.padding(padding), history, active, refresh)
                    2 -> RideScreen(Modifier.padding(padding), active, paused, distance, duration, onStart, onPause, onResume, onStop)
                    3 -> JournalScreen(Modifier.padding(padding), history, refresh)
                    else -> ProfileScreen(Modifier.padding(padding), history, { backupLauncher.launch("ride-journal-backup.zip") }, { restoreLauncher.launch(arrayOf("application/zip", "application/octet-stream")) })
                }
            }
        }
    }
}

@Composable
private fun HomeScreen(modifier: Modifier, history: List<RideRecord>, active: Boolean, distance: Double, onStart: () -> Unit, openRide: () -> Unit, onRideClick: (RideRecord) -> Unit) {
    val totalKm = history.sumOf { it.distanceMeters } / 1000.0
    Column(modifier.fillMaxSize().padding(22.dp), verticalArrangement = Arrangement.spacedBy(18.dp)) {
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
    Column(modifier.fillMaxSize().padding(22.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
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
            MetricCard("DURATION", formatDuration(ride.durationSeconds))
            MetricCard("AVG. SPEED", String.format(Locale.US, "%.1f km/h", ride.averageSpeedKmh))
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            MetricCard("GPS POINTS", ride.points.size.toString())
            MetricCard("START TIME", SimpleDateFormat("HH:mm", Locale.US).format(Date(ride.startedAt)))
        }
        Text("GPS ROUTE", color = Ink, fontWeight = FontWeight.Bold)
        Text(if (ride.points.isEmpty()) "No GPS points were recorded for this ride." else "${ride.points.size} GPS points saved and available for GPX export.", color = Muted, fontSize = 13.sp)
        Spacer(Modifier.weight(1f))
        OutlinedButton(onClick = { gpxLauncher.launch("ride-journal-${ride.startedAt}.gpx") }, modifier = Modifier.fillMaxWidth().height(52.dp)) {
            Text("EXPORT GPX FILE")
        }
        Button(onClick = {
            context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_SUBJECT, "My Ride • Ride Journal")
                putExtra(Intent.EXTRA_TEXT, shareText)
            }, "Share your ride"))
        }, modifier = Modifier.fillMaxWidth().height(54.dp), colors = ButtonDefaults.buttonColors(containerColor = Green, contentColor = Ink)) {
            Text("SHARE RIDE", fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
private fun RideScreen(modifier: Modifier, active: Boolean, paused: Boolean, distance: Double, duration: Long,
                       onStart: () -> Unit, onPause: () -> Unit, onResume: () -> Unit, onStop: () -> Unit) {
    Column(modifier.fillMaxSize().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text("GPS RIDE TRACKER", color = Muted, fontSize = 11.sp, letterSpacing = 2.sp)
        Spacer(Modifier.height(35.dp))
        Text(if (!active) "READY" else if (paused) "PAUSED" else "RECORDING",
            color = if (active && !paused) Color(0xFF36854A) else Muted, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(18.dp))
        Text(String.format(Locale.US, "%.2f", distance / 1000), color = Ink, fontSize = 64.sp, fontWeight = FontWeight.Bold)
        Text("KILOMETERS", color = Muted, fontSize = 11.sp)
        Spacer(Modifier.height(28.dp))
        Text(formatDuration(duration), color = Ink, fontSize = 28.sp, fontWeight = FontWeight.SemiBold)
        Text("ELAPSED TIME", color = Muted, fontSize = 10.sp)
        Spacer(Modifier.height(18.dp))
        Text(if (!active) "Allow location access, then start cycling." else if (paused) "Tracking is paused. Distance is not increasing." else "GPS is recording your location in the background.", color = Muted, fontSize = 13.sp)
        Spacer(Modifier.weight(1f))
        if (!active) {
            Button(onClick = onStart, modifier = Modifier.fillMaxWidth().height(56.dp), colors = ButtonDefaults.buttonColors(containerColor = Green, contentColor = Ink), shape = RoundedCornerShape(16.dp)) { Text("START RECORDING", fontWeight = FontWeight.Bold) }
        } else {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedButton(onClick = if (paused) onResume else onPause, modifier = Modifier.weight(1f).height(56.dp), shape = RoundedCornerShape(16.dp)) { Text(if (paused) "RESUME" else "PAUSE") }
                Button(onClick = onStop, modifier = Modifier.weight(1f).height(56.dp), colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFE85D5D)), shape = RoundedCornerShape(16.dp)) { Text("FINISH", color = Color.White) }
            }
        }
        Spacer(Modifier.height(20.dp))
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MapScreen(modifier: Modifier, history: List<RideRecord>, active: Boolean, refresh: () -> Unit) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val ridesWithRoute = remember(history) { history.filter { it.points.size >= 2 } }
    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            try {
                val imported = context.contentResolver.openInputStream(uri)?.use { GpxImporter.import(context, it) } ?: false
                Toast.makeText(context, if (imported) "GPX route imported successfully." else "The GPX file does not contain enough route points.", Toast.LENGTH_LONG).show()
                if (imported) refresh()
            } catch (e: Exception) {
                Toast.makeText(context, "Unable to read GPX: " + e.message, Toast.LENGTH_LONG).show()
            }
        }
    }
    var selectedId by remember(ridesWithRoute) { mutableStateOf(ridesWithRoute.firstOrNull()?.id) }
    val ride = ridesWithRoute.firstOrNull { it.id == selectedId } ?: ridesWithRoute.firstOrNull()
    val gpxLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/gpx+xml")) { uri ->
        if (uri != null && ride != null) {
            val track = ride.points.joinToString("\n") { p ->
                "<trkpt lat=\"${p.lat}\" lon=\"${p.lon}\"><ele>${p.altitude}</ele><time>${java.time.Instant.ofEpochMilli(p.time)}</time></trkpt>"
            }
            val gpx = "<?xml version=\"1.0\" encoding=\"UTF-8\"?><gpx version=\"1.1\" creator=\"Ride Journal\" xmlns=\"http://www.topografix.com/GPX/1/1\"><trk><name>Ride Journal</name><trkseg>$track</trkseg></trk></gpx>"
            context.contentResolver.openOutputStream(uri)?.use { it.write(gpx.toByteArray()) }
        }
    }
    Column(modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text("RIDE MAP", color = Ink, fontSize = 23.sp, fontWeight = FontWeight.Bold)
            TextButton(onClick = { importLauncher.launch(arrayOf("application/gpx+xml", "application/gpx", "application/octet-stream", "text/xml")) }) { Text("IMPORT GPX") }
        }
        if (active) Text("GPS is recording. The complete route will be available when the ride is finished.", color = Color(0xFF36854A), fontSize = 12.sp)
        if (ride == null) {
            val html = """
                <!doctype html><html><head><meta name="viewport" content="width=device-width, initial-scale=1">
                <link rel="stylesheet" href="https://cdn.jsdelivr.net/npm/leaflet@1.9.4/dist/leaflet.css"/>
                <style>html,body,#map{height:100%;width:100%;margin:0;background:#eef2ed}</style></head>
                <body><div id="map"></div><script src="https://cdn.jsdelivr.net/npm/leaflet@1.9.4/dist/leaflet.js"></script>
                <script>const map=L.map("map").setView([-7.7956,110.3695],12);L.tileLayer("https://tile.openstreetmap.org/{z}/{x}/{y}.png",{maxZoom:19,attribution:"© OpenStreetMap"}).addTo(map);setTimeout(()=>map.invalidateSize(),500);</script></body></html>
            """.trimIndent()
            AndroidView(factory = { ctx -> WebView(ctx).apply { settings.javaScriptEnabled = true; settings.domStorageEnabled = true; settings.loadsImagesAutomatically = true; webViewClient = WebViewClient(); loadDataWithBaseURL("https://cdn.jsdelivr.net/", html, "text/html", "UTF-8", null) } }, modifier = Modifier.fillMaxWidth().weight(1f).background(Color.White, RoundedCornerShape(16.dp)))
            Text("The map is centered on Yogyakarta. Your recorded routes will appear here.", color = Muted, fontSize = 13.sp)
        } else {
            if (ridesWithRoute.size > 1) {
                var expanded by remember { mutableStateOf(false) }
                ExposedDropdownMenuBox(expanded = expanded, onExpandedChange = { expanded = it }) {
                    OutlinedTextField(value = dateLabel(ride.startedAt), onValueChange = {}, readOnly = true,
                        label = { Text("Select a ride") }, trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded) },
                        modifier = Modifier.menuAnchor().fillMaxWidth())
                    ExposedDropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                        ridesWithRoute.forEach { item ->
                            DropdownMenuItem(text = { Text(dateLabel(item.startedAt)) },
                                onClick = { selectedId = item.id; expanded = false })
                        }
                    }
                }
            } else Text(dateLabel(ride.startedAt), color = Muted, fontSize = 12.sp)
            val coords = ride.points.joinToString(",") { "[${it.lat},${it.lon}]" }
            val first = ride.points.first()
            val html = """
                <!doctype html><html><head><meta name="viewport" content="width=device-width, initial-scale=1, maximum-scale=1">
                <link rel="stylesheet" href="https://cdn.jsdelivr.net/npm/leaflet@1.9.4/dist/leaflet.css"/>
                <style>html,body,#map{height:100%;width:100%;margin:0;background:#eef2ed}.leaflet-control-attribution{font-size:9px}</style></head>
                <body><div id="map"></div><script src="https://cdn.jsdelivr.net/npm/leaflet@1.9.4/dist/leaflet.js"></script>
                <script>const pts=[$coords];const map=L.map('map',{zoomControl:true}).setView([${first.lat},${first.lon}],15);
                L.tileLayer('https://{s}.tile.openstreetmap.org/{z}/{x}/{y}.png',{maxZoom:19,attribution:'© OpenStreetMap'}).addTo(map);
                const line=L.polyline(pts,{color:'#16834a',weight:5,opacity:.95}).addTo(map);
                L.marker(pts[0]).addTo(map).bindPopup('Mulai');L.marker(pts[pts.length-1]).addTo(map).bindPopup('Selesai');
                map.fitBounds(line.getBounds(),{padding:[24,24]});setTimeout(()=>map.invalidateSize(),350);</script></body></html>
            """.trimIndent()
            AndroidView(factory = { ctx -> WebView(ctx).apply {
                setBackgroundColor(android.graphics.Color.rgb(238, 242, 237))
                settings.javaScriptEnabled = true
                settings.domStorageEnabled = true
                settings.loadsImagesAutomatically = true
                webViewClient = WebViewClient()
                loadDataWithBaseURL("https://cdn.jsdelivr.net/", html, "text/html", "UTF-8", null)
            } }, modifier = Modifier.fillMaxWidth().weight(1f).background(Color.White, RoundedCornerShape(16.dp)))
            Text(String.format(Locale.US, "%.2f km • %d titik GPS", ride.distanceMeters / 1000, ride.points.size), color = Muted, fontSize = 12.sp)
            OutlinedButton(onClick = { gpxLauncher.launch("ride-journal-${ride.startedAt}.gpx") }, modifier = Modifier.fillMaxWidth()) { Text("EXPORT GPX ROUTE") }
        }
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
    var photos by remember(selected) { mutableStateOf(selected?.photoPaths ?: emptyList()) }
    var cameraOutputPath by remember { mutableStateOf<String?>(null) }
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
    var cameraOutputPath by remember { mutableStateOf<String?>(null) }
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
        } catch (e: Exception) { Toast.makeText(context, "Unable to open camera: " + e.message, Toast.LENGTH_LONG).show() }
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
    Column(modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("RIDE JOURNAL", color = Ink, fontSize = 23.sp, fontWeight = FontWeight.Bold)
        Text("Save stories and photos from every ride.", color = Muted, fontSize = 13.sp)
        if (selected == null) {
            if (history.isEmpty()) Text("Your journal will appear after your first completed ride.", color = Muted)
            history.forEach { ride ->
                Card(Modifier.fillMaxWidth().clickable { selected = ride }, colors = CardDefaults.cardColors(containerColor = Color.White)) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(if (ride.title.isBlank()) dateLabel(ride.startedAt) else ride.title, fontWeight = FontWeight.Bold, color = Ink)
                        Text((if (ride.place.isBlank()) dateLabel(ride.startedAt) else ride.place + " • " + dateLabel(ride.startedAt)) + String.format(Locale.US, " • %.2f km • %d photos", ride.distanceMeters / 1000, ride.photoPaths.size), color = Muted, fontSize = 12.sp)
                        if (ride.photoPaths.isNotEmpty()) {
                            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                ride.photoPaths.take(6).forEach { path ->
                                    AndroidView(factory = { ctx -> ImageView(ctx).apply { scaleType = ImageView.ScaleType.CENTER_CROP } },
                                        update = { view -> view.setImageURI(android.net.Uri.fromFile(File(path))) },
                                        modifier = Modifier.size(116.dp).clip(RoundedCornerShape(14.dp)))
                                }
                            }
                        }
                        Text(if (ride.note.isBlank()) "Ketuk untuk menambahkan cerita…" else ride.note, color = Ink, maxLines = 2, fontSize = 13.sp)
                    }
                }
            }
        } else {
            TextButton(onClick = { selected = null }) { Text("← Back to journal") }
            Text(dateLabel(selected!!.startedAt), fontWeight = FontWeight.Bold, color = Ink)
            OutlinedTextField(value = title, onValueChange = { title = it }, modifier = Modifier.fillMaxWidth(), label = { Text("Ride title") }, placeholder = { Text("e.g. Morning ride to Breksi Cliff") })
            OutlinedTextField(value = place, onValueChange = { place = it }, modifier = Modifier.fillMaxWidth(), label = { Text("Location / destination") }, placeholder = { Text("Contoh: Sleman, Yogyakarta") })
            OutlinedTextField(value = tagsText, onValueChange = { tagsText = it }, modifier = Modifier.fillMaxWidth(), label = { Text("Tags (comma-separated)") }, placeholder = { Text("solo, komunitas, touring") })
            OutlinedTextField(value = note, onValueChange = { note = it }, modifier = Modifier.fillMaxWidth().heightIn(min = 130.dp),
                label = { Text("Your ride story") }, placeholder = { Text("Describe the route, scenery, riding companions, or memorable moments…") })
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text("RIDE PHOTOS (${photos.size})", fontWeight = FontWeight.Bold, color = Ink, fontSize = 12.sp)
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) { TextButton(onClick = { photoPicker.launch("image/*") }) { Text("GALLERY") }; TextButton(onClick = { capturePhoto() }) { Text("CAMERA") } }
            }
            if (photos.isEmpty()) {
                Box(Modifier.fillMaxWidth().height(100.dp).background(Color.White, RoundedCornerShape(12.dp)), contentAlignment = Alignment.Center) {
                    Text("Belum ada photos. Pilih photos dari galeri.", color = Muted, fontSize = 12.sp)
                }
            } else {
                photos.forEachIndexed { index, path ->
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        AndroidView(factory = { ctx -> ImageView(ctx).apply { scaleType = ImageView.ScaleType.CENTER_CROP } },
                            update = { view -> view.setImageURI(android.net.Uri.fromFile(File(path))) },
                            modifier = Modifier.fillMaxWidth().height(190.dp).clip(RoundedCornerShape(16.dp)))
                        Text("Photo ${index + 1}", color = Muted, modifier = Modifier.weight(1f))
                        TextButton(onClick = { photos = photos.filterIndexed { i, _ -> i != index } }) { Text("Remove", color = Color(0xFFB3261E)) }
                    }
                }
            }
            OutlinedButton(onClick = {
                val shareText = listOf("Ride Journal", dateLabel(selected!!.startedAt), title, place, note).filter { it.isNotBlank() }.joinToString("\n")
                val shareIntent = Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(Intent.EXTRA_SUBJECT, if (title.isBlank()) "My Ride Journal" else title)
                    putExtra(Intent.EXTRA_TEXT, shareText)
                }
                context.startActivity(Intent.createChooser(shareIntent, "Share your journal"))
            }, modifier = Modifier.fillMaxWidth().height(48.dp)) { Text("SHARE JOURNAL") }
            Button(onClick = {
                RideStore.updateJournal(context, selected!!.id, title, place, note, tagsText.split(","), photos)
                refresh()
                selected = null
            }, modifier = Modifier.fillMaxWidth().height(50.dp)) { Text("SAVE JOURNAL") }
        }
    }
}

@Composable
private fun ProfileScreen(modifier: Modifier, history: List<RideRecord>, onBackup: () -> Unit, onRestore: () -> Unit) {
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
        Text(monthRides.size.toString() + " perjalanan • " + String.format(Locale.US, "%.1f km", monthRides.sumOf { it.distanceMeters } / 1000) + " • " + formatDuration(monthRides.sumOf { it.durationSeconds }), color = Muted, fontSize = 12.sp)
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
        Text("Backup mencakup riwayat, titik GPS, catatan, dan photos jurnal.", color = Muted, fontSize = 12.sp)
    }
}

@Composable
private fun MetricCard(label: String, value: String) {
    Card(colors = CardDefaults.cardColors(containerColor = Color.White), modifier = Modifier.fillMaxWidth()) {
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

private fun formatDuration(seconds: Long): String {
    val h = seconds / 3600; val m = (seconds % 3600) / 60; val s = seconds % 60
    return if (h > 0) String.format(Locale.US, "%02d:%02d:%02d", h, m, s) else String.format(Locale.US, "%02d:%02d", m, s)
}
private fun dateLabel(time: Long) = SimpleDateFormat("EEE, dd MMM yyyy • HH:mm", Locale.US).format(Date(time))

