package com.monobeam.app.nav

import android.content.Intent
import com.google.android.gms.wearable.MessageEvent
import com.google.android.gms.wearable.WearableListenerService
import com.monobeam.app.MonoBeamApp
import com.monobeam.app.data.LatLon
import com.monobeam.app.data.SearchResult
import com.monobeam.app.data.TravelMode
import com.monobeam.app.ui.MainActivity
import org.json.JSONObject

class PhoneWearListenerService : WearableListenerService() {
    override fun onMessageReceived(messageEvent: MessageEvent) {
        val app = applicationContext as? MonoBeamApp ?: return
        val raw = String(messageEvent.data, Charsets.UTF_8)
        when (messageEvent.path) {
            "/monobeam/watch_start_nav" -> {
                runCatching {
                    val o = JSONObject(raw)
                    val sessionId = o.optString("sessionId", "")
                    val destName = o.optString("destName", "Destination")
                    val destLat = o.optDouble("destLat", Double.NaN)
                    val destLon = o.optDouble("destLon", Double.NaN)
                    val modeName = o.optString("mode", "DRIVE").uppercase()
                    val poly = o.optString("routePoly", "")
                    if (destLat.isNaN() || destLon.isNaN()) return
                    val mode = runCatching { TravelMode.valueOf(modeName) }.getOrDefault(TravelMode.DRIVE)
                    val decodedPts = if (poly.isNotBlank()) WearSyncManager.decodePolyline(poly) else emptyList()
                    val place = SearchResult(
                        name = destName,
                        subtitle = "Started from Wear OS",
                        lat = destLat,
                        lon = destLon
                    )
                    app.navController.startSyncedFromWatch(
                        place = place,
                        mode = mode,
                        sessionId = sessionId,
                        syncedPoints = decodedPts
                    )
                    val launch = Intent(this, MainActivity::class.java).apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)
                        putExtra("from_watch_nav", true)
                    }
                    startActivity(launch)
                }
            }
            "/monobeam/end_nav" -> {
                runCatching {
                    val o = JSONObject(raw)
                    val sessionId = o.optString("sessionId", "")
                    if (sessionId.isNotBlank()) {
                        app.navController.stopFromRemote(sessionId)
                    }
                }
            }
        }
    }
}
