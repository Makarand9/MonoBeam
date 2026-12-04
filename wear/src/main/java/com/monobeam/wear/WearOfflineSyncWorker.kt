package com.monobeam.wear

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.TimeUnit
import kotlin.coroutines.coroutineContext

data class WatchRemotePack(
    val slug: String,
    val name: String,
    val tilesUrl: String,
    val tilesSizeBytes: Long,
    val updatedAt: String
)

data class WatchDownloadState(
    val activeSlug: String? = null,
    val activeName: String = "",
    val progress: Float = 0f,
    val downloadedMb: Double = 0.0,
    val totalMb: Double = 0.0,
    val status: String = ""
)

object WatchOfflineDownloader {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var activeJob: Job? = null

    val downloadState = MutableStateFlow(WatchDownloadState())
    val catalogue = MutableStateFlow<List<WatchRemotePack>>(emptyList())
    val loadingCatalogue = MutableStateFlow(false)

    private val client = OkHttpClient.Builder()
        .connectTimeout(25, TimeUnit.SECONDS)
        .readTimeout(180, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .retryOnConnectionFailure(true)
        .build()

    fun packsDir(context: Context): File =
        File(context.filesDir, "monobeam_watch_packs").apply { mkdirs() }

    fun freeSpaceMb(context: Context): Long =
        packsDir(context).usableSpace / (1024L * 1024L)

    fun refreshCatalogue() {
        if (loadingCatalogue.value) return
        scope.launch {
            loadingCatalogue.value = true
            try {
                val req = Request.Builder()
                    .url("https://api.github.com/repos/Makarand9/QuestMap/releases/tags/map-packs")
                    .header("Accept", "application/vnd.github+json")
                    .header("User-Agent", "MonoBeam-Wear/1.3")
                    .build()
                val body = client.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) error("HTTP ${resp.code}")
                    resp.body?.string().orEmpty()
                }
                val assets = JSONObject(body).optJSONArray("assets")
                val list = mutableListOf<WatchRemotePack>()
                if (assets != null) {
                    for (i in 0 until assets.length()) {
                        val a = assets.getJSONObject(i)
                        val name = a.getString("name")
                        if (name.endsWith("-tiles.pmtiles")) {
                            val slug = name.removeSuffix("-tiles.pmtiles")
                            list.add(
                                WatchRemotePack(
                                    slug = slug,
                                    name = slug.split("-").joinToString(" ") { w -> w.replaceFirstChar { it.uppercase() } },
                                    tilesUrl = a.getString("browser_download_url"),
                                    tilesSizeBytes = a.getLong("size"),
                                    updatedAt = a.optString("updated_at", "").take(10)
                                )
                            )
                        }
                    }
                }
                // Expand to explicitly list all 36 Indian States & Union Territories (mapped to their covering pack)
                val bySlug = list.associateBy { it.slug }
                val allIndiaMap = linkedMapOf(
                    "Andaman & Nicobar" to "eastern-zone",
                    "Andhra Pradesh" to "andhra-pradesh",
                    "Arunachal Pradesh" to "north-eastern-zone",
                    "Assam" to "assam",
                    "Bihar" to "bihar",
                    "Chandigarh" to "northern-zone",
                    "Chhattisgarh" to "chhattisgarh",
                    "Dadra & Daman" to "western-zone",
                    "Delhi" to "delhi-ncr",
                    "Goa" to "goa",
                    "Gujarat" to "gujarat",
                    "Haryana" to "haryana",
                    "Himachal Pradesh" to "himachal-pradesh",
                    "Jammu & Kashmir" to "northern-zone",
                    "Jharkhand" to "jharkhand",
                    "Karnataka" to "karnataka",
                    "Kerala" to "kerala",
                    "Ladakh" to "northern-zone",
                    "Lakshadweep" to "kerala",
                    "Madhya Pradesh" to "madhya-pradesh",
                    "Maharashtra" to "maharashtra",
                    "Manipur" to "north-eastern-zone",
                    "Meghalaya" to "north-eastern-zone",
                    "Mizoram" to "north-eastern-zone",
                    "Nagaland" to "north-eastern-zone",
                    "Odisha" to "odisha",
                    "Puducherry" to "tamil-nadu",
                    "Punjab" to "punjab",
                    "Rajasthan" to "rajasthan",
                    "Sikkim" to "north-eastern-zone",
                    "Tamil Nadu" to "tamil-nadu",
                    "Telangana" to "telangana",
                    "Tripura" to "north-eastern-zone",
                    "Uttar Pradesh" to "uttar-pradesh",
                    "Uttarakhand" to "uttarakhand",
                    "West Bengal" to "west-bengal"
                )
                val expanded = mutableListOf<WatchRemotePack>()
                allIndiaMap.forEach { (stateLabel, slug) ->
                    val base = bySlug[slug]
                    if (base != null) {
                        val zoneNote = if (slug.endsWith("-zone") || (stateLabel == "Puducherry") || (stateLabel == "Lakshadweep")) {
                            "$stateLabel (${base.name})"
                        } else {
                            stateLabel
                        }
                        expanded.add(base.copy(name = zoneNote))
                    }
                }
                catalogue.value = if (expanded.isNotEmpty()) expanded else list.sortedBy { it.tilesSizeBytes }
                if (list.isEmpty()) {
                    WearNavBus.syncStatus.value = "No map packs found online."
                }
            } catch (e: Exception) {
                WearNavBus.syncStatus.value = "Connect watch to Wi-Fi to browse maps."
            } finally {
                loadingCatalogue.value = false
            }
        }
    }

    fun startDirectDownload(context: Context, pack: WatchRemotePack) {
        if (activeJob?.isActive == true) return
        val dir = packsDir(context)
        val needMb = (pack.tilesSizeBytes / (1024L * 1024L)) + 40L
        val freeMb = freeSpaceMb(context)
        if (freeMb < needMb) {
            WearNavBus.syncStatus.value = "Need ${needMb} MB free (${freeMb} MB left on watch)"
            return
        }
        activeJob = scope.launch {
            val totalMb = pack.tilesSizeBytes / (1024.0 * 1024.0)
            downloadState.value = WatchDownloadState(
                activeSlug = pack.slug,
                activeName = pack.name,
                progress = 0.01f,
                downloadedMb = 0.0,
                totalMb = totalMb,
                status = "Starting ${pack.name}..."
            )
            WearNavBus.syncStatus.value = "Downloading ${pack.name}..."
            try {
                val dest = File(dir, "${pack.slug}-tiles.pmtiles")
                val tmp = File(dir, "${pack.slug}-tiles.tmp")
                downloadResumable(pack.tilesUrl, tmp, pack.tilesSizeBytes) { written ->
                    val wMb = written / (1024.0 * 1024.0)
                    val pct = (written.toFloat() / pack.tilesSizeBytes.coerceAtLeast(1L)).coerceIn(0.01f, 0.99f)
                    downloadState.value = WatchDownloadState(
                        activeSlug = pack.slug,
                        activeName = pack.name,
                        progress = pct,
                        downloadedMb = wMb,
                        totalMb = totalMb,
                        status = String.format("%.1f / %.1f MB", wMb, totalMb)
                    )
                    WearNavBus.syncStatus.value = String.format("%s: %.1f/%.1f MB (%d%%)", pack.name, wMb, totalMb, (pct * 100).toInt())
                }
                if (dest.exists()) dest.delete()
                tmp.renameTo(dest)
                context.getSharedPreferences("monobeam_wear", Context.MODE_PRIVATE)
                    .edit().putString("watch_pack_date_${pack.slug}", pack.updatedAt).apply()
                WearNavBus.syncStatus.value = "${pack.name} ready offline!"
                downloadState.value = WatchDownloadState()
            } catch (ce: CancellationException) {
                WearNavBus.syncStatus.value = "Paused ${pack.name} (tap again to resume)"
                downloadState.value = WatchDownloadState()
            } catch (e: Exception) {
                WearNavBus.syncStatus.value = "Paused: ${e.message ?: "Wi-Fi dropped"}. Tap to resume."
                downloadState.value = WatchDownloadState()
            }
        }
    }

    fun cancelDownload() {
        activeJob?.cancel()
        activeJob = null
    }

    suspend fun downloadResumable(url: String, dest: File, expectedSize: Long, onProgress: (Long) -> Unit) {
        var existing = if (dest.exists()) dest.length() else 0L
        if (expectedSize > 0 && existing > expectedSize) {
            dest.delete()
            existing = 0L
        }
        if (expectedSize > 0 && existing == expectedSize) {
            onProgress(existing)
            return
        }
        val reqBuilder = Request.Builder()
            .url(url)
            .header("User-Agent", "MonoBeam-Wear/1.3")
        if (existing > 0) {
            reqBuilder.header("Range", "bytes=$existing-")
        }
        client.newCall(reqBuilder.build()).execute().use { resp ->
            val isPartial = resp.code == 206
            if (!resp.isSuccessful && resp.code != 206) error("HTTP ${resp.code}")
            val body = resp.body ?: error("Empty body")
            val append = isPartial && existing > 0
            var written = if (append) existing else 0L
            onProgress(written)
            body.byteStream().use { input ->
                FileOutputStream(dest, append).use { output ->
                    val buf = ByteArray(32 * 1024)
                    var read: Int
                    var sinceReport = 0L
                    while (input.read(buf).also { read = it } != -1) {
                        if (!coroutineContext.isActive) throw CancellationException("Cancelled")
                        output.write(buf, 0, read)
                        written += read
                        sinceReport += read
                        if (sinceReport >= 256 * 1024) {
                            onProgress(written)
                            sinceReport = 0L
                        }
                    }
                    onProgress(written)
                }
            }
        }
    }
}

class WearOfflineSyncWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val prefs = applicationContext.getSharedPreferences("monobeam_wear", Context.MODE_PRIVATE)
        val raw = prefs.getString("offline_manifest_json", "[]") ?: "[]"
        val packsDir = WatchOfflineDownloader.packsDir(applicationContext)

        return runCatching {
            val arr = JSONArray(raw)
            val wantedSlugs = mutableSetOf<String>()
            val syncedNames = mutableListOf<String>()

            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                val slug = o.getString("slug")
                val name = o.optString("name", slug)
                val url = o.getString("tilesUrl")
                val sizeBytes = o.optLong("tilesSizeBytes", 0L)
                val updatedAt = o.optString("updatedAt", "")
                wantedSlugs.add(slug)

                val dest = File(packsDir, "$slug-tiles.pmtiles")
                val savedDate = prefs.getString("watch_pack_date_$slug", null)
                if (!dest.exists() || dest.length() < 1024 || savedDate != updatedAt) {
                    val needMb = (sizeBytes / (1024L * 1024L)) + 40L
                    if (sizeBytes > 0 && WatchOfflineDownloader.freeSpaceMb(applicationContext) < needMb) {
                        WearNavBus.syncStatus.value = "Low watch storage for $name"
                        continue
                    }
                    WearNavBus.syncStatus.value = "Syncing $name to watch..."
                    val tmp = File(packsDir, "$slug-tiles.tmp")
                    WatchOfflineDownloader.downloadResumable(url, tmp, sizeBytes) { written ->
                        val wMb = written / (1024.0 * 1024.0)
                        WearNavBus.syncStatus.value = String.format("Syncing %s: %.1f MB", name, wMb)
                    }
                    if (dest.exists()) dest.delete()
                    tmp.renameTo(dest)
                    prefs.edit().putString("watch_pack_date_$slug", updatedAt).apply()
                }
                syncedNames.add(name)
            }

            val summary = if (syncedNames.isEmpty()) "No phone maps queued yet"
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
                .setRequiredNetworkType(NetworkType.UNMETERED)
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
