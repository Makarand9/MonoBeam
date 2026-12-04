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
        routePoints: List<LatLon> = emptyList()
    ) {
        val payload = JSONObject().apply {
            put("navigating", navigating)
            put("instruction", instruction)
            put("distance", distanceText)
            put("remaining", remainingText)
            put("modifier", modifier)
            put("mapMode", mapMode)
            if (routePoints.size >= 2) {
                // Send up to 1,200 exact road vertices as compact Encoded Polyline (~6 KB!)
                // Keep FULL road detail for the first 350 points ahead so local turns hug every curve!
                val selected = if (routePoints.size <= 1200) {
                    routePoints
                } else {
                    val out = ArrayList<LatLon>(1200)
                    val headCount = 350.coerceAtMost(routePoints.size)
                    for (i in 0 until headCount) out.add(routePoints[i])
                    val remaining = routePoints.size - headCount
                    val step = (remaining / 800).coerceAtLeast(1)
                    var i = headCount
                    while (i < routePoints.size) {
                        out.add(routePoints[i])
                        i += step
                    }
                    if (out.last() != routePoints.last()) out.add(routePoints.last())
                    out
                }
                put("routePoly", encodePolyline(selected))
            }
        }.toString().toByteArray(Charsets.UTF_8)
        sendToAllNodes(context, PATH_NAV_UPDATE, payload)
    }

    private fun encodePolyline(points: List<LatLon>): String {
        val sb = StringBuilder(points.size * 6)
        var lastLat = 0
        var lastLon = 0
        for (p in points) {
            val lat = (p.lat * 1e5).roundToInt()
            val lon = (p.lon * 1e5).roundToInt()
            encodeValue(lat - lastLat, sb)
            encodeValue(lon - lastLon, sb)
            lastLat = lat
            lastLon = lon
        }
        return sb.toString()
    }

    private fun encodeValue(v: Int, sb: StringBuilder) {
        var num = if (v < 0) (v shl 1).inv() else (v shl 1)
        while (num >= 0x20) {
            sb.append(((0x20 or (num and 0x1f)) + 63).toChar())
            num = num ushr 5
        }
        sb.append((num + 63).toChar())
    }

    fun sendVoiceCue(context: Context, spokenText: String, chimeKind: String) {
        val payload = JSONObject().apply {
            put("text", spokenText)
            put("chime", chimeKind)
        }.toString().toByteArray(Charsets.UTF_8)
        sendToAllNodes(context, PATH_VOICE_CUE, payload)
    }

    fun sendMapMode(context: Context, mapMode: String) {
        val payload = JSONObject().apply {
            put("mapMode", mapMode)
        }.toString().toByteArray(Charsets.UTF_8)
        sendToAllNodes(context, PATH_MODE_SYNC, payload)
    }

    fun sendOfflinePackManifest(context: Context, downloadedPacks: List<OfflinePack>) {
        val arr = JSONArray()
        downloadedPacks.filter { it.downloaded && it.tilesUrl.isNotBlank() }.forEach { p ->
            arr.put(JSONObject().apply {
                put("slug", p.slug)
                put("name", p.displayName)
                put("tilesUrl", p.tilesUrl)
                put("tilesSizeBytes", p.tilesSizeBytes)
                put("updatedAt", p.updatedAt)
            })
        }
        sendToAllNodes(context, PATH_OFFLINE_MANIFEST, arr.toString().toByteArray(Charsets.UTF_8))
    }

    private fun sendToAllNodes(context: Context, path: String, payload: ByteArray) {
        runCatching {
            val nodeClient = Wearable.getNodeClient(context)
            val msgClient = Wearable.getMessageClient(context)
            nodeClient.connectedNodes.addOnSuccessListener { nodes ->
                nodes.forEach { node ->
                    msgClient.sendMessage(node.id, path, payload)
                }
            }
        }
    }
}
