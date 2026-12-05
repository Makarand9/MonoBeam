package com.monobeam.app.data

import android.content.ContentValues
import android.content.Context
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

data class TimelineEntry(
    val id: String,
    val startMs: Long,
    val endMs: Long,
    val placeName: String,
    val cityName: String,
    val lat: Double,
    val lon: Double,
    val distanceKm: Double,
    val durationMin: Int,
    val mode: String,
    val avgSpeedKmh: Int,
    val oledMinutes: Int,
    val summary: String,
    val note: String = ""
)

data class FuelFillUp(
    val id: String,
    val timestampMs: Long,
    val odometerKm: Double,
    val liters: Double,
    val totalCostInr: Double
)

class TimelineStore(private val context: Context) {
    private val prefs = context.getSharedPreferences("monobeam_timeline_prefs", Context.MODE_PRIVATE)
    private val storeFile = File(context.filesDir, "monobeam_timeline.json")
    private val fuelFile = File(context.filesDir, "monobeam_fuel.json")

    private val _entries = MutableStateFlow<List<TimelineEntry>>(loadEntries())
    val entries: StateFlow<List<TimelineEntry>> = _entries.asStateFlow()

    private val _fuelLogs = MutableStateFlow<List<FuelFillUp>>(loadFuelLogs())
    val fuelLogs: StateFlow<List<FuelFillUp>> = _fuelLogs.asStateFlow()

    private val _enabled = MutableStateFlow(prefs.getBoolean("timeline_enabled", true))
    val enabled: StateFlow<Boolean> = _enabled.asStateFlow()

    fun setEnabled(on: Boolean) {
        _enabled.value = on
        prefs.edit().putBoolean("timeline_enabled", on).apply()
    }

    fun addFuelFillUp(odometerKm: Double, liters: Double, totalCostInr: Double) {
        if (odometerKm <= 0.0 || liters <= 0.0 || totalCostInr <= 0.0) return
        val item = FuelFillUp(
            id = UUID.randomUUID().toString(),
            timestampMs = System.currentTimeMillis(),
            odometerKm = odometerKm,
            liters = liters,
            totalCostInr = totalCostInr
        )
        val next = (listOf(item) + _fuelLogs.value).sortedByDescending { it.odometerKm }.take(500)
        _fuelLogs.value = next
        saveFuelLogs(next)
    }

    fun deleteFuelFillUp(id: String) {
        val next = _fuelLogs.value.filterNot { it.id == id }
        _fuelLogs.value = next
        saveFuelLogs(next)
    }

    fun recordTrip(
        placeName: String,
        subtitle: String,
        lat: Double,
        lon: Double,
        distanceKm: Double,
        durationMin: Int,
        mode: TravelMode,
        startMs: Long,
        endMs: Long,
        oledMinutes: Int = 0
    ) {
        if (!_enabled.value) return
        val cleanName = placeName.ifBlank { "Destination" }
        val city = extractCity(subtitle, cleanName)
        val safeDur = durationMin.coerceAtLeast(1)
        val avgSpd = if (distanceKm > 0.1) ((distanceKm / (safeDur / 60.0)).toInt()).coerceIn(1, 160) else 0
        val verb = when (mode) {
            TravelMode.DRIVE -> "Drove"
            TravelMode.BIKE -> "Rode"
            TravelMode.WALK -> "Walked"
        }
        val summary = String.format(
            Locale.US,
            "%s %.1f km to %s in %d min · avg %d km/h",
            verb, distanceKm, cleanName, safeDur, avgSpd
        )
        val entry = TimelineEntry(
            id = UUID.randomUUID().toString(),
            startMs = startMs,
            endMs = endMs,
            placeName = cleanName,
            cityName = city,
            lat = lat,
            lon = lon,
            distanceKm = distanceKm,
            durationMin = safeDur,
            mode = mode.name,
            avgSpeedKmh = avgSpd,
            oledMinutes = oledMinutes.coerceAtLeast(0),
            summary = summary
        )
        val next = (listOf(entry) + _entries.value).take(2000)
        _entries.value = next
        saveEntries(next)
    }

    fun updateNote(id: String, note: String) {
        val next = _entries.value.map { if (it.id == id) it.copy(note = note.trim()) else it }
        _entries.value = next
        saveEntries(next)
    }

    fun deleteEntry(id: String) {
        val next = _entries.value.filterNot { it.id == id }
        _entries.value = next
        saveEntries(next)
    }

    fun deleteDay(dayKey: String): Int {
        val df = SimpleDateFormat("yyyy-MM-dd", Locale.US)
        val before = _entries.value.size
        val next = _entries.value.filterNot { df.format(Date(it.startMs)) == dayKey }
        _entries.value = next
        saveEntries(next)
        return before - next.size
    }

    fun manualDeleteOlderThan(months: Int): Int {
        val cutoff = System.currentTimeMillis() - (months.toLong() * 30L * 24L * 3600L * 1000L)
        val before = _entries.value.size
        val next = _entries.value.filter { it.endMs >= cutoff }
        _entries.value = next
        saveEntries(next)
        return before - next.size
    }

    private fun extractCity(subtitle: String, fallback: String): String {
        val parts = subtitle.split(",").map { it.trim() }.filter { it.isNotBlank() && !it.startsWith("Synced") && !it.contains("away") }
        return when {
            parts.size >= 2 -> parts[parts.size - 2]
            parts.size == 1 -> parts[0]
            else -> fallback
        }.take(32)
    }

