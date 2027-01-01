package id.istiyanto.ridejournal

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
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

private val Ink = Color(0xFF17231F)
private val Green = Color(0xFFB8F36B)
private val Muted = Color(0xFF87918B)
private val Canvas = Color(0xFFF5F7F3)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { RideJournalApp() }
    }
}

@Composable
fun RideJournalApp() {
    var selected by remember { mutableIntStateOf(0) }
    MaterialTheme(
        colorScheme = lightColorScheme(
            primary = Ink,
            secondary = Green,
            background = Canvas,
            surface = Color.White
        )
    ) {
        Scaffold(
            containerColor = Canvas,
            bottomBar = {
                NavigationBar(containerColor = Color.White) {
                    val items = listOf("Home", "Map", "Ride", "Journal", "Profile")
                    val icons = listOf(
                        Icons.Default.BikeScooter, Icons.Default.Map,
                        Icons.Default.BikeScooter, Icons.Default.History,
                        Icons.Default.Person
                    )
                    items.forEachIndexed { index, label ->
                        NavigationBarItem(
                            selected = selected == index,
                            onClick = { selected = index },
                            icon = { Icon(icons[index], contentDescription = label) },
                            label = { Text(label, fontSize = 10.sp) }
                        )
                    }
                }
            }
        ) { padding ->
            when (selected) {
                2 -> StartRideScreen(Modifier.padding(padding))
                else -> HomeScreen(Modifier.padding(padding))
            }
        }
    }
}

@Composable
private fun HomeScreen(modifier: Modifier = Modifier) {
    Column(
        modifier.fillMaxSize().padding(horizontal = 22.dp).padding(top = 28.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp)
    ) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically) {
            Column {
                Text("RIDE JOURNAL", color = Muted, fontSize = 11.sp, fontWeight = FontWeight.Bold,
                    letterSpacing = 2.sp)
                Text("Good morning, rider.", color = Ink, fontSize = 25.sp, fontWeight = FontWeight.Bold)
            }
            Box(Modifier.size(44.dp).background(Green, CircleShape), Alignment.Center) {
                Icon(Icons.Default.BikeScooter, contentDescription = null, tint = Ink)
            }
        }
        Column(Modifier.fillMaxWidth().background(Ink, RoundedCornerShape(24.dp)).padding(22.dp)) {
            Text("YOUR CYCLING SNAPSHOT", color = Color.LightGray, fontSize = 10.sp,
                fontWeight = FontWeight.Bold, letterSpacing = 1.5.sp)
            Spacer(Modifier.height(20.dp))
            Text("0.0", color = Color.White, fontSize = 48.sp, fontWeight = FontWeight.Bold)
            Text("KM TOTAL DISTANCE", color = Green, fontSize = 11.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(22.dp))
            HorizontalDivider(color = Color.White.copy(alpha = .18f))
            Spacer(Modifier.height(16.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Metric("TOTAL RIDES", "0")
                Metric("MOVING TIME", "0h 0m")
                Metric("AVG. SPEED", "—")
            }
        }
        Text("Ready for your next ride?", color = Ink, fontSize = 20.sp, fontWeight = FontWeight.Bold)
        Text("Your routes, moments, and progress will live here.", color = Muted, fontSize = 14.sp)
        Button(onClick = {}, modifier = Modifier.fillMaxWidth().height(56.dp),
            colors = ButtonDefaults.buttonColors(containerColor = Green, contentColor = Ink),
            shape = RoundedCornerShape(16.dp)) {
            Icon(Icons.Default.BikeScooter, contentDescription = null)
            Spacer(Modifier.width(10.dp))
            Text("START A RIDE", fontWeight = FontWeight.Bold)
        }
        Text("RECENT RIDES", color = Ink, fontWeight = FontWeight.Bold, fontSize = 13.sp,
            letterSpacing = 1.sp)
        Box(Modifier.fillMaxWidth().background(Color.White, RoundedCornerShape(18.dp)).padding(20.dp),
            contentAlignment = Alignment.Center) {
            Text("No rides yet. Your first adventure starts here.", color = Muted, fontSize = 13.sp)
        }
    }
}

@Composable
private fun Metric(label: String, value: String) {
    Column {
        Text(value, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 17.sp)
        Text(label, color = Muted, fontSize = 9.sp)
    }
}

@Composable
private fun StartRideScreen(modifier: Modifier = Modifier) {
    Column(modifier.fillMaxSize().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text("NEW RIDE", color = Muted, fontSize = 11.sp, letterSpacing = 2.sp)
        Spacer(Modifier.height(44.dp))
        Text("00:00:00", color = Ink, fontSize = 48.sp, fontWeight = FontWeight.Bold)
        Text("ELAPSED TIME", color = Muted, fontSize = 11.sp)
        Spacer(Modifier.height(32.dp))
        Text("0.00", color = Ink, fontSize = 64.sp, fontWeight = FontWeight.Bold)
        Text("KILOMETERS", color = Muted, fontSize = 11.sp)
        Spacer(Modifier.weight(1f))
        Text("GPS tracking will be enabled in the next build.", color = Muted, fontSize = 13.sp)
        Spacer(Modifier.height(18.dp))
        Button(onClick = {}, modifier = Modifier.fillMaxWidth().height(58.dp),
            colors = ButtonDefaults.buttonColors(containerColor = Green, contentColor = Ink),
            shape = RoundedCornerShape(18.dp)) {
            Text("START RECORDING", fontWeight = FontWeight.Bold)
        }
        Spacer(Modifier.height(24.dp))
    }
}
