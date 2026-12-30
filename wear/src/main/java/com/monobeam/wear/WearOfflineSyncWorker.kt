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
    val updatedAt: String,
    val continent: String = "India",
    val country: String = "India",
    val routingUrl: String = "",
    val graphUrl: String = "",
    val placesUrl: String = "",
    val demUrl: String = "",
    val extraSizeBytes: Long = 0L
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
    val worldCatalogue = MutableStateFlow<List<WatchRemotePack>>(emptyList())
    val loadingCatalogue = MutableStateFlow(false)

    private val client = OkHttpClient.Builder()
        .connectTimeout(25, TimeUnit.SECONDS)
        .readTimeout(180, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .retryOnConnectionFailure(true)
        .build()

    fun downloadDemIfMissing(context: Context, slug: String, tilesUrl: String? = null) {
        val dir = packsDir(context)
        val dDest = File(dir, "$slug-dem.pmtiles")
        if (dDest.exists() && dDest.length() > 1024L) return
        runCatching {
            val dUrl = when {
                tilesUrl != null && tilesUrl.endsWith("-dem.pmtiles") -> tilesUrl
                tilesUrl != null && tilesUrl.endsWith("-tiles.pmtiles") -> tilesUrl.replace("-tiles.pmtiles", "-dem.pmtiles")
                else -> "https://github.com/Makarand9/MonoBeam/releases/download/map-packs/$slug-dem.pmtiles"
            }
            val req = Request.Builder().url(dUrl).header("User-Agent", "MonoBeam-Wear/11.33").build()
            client.newCall(req).execute().use { resp ->
                if (resp.isSuccessful) {
                    val tmp = File(dir, "$slug-dem.pmtiles.tmp")
                    resp.body?.byteStream()?.use { ins ->
                        tmp.outputStream().use { outs -> ins.copyTo(outs, 64 * 1024) }
                    }
                    if (tmp.exists() && tmp.length() > 1024L) tmp.renameTo(dDest) else tmp.delete()
                }
            }
        }
    }

    fun downloadPlacesIndexIfMissing(context: Context, slug: String) {
        val dir = packsDir(context)
        val pDest = File(dir, "$slug-places.gz")
        if (pDest.exists() && pDest.length() > 64L) return
        runCatching {
            val pUrl = "https://github.com/Makarand9/MonoBeam/releases/download/map-packs/$slug-places.gz"
            val req = Request.Builder().url(pUrl).header("User-Agent", "MonoBeam-Wear/11.28").build()
            client.newCall(req).execute().use { resp ->
                if (resp.isSuccessful) {
                    resp.body?.byteStream()?.use { ins ->
                        pDest.outputStream().use { outs -> ins.copyTo(outs, 64 * 1024) }
                    }
                }
            }
        }
    }

    fun packsDir(context: Context): File =
        File(context.filesDir, "monobeam_watch_packs").apply { mkdirs() }

    fun freeSpaceMb(context: Context): Long =
        packsDir(context).usableSpace / (1024L * 1024L)

    private fun fetchWorldCatalogPacks(): List<WatchRemotePack> {
        val out = mutableListOf<WatchRemotePack>()
        runCatching {
            val req = Request.Builder()
                .url("https://github.com/Makarand9/MonoBeam/releases/download/map-packs/world-catalog.json")
                .header("User-Agent", "MonoBeam-Wear/0.0.10")
                .build()
            val body = client.newCall(req).execute().use { r -> if (r.isSuccessful) r.body?.string().orEmpty() else "" }
            val arr = JSONObject(body).optJSONArray("packs") ?: return@runCatching
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                val slug = o.optString("slug")
                if (slug.isBlank()) continue
                val tUrl = o.optString("tilesUrl")
                if (tUrl.isBlank()) continue
                val tSize = o.optLong("tilesSize", 0L)
                val name = o.optString("name", slug.replace("-", " "))
                val country = o.optString("country", "")
                val relTag = o.optString("releaseTag", "")
                val isIndia = country.equals("India", ignoreCase = true) || relTag == "map-packs" || slug.startsWith("india-") || slug == "maharashtra" || slug == "central-zone"
                val rawCont = o.optString("continent", if (isIndia) "India" else "World").ifBlank { if (isIndia) "India" else "World" }
                val normCont = if (isIndia) "India" else when (rawCont) {
                    "Americas" -> "North America"
                    else -> rawCont
                }
                val label = if (country.isNotBlank() && !country.equals(name, ignoreCase = true) && !isIndia) "$country — $name" else name
                val upd = o.optString("updatedAt", "").take(10)
                out.add(
                    WatchRemotePack(
                        slug = slug,
                        name = label,
                        tilesUrl = tUrl,
                        tilesSizeBytes = tSize,
                        updatedAt = upd,
                        continent = normCont,
                        country = if (isIndia) "India" else country.ifBlank { name },
                        routingUrl = o.optString("routingUrl", ""),
                        graphUrl = o.optString("w10mUrl", ""),
                        placesUrl = o.optString("placesUrl", ""),
                        demUrl = o.optString("demUrl", ""),
                        extraSizeBytes = o.optLong("routingSize", 0L) + o.optLong("w10mSize", 0L) + o.optLong("placesSize", 0L) + o.optLong("demSize", 0L)
                    )
                )
            }
        }
        return out
    }

    fun refreshCatalogue() {
        if (loadingCatalogue.value) return
        scope.launch {
            loadingCatalogue.value = true
            try {
                val req = Request.Builder()
                    .url("https://api.github.com/repos/Makarand9/MonoBeam/releases/tags/map-packs")
                    .header("Accept", "application/vnd.github+json")
                    .header("User-Agent", "MonoBeam-Wear/11.21")
                    .build()
                val body = runCatching {
                    client.newCall(req).execute().use { resp ->
                        if (resp.isSuccessful) resp.body?.string().orEmpty() else ""
                    }
                }.getOrDefault("")
                val assets = if (body.isNotBlank()) runCatching { JSONObject(body).optJSONArray("assets") }.getOrNull() else null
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
                    "Andaman & Nicobar" to "india-east",
                    "Andhra Pradesh" to "andhra-pradesh",
                    "Arunachal Pradesh" to "india-northeast",
                    "Assam" to "assam",
                    "Bihar" to "bihar",
                    "Chandigarh" to "india-north",
                    "Chhattisgarh" to "chhattisgarh",
                    "Dadra & Daman" to "india-west",
                    "Delhi" to "delhi-ncr",
                    "Goa" to "goa",
                    "Gujarat" to "gujarat",
                    "Haryana" to "haryana",
                    "Himachal Pradesh" to "himachal-pradesh",
                    "Jammu & Kashmir" to "india-north",
                    "Jharkhand" to "jharkhand",
                    "Karnataka" to "karnataka",
                    "Kerala" to "kerala",
                    "Ladakh" to "india-north",
                    "Lakshadweep" to "kerala",
                    "Madhya Pradesh" to "madhya-pradesh",
                    "Maharashtra" to "maharashtra",
                    "Manipur" to "india-northeast",
                    "Meghalaya" to "india-northeast",
                    "Mizoram" to "india-northeast",
                    "Nagaland" to "india-northeast",
                    "Odisha" to "odisha",
                    "Puducherry" to "tamil-nadu",
                    "Punjab" to "punjab",
                    "Rajasthan" to "rajasthan",
                    "Sikkim" to "india-northeast",
                    "Tamil Nadu" to "tamil-nadu",
                    "Telangana" to "telangana",
                    "Tripura" to "india-northeast",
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
                val worldCat = fetchWorldCatalogPacks()
                val indiaFromWorld = worldCat.filter { it.continent == "India" }
                val mergedBySlug = LinkedHashMap<String, WatchRemotePack>()
                indiaFromWorld.forEach { mergedBySlug[it.slug] = it }
                bySlug.forEach { (k, v) -> if (!mergedBySlug.containsKey(k)) mergedBySlug[k] = v }

                val indiaExpanded = mutableListOf<WatchRemotePack>()
                allIndiaMap.forEach { (stateLabel, slug) ->
                    val base = mergedBySlug[slug]
                    if (base != null) {
                        val zoneNote = if (slug.endsWith("-zone") || (stateLabel == "Puducherry") || (stateLabel == "Lakshadweep")) {
                            "$stateLabel (${base.name})"
                        } else {
                            stateLabel
                        }
                        indiaExpanded.add(base.copy(name = zoneNote, continent = "India", country = "India"))
                    }
                }
                val finalIndia = if (indiaExpanded.isNotEmpty()) {
                    indiaExpanded
                } else if (indiaFromWorld.isNotEmpty()) {
                    indiaFromWorld.sortedBy { it.name }
                } else {
                    list.sortedBy { it.tilesSizeBytes }
                }
                val finalWorld = worldCat
                    .filter { it.continent != "India" }
                    .sortedWith(compareBy<WatchRemotePack> { it.continent }.thenBy { it.name })

                catalogue.value = finalIndia
                worldCatalogue.value = finalWorld
                if (finalIndia.isEmpty() && finalWorld.isEmpty()) {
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
        val needMb = ((pack.tilesSizeBytes + pack.extraSizeBytes) / (1024L * 1024L)) + 40L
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
                // Grab GraphHopper 9.1 routing pack from the pack's actual continent release (if storage allows)
                runCatching {
                    val rUrl = pack.routingUrl.ifBlank {
                        pack.tilesUrl.takeIf { it.endsWith("-tiles.pmtiles") }?.replace("-tiles.pmtiles", "-routing.zip")
                            ?: "https://github.com/Makarand9/MonoBeam/releases/download/map-packs/${pack.slug}-routing.zip"
                    }
                    val rTmp = File(dir, "${pack.slug}-routing.zip.tmp")
                    if (freeSpaceMb(context) > 450L) {
                        downloadResumable(rUrl, rTmp, 0L) {}
                        if (rTmp.exists() && rTmp.length() > 1024L) {
                            WearOfflineRouter.unzipRouting(rTmp, WearOfflineRouter.routingDir(context, pack.slug))
                            rTmp.delete()
                        }
                    }
                }
                // Also grab compact road graph, places index, and topography DEM from the pack's actual release!
                runCatching {
                    val gUrl = pack.graphUrl.ifBlank {
                        pack.tilesUrl.takeIf { it.endsWith("-tiles.pmtiles") }?.replace("-tiles.pmtiles", "-w10m-graph.txt")
                            ?: "https://github.com/Makarand9/MonoBeam/releases/download/map-packs/${pack.slug}-w10m-graph.txt"
                    }
                    val gTmp = File(dir, "${pack.slug}-graph.tmp")
                    val gDest = WearOfflineRouter.graphFile(context, pack.slug)
                    downloadResumable(gUrl, gTmp, 0L) {}
                    if (gTmp.exists() && gTmp.length() > 512L) {
                        if (gDest.exists()) gDest.delete()
                        gTmp.renameTo(gDest)
                    }
                }
                runCatching {
                    val pUrl = pack.placesUrl.ifBlank {
                        pack.tilesUrl.takeIf { it.endsWith("-tiles.pmtiles") }?.replace("-tiles.pmtiles", "-places.gz") ?: ""
                    }
                    if (pUrl.isNotBlank()) {
                        val pDest = File(dir, "${pack.slug}-places.gz")
                        if (!pDest.exists() || pDest.length() <= 64L) {
                            val pTmp = File(dir, "${pack.slug}-places.gz.tmp")
                            downloadResumable(pUrl, pTmp, 0L) {}
                            if (pTmp.exists() && pTmp.length() > 64L) pTmp.renameTo(pDest) else pTmp.delete()
                        }
                    }
                }
                downloadDemIfMissing(context, pack.slug, pack.demUrl.ifBlank { pack.tilesUrl })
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

    fun downloadWorldTiles(
        context: Context,
        c: WatchWorldCountry,
        tilesDir: File,
        marker: File,
        rp: WatchRemotePack
    ) {
        if (activeJob?.isActive == true) return
        activeJob = scope.launch {
            try {
                downloadState.value = WatchDownloadState(activeSlug = rp.slug, activeName = c.country, progress = 0.05f)
                val coords = mutableListOf<Triple<Int, Int, Int>>()
                for (z in c.minZoom..c.maxZoom) {
                    val maxT = 1 shl z
                    val x0 = maxOf(0, kotlin.math.floor((c.minLon + 180.0) / 360.0 * maxT).toInt())
                    val x1 = minOf(maxT - 1, kotlin.math.floor((c.maxLon + 180.0) / 360.0 * maxT).toInt())
                    val rMax = Math.toRadians(c.maxLat.coerceIn(-82.0, 82.0))
                    val rMin = Math.toRadians(c.minLat.coerceIn(-82.0, 82.0))
                    val y0 = maxOf(0, kotlin.math.floor((1.0 - kotlin.math.ln(kotlin.math.tan(rMax) + 1.0 / kotlin.math.cos(rMax)) / Math.PI) / 2.0 * maxT).toInt())
                    val y1 = minOf(maxT - 1, kotlin.math.floor((1.0 - kotlin.math.ln(kotlin.math.tan(rMin) + 1.0 / kotlin.math.cos(rMin)) / Math.PI) / 2.0 * maxT).toInt())
                    for (x in x0..x1) for (y in y0..y1) if (coords.size < 180) coords.add(Triple(z, x, y))
                }
                var done = 0
                val total = maxOf(1, coords.size)
                for ((z, x, y) in coords) {
                    val out = File(tilesDir, "${z}_${x}_${y}.png")
                    if (!out.exists()) {
                        val req = Request.Builder().url("https://tile.openstreetmap.org/$z/$x/$y.png").header("User-Agent", "MonoBeam-Wear/2.0").build()
                        runCatching { client.newCall(req).execute().use { r -> if (r.isSuccessful) r.body?.bytes()?.let { out.writeBytes(it) } } }
                    }
                    done++
                    if (done % 5 == 0 || done == total) {
                        downloadState.value = WatchDownloadState(activeSlug = rp.slug, activeName = c.country, progress = done.toFloat() / total.toFloat())
                    }
                }
                marker.writeText("${c.country}|$done")
                WearNavBus.syncStatus.value = "${c.country} saved offline"
            } catch (_: Exception) {
                WearNavBus.syncStatus.value = "Download paused"
            } finally {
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
        val packsDir = WatchOfflineDownloader.packsDir(applicationContext).also { d -> d.listFiles()?.filter { f -> f.name.endsWith("-tiles.pmtiles") }?.forEach { f -> WatchOfflineDownloader.downloadPlacesIndexIfMissing(applicationContext, f.name.removeSuffix("-tiles.pmtiles")) } }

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
                    runCatching {
                        val gUrl = "https://github.com/Makarand9/MonoBeam/releases/download/map-packs/$slug-w10m-graph.txt"
                        val gTmp = File(packsDir, "$slug-graph.tmp")
                        val gDest = WearOfflineRouter.graphFile(applicationContext, slug)
                        WatchOfflineDownloader.downloadResumable(gUrl, gTmp, 0L) {}
                        if (gTmp.exists() && gTmp.length() > 512L) {
                            if (gDest.exists()) gDest.delete()
                            gTmp.renameTo(gDest)
                        }
                    }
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


data class WatchWorldCountry(
    val slug: String,
    val country: String,
    val continent: String,
    val minLat: Double,
    val minLon: Double,
    val maxLat: Double,
    val maxLon: Double,
    val minZoom: Int,
    val maxZoom: Int
)

object WatchWorldOffline {
    fun loadCountries(context: Context): List<WatchWorldCountry> {
        return runCatching {
            context.assets.open("world_countries.csv").bufferedReader().useLines { lines ->
                lines.mapNotNull { line ->
                    val p = line.split("|")
                    if (p.size >= 11) {
                        WatchWorldCountry(
                            slug = p[0], country = p[3], continent = p[2],
                            minLat = p[5].toDouble(), minLon = p[6].toDouble(),
                            maxLat = p[7].toDouble(), maxLon = p[8].toDouble(),
                            minZoom = p[9].toInt(), maxZoom = minOf(p[10].toInt(), 11)
                        )
                    } else null
                }.toList()
            }
        }.getOrDefault(emptyList())
    }

    fun markerFile(context: Context, slug: String): File =
        File(WatchOfflineDownloader.packsDir(context), "world_$slug.done")

    fun downloadCountry(context: Context, c: WatchWorldCountry) {
        val appCtx = context.applicationContext
        val tilesDir = File(WatchOfflineDownloader.packsDir(appCtx), "world_${c.slug}").apply { mkdirs() }
        val marker = markerFile(appCtx, c.slug)
        val rp = WatchRemotePack(slug = "world_${c.slug}", name = c.country, tilesUrl = "", tilesSizeBytes = 0L, updatedAt = "")
        WatchOfflineDownloader.downloadWorldTiles(appCtx, c, tilesDir, marker, rp)
    }
}
