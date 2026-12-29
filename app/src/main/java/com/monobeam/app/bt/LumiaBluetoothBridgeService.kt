package com.monobeam.app.bt

import android.Manifest
import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothServerSocket
import android.bluetooth.BluetoothSocket
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.monobeam.app.ui.MainActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.IOException
import java.util.UUID
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

data class BluetoothBridgeState(
    val running: Boolean = false,
    val connectedDevices: List<String> = emptyList(),
    val requestCount: Int = 0,
    val bytesSent: Long = 0L,
    val statusMessage: String = "Off"
)

/**
 * Universal Bluetooth Classic RFCOMM HTTP/Stream Bridge Service.
 * Shares this Android phone's internet (4G/5G/Wi-Fi) with ANY paired Lumia / Windows 10 Mobile
 * device running MonoBeam — never locked to a single device or MAC address.
 * Supports concurrent/sequential clients and streams search, routing, live tiles, and offline packs.
 */
class LumiaBluetoothBridgeService : Service() {

    companion object {
        val BRIDGE_UUID: UUID = UUID.fromString("8f6e1c40-5b2a-4d9f-9a11-7e3b2c4d5e6f")
        const val SERVICE_NAME = "MonoBeamBridge"
        private const val CHANNEL_ID = "monobeam_bt_bridge"
        private const val NOTIF_ID = 4102

        private val MAGIC = byteArrayOf('M'.code.toByte(), 'B'.code.toByte(), 'B'.code.toByte(), 'T'.code.toByte())
        private const val MSG_HTTP_GET: Byte = 1
        private const val MSG_HTTP_POST: Byte = 2
        private const val MSG_PING: Byte = 3
        private const val MSG_CHUNK: Byte = 10
        private const val MSG_END: Byte = 11
        private const val MSG_ERR: Byte = 12

        const val ACTION_START = "com.monobeam.app.bt.START_BRIDGE"
        const val ACTION_STOP = "com.monobeam.app.bt.STOP_BRIDGE"

        private val _state = MutableStateFlow(BluetoothBridgeState())
        val state: StateFlow<BluetoothBridgeState> = _state.asStateFlow()

        fun start(context: Context) {
            val intent = Intent(context, LumiaBluetoothBridgeService::class.java).apply {
                action = ACTION_START
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        fun stop(context: Context) {
            val intent = Intent(context, LumiaBluetoothBridgeService::class.java).apply {
                action = ACTION_STOP
            }
            context.startService(intent)
        }

        fun hasBluetoothPermission(context: Context): Boolean {
            return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED
            } else {
                true
            }
        }
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val activeSockets = CopyOnWriteArrayList<BluetoothSocket>()
    private val connectedNames = CopyOnWriteArrayList<String>()
    private val reqCounter = AtomicInteger(0)
    private val bytesCounter = AtomicLong(0L)

    @Volatile
    private var serverSocket: BluetoothServerSocket? = null

    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(45, TimeUnit.SECONDS)
        .writeTimeout(20, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            shutdownBridge()
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return START_NOT_STICKY
        }

        ensureNotificationChannel()
        val notif = buildNotification("Listening for any paired Lumia…")
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(NOTIF_ID, notif, ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE)
        } else {
            startForeground(NOTIF_ID, notif)
        }

        if (!_state.value.running) {
            startAcceptLoop()
        }
        return START_STICKY
    }

