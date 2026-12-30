package com.monobeam.wear

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import com.google.android.gms.wearable.MessageEvent
import com.google.android.gms.wearable.Wearable
import com.google.android.gms.wearable.WearableListenerService
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import org.json.JSONArray
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import org.maplibre.android.geometry.LatLng
import kotlin.math.roundToInt

data class WearNavState(
    val navigating: Boolean = false,
    val instruction: String = "Ready when you are",
    val distance: String = "",
    val remaining: String = "",
    val modifier: String = "straight",
    val sessionId: String = "",
    val destination: String = "",
    val etaClock: String = "",
    val remainingDist: String = "",
    val steps: List<String> = emptyList(),
    val syncedWithPhone: Boolean = false,
    val nextTurn: String = "",
    val lanes: String = "",
    val routeTag: String = ""
)

data class WearHandoffEvent(
    val sessionId: String,
    val source: String,
    val destName: String,
    val destLat: Double,
    val destLon: Double
)

object WearSyncRoom {
    private val http = okhttp3.OkHttpClient.Builder()
        .connectTimeout(6, java.util.concurrent.TimeUnit.SECONDS)
        .readTimeout(8, java.util.concurrent.TimeUnit.SECONDS)
        .build()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var pollJob: Job? = null
    private var activeRoom: String = ""
    private var lastPollSec: Long = (System.currentTimeMillis() / 1000L) - 5L
    private val seenIds = LinkedHashSet<String>()

    val incomingHandoff = MutableStateFlow<WearHandoffEvent?>(null)

    fun dismiss() { incomingHandoff.value = null }

    fun sanitize(raw: String): String = raw.trim().lowercase().replace(Regex("[^a-z0-9_-]"), "")

    fun startPolling(roomRaw: String, onRemoteDynamics: ((JSONObject) -> Unit)? = null, onRemoteEnd: () -> Unit) {
        val room = sanitize(roomRaw)
        if (room == activeRoom && pollJob?.isActive == true) return
        pollJob?.cancel()
        activeRoom = room
        if (room.isBlank()) return
        lastPollSec = (System.currentTimeMillis() / 1000L) - 5L
        pollJob = scope.launch {
            while (isActive) {
                runCatching {
                    val req = okhttp3.Request.Builder()
                        .url("https://ntfy.sh/monobeam-sync-$room/json?poll=1&since=$lastPollSec")
                        .get().build()
                    http.newCall(req).execute().use { resp ->
                        val body = resp.body?.string().orEmpty()
                        body.lineSequence().filter { it.isNotBlank() }.forEach { line ->
                            runCatching {
                                val outer = JSONObject(line)
                                val id = outer.optString("id", "")
                                val t = outer.optLong("time", 0L)
                                if (t > lastPollSec) lastPollSec = t
                                if (id.isNotBlank() && seenIds.contains(id)) return@runCatching
                                if (id.isNotBlank()) {
                                    seenIds.add(id)
                                    if (seenIds.size > 60) seenIds.remove(seenIds.first())
                                }
                                if (outer.optString("event") != "message") return@runCatching
                                val p = JSONObject(outer.optString("message", "{}"))
                                val src = p.optString("source", "")
                                if (src.equals("Wear OS", ignoreCase = true)) return@runCatching
                                val action = p.optString("action", "")
                                if (action == "start") {
                                    val lat = p.optDouble("destLat", 0.0)
                                    val lon = p.optDouble("destLon", 0.0)
                                    if (lat != 0.0 || lon != 0.0) {
                                        incomingHandoff.value = WearHandoffEvent(
                                            sessionId = p.optString("sessionId", ""),
                                            source = src.ifBlank { "Other Device" },
                                            destName = p.optString("destName", "Destination"),
                                            destLat = lat,
                                            destLon = lon
                                        )
                                    }
                                } else if (action == "end") {
                                    incomingHandoff.value = null
                                    onRemoteEnd()
                                } else if (action == "dynamics") {
                                    onRemoteDynamics?.invoke(p)
                                }
                            }
                        }
                    }
                }
                delay(3500L)
            }
        }
    }

