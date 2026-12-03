package com.monobeam.app.nav

import android.content.Context
import com.google.android.gms.wearable.Wearable
import com.monobeam.app.data.OfflinePack
import org.json.JSONArray
import org.json.JSONObject

object WearSyncManager {
    private const val PATH_NAV_UPDATE = "/monobeam/nav_update"
    private const val PATH_OFFLINE_MANIFEST = "/monobeam/offline_manifest"

    fun sendNavState(
        context: Context,
        navigating: Boolean,
        instruction: String,
        distanceText: String,
        remainingText: String,
        modifier: String
    ) {
        val payload = JSONObject().apply {
            put("navigating", navigating)
            put("instruction", instruction)
            put("distance", distanceText)
            put("remaining", remainingText)
            put("modifier", modifier)
        }.toString().toByteArray(Charsets.UTF_8)
        sendToAllNodes(context, PATH_NAV_UPDATE, payload)
    }

    fun sendOfflinePackManifest(context: Context, downloadedPacks: List<OfflinePack>) {
        val arr = JSONArray()
        downloadedPacks.filter { it.downloaded && it.tilesUrl.isNotBlank() }.forEach { p ->
            arr.put(JSONObject().apply {
                put("slug", p.slug)
                put("name", p.displayName)
                put("tilesUrl", p.tilesUrl)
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