    @SuppressLint("MissingPermission")
    private fun startAcceptLoop() {
        if (!hasBluetoothPermission(this)) {
            _state.value = BluetoothBridgeState(
                running = false,
                statusMessage = "Bluetooth permission required"
            )
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return
        }

        val btManager = getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
        val adapter: BluetoothAdapter? = btManager?.adapter
        if (adapter == null || !adapter.isEnabled) {
            _state.value = BluetoothBridgeState(
                running = false,
                statusMessage = "Turn Bluetooth ON first"
            )
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return
        }

        _state.value = BluetoothBridgeState(
            running = true,
            statusMessage = "Listening for any paired Lumia…"
        )

        scope.launch {
            while (isActive && _state.value.running) {
                try {
                    val srv = adapter.listenUsingRfcommWithServiceRecord(SERVICE_NAME, BRIDGE_UUID)
                    serverSocket = srv
                    updateStatus("Listening for any paired Lumia…")
                    while (isActive && _state.value.running) {
                        val client = try {
                            srv.accept()
                        } catch (_: IOException) {
                            break
                        } ?: break

                        val deviceName = try {
                            client.remoteDevice?.name?.takeIf { it.isNotBlank() }
                                ?: client.remoteDevice?.address
                                ?: "Paired Device"
                        } catch (_: Throwable) {
                            "Paired Device"
                        }

                        activeSockets.add(client)
                        connectedNames.add(deviceName)
                        refreshState()

                        scope.launch {
                            handleClient(client, deviceName)
                        }
                    }
                    try { srv.close() } catch (_: Throwable) {}
                    serverSocket = null
                } catch (e: Exception) {
                    if (!_state.value.running) break
                    updateStatus("Retrying listener (${e.message ?: "BT busy"})…")
                    try { Thread.sleep(2500) } catch (_: InterruptedException) { break }
                }
            }
        }
    }

    private fun handleClient(socket: BluetoothSocket, deviceName: String) {
        try {
            val din = DataInputStream(BufferedInputStream(socket.inputStream, 32768))
            val dout = DataOutputStream(BufferedOutputStream(socket.outputStream, 32768))

            while (socket.isConnected && _state.value.running) {
                val magic = ByteArray(4)
                din.readFully(magic)
                if (!magic.contentEquals(MAGIC)) {
                    throw IOException("Invalid frame magic from $deviceName")
                }

                val reqId = din.readInt()
                val msgType = din.readByte()
                val urlLen = din.readInt()
                if (urlLen < 0 || urlLen > 65536) throw IOException("Invalid URL len: $urlLen")
                val urlBytes = ByteArray(urlLen)
                if (urlLen > 0) din.readFully(urlBytes)
                val url = String(urlBytes, Charsets.UTF_8)

                val bodyLen = din.readInt()
                if (bodyLen < 0 || bodyLen > 4 * 1024 * 1024) throw IOException("Invalid body len: $bodyLen")
                val bodyBytes = if (bodyLen > 0) ByteArray(bodyLen).also { din.readFully(it) } else ByteArray(0)

                when (msgType) {
                    MSG_PING -> {
                        writeFrame(dout, reqId, MSG_END, 200, ByteArray(0))
                        dout.flush()
                    }
                    MSG_HTTP_GET, MSG_HTTP_POST -> {
                        relayHttpRequest(dout, reqId, msgType == MSG_HTTP_POST, url, bodyBytes)
                    }
                    else -> {
                        writeFrame(dout, reqId, MSG_ERR, 400, "Unknown msgType".toByteArray(Charsets.UTF_8))
                        dout.flush()
                    }
                }
            }
        } catch (_: Throwable) {
            // Client disconnected cleanly or dropped
        } finally {
            try { socket.close() } catch (_: Throwable) {}
            activeSockets.remove(socket)
            connectedNames.remove(deviceName)
            refreshState()
        }
    }

