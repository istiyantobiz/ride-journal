package id.istiyanto.ridejournal

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

data class RidePoint(val lat: Double, val lon: Double, val time: Long, val altitude: Double)

data class RideRecord(
    val id: Long,
    val startedAt: Long,
    val durationSeconds: Long,
    val distanceMeters: Double,
    val averageSpeedKmh: Double,
    val points: List<RidePoint>,
    val note: String = ""
)

object RideStore {
    private const val PREFS = "ride_journal"
    private const val KEY_HISTORY = "ride_history"

    fun history(context: Context): List<RideRecord> {
        val raw = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_HISTORY, "[]") ?: "[]"
        return try {
            val array = JSONArray(raw)
            (0 until array.length()).mapNotNull { i ->
                val o = array.optJSONObject(i) ?: return@mapNotNull null
                val pts = o.optJSONArray("points") ?: JSONArray()
                val points = (0 until pts.length()).mapNotNull { j ->
                    val p = pts.optJSONObject(j) ?: return@mapNotNull null
                    RidePoint(p.optDouble("lat"), p.optDouble("lon"), p.optLong("time"), p.optDouble("altitude"))
                }
                RideRecord(o.optLong("id"), o.optLong("startedAt"), o.optLong("duration"), o.optDouble("distance"),
                    o.optDouble("averageSpeed"), points, o.optString("note"))
            }.sortedByDescending { it.startedAt }
        } catch (_: Exception) { emptyList() }
    }

    fun save(context: Context, ride: RideRecord) {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val old = history(context).filterNot { it.id == ride.id }
        val array = JSONArray()
        (listOf(ride) + old).take(300).forEach { r ->
            val points = JSONArray()
            r.points.forEach { p -> points.put(JSONObject().put("lat", p.lat).put("lon", p.lon).put("time", p.time).put("altitude", p.altitude)) }
            array.put(JSONObject().put("id", r.id).put("startedAt", r.startedAt).put("duration", r.durationSeconds)
                .put("distance", r.distanceMeters).put("averageSpeed", r.averageSpeedKmh).put("points", points).put("note", r.note))
        }
        prefs.edit().putString(KEY_HISTORY, array.toString()).apply()
    }

    fun updateNote(context: Context, id: Long, note: String) {
        val ride = history(context).firstOrNull { it.id == id } ?: return
        save(context, ride.copy(note = note))
    }
}
