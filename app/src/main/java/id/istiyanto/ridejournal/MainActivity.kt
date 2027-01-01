package id.istiyanto.ridejournal

import android.Manifest
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BikeScooter
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Map
import androidx.compose.material.icons.filled.Person
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat

private val Ink = Color(0xFF17231F)
private val Green = Color(0xFFB8F36B)
private val Muted = Color(0xFF87918B)
private val Canvas = Color(0xFFF5F7F3)

class MainActivity : ComponentActivity() {
    private var revision by mutableIntStateOf(0)
    private val permissionLauncher = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { grants ->
        if (grants[Manifest.permission.ACCESS_FINE_LOCATION] == true || grants[Manifest.permission.ACCESS_COARSE_LOCATION] == true) beginRide()
    }
    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) { revision++ }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        ContextCompat.registerReceiver(this, receiver, IntentFilter(RideTrackingService.ACTION_UPDATE), ContextCompat.RECEIVER_NOT_EXPORTED)
        setContent {
            val prefs = getSharedPreferences(RideTrackingService.PREFS, MODE_PRIVATE)
            val active = remember(revision) { prefs.getBoolean(RideTrackingService.KEY_ACTIVE, false) }
            val distance = remember(revision) { prefs.getFloat(RideTrackingService.KEY_DISTANCE, 0f).toDouble() / 1000.0 }
            val rides = remember(revision) { prefs.getInt(RideTrackingService.KEY_RIDE_COUNT, 0) }
            RideJournalApp(active, distance, rides, ::askLocation, ::endRide)
        }
    }

    private fun askLocation() {
        val needed = mutableListOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
        if (Build.VERSION.SDK_INT >= 33) needed.add(Manifest.permission.POST_NOTIFICATIONS)
        val missing = needed.filter { ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED }
        if (missing.isEmpty()) beginRide() else permissionLauncher.launch(missing.toTypedArray())
    }
    private fun beginRide() {
        ContextCompat.startForegroundService(this, Intent(this, RideTrackingService::class.java).setAction(RideTrackingService.ACTION_START))
        revision++
    }
    private fun endRide() {
        startService(Intent(this, RideTrackingService::class.java).setAction(RideTrackingService.ACTION_STOP))
        revision++
    }
    override fun onDestroy() { unregisterReceiver(receiver); super.onDestroy() }
}

@Composable
private fun RideJournalApp(active: Boolean, distance: Double, rides: Int, onStart: () -> Unit, onStop: () -> Unit) {
    var tab by remember { mutableIntStateOf(0) }
    MaterialTheme(colorScheme = lightColorScheme(primary = Ink, secondary = Green, background = Canvas, surface = Color.White)) {
        Scaffold(containerColor = Canvas, bottomBar = {
            NavigationBar(containerColor = Color.White) {
                val labels = listOf("Home", "Map", "Ride", "Journal", "Profile")
                val icons = listOf(Icons.Default.BikeScooter, Icons.Default.Map, Icons.Default.BikeScooter, Icons.Default.History, Icons.Default.Person)
                labels.forEachIndexed { i, label ->
                    NavigationBarItem(selected = tab == i, onClick = { tab = i }, icon = { Icon(icons[i], label) }, label = { Text(label, fontSize = 10.sp) })
                }
            }
        }) { padding ->
            if (tab == 2) RideScreen(Modifier.padding(padding), active, distance, onStart, onStop)
            else HomeScreen(Modifier.padding(padding), distance, rides, onStart)
        }
    }
}

@Composable
private fun HomeScreen(modifier: Modifier, distance: Double, rides: Int, onStart: () -> Unit) {
    Column(modifier.fillMaxSize().padding(22.dp), verticalArrangement = Arrangement.spacedBy(19.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Column {
                Text("RIDE JOURNAL", color = Muted, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 2.sp)
                Text("Good morning, rider.", color = Ink, fontSize = 25.sp, fontWeight = FontWeight.Bold)
            }
            Box(Modifier.size(44.dp).background(Green, CircleShape), Alignment.Center) { Icon(Icons.Default.BikeScooter, null, tint = Ink) }
        }
        Column(Modifier.fillMaxWidth().background(Ink, RoundedCornerShape(24.dp)).padding(22.dp)) {
            Text("YOUR CYCLING SNAPSHOT", color = Color.LightGray, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.5.sp)
            Spacer(Modifier.height(18.dp))
            Text(String.format("%.2f", distance), color = Color.White, fontSize = 48.sp, fontWeight = FontWeight.Bold)
            Text("KM CURRENT / LAST RIDE", color = Green, fontSize = 11.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(22.dp)); HorizontalDivider(color = Color.White.copy(alpha = .18f)); Spacer(Modifier.height(15.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Metric("TOTAL RIDES", rides.toString()); Metric("GPS TRACKING", "Ready"); Metric("STORAGE", "Local")
            }
        }
        Text("Ready for your next ride?", color = Ink, fontSize = 20.sp, fontWeight = FontWeight.Bold)
        Text("Record your route with your phone GPS. Your ride data stays on this device.", color = Muted, fontSize = 14.sp)
        Button(onClick = onStart, modifier = Modifier.fillMaxWidth().height(56.dp), colors = ButtonDefaults.buttonColors(containerColor = Green, contentColor = Ink), shape = RoundedCornerShape(16.dp)) {
            Icon(Icons.Default.BikeScooter, null); Spacer(Modifier.width(10.dp)); Text("START A RIDE", fontWeight = FontWeight.Bold)
        }
        Text("RECENT RIDES", color = Ink, fontWeight = FontWeight.Bold, fontSize = 13.sp, letterSpacing = 1.sp)
        Box(Modifier.fillMaxWidth().background(Color.White, RoundedCornerShape(18.dp)).padding(20.dp), contentAlignment = Alignment.Center) {
            Text(if (rides == 0) "No rides yet. Your first adventure starts here." else "$rides ride(s) recorded on this device.", color = Muted, fontSize = 13.sp)
        }
    }
}

@Composable
private fun RideScreen(modifier: Modifier, active: Boolean, distance: Double, onStart: () -> Unit, onStop: () -> Unit) {
    Column(modifier.fillMaxSize().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text("NEW RIDE", color = Muted, fontSize = 11.sp, letterSpacing = 2.sp)
        Spacer(Modifier.height(44.dp))
        Text(if (active) "RECORDING" else "READY", color = if (active) Color(0xFF36854A) else Muted, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(26.dp))
        Text(String.format("%.2f", distance), color = Ink, fontSize = 64.sp, fontWeight = FontWeight.Bold)
        Text("KILOMETERS", color = Muted, fontSize = 11.sp)
        Spacer(Modifier.weight(1f))
        Text(if (active) "GPS is tracking in the background." else "Allow location access to start GPS tracking.", color = Muted, fontSize = 13.sp)
        Spacer(Modifier.height(18.dp))
        Button(onClick = if (active) onStop else onStart, modifier = Modifier.fillMaxWidth().height(58.dp),
            colors = ButtonDefaults.buttonColors(containerColor = if (active) Color(0xFFE85D5D) else Green, contentColor = if (active) Color.White else Ink), shape = RoundedCornerShape(18.dp)) {
            Text(if (active) "FINISH RIDE" else "START RECORDING", fontWeight = FontWeight.Bold)
        }
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
private fun Metric(label: String, value: String) {
    Column {
        Text(label, color = Color.LightGray, fontSize = 8.sp, fontWeight = FontWeight.Bold, letterSpacing = .5.sp)
        Spacer(Modifier.height(5.dp))
        Text(value, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
    }
}
