package com.monobeam.wear

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.TimeUnit

class WearOfflineSyncWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    private val client = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(120, TimeUnit.SECONDS)
        .build()

    override suspend fun doWork(): Result {
        val prefs = applicationContext.getSharedPreferences("monobeam_wear", Context.MODE_PRIVATE)
        val raw = prefs.getString("offline_manifest_json", "[]") ?: "[]"
        val packsDir = File(applicationContext.filesDir, "monobeam_watch_packs").apply { mkdirs() }

        return runCatching {
            val arr = JSONArray(raw)
            val wantedSlugs = mutableSetOf<String>()
            val syncedNames = mutableListOf<String>()

            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                val slug = o.getString("slug")
                val name = o.optString("name", slug)
                val url = o.getString("tilesUrl")
                val updatedAt = o.optString("updatedAt", "")
                wantedSlugs.add(slug)

                val dest = File(packsDir, "$slug-tiles.pmtiles")
                val savedDate = prefs.getString("watch_pack_date_$slug", null)
                if (!dest.exists() || dest.length() < 1024 || savedDate != updatedAt) {
                    WearNavBus.syncStatus.value = "Syncing $name to watch..."
                    val tmp = File(packsDir, "$slug-tiles.tmp")
                    val req = Request.Builder().url(url).header("User-Agent", "MonoBeam-Wear/1.1").build()
                    client.newCall(req).execute().use { resp ->
                        if (!resp.isSuccessful) error("HTTP ${resp.code}")
                        resp.body?.byteStream()?.use { input ->
                            FileOutputStream(tmp).use { output -> input.copyTo(output) }
                        }
                    }
                    if (dest.exists()) dest.delete()
                    tmp.renameTo(dest)
                    prefs.edit().putString("watch_pack_date_$slug", updatedAt).apply()
                }
                syncedNames.add(name)
            }

            // Remove packs deleted from phone
            packsDir.listFiles()?.forEach { f ->
                val slug = f.name.removeSuffix("-tiles.pmtiles")
                if (slug !in wantedSlugs) f.delete()
            }

            val summary = if (syncedNames.isEmpty()) "No offline maps on watch"
            else "Offline ready: ${syncedNames.joinToString(", ")}"
            prefs.edit().putString("watch_sync_summary", summary).apply()
            WearNavBus.syncStatus.value = summary
            Result.success()
        }.getOrElse {
            Result.retry()
        }
    }

    companion object {
        fun enqueueWhenChargingOnWifi(context: Context) {
            val constraints = Constraints.Builder()
                .setRequiresCharging(true)
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .build()
            val req = OneTimeWorkRequestBuilder<WearOfflineSyncWorker>()
                .setConstraints(constraints)
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork(
                "monobeam_wear_offline_sync",
                ExistingWorkPolicy.REPLACE,
                req
            )
        }
    }
}
