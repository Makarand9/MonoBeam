package com.monobeam.app.nav

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import com.google.android.gms.wearable.MessageEvent
import com.google.android.gms.wearable.WearableListenerService
import com.monobeam.app.MonoBeamApp
import com.monobeam.app.data.SavedPlace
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
                        addFlags(
                            Intent.FLAG_ACTIVITY_NEW_TASK or
                                Intent.FLAG_ACTIVITY_SINGLE_TOP or
                                Intent.FLAG_ACTIVITY_CLEAR_TOP or
                                Intent.FLAG_ACTIVITY_REORDER_TO_FRONT
                        )
                        putExtra("from_watch_nav", true)
                    }

                    // High-priority full-screen intent notification ensures Android 14/15 opens navigation
                    // even when the phone app is in the background or screen is locked
                    val channelId = "monobeam_watch_launch"
                    val nm = getSystemService(NotificationManager::class.java)
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                        val ch = NotificationChannel(channelId, "Watch navigation handoff", NotificationManager.IMPORTANCE_HIGH)
                        nm.createNotificationChannel(ch)
                    }
                    val pi = PendingIntent.getActivity(
                        this, 5011, launch,
                        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
                    )
                    val notif = NotificationCompat.Builder(this, channelId)
                        .setSmallIcon(android.R.drawable.ic_menu_directions)
                        .setContentTitle("Navigating to $destName")
                        .setContentText("Started from your watch · Tap to open map")
                        .setPriority(NotificationCompat.PRIORITY_HIGH)
                        .setCategory(NotificationCompat.CATEGORY_NAVIGATION)
                        .setAutoCancel(true)
                        .setContentIntent(pi)
                        .setFullScreenIntent(pi, true)
                        .build()
                    runCatching { nm.notify(5011, notif) }

                    // Also trigger direct launch when foreground/overlay launch is permitted
                    runCatching { startActivity(launch) }
                }
            }
            "/monobeam/home_work" -> {
                runCatching {
                    val o = JSONObject(raw)
                    if (o.has("homeLat") && o.has("homeLon")) {
                        val hLat = o.getDouble("homeLat")
                        val hLon = o.getDouble("homeLon")
                        val hName = o.optString("homeName", "Home")
                        app.store.setHomePlace(SavedPlace("home", hName, String.format("%.4f, %.4f", hLat, hLon), hLat, hLon))
                    }
                    if (o.has("workLat") && o.has("workLon")) {
                        val wLat = o.getDouble("workLat")
                        val wLon = o.getDouble("workLon")
                        val wName = o.optString("workName", "Work")
                        app.store.setWorkPlace(SavedPlace("work", wName, String.format("%.4f, %.4f", wLat, wLon), wLat, wLon))
                    }
                }
            }
            "/monobeam/end_nav" -> {
                runCatching {
                    val o = JSONObject(raw)
                    val sessionId = o.optString("sessionId", "")
                    app.navController.stopFromRemote(sessionId)
                    runCatching {
                        val nm = getSystemService(NotificationManager::class.java)
                        nm.cancel(5011)
                    }
                }
            }
        }
    }
}
