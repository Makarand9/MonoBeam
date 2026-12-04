package com.monobeam.wear

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import com.google.android.gms.wearable.MessageEvent
import com.google.android.gms.wearable.WearableListenerService
import kotlinx.coroutines.flow.MutableStateFlow
import org.json.JSONArray
import org.json.JSONObject

data class WearNavState(
    val navigating: Boolean = false,
    val instruction: String = "Ready when you are",
    val distance: String = "",
    val remaining: String = "",
    val modifier: String = "straight"
)

object WearNavBus {
    val state = MutableStateFlow(WearNavState())
    val syncStatus = MutableStateFlow("")
    val openMapSignal = MutableStateFlow(0)
}

class MonoBeamWearListenerService : WearableListenerService() {
    override fun onMessageReceived(messageEvent: MessageEvent) {
        val prefs = getSharedPreferences("monobeam_wear", Context.MODE_PRIVATE)
        when (messageEvent.path) {
            "/monobeam/nav_update" -> {
                val raw = String(messageEvent.data, Charsets.UTF_8)
                runCatching {
                    val o = JSONObject(raw)
                    val nav = o.optBoolean("navigating", false)
                    val wasNav = WearNavBus.state.value.navigating
                    val instruction = o.optString("instruction", "Continue")
                    val distance = o.optString("distance", "")
                    WearNavBus.state.value = WearNavState(
                        navigating = nav,
                        instruction = instruction,
                        distance = distance,
                        remaining = o.optString("remaining", ""),
                        modifier = o.optString("modifier", "straight")
                    )
                    val autoLaunch = prefs.getBoolean("auto_launch", true)
                    if (nav && !wasNav && autoLaunch) {
                        WearNavBus.openMapSignal.value++
                        wakeWatchForNavigation(distance, instruction)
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

    private fun wakeWatchForNavigation(distance: String, instruction: String) {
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
        }
        val pi = PendingIntent.getActivity(
            this, 101, launchIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val notif = NotificationCompat.Builder(this, channelId)
            .setSmallIcon(android.R.drawable.ic_menu_compass)
            .setContentTitle(if (distance.isNotBlank()) "$distance · MonoBeam" else "MonoBeam Navigation")
            .setContentText(instruction)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_NAVIGATION)
            .setFullScreenIntent(pi, true)
            .setContentIntent(pi)
            .setAutoCancel(true)
            .build()
        runCatching { nm.notify(2001, notif) }
        runCatching { startActivity(launchIntent) }
    }
}
