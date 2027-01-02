package id.istiyanto.ridejournal

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.InputStream
import java.io.OutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

data class RidePoint(val lat: Double, val lon: Double, val time: Long, val altitude: Double)
data class RideRecord(
    val id: Long, val startedAt: Long, val durationSeconds: Long,
    val distanceMeters: Double, val averageSpeedKmh: Double,
    val points: List<RidePoint>, val note: String = "",
    val photoPaths: List<String> = emptyList(),
    val title: String = "", val place: String = "", val tags: List<String> = emptyList(),
    val weather: String = "", val roadCondition: String = ""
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
                val photos = o.optJSONArray("photos") ?: JSONArray()
                val photoPaths = (0 until photos.length()).mapNotNull { photos.optString(it).takeIf { s -> s.isNotBlank() } }
                RideRecord(o.optLong("id"), o.optLong("startedAt"), o.optLong("duration"), o.optDouble("distance"),
                    o.optDouble("averageSpeed"), points, o.optString("note"), photoPaths, o.optString("title"), o.optString("place"),
                    (o.optJSONArray("tags") ?: JSONArray()).let { a -> (0 until a.length()).map { a.optString(it) } },
                    o.optString("weather"), o.optString("roadCondition"))
            }.sortedByDescending { it.startedAt }
        } catch (_: Exception) { emptyList() }
    }

    fun save(context: Context, ride: RideRecord) {
        val old = history(context).filterNot { it.id == ride.id }
        val array = JSONArray()
        (listOf(ride) + old).take(300).forEach { r -> array.put(toJson(r)) }
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY_HISTORY, array.toString()).apply()
    }

    fun delete(context: Context, id: Long) {
        val remaining = history(context).filterNot { it.id == id }
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString(KEY_HISTORY, JSONArray().apply { remaining.forEach { put(toJson(it)) } }.toString()).apply()
    }

    fun updateNote(context: Context, id: Long, note: String) {
        val ride = history(context).firstOrNull { it.id == id } ?: return
        save(context, ride.copy(note = note))
    }

    fun updatePhotos(context: Context, id: Long, photos: List<String>) {
        val ride = history(context).firstOrNull { it.id == id } ?: return
        save(context, ride.copy(photoPaths = photos.distinct()))
    }

    fun updateJournal(context: Context, id: Long, title: String, place: String, note: String, tags: List<String>, photos: List<String>, weather: String, roadCondition: String) {
        val ride = history(context).firstOrNull { it.id == id } ?: return
        save(context, ride.copy(title = title.trim(), place = place.trim(), note = note.trim(),
            tags = tags.map { it.trim().removePrefix("#") }.filter { it.isNotBlank() }.distinct(), photoPaths = photos.distinct(),
            weather = weather.trim(), roadCondition = roadCondition.trim()))
    }

    fun exportJson(context: Context): String = JSONArray().apply {
        history(context).forEach { put(toJson(it)) }
    }.toString()

    fun importJson(context: Context, raw: String): Int {
        val array = JSONArray(raw)
        val imported = (0 until array.length()).mapNotNull { i ->
            val o = array.optJSONObject(i) ?: return@mapNotNull null
            val pts = o.optJSONArray("points") ?: JSONArray()
            val points = (0 until pts.length()).mapNotNull { j ->
                val p = pts.optJSONObject(j) ?: return@mapNotNull null
                RidePoint(p.optDouble("lat"), p.optDouble("lon"), p.optLong("time"), p.optDouble("altitude"))
            }
            val photos = o.optJSONArray("photos") ?: JSONArray()
            val photoPaths = (0 until photos.length()).mapNotNull { index ->
                val oldPath = photos.optString(index)
                if (oldPath.isBlank()) null else {
                    val local = File(File(context.filesDir, "ride_photos"), File(oldPath).name)
                    if (local.isFile) local.absolutePath else oldPath
                }
            }
            RideRecord(o.optLong("id"), o.optLong("startedAt"), o.optLong("duration"), o.optDouble("distance"),
                o.optDouble("averageSpeed"), points, o.optString("note"), photoPaths, o.optString("title"), o.optString("place"),
                (o.optJSONArray("tags") ?: JSONArray()).let { a -> (0 until a.length()).map { a.optString(it) } },
                o.optString("weather"), o.optString("roadCondition"))
        }
        val merged = (imported + history(context)).distinctBy { it.id }.sortedByDescending { it.startedAt }.take(300)
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY_HISTORY, JSONArray().apply { merged.forEach { put(toJson(it)) } }.toString()).apply()
        return imported.size
    }

    private fun toJson(r: RideRecord) = JSONObject().put("id", r.id).put("startedAt", r.startedAt)
        .put("duration", r.durationSeconds).put("distance", r.distanceMeters).put("averageSpeed", r.averageSpeedKmh)
        .put("points", JSONArray().apply { r.points.forEach { p -> put(JSONObject().put("lat", p.lat).put("lon", p.lon).put("time", p.time).put("altitude", p.altitude)) } })
        .put("note", r.note).put("photos", JSONArray().apply { r.photoPaths.forEach { put(it) } })
        .put("title", r.title).put("place", r.place).put("tags", JSONArray().apply { r.tags.forEach { put(it) } })
        .put("weather", r.weather).put("roadCondition", r.roadCondition)
}

object RideBackup {
    fun write(context: Context, output: OutputStream) {
        ZipOutputStream(output).use { zip ->
            zip.putNextEntry(ZipEntry("ride_journal.json"))
            zip.write(RideStore.exportJson(context).toByteArray(Charsets.UTF_8))
            zip.closeEntry()
            RideStore.history(context).flatMap { it.photoPaths }.distinct().forEach { path ->
                val file = File(path)
                if (file.isFile && file.canonicalPath.startsWith(context.filesDir.canonicalPath + File.separator)) {
                    zip.putNextEntry(ZipEntry("photos/" + file.name))
                    file.inputStream().use { it.copyTo(zip) }
                    zip.closeEntry()
                }
            }
        }
    }

    fun restore(context: Context, input: InputStream): Int {
        var json: String? = null
        val photoDir = File(context.filesDir, "ride_photos").apply { mkdirs() }
        ZipInputStream(input).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                if (!entry.isDirectory && entry.name == "ride_journal.json") {
                    json = zip.readBytes().toString(Charsets.UTF_8)
                } else if (!entry.isDirectory && entry.name.startsWith("photos/") &&
                    entry.name.substringAfterLast('/').matches(Regex("[A-Za-z0-9._-]{1,120}"))) {
                    val target = File(photoDir, entry.name.substringAfterLast('/'))
                    target.outputStream().use { zip.copyTo(it) }
                }
                zip.closeEntry()
            }
        }
        return RideStore.importJson(context, json ?: error("File backup tidak berisi ride_journal.json"))
    }
}