    fun exportToDownloads(format: String): String {
        val stamp = SimpleDateFormat("yyyyMMdd_HHmm", Locale.US).format(Date())
        val isGpx = format.equals("gpx", ignoreCase = true)
        val fileName = if (isGpx) "MonoBeam_Timeline_$stamp.gpx" else "MonoBeam_Timeline_$stamp.json"
        val mime = if (isGpx) "application/gpx+xml" else "application/json"
        val content = if (isGpx) buildGpx(_entries.value) else buildJsonString(_entries.value)

        return runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val cv = ContentValues().apply {
                    put(MediaStore.MediaColumns.DISPLAY_NAME, fileName)
                    put(MediaStore.MediaColumns.MIME_TYPE, mime)
                    put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
                }
                val uri = context.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, cv)
                    ?: return@runCatching "Export failed"
                context.contentResolver.openOutputStream(uri)?.use { it.write(content.toByteArray(Charsets.UTF_8)) }
                "Saved to Downloads/$fileName"
            } else {
                val out = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), fileName)
                out.writeText(content, Charsets.UTF_8)
                "Saved to Downloads/$fileName"
            }
        }.getOrElse { "Saved locally ($fileName)" }
    }

    private fun buildGpx(list: List<TimelineEntry>): String {
        val iso = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US)
        val sb = StringBuilder()
        sb.appendLine("<?xml version=\"1.0\" encoding=\"UTF-8\"?>")
        sb.appendLine("<gpx version=\"1.1\" creator=\"MonoBeam\">")
        list.forEach { e ->
            val safeName = e.placeName.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
            val safeDesc = (e.summary + if (e.note.isNotBlank()) " · ${e.note}" else "").replace("&", "&amp;").replace("<", "&lt;")
            sb.appendLine("  <wpt lat=\"${e.lat}\" lon=\"${e.lon}\">")
            sb.appendLine("    <time>${iso.format(Date(e.startMs))}</time>")
            sb.appendLine("    <name>$safeName</name>")
            sb.appendLine("    <desc>$safeDesc</desc>")
            sb.appendLine("  </wpt>")
        }
        sb.appendLine("</gpx>")
        return sb.toString()
    }

    private fun buildJsonString(list: List<TimelineEntry>): String {
        val arr = JSONArray()
        list.forEach { e ->
            arr.put(JSONObject().apply {
                put("id", e.id)
                put("startMs", e.startMs)
                put("endMs", e.endMs)
                put("placeName", e.placeName)
                put("cityName", e.cityName)
                put("lat", e.lat)
                put("lon", e.lon)
                put("distanceKm", e.distanceKm)
                put("durationMin", e.durationMin)
                put("mode", e.mode)
                put("avgSpeedKmh", e.avgSpeedKmh)
                put("oledMinutes", e.oledMinutes)
                put("summary", e.summary)
                put("note", e.note)
            })
        }
        return arr.toString(2)
    }

    private fun saveEntries(list: List<TimelineEntry>) {
        runCatching { storeFile.writeText(buildJsonString(list), Charsets.UTF_8) }
    }

    private fun loadEntries(): List<TimelineEntry> {
        if (!storeFile.exists()) return emptyList()
        return runCatching {
            val arr = JSONArray(storeFile.readText(Charsets.UTF_8))
            (0 until arr.length()).mapNotNull { i ->
                val o = arr.optJSONObject(i) ?: return@mapNotNull null
                TimelineEntry(
                    id = o.optString("id", UUID.randomUUID().toString()),
                    startMs = o.optLong("startMs", 0L),
                    endMs = o.optLong("endMs", 0L),
                    placeName = o.optString("placeName", "Place"),
                    cityName = o.optString("cityName", ""),
                    lat = o.optDouble("lat", 0.0),
                    lon = o.optDouble("lon", 0.0),
                    distanceKm = o.optDouble("distanceKm", 0.0),
                    durationMin = o.optInt("durationMin", 1),
                    mode = o.optString("mode", "DRIVE"),
                    avgSpeedKmh = o.optInt("avgSpeedKmh", 0),
                    oledMinutes = o.optInt("oledMinutes", 0),
                    summary = o.optString("summary", ""),
                    note = o.optString("note", "")
                )
            }
        }.getOrDefault(emptyList())
    }

    private fun saveFuelLogs(list: List<FuelFillUp>) {
        runCatching {
            val arr = JSONArray()
            list.forEach { f ->
                arr.put(JSONObject().apply {
                    put("id", f.id)
                    put("timestampMs", f.timestampMs)
                    put("odometerKm", f.odometerKm)
                    put("liters", f.liters)
                    put("totalCostInr", f.totalCostInr)
                })
            }
            fuelFile.writeText(arr.toString(2), Charsets.UTF_8)
        }
    }

    private fun loadFuelLogs(): List<FuelFillUp> {
        if (!fuelFile.exists()) return emptyList()
        return runCatching {
            val arr = JSONArray(fuelFile.readText(Charsets.UTF_8))
            (0 until arr.length()).mapNotNull { i ->
                val o = arr.optJSONObject(i) ?: return@mapNotNull null
                FuelFillUp(
                    id = o.optString("id", UUID.randomUUID().toString()),
                    timestampMs = o.optLong("timestampMs", 0L),
                    odometerKm = o.optDouble("odometerKm", 0.0),
                    liters = o.optDouble("liters", 0.0),
                    totalCostInr = o.optDouble("totalCostInr", 0.0)
                )
            }
        }.getOrDefault(emptyList())
    }
}
