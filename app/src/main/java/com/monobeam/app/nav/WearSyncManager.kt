package com.monobeam.app.nav

import android.content.Context
import com.google.android.gms.wearable.Wearable
import com.monobeam.app.data.LatLon
import com.monobeam.app.data.OfflinePack
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.roundToInt

object WearSyncManager {
    private const val PATH_NAV_UPDATE = "/monobeam/nav_update"
    private const val PATH_END_NAV = "/monobeam/end_nav"
    private const val PATH_MODE_SYNC = "/monobeam/mode_sync"
    private const val PATH_VOICE_CUE = "/monobeam/voice_cue"
    private const val PATH_OFFLINE_MANIFEST = "/monobeam/offline_manifest"

    fun sendNavState(
        context: Context,
        navigating: Boolean,
        instruction: String,
        distanceText: String,
        remainingText: String,
        modifier: String,
        mapMode: String = "DARK",
        routePoints: List<LatLon> = emptyList(),
        sessionId: String = "",
        destinationName: String = "",
        etaClock: String = "",
        remainingDistText: String = "",
        stepsSummary: List<String> = emptyList(),
        tomTomKey: String = "",
        nextTurn: String = "",
        lanes: String = "",
        routeTag: String = ""
    ) {
        val payload = JSONObject().apply {
            put("navigating", navigating)
            put("instruction", instruction)
            put("distance", distanceText)
            put("remaining", remainingText)
            put("modifier", modifier)
            put("mapMode", mapMode)
            if (sessionId.isNotBlank()) put("sessionId", sessionId)
            if (destinationName.isNotBlank()) put("destination", destinationName)
            if (etaClock.isNotBlank()) put("etaClock", etaClock)
            if (remainingDistText.isNotBlank()) put("remainingDist", remainingDistText)
            if (tomTomKey.isNotBlank()) put("tomTomKey", tomTomKey)
            if (nextTurn.isNotBlank()) put("nextTurn", nextTurn)
            if (lanes.isNotBlank()) put("lanes", lanes)
            if (routeTag.isNotBlank()) put("routeTag", routeTag)
            if (stepsSummary.isNotEmpty()) {
                val arr = JSONArray()
                stepsSummary.take(25).forEach { arr.put(it) }
                put("steps", arr)
            }
            if (routePoints.size >= 3) {
                val selected = if (routePoints.size <= 1200) {
                    routePoints
                } else {
                    val out = ArrayList<LatLon>(1200)
                    val headCount = 350.coerceAtMost(routePoints.size)
                    for (i in 0 until headCount) out.add(routePoints[i])
                    val rem = routePoints.size - headCount
                    val step = (rem / 800).coerceAtLeast(1)
                    var idx = headCount
                    while (idx < routePoints.size - 1 && out.size < 1199) {
                        out.add(routePoints[idx])
                        idx += step
                    }
                    out.add(routePoints.last())
                    out
                }
                put("routePoly", encodePolyline(selected))
            }
        }.toString().toByteArray(Charsets.UTF_8)
        sendMessageToAllNodes(context, PATH_NAV_UPDATE, payload)
    }

    fun sendEndNav(context: Context, sessionId: String) {
        val payload = JSONObject().apply {
            put("sessionId", sessionId)
        }.toString().toByteArray(Charsets.UTF_8)
        sendMessageToAllNodes(context, PATH_END_NAV, payload)
    }

    fun sendMapMode(context: Context, mapMode: String) {
        val payload = JSONObject().apply {
            put("mapMode", mapMode)
        }.toString().toByteArray(Charsets.UTF_8)
        sendMessageToAllNodes(context, PATH_MODE_SYNC, payload)
    }

    fun sendVoiceCue(context: Context, text: String, chimeKind: String = "TURN") {
        val payload = JSONObject().apply {
            put("text", text)
            put("chime", chimeKind)
        }.toString().toByteArray(Charsets.UTF_8)
        sendMessageToAllNodes(context, PATH_VOICE_CUE, payload)
    }

    fun sendOfflineManifest(context: Context, downloadedPacks: List<OfflinePack>) {
        val arr = JSONArray()
        downloadedPacks.forEach { p ->
            arr.put(JSONObject().apply {
                put("slug", p.slug)
                put("name", p.displayName)
                put("tilesUrl", p.tilesUrl)
                put("tilesSizeBytes", p.tilesSizeBytes)
                put("updatedAt", p.updatedAt)
            })
        }
        sendMessageToAllNodes(context, PATH_OFFLINE_MANIFEST, arr.toString().toByteArray(Charsets.UTF_8))
    }

    private fun sendMessageToAllNodes(context: Context, path: String, payload: ByteArray, retryLeft: Int = 1) {
        val appCtx = context.applicationContext
        runCatching {
            val nodeClient = Wearable.getNodeClient(appCtx)
            val msgClient = Wearable.getMessageClient(appCtx)
            nodeClient.connectedNodes.addOnSuccessListener { nodes ->
                if (nodes.isEmpty() && retryLeft > 0) {
                    android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({
                        sendMessageToAllNodes(appCtx, path, payload, retryLeft - 1)
                    }, 1200L)
                    return@addOnSuccessListener
                }
                nodes.forEach { node ->
                    msgClient.sendMessage(node.id, path, payload).addOnFailureListener {
                        if (retryLeft > 0) {
                            android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({
                                sendMessageToAllNodes(appCtx, path, payload, retryLeft - 1)
                            }, 1200L)
                        }
                    }
                }
            }.addOnFailureListener {
                if (retryLeft > 0) {
                    android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({
                        sendMessageToAllNodes(appCtx, path, payload, retryLeft - 1)
                    }, 1200L)
                }
            }
        }
    }

    fun encodePolyline(points: List<LatLon>): String {
        val sb = StringBuilder()
        var lastLat = 0
        var lastLng = 0
        for (p in points) {
            val lat = (p.lat * 1e5).roundToInt()
            val lng = (p.lon * 1e5).roundToInt()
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

    fun decodePolyline(encoded: String): List<LatLon> {
        val out = ArrayList<LatLon>()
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
            out.add(LatLon(lat / 1e5, lng / 1e5))
        }
        return out
    }

    fun sendSyncRoom(context: Context, roomCode: String) {
        val bytes = JSONObject().apply { put("room", roomCode) }.toString().toByteArray(Charsets.UTF_8)
        runCatching {
            val nc = Wearable.getNodeClient(context)
            val mc = Wearable.getMessageClient(context)
            nc.connectedNodes.addOnSuccessListener { nodes ->
                nodes.forEach { n -> mc.sendMessage(n.id, "/monobeam/sync_room", bytes) }
            }
        }
    }

    fun sendHomeWork(context: Context, home: com.monobeam.app.data.SavedPlace?, work: com.monobeam.app.data.SavedPlace?) {
        val o = JSONObject()
        if (home != null) {
            o.put("homeName", home.name)
            o.put("homeLat", home.lat)
            o.put("homeLon", home.lon)
        }
        if (work != null) {
            o.put("workName", work.name)
            o.put("workLat", work.lat)
            o.put("workLon", work.lon)
        }
        val bytes = o.toString().toByteArray(Charsets.UTF_8)
        runCatching {
            val nc = Wearable.getNodeClient(context)
            val mc = Wearable.getMessageClient(context)
            nc.connectedNodes.addOnSuccessListener { nodes ->
                nodes.forEach { n -> mc.sendMessage(n.id, "/monobeam/home_work", bytes) }
            }
        }
    }

}
