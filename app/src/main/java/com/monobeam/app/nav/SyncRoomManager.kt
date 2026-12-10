package com.monobeam.app.nav

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothManager
import android.content.Context
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.NetworkInterface
import java.util.UUID
import java.util.concurrent.TimeUnit

data class SyncHandoffEvent(
    val sessionId: String,
    val source: String,
    val destName: String,
    val destLat: Double,
    val destLon: Double,
    val mode: String,
    val ts: Long,
    val transport: String = "Sync Room"
)

object SyncRoomManager {
    private const val LAN_PORT = 47891
    private val SPP_UUID: UUID = UUID.fromString("00001101-0000-1000-8000-00805F9B34FB")

    private val http = OkHttpClient.Builder()
        .connectTimeout(6, TimeUnit.SECONDS)
        .readTimeout(8, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .build()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var pollJob: Job? = null
    private var lanJob: Job? = null
    private var btJob: Job? = null
    private var activeRoom: String = ""
    private var lastPollSec: Long = (System.currentTimeMillis() / 1000L) - 5L
    private val seenIds = LinkedHashSet<String>()
    private val seenSessionActions = LinkedHashSet<String>()

    private val _incomingHandoff = MutableStateFlow<SyncHandoffEvent?>(null)
    val incomingHandoff: StateFlow<SyncHandoffEvent?> = _incomingHandoff.asStateFlow()

    fun sanitizeRoom(raw: String): String =
        raw.trim().lowercase().replace(Regex("[^a-z0-9_-]"), "")

    fun dismissHandoff() {
        _incomingHandoff.value = null
    }

    private fun handlePayload(
        payload: JSONObject,
        transport: String,
        onWatchAutoStart: ((SyncHandoffEvent) -> Unit)?,
        onRemoteEnd: (String) -> Unit,
        onRemoteDynamics: ((JSONObject) -> Unit)? = null
    ) {
        val source = payload.optString("source", "")
        if (source.equals("Android", ignoreCase = true)) return
        val action = payload.optString("action", "")
        val sid = payload.optString("sessionId", "")
        val dedupeKey = "$sid:$action"
        synchronized(seenSessionActions) {
            if (sid.isNotBlank() && seenSessionActions.contains(dedupeKey)) return
            if (sid.isNotBlank()) {
                seenSessionActions.add(dedupeKey)
                if (seenSessionActions.size > 80) seenSessionActions.remove(seenSessionActions.first())
            }
        }
        if (action == "start") {
            val ev = SyncHandoffEvent(
                sessionId = sid,
                source = source.ifBlank { "Other Device" },
                destName = payload.optString("destName", "Destination"),
                destLat = payload.optDouble("destLat", 0.0),
                destLon = payload.optDouble("destLon", 0.0),
                mode = payload.optString("mode", "DRIVE"),
                ts = payload.optLong("ts", System.currentTimeMillis()),
                transport = transport
            )
            if (ev.destLat != 0.0 || ev.destLon != 0.0) {
                if (source.equals("Wear OS", ignoreCase = true) && onWatchAutoStart != null) {
                    onWatchAutoStart(ev)
                } else {
                    _incomingHandoff.value = ev
                }
            }
        } else if (action == "end") {
            _incomingHandoff.value = null
            onRemoteEnd(sid)
        } else if (action == "dynamics") {
            onRemoteDynamics?.invoke(payload)
        }
    }

    fun startAllTransports(
        context: Context,
        roomRaw: String,
        onWatchAutoStart: ((SyncHandoffEvent) -> Unit)? = null,
        onRemoteEnd: (String) -> Unit,
        onRemoteDynamics: ((JSONObject) -> Unit)? = null
    ) {
        startPolling(roomRaw, onWatchAutoStart, onRemoteEnd, onRemoteDynamics)
        startLanListener(onWatchAutoStart, onRemoteEnd, onRemoteDynamics)
        startBluetoothListener(context, onWatchAutoStart, onRemoteEnd, onRemoteDynamics)
    }

    fun startPolling(
        roomRaw: String,
        onWatchAutoStart: ((SyncHandoffEvent) -> Unit)? = null,
        onRemoteEnd: (String) -> Unit,
        onRemoteDynamics: ((JSONObject) -> Unit)? = null
    ) {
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
                                    handlePayload(payload, "Internet", onWatchAutoStart, onRemoteEnd, onRemoteDynamics)
                                }
                            }
                        }
                    }
                }
                delay(3000L)
            }
        }
    }

    private fun startLanListener(
        onWatchAutoStart: ((SyncHandoffEvent) -> Unit)?,
        onRemoteEnd: (String) -> Unit,
        onRemoteDynamics: ((JSONObject) -> Unit)? = null
    ) {
        if (lanJob?.isActive == true) return
        lanJob = scope.launch {
            runCatching {
                val sock = DatagramSocket(null).apply {
                    reuseAddress = true
                    broadcast = true
                    bind(java.net.InetSocketAddress(LAN_PORT))
                }
                val buf = ByteArray(2048)
                while (isActive) {
                    val pkt = DatagramPacket(buf, buf.size)
                    runCatching {
                        sock.receive(pkt)
                        val txt = String(pkt.data, 0, pkt.length, Charsets.UTF_8).trim()
                        if (txt.startsWith("{")) {
                            val payload = JSONObject(txt)
                            handlePayload(payload, "Local Hotspot", onWatchAutoStart, onRemoteEnd, onRemoteDynamics)
                        }
                    }
                }
                runCatching { sock.close() }
            }
        }
    }

    @SuppressLint("MissingPermission")
    private fun startBluetoothListener(
        context: Context,
        onWatchAutoStart: ((SyncHandoffEvent) -> Unit)?,
        onRemoteEnd: (String) -> Unit,
        onRemoteDynamics: ((JSONObject) -> Unit)? = null
    ) {
        if (btJob?.isActive == true) return
        btJob = scope.launch {
            runCatching {
                val mgr = context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
                val adapter: BluetoothAdapter = mgr?.adapter ?: return@runCatching
                if (!adapter.isEnabled) return@runCatching
                val server = adapter.listenUsingInsecureRfcommWithServiceRecord("MonoBeamSync", SPP_UUID)
                while (isActive) {
                    runCatching {
                        val client = server.accept()
                        client.use { sock ->
                            val reader = BufferedReader(InputStreamReader(sock.inputStream, Charsets.UTF_8))
                            val line = reader.readLine()?.trim().orEmpty()
                            if (line.startsWith("{")) {
                                handlePayload(JSONObject(line), "Bluetooth", onWatchAutoStart, onRemoteEnd, onRemoteDynamics)
                            }
                        }
                    }
                }
                runCatching { server.close() }
            }
        }
    }

    private fun broadcastLan(jsonStr: String) {
        runCatching {
            val data = jsonStr.toByteArray(Charsets.UTF_8)
            DatagramSocket().use { sock ->
                sock.broadcast = true
                runCatching {
                    sock.send(DatagramPacket(data, data.size, InetAddress.getByName("255.255.255.255"), LAN_PORT))
                }
                val ifaces = NetworkInterface.getNetworkInterfaces()
                while (ifaces != null && ifaces.hasMoreElements()) {
                    val ni = ifaces.nextElement()
                    if (ni.isLoopback || !ni.isUp) continue
                    for (ia in ni.interfaceAddresses.orEmpty()) {
                        val bcast = ia.broadcast ?: continue
                        runCatching {
                            sock.send(DatagramPacket(data, data.size, bcast, LAN_PORT))
                        }
                    }
                }
            }
        }
    }

    @SuppressLint("MissingPermission")
    private fun sendBluetoothToPaired(context: Context, jsonStr: String) {
        runCatching {
            val mgr = context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
            val adapter = mgr?.adapter ?: return
            if (!adapter.isEnabled) return
            val line = (jsonStr + "\n").toByteArray(Charsets.UTF_8)
            for (dev in adapter.bondedDevices.orEmpty()) {
                val name = dev.name.orEmpty().lowercase()
                if (name.contains("lumia") || name.contains("windows") || name.contains("nokia") || name.contains("phone")) {
                    runCatching {
                        dev.createInsecureRfcommSocketToServiceRecord(SPP_UUID).use { sock ->
                            sock.connect()
                            sock.outputStream.write(line)
                            sock.outputStream.flush()
                        }
                    }
                }
            }
        }
    }

    fun publishStart(context: Context, roomRaw: String, sessionId: String, destName: String, destLat: Double, destLon: Double, mode: String) {
        val room = sanitizeRoom(roomRaw)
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
        scope.launch {
            broadcastLan(json)
            sendBluetoothToPaired(context, json)
            if (room.isNotBlank()) {
                runCatching {
                    val req = Request.Builder()
                        .url("https://ntfy.sh/monobeam-sync-$room")
                        .post(json.toRequestBody("text/plain; charset=utf-8".toMediaType()))
                        .build()
                    http.newCall(req).execute().close()
                }
            }
        }
    }

    fun publishEnd(context: Context, roomRaw: String, sessionId: String) {
        val room = sanitizeRoom(roomRaw)
        val json = JSONObject().apply {
            put("action", "end")
            put("source", "Android")
            put("sessionId", sessionId)
            put("ts", System.currentTimeMillis())
        }.toString()
        scope.launch {
            broadcastLan(json)
            sendBluetoothToPaired(context, json)
            if (room.isNotBlank()) {
                runCatching {
                    val req = Request.Builder()
                        .url("https://ntfy.sh/monobeam-sync-$room")
                        .post(json.toRequestBody("text/plain; charset=utf-8".toMediaType()))
                        .build()
                    http.newCall(req).execute().close()
                }
            }
        }
    }

    fun publishDynamics(context: Context, roomRaw: String, dynamicsPayload: JSONObject) {
        val room = sanitizeRoom(roomRaw)
        val jsonObj = JSONObject(dynamicsPayload.toString()).apply {
            put("action", "dynamics")
            put("source", "Android")
            put("sessionId", "dyn_${System.currentTimeMillis() / 1000L}")
            put("ts", System.currentTimeMillis())
        }
        val json = jsonObj.toString()
        scope.launch {
            broadcastLan(json)
            sendBluetoothToPaired(context, json)
            if (room.isNotBlank()) {
                runCatching {
                    val req = Request.Builder()
                        .url("https://ntfy.sh/monobeam-sync-$room")
                        .post(json.toRequestBody("text/plain; charset=utf-8".toMediaType()))
                        .build()
                    http.newCall(req).execute().close()
                }
            }
        }
    }
}
