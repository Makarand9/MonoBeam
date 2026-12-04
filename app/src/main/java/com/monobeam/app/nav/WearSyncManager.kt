package com.monobeam.app.nav

import android.content.Context
import com.google.android.gms.wearable.Wearable
import com.monobeam.app.data.LatLon
import com.monobeam.app.data.OfflinePack
import org.json.JSONArray
import org.json.JSONObject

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
                val arr = JSONArray()
                val step = (routePoints.size / 60).coerceAtLeast(1)
                var i = 0
                while (i < routePoints.size) {
                    val p = routePoints[i]
                    arr.put(JSONArray().put(p.lat).put(p.lon))
                    i += step
                }
                val last = routePoints.last()
                arr.put(JSONArray().put(last.lat).put(last.lon))
                put("routePts", arr)
            }
        }.toString().toByteArray(Charsets.UTF_8)
        sendToAllNodes(context, PATH_NAV_UPDATE, payload)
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