    fun publishStart(roomRaw: String, sessionId: String, destName: String, destLat: Double, destLon: Double) {
        val room = sanitize(roomRaw)
        if (room.isBlank()) return
        scope.launch {
            runCatching {
                val j = JSONObject().apply {
                    put("action", "start")
                    put("source", "Wear OS")
                    put("sessionId", sessionId)
                    put("destName", destName)
                    put("destLat", destLat)
                    put("destLon", destLon)
                    put("mode", "DRIVE")
                    put("ts", System.currentTimeMillis())
                }.toString()
                val req = okhttp3.Request.Builder()
                    .url("https://ntfy.sh/monobeam-sync-$room")
                    .post(j.toRequestBody("text/plain; charset=utf-8".toMediaType()))
                    .build()
                http.newCall(req).execute().close()
            }
        }
    }

    fun publishEnd(roomRaw: String, sessionId: String) {
        val room = sanitize(roomRaw)
        if (room.isBlank()) return
        scope.launch {
            runCatching {
                val j = JSONObject().apply {
                    put("action", "end")
                    put("source", "Wear OS")
                    put("sessionId", sessionId)
                    put("ts", System.currentTimeMillis())
                }.toString()
                val req = okhttp3.Request.Builder()
                    .url("https://ntfy.sh/monobeam-sync-$room")
                    .post(j.toRequestBody("text/plain; charset=utf-8".toMediaType()))
                    .build()
                http.newCall(req).execute().close()
            }
        }
    }

    fun publishDynamics(roomRaw: String, dynamicsJson: JSONObject) {
        val room = sanitize(roomRaw)
        if (room.isBlank()) return
        scope.launch {
            runCatching {
                val j = JSONObject(dynamicsJson.toString()).apply {
                    put("action", "dynamics")
                    put("source", "Wear OS")
                    put("sessionId", "dyn_${System.currentTimeMillis() / 1000L}")
                    put("ts", System.currentTimeMillis())
                }.toString()
                val req = okhttp3.Request.Builder()
                    .url("https://ntfy.sh/monobeam-sync-$room")
                    .post(j.toRequestBody("text/plain; charset=utf-8".toMediaType()))
                    .build()
                http.newCall(req).execute().close()
            }
        }
    }
}

object WearNavBus {
    val state = MutableStateFlow(WearNavState())
    val syncStatus = MutableStateFlow("")
    val openMapSignal = MutableStateFlow(0)
    val syncedMode = MutableStateFlow<String?>(null)
    val syncedRoute = MutableStateFlow<List<LatLng>>(emptyList())
    val tomTomKey = MutableStateFlow("")
    val voiceCue = MutableStateFlow<Triple<Long, String, Boolean>?>(null)
    @Volatile var mutedSessionId: String = ""
    @Volatile var isActivityVisible: Boolean = false

    fun sendWatchStartToPhone(
        context: Context,
        sessionId: String,
        destName: String,
        destLat: Double,
        destLon: Double,
        mode: String,
        routePts: List<LatLng>
    ) {
        val payload = JSONObject().apply {
            put("sessionId", sessionId)
            put("destName", destName)
            put("destLat", destLat)
            put("destLon", destLon)
            put("mode", mode)
            if (routePts.size >= 3) put("routePoly", encodePolyline(routePts))
        }.toString().toByteArray(Charsets.UTF_8)
        sendToPhone(context, "/monobeam/watch_start_nav", payload)
    }

    fun sendEndNavToPhone(context: Context, sessionId: String) {
        val payload = JSONObject().apply { put("sessionId", sessionId) }.toString().toByteArray(Charsets.UTF_8)
        sendToPhone(context, "/monobeam/end_nav", payload)
    }

    fun sendToPhone(context: Context, path: String, data: ByteArray) {
        runCatching {
            val nc = Wearable.getNodeClient(context)
            val mc = Wearable.getMessageClient(context)
            nc.connectedNodes.addOnSuccessListener { nodes ->
                nodes.forEach { n -> mc.sendMessage(n.id, path, data) }
            }
        }
    }

    fun encodePolyline(points: List<LatLng>): String {
        val sb = StringBuilder()
        var lastLat = 0
        var lastLng = 0
        for (p in points) {
            val lat = (p.latitude * 1e5).roundToInt()
            val lng = (p.longitude * 1e5).roundToInt()
            encodeSigned(lat - lastLat, sb)
            encodeSigned(lng - lastLng, sb)
            lastLat = lat
            lastLng = lng
        }
        return sb.toString()
    }