    private fun relayHttpRequest(
        dout: DataOutputStream,
        reqId: Int,
        isPost: Boolean,
        url: String,
        bodyBytes: ByteArray
    ) {
        try {
            val reqBuilder = Request.Builder()
                .url(url)
                .header("User-Agent", "MonoBeam-Bridge/0.0.10")

            if (isPost) {
                reqBuilder.post(bodyBytes.toRequestBody())
            } else {
                reqBuilder.get()
            }

            httpClient.newCall(reqBuilder.build()).execute().use { resp ->
                val code = resp.code
                val respBody = resp.body
                if (!resp.isSuccessful || respBody == null) {
                    writeFrame(dout, reqId, MSG_ERR, code, ByteArray(0))
                    dout.flush()
                    return
                }

                val contentLen = respBody.contentLength().coerceIn(-1L, Int.MAX_VALUE.toLong()).toInt()
                val buf = ByteArray(16384)
                val stream = respBody.byteStream()
                var firstChunk = true
                while (true) {
                    val read = stream.read(buf)
                    if (read <= 0) break
                    val chunk = if (read == buf.size) buf else buf.copyOf(read)
                    writeFrame(dout, reqId, MSG_CHUNK, if (firstChunk) contentLen else 0, chunk)
                    firstChunk = false
                    bytesCounter.addAndGet(read.toLong())
                }
                writeFrame(dout, reqId, MSG_END, code, ByteArray(0))
                dout.flush()
                reqCounter.incrementAndGet()
                refreshState()
            }
        } catch (e: Exception) {
            try {
                writeFrame(dout, reqId, MSG_ERR, 502, (e.message ?: "Network error").toByteArray(Charsets.UTF_8))
                dout.flush()
            } catch (_: Throwable) {}
        }
    }

    private fun writeFrame(dout: DataOutputStream, reqId: Int, msgType: Byte, metaInt: Int, payload: ByteArray) {
        dout.write(MAGIC)
        dout.writeInt(reqId)
        dout.writeByte(msgType.toInt())
        dout.writeInt(metaInt)
        dout.writeInt(payload.size)
        if (payload.isNotEmpty()) {
            dout.write(payload)
        }
    }

    private fun updateStatus(msg: String) {
        _state.update { it.copy(statusMessage = msg) }
        updateNotification(msg)
    }

    private fun refreshState() {
        val devs = connectedNames.toList()
        val reqs = reqCounter.get()
        val bytes = bytesCounter.get()
        val msg = if (devs.isEmpty()) {
            "Listening for any paired Lumia…"
        } else {
            "Connected: ${devs.joinToString(", ")} · $reqs req · ${formatBytes(bytes)}"
        }
        _state.value = BluetoothBridgeState(
            running = _state.value.running,
            connectedDevices = devs,
            requestCount = reqs,
            bytesSent = bytes,
            statusMessage = msg
        )
        if (_state.value.running) {
            updateNotification(msg)
        }
    }

    private fun shutdownBridge() {
        _state.value = BluetoothBridgeState(running = false, statusMessage = "Off")
        try { serverSocket?.close() } catch (_: Throwable) {}
        serverSocket = null
        activeSockets.forEach { sock ->
            try { sock.close() } catch (_: Throwable) {}
        }
        activeSockets.clear()
        connectedNames.clear()
    }

    override fun onDestroy() {
        shutdownBridge()
        scope.cancel()
        super.onDestroy()
    }

    private fun ensureNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            val ch = NotificationChannel(
                CHANNEL_ID,
                "MonoBeam Bluetooth Bridge",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Shares internet over Bluetooth RFCOMM with any paired Lumia running MonoBeam"
            }
            nm.createNotificationChannel(ch)
        }
    }

    private fun buildNotification(text: String): Notification {
        val pi = PendingIntent.getActivity(
            this, 0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_data_bluetooth)
            .setContentTitle("MonoBeam Universal Bluetooth Bridge")
            .setContentText(text)
            .setOngoing(true)
            .setSilent(true)
            .setContentIntent(pi)
            .build()
    }

    private fun updateNotification(text: String) {
        try {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.notify(NOTIF_ID, buildNotification(text))
        } catch (_: Throwable) {}
    }

    private fun formatBytes(b: Long): String = when {
        b >= 1024L * 1024L -> String.format("%.1f MB", b / (1024.0 * 1024.0))
        b >= 1024L -> "${b / 1024L} KB"
        else -> "$b B"
    }
}
