package com.monobeam.app.nav

import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.util.concurrent.TimeUnit

data class SyncHandoffEvent(
    val sessionId: String,
    val source: String,
    val destName: String,
    val destLat: Double,
    val destLon: Double,
    val mode: String,
    val ts: Long
)

object SyncRoomManager {
    private val http = OkHttpClient.Builder()
        .connectTimeout(6, TimeUnit.SECONDS)
        .readTimeout(8, TimeUnit.SECONDS)
        .build()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var pollJob: Job? = null
    private var activeRoom: String = ""
    private var lastPollSec: Long = (System.currentTimeMillis() / 1000L) - 5L
    private val seenIds = LinkedHashSet<String>()

    private val _incomingHandoff = MutableStateFlow<SyncHandoffEvent?>(null)
    val incomingHandoff: StateFlow<SyncHandoffEvent?> = _incomingHandoff.asStateFlow()

    fun sanitizeRoom(raw: String): String =
        raw.trim().lowercase().replace(Regex("[^a-z0-9_-]"), "")

    fun dismissHandoff() {
        _incomingHandoff.value = null
    }

    fun startPolling(roomRaw: String, onRemoteEnd: (String) -> Unit) {
        val room = sanitizeRoom(roomRaw)
        if (room == activeRoom && pollJob?.isActive == true) return
        pollJob?.cancel()
        activeRoom = room
        if (room.isBlank()) return
        lastPollSec = (System.currentTimeMillis() / 1000L) - 5L
        pollJob = scope.launch {
            while (isActive) {
                runCatching {
                    val url = "https://ntfy.sh/monobeam-sync-$room/json?poll=1&since=$lastPollSec"
                    val req = Request.Builder().url(url).get().build()
                    http.newCall(req).execute().use { resp ->
                        val body = resp.body?.string().orEmpty()
                        if (body.isNotBlank()) {
                            body.lineSequence().filter { it.isNotBlank() }.forEach { line ->
                                runCatching {
                                    val outer = JSONObject(line)
                                    val id = outer.optString("id", "")
                                    val t = outer.optLong("time", 0L)
                                    if (t > lastPollSec) lastPollSec = t
                                    if (id.isNotBlank() && seenIds.contains(id)) return@runCatching
                                    if (id.isNotBlank()) {
                                        seenIds.add(id)
                                        if (seenIds.size > 100) seenIds.remove(seenIds.first())
                                    }
                                    if (outer.optString("event") != "message") return@runCatching
                                    val payload = JSONObject(outer.optString("message", "{}"))
                                    val source = payload.optString("source", "")
                                    if (source.equals("Android", ignoreCase = true)) return@runCatching
                                    val action = payload.optString("action", "")
                                    val sid = payload.optString("sessionId", "")
                                    if (action == "start") {
                                        val ev = SyncHandoffEvent(
                                            sessionId = sid,
                                            source = source.ifBlank { "Other Device" },
                                            destName = payload.optString("destName", "Destination"),
                                            destLat = payload.optDouble("destLat", 0.0),
                                            destLon = payload.optDouble("destLon", 0.0),
                                            mode = payload.optString("mode", "DRIVE"),
                                            ts = payload.optLong("ts", System.currentTimeMillis())
                                        )
                                        if (ev.destLat != 0.0 || ev.destLon != 0.0) {
                                            _incomingHandoff.value = ev
                                        }
                                    } else if (action == "end") {
                                        _incomingHandoff.value = null
                                        onRemoteEnd(sid)
                                    }
                                }
                            }
                        }
                    }
                }
                delay(3000L)
            }
        }
    }

    fun publishStart(roomRaw: String, sessionId: String, destName: String, destLat: Double, destLon: Double, mode: String) {
        val room = sanitizeRoom(roomRaw)
        if (room.isBlank()) return
        scope.launch {
            runCatching {
                val json = JSONObject().apply {
                    put("action", "start")
                    put("source", "Android")
                    put("sessionId", sessionId)
                    put("destName", destName)
                    put("destLat", destLat)
                    put("destLon", destLon)
                    put("mode", mode)
                    put("ts", System.currentTimeMillis())
                }.toString()
                val req = Request.Builder()
                    .url("https://ntfy.sh/monobeam-sync-$room")
                    .post(json.toRequestBody("text/plain; charset=utf-8".toMediaType()))
                    .build()
                http.newCall(req).execute().close()
            }
        }
    }

    fun publishEnd(roomRaw: String, sessionId: String) {
        val room = sanitizeRoom(roomRaw)
        if (room.isBlank()) return
        scope.launch {
            runCatching {
                val json = JSONObject().apply {
                    put("action", "end")
                    put("source", "Android")
                    put("sessionId", sessionId)
                    put("ts", System.currentTimeMillis())
                }.toString()
                val req = Request.Builder()
                    .url("https://ntfy.sh/monobeam-sync-$room")
                    .post(json.toRequestBody("text/plain; charset=utf-8".toMediaType()))
                    .build()
                http.newCall(req).execute().close()
            }
        }
    }
}