    private fun encodeSigned(v: Int, sb: StringBuilder) {
        var s = if (v < 0) (v shl 1).inv() else (v shl 1)
        while (s >= 0x20) {
            sb.append(((0x20 or (s and 0x1f)) + 63).toChar())
            s = s ushr 5
        }
        sb.append((s + 63).toChar())
    }
}

class MonoBeamWearListenerService : WearableListenerService() {
    private var bgAudio: WearAudio? = null

    override fun onMessageReceived(messageEvent: MessageEvent) {
        val prefs = getSharedPreferences("monobeam_wear", Context.MODE_PRIVATE)
        when (messageEvent.path) {
            "/monobeam/sync_room" -> {
                val raw = String(messageEvent.data, Charsets.UTF_8)
                runCatching {
                    val room = JSONObject(raw).optString("room", "")
                    getSharedPreferences("monobeam_wear", MODE_PRIVATE).edit().putString("sync_room_code", room).apply()
                    WearSyncRoom.startPolling(room) {
                        WearNavBus.state.value = WearNavState()
                        WearNavBus.syncedRoute.value = emptyList()
                        WearOngoingNavService.stop(this)
                    }
                }
            }
            "/monobeam/home_work" -> {
                val raw = String(messageEvent.data, Charsets.UTF_8)
                runCatching {
                    val o = JSONObject(raw)
                    val p = getSharedPreferences("monobeam_wear", MODE_PRIVATE).edit()
                    if (o.has("homeLat") && o.has("homeLon")) {
                        p.putString("home_name", o.optString("homeName", "Home"))
                        p.putFloat("home_lat", o.getDouble("homeLat").toFloat())
                        p.putFloat("home_lon", o.getDouble("homeLon").toFloat())
                    }
                    if (o.has("workLat") && o.has("workLon")) {
                        p.putString("work_name", o.optString("workName", "Work"))
                        p.putFloat("work_lat", o.getDouble("workLat").toFloat())
                        p.putFloat("work_lon", o.getDouble("workLon").toFloat())
                    }
                    p.apply()
                }
            }
            "/monobeam/end_nav" -> {
                val raw = String(messageEvent.data, Charsets.UTF_8)
                runCatching {
                    val sid = JSONObject(raw).optString("sessionId", "")
                    val cur = WearNavBus.state.value
                    // Only stop watch navigation if synced to the exact same sessionId (never break independent trips!)
                    if (cur.navigating && cur.syncedWithPhone && (sid.isBlank() || cur.sessionId == sid)) {
                        WearNavBus.state.value = WearNavState()
                        WearNavBus.syncedRoute.value = emptyList()
                        WearOngoingNavService.stop(this)
                    }
                }
            }
            "/monobeam/voice_cue" -> {
                val raw = String(messageEvent.data, Charsets.UTF_8)
                runCatching {
                    val o = JSONObject(raw)
                    val text = o.optString("text", "").trim()
                    val chime = o.optString("chime", "TURN").uppercase()
                    val isStart = chime == "ROUTE_READY" || chime == "ARRIVE"
                    if (text.isNotEmpty()) {
                        WearNavBus.voiceCue.value = Triple(System.currentTimeMillis(), text, isStart)
                        if (!WearNavBus.isActivityVisible) {
                            val audio = bgAudio ?: WearAudio(applicationContext).also { bgAudio = it }
                            audio.speakWithChime(text, prefs.getInt("watch_voice_mode", 0), isRouteStart = isStart)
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
                    val sid = o.optString("sessionId", "")
                    val key = o.optString("tomTomKey", "").trim()
                    if (key.isNotEmpty()) {
                        prefs.edit().putString("tomtom_api_key", key).apply()
                        WearNavBus.tomTomKey.value = key
                    }
                    // Respect "Don't show on watch" for this session!
                    if (sid.isNotBlank() && sid == WearNavBus.mutedSessionId) return
                    // If watch is running its own independent session, don't clobber it!
                    val cur = WearNavBus.state.value
                    if (cur.navigating && !cur.syncedWithPhone && cur.sessionId.isNotBlank() && cur.sessionId != sid) return

                    val nav = o.optBoolean("navigating", false)
                    val wasNav = cur.navigating
                    val prevSid = cur.sessionId
                    val instruction = o.optString("instruction", "Continue")
                    val distance = o.optString("distance", "")
                    val remaining = o.optString("remaining", "")
                    val dest = o.optString("destination", cur.destination)
                    val etaClock = o.optString("etaClock", cur.etaClock)
                    val remDist = o.optString("remainingDist", cur.remainingDist)
                    val mode = o.optString("mapMode", "").uppercase()
                    if (mode in setOf("LIGHT", "DARK", "OLED")) {
                        prefs.edit().putString("synced_map_mode", mode).apply()
                        WearNavBus.syncedMode.value = mode
                    }
                    val stepsList = mutableListOf<String>()
                    val sArr = o.optJSONArray("steps")
                    if (sArr != null) {
                        for (i in 0 until sArr.length()) stepsList.add(sArr.optString(i))
                    }

                    val poly = o.optString("routePoly", "")
                    if (poly.isNotBlank()) {
                        val pts = decodePolyline(poly)
                        // Strict zero-straight-line lock: only accept >= 3 road vertices
                        if (pts.size >= 3) WearNavBus.syncedRoute.value = pts
                    } else if (!nav) {
                        WearNavBus.syncedRoute.value = emptyList()
                    }

                    WearNavBus.state.value = WearNavState(
                        navigating = nav,
                        instruction = instruction,
                        distance = distance,
                        remaining = remaining,
                        modifier = o.optString("modifier", "straight"),
                        sessionId = sid.ifBlank { cur.sessionId },
                        destination = dest,
                        etaClock = etaClock,
                        remainingDist = remDist,
                        steps = if (stepsList.isNotEmpty()) stepsList else cur.steps,
                        syncedWithPhone = nav,
                        nextTurn = o.optString("nextTurn", cur.nextTurn),
                        lanes = o.optString("lanes", cur.lanes),
                        routeTag = o.optString("routeTag", cur.routeTag)
                    )

                    if (nav) {
                        WearOngoingNavService.startOrUpdate(this, etaClock.ifBlank { remaining }, instruction)
                    } else {
                        WearOngoingNavService.stop(this)
                    }

                    val autoLaunch = prefs.getBoolean("auto_launch", true)
                    val isNewSession = sid.isNotBlank() && sid != prevSid
                    if (nav && (!wasNav || isNewSession) && autoLaunch) {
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
            .setSmallIcon(android.R.drawable.ic_menu_directions)
            .setContentTitle(if (distance.isNotBlank()) "$distance · MonoBeam" else "MonoBeam Navigation")
            .setContentText(instruction)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_NAVIGATION)
            .setFullScreenIntent(pi, true)
            .setContentIntent(pi)
            .setAutoCancel(true)
            .build()
        runCatching {
            val pm = getSystemService(android.os.PowerManager::class.java)
            @Suppress("DEPRECATION")
            val wl = pm.newWakeLock(
                android.os.PowerManager.SCREEN_BRIGHT_WAKE_LOCK or android.os.PowerManager.ACQUIRE_CAUSES_WAKEUP,
                "monobeam:wear_nav_wake"
            )
            wl.acquire(4000L)
        }
        runCatching { nm.notify(1001, notif) }
        runCatching { startActivity(launchIntent) }
    }

    private fun decodePolyline(encoded: String): List<LatLng> {
        val out = ArrayList<LatLng>()
        var index = 0
        val len = encoded.length
        var lat = 0
        var lng = 0
        while (index < len) {
            var b: Int
            var shift = 0
            var result = 0
            do {
                if (index >= len) break
                b = encoded[index++].code - 63
                result = result or ((b and 0x1f) shl shift)
                shift += 5
            } while (b >= 0x20)
            lat += if ((result and 1) != 0) (result shr 1).inv() else (result shr 1)
            shift = 0
            result = 0
            do {
                if (index >= len) break
                b = encoded[index++].code - 63
                result = result or ((b and 0x1f) shl shift)
                shift += 5
            } while (b >= 0x20)
            lng += if ((result and 1) != 0) (result shr 1).inv() else (result shr 1)
            out.add(LatLng(lat / 1e5, lng / 1e5))
        }
        return out
    }
}
