package com.monobeam.wear

import android.content.Context
import android.content.Intent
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
}

class MonoBeamWearListenerService : WearableListenerService() {
    override fun onMessageReceived(messageEvent: MessageEvent) {
        when (messageEvent.path) {
            "/monobeam/nav_update" -> {
                val raw = String(messageEvent.data, Charsets.UTF_8)
                runCatching {
                    val o = JSONObject(raw)
                    val nav = o.optBoolean("navigating", false)
                    val wasNav = WearNavBus.state.value.navigating
                    WearNavBus.state.value = WearNavState(
                        navigating = nav,
                        instruction = o.optString("instruction", "Continue"),
                        distance = o.optString("distance", ""),
                        remaining = o.optString("remaining", ""),
                        modifier = o.optString("modifier", "straight")
                    )
                    if (nav && !wasNav) {
                        val launch = Intent(this, WearMainActivity::class.java).apply {
                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                        }
                        startActivity(launch)
                    }
                }
            }
            "/monobeam/offline_manifest" -> {
                val raw = String(messageEvent.data, Charsets.UTF_8)
                val prefs = getSharedPreferences("monobeam_wear", Context.MODE_PRIVATE)
                prefs.edit().putString("offline_manifest_json", raw).apply()
                val count = runCatching { JSONArray(raw).length() }.getOrDefault(0)
                val msg = if (count > 0) "Place watch on charger with Wi-Fi to sync $count map(s)"
                else "No offline maps queued"
                prefs.edit().putString("watch_sync_summary", msg).apply()
                WearNavBus.syncStatus.value = msg
                WearOfflineSyncWorker.enqueueWhenChargingOnWifi(this)
            }
        }
    }
}
