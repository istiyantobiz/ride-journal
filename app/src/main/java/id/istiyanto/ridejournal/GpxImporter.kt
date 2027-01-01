package id.istiyanto.ridejournal

import android.content.Context
import android.location.Location
import android.util.Xml
import org.xmlpull.v1.XmlPullParser
import java.io.InputStream
import java.time.Instant
import java.time.OffsetDateTime
import java.time.format.DateTimeParseException

object GpxImporter {
    fun import(context: Context, input: InputStream): Boolean {
        val parser = Xml.newPullParser()
        parser.setInput(input, "UTF-8")
        val points = mutableListOf<RidePoint>()
        var lat = 0.0
        var lon = 0.0
        var altitude = 0.0
        var timestamp = 0L
        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            if (event == XmlPullParser.START_TAG) {
                when (parser.name.lowercase()) {
                    "trkpt", "rtept" -> {
                        lat = parser.getAttributeValue(null, "lat")?.toDoubleOrNull() ?: 0.0
                        lon = parser.getAttributeValue(null, "lon")?.toDoubleOrNull() ?: 0.0
                        altitude = 0.0
                        timestamp = 0L
                    }
                    "ele" -> altitude = parser.nextText().toDoubleOrNull() ?: 0.0
                    "time" -> {
                        val value = parser.nextText()
                        timestamp = try { Instant.parse(value).toEpochMilli() }
                        catch (_: DateTimeParseException) {
                            try { OffsetDateTime.parse(value).toInstant().toEpochMilli() } catch (_: Exception) { 0L }
                        }
                    }
                }
            } else if (event == XmlPullParser.END_TAG && (parser.name.equals("trkpt", true) || parser.name.equals("rtept", true))) {
                if (lat in -90.0..90.0 && lon in -180.0..180.0 && (lat != 0.0 || lon != 0.0)) {
                    points.add(RidePoint(lat, lon, timestamp.takeIf { it > 0 } ?: System.currentTimeMillis(), altitude))
                }
            }
            event = parser.next()
        }
        if (points.size < 2) return false
        var distance = 0.0
        for (i in 1 until points.size) {
            val a = points[i - 1]
            val b = points[i]
            val result = FloatArray(1)
            Location.distanceBetween(a.lat, a.lon, b.lat, b.lon, result)
            if (result[0] in 1f..500f) distance += result[0]
        }
        val start = points.first().time
        val end = points.last().time
        val duration = ((end - start) / 1000L).coerceAtLeast(0L)
        val avg = if (duration > 0) distance / 1000.0 / (duration / 3600.0) else 0.0
        RideStore.save(context, RideRecord(start, start, duration, distance, avg, points, title = "Imported GPX"))
        return true
    }
}
