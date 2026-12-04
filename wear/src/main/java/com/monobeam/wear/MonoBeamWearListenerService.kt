package com.monobeam.wear

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import com.google.android.gms.wearable.MessageEvent
import com.google.android.gms.wearable.WearableListenerService
import kotlinx.coroutines.flow.MutableStateFlow
import org.json.JSONArray
import org.json.JSONObject
import org.maplibre.android.geometry.LatLng

data class WearNavState(
    val navigating: Boolean = false,
    val instruction: String = "Ready when you are",
    val distance: String = "",
    val remaining: String = "",
    val modifier: String = "straight"
)

object WearNavBus {
    val state = MutableStateFlow(WearNavState())
    val syncStatus = MutableStateFlow("")
    val openMapSignal = MutableStateFlow(0)
    val syncedMode = MutableStateFlow<String?>(null)
    val syncedRoute = MutableStateFlow<List<LatLng>>(emptyList())
    val voiceCue = MutableStateFlow<Triple<Long, String, Boolean>?>(null)
    @Volatile var isActivityVisible: Boolean = false
}

class MonoBeamWearListenerService : WearableListenerService() {
    private var bgAudio: WearAudio? = null
    override fun onMessageReceived(messageEvent: MessageEvent) {
        val prefs = getSharedPreferences("monobeam_wear", Context.MODE_PRIVATE)
        when (messageEvent.path) {
            "/monobeam/voice_cue" -> {
                val raw = String(messageEvent.data, Charsets.UTF_8)
                runCatching {
                    val o = JSONObject(raw)
                    val text = o.optString("text", "").trim()
                    val chime = o.optString("chime", "TURN").uppercase()
                    val isStart = chime == "ROUTE_READY"
                    if (text.isNotBlank()) {
                        if (WearNavBus.isActivityVisible) {
                            WearNavBus.voiceCue.value = Triple(System.currentTimeMillis(), text, isStart)
                        } else {
                            val mode = prefs.getInt("watch_voice_mode", 0)
                            val audio = bgAudio ?: WearAudio(applicationContext).also { bgAudio = it }
                            audio.speakWithChime(text, mode, isRouteStart = isStart)
                        }
                    }
                }
            }
            "/monobeam/mode_sync" -> {
                val raw = String(messageEvent.data, Charsets.UTF_8)
                runCatching {
                    val mode = JSONObject(raw).optString("mapMode", "").uppercase()
                    if (mode in setOf("LIGHT", "DARK", "OLED")) {
                        prefs.edit().putString("synced_map_mode", mode).apply()
                        WearNavBus.syncedMode.value = mode
                    }
                }
            }
            "/monobeam/nav_update" -> {
                val raw = String(messageEvent.data, Charsets.UTF_8)
                runCatching {
                    val o = JSONObject(raw)
                    val nav = o.optBoolean("navigating", false)
                    val wasNav = WearNavBus.state.value.navigating
                    val instruction = o.optString("instruction", "Continue")
                    val distance = o.optString("distance", "")
                    val mode = o.optString("mapMode", "").uppercase()
                    if (mode in setOf("LIGHT", "DARK", "OLED")) {
                        prefs.edit().putString("synced_map_mode", mode).apply()
                        WearNavBus.syncedMode.value = mode
                    }
                    val poly = o.optString("routePoly", "")
                    if (poly.isNotBlank()) {
                        val pts = decodePolyline(poly)
                        if (pts.size >= 2) WearNavBus.syncedRoute.value = pts
                    } else {
                        val routeArr = o.optJSONArray("routePts")
                        if (routeArr != null && routeArr.length() >= 2) {
                            val pts = (0 until routeArr.length()).mapNotNull { i ->
                                val pair = routeArr.optJSONArray(i)
                                if (pair != null && pair.length() >= 2) LatLng(pair.getDouble(0), pair.getDouble(1)) else null
                            }
                            if (pts.size >= 2) WearNavBus.syncedRoute.value = pts
                        } else if (!nav) {
                            WearNavBus.syncedRoute.value = emptyList()
                        }
                    }
                    WearNavBus.state.value = WearNavState(
                        navigating = nav,
                        instruction = instruction,
                        distance = distance,
                        remaining = o.optString("remaining", ""),
                        modifier = o.optString("modifier", "straight")
                    )
                    val autoLaunch = prefs.getBoolean("auto_launch", true)
                    if (nav && !wasNav && autoLaunch) {
                        WearNavBus.openMapSignal.value++
                        wakeWatchForNavigation(distance, instruction, mode.ifBlank { prefs.getString("synced_map_mode", "DARK") ?: "DARK" })
                    }
                }
            }
            "/monobeam/offline_manifest" -> {
                val raw = String(messageEvent.data, Charsets.UTF_8)
                prefs.edit().putString("offline_manifest_json", raw).apply()
                val count = runCatching { JSONArray(raw).length() }.getOrDefault(0)
                val msg = if (count > 0) "Waiting for charger + Wi-Fi ($count map(s))"
                else "No offline maps queued"
                prefs.edit().putString("watch_sync_summary", msg).apply()
                WearNavBus.syncStatus.value = msg
                WearOfflineSyncWorker.enqueueWhenChargingOnWifi(this)
            }
        }
    }

    private fun wakeWatchForNavigation(distance: String, instruction: String, mapMode: String) {
        val channelId = "monobeam_wear_nav"
        val nm = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            nm.createNotificationChannel(
                NotificationChannel(channelId, "MonoBeam navigation", NotificationManager.IMPORTANCE_HIGH)
            )
        }
        val launchIntent = Intent(this, WearMainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            putExtra("open_map", true)
            putExtra("map_mode", mapMode)
        }
        val pi = PendingIntent.getActivity(
            this, 101, launchIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val notif = NotificationCompat.Builder(this, channelId)
            .setSmallIcon(android.R.drawable.ic_menu_compass)
            .setContentTitle(if (distance.isNotBlank()) "$distance · MonoBeam" else "MonoBeam Navigation")
            .setContentText(instruction)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_NAVIGATION)
            .setFullScreenIntent(pi, true)
            .setContentIntent(pi)
            .setAutoCancel(true)
            .build()
        runCatching { nm.notify(2001, notif) }
        runCatching { startActivity(launchIntent) }
    }

    override fun onDestroy() {
        runCatching { bgAudio?.release() }
        bgAudio = null
        super.onDestroy()
    }

    private fun decodePolyline(encoded: String): List<LatLng> {
        val result = ArrayList<LatLng>(encoded.length / 4)
        var index = 0
        var lat = 0
        var lng = 0
        val len = encoded.length
        while (index < len) {
            var b: Int
            var shift = 0
            var res = 0
            do {
                b = encoded[index++].code - 63
                res = res or ((b and 0x1f) shl shift)
                shift += 5
            } while (b >= 0x20 && index < len)
            val dlat = if ((res and 1) != 0) (res shr 1).inv() else (res shr 1)
            lat += dlat

            shift = 0
            res = 0
            while (index < len) {
                b = encoded[index++].code - 63
                res = res or ((b and 0x1f) shl shift)
                shift += 5
                if (b < 0x20) break
            }
            val dlng = if ((res and 1) != 0) (res shr 1).inv() else (res shr 1)
            lng += dlng
            result.add(LatLng(lat / 1e5, lng / 1e5))
        }
        return result
    }
}
