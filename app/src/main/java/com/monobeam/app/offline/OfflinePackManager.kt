package com.monobeam.app.offline

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.google.android.gms.wearable.Wearable
import com.monobeam.app.MonoBeamApp
import com.monobeam.app.audio.MonoBeamAudio
import com.monobeam.app.audio.MonoChime
import com.monobeam.app.data.MonoBeamStore
import com.monobeam.app.data.OfflinePack
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlin.coroutines.coroutineContext
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.zip.ZipInputStream

class OfflinePackManager(
    private val context: Context,
    private val store: MonoBeamStore,
    private val audio: MonoBeamAudio
) {
    // Application-scoped coroutine scope so downloads survive screen changes and tab switches!
    private val downloadScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val activeJobs = ConcurrentHashMap<String, Job>()

    private val client = OkHttpClient.Builder()
        .connectTimeout(25, TimeUnit.SECONDS)
        .readTimeout(180, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .retryOnConnectionFailure(true)
        .build()

    private val packsRoot = File(context.filesDir, "monobeam_packs").apply { mkdirs() }

    private val _packs = MutableStateFlow<List<OfflinePack>>(emptyList())
    val packs: StateFlow<List<OfflinePack>> = _packs.asStateFlow()

    private val _loadingCatalogue = MutableStateFlow(false)
    val loadingCatalogue: StateFlow<Boolean> = _loadingCatalogue.asStateFlow()

    private val _catalogueStatus = MutableStateFlow("Nothing downloaded yet. Pick an area and we'll keep it ready offline.")
    val catalogueStatus: StateFlow<String> = _catalogueStatus.asStateFlow()

    val appContext: Context get() = context

    fun availableSpaceMb(): Long = packsRoot.usableSpace / (1024L * 1024L)

    fun activePmtilesFile(): File? =
        packsRoot.listFiles()?.firstOrNull { it.name.endsWith("-tiles.pmtiles") && it.length() > 1024 }

    fun activeDemPmtilesFile(): File? {
        val activeSlug = activePmtilesFile()?.name?.removeSuffix("-tiles.pmtiles")
        if (activeSlug != null) {
            val matched = File(packsRoot, "$activeSlug-dem.pmtiles")
            if (matched.exists() && matched.length() > 1024) return matched
        }
        return packsRoot.listFiles()?.firstOrNull { it.name.endsWith("-dem.pmtiles") && it.length() > 1024 }
    }

    fun activeRoutingDirs(): List<File> =
        packsRoot.listFiles()?.filter { it.isDirectory && it.name.endsWith("-routing") } ?: emptyList()

    fun hasAnyDownloadedPack(): Boolean = activePmtilesFile() != null

    suspend fun refreshCatalogue() = withContext(Dispatchers.IO) {
        _loadingCatalogue.value = true
        _catalogueStatus.value = "Checking available offline maps — just a moment"
        try {
            val baseDl = "https://github.com/Makarand9/MonoBeam/releases/download/map-packs"
            val tilesMap = mutableMapOf(
                "maharashtra" to Triple("$baseDl/maharashtra-tiles.pmtiles", 229878887L, "2026-12-05"),
                "india-west" to Triple("$baseDl/india-west-tiles.pmtiles", 300893724L, "2026-12-05"),
                "india-south" to Triple("$baseDl/india-south-tiles.pmtiles", 661252916L, "2026-12-05"),
                "india-north" to Triple("$baseDl/india-north-tiles.pmtiles", 365492957L, "2026-12-05"),
                "india-central" to Triple("$baseDl/india-central-tiles.pmtiles", 455972876L, "2026-12-05"),
                "india-east" to Triple("$baseDl/india-east-tiles.pmtiles", 272565224L, "2026-12-05"),
                "india-northeast" to Triple("$baseDl/india-northeast-tiles.pmtiles", 130599732L, "2026-12-06")
            )
            val routeMap = mutableMapOf(
                "maharashtra" to ("$baseDl/maharashtra-routing.zip" to 190247202L),
                "india-west" to ("$baseDl/india-west-routing.zip" to 296837825L),
                "india-south" to ("$baseDl/india-south-routing.zip" to 625842877L),
                "india-north" to ("$baseDl/india-north-routing.zip" to 387917773L),
                "india-central" to ("$baseDl/india-central-routing.zip" to 434208586L),
                "india-east" to ("$baseDl/india-east-routing.zip" to 311854438L),
                "india-northeast" to ("$baseDl/india-northeast-routing.zip" to 73634829L)
            )
            val placesMap = mutableMapOf<String, String>()
            val extraSizeMap = mutableMapOf<String, Long>()
            val metaMap = mutableMapOf<String, Triple<String, String, String>>() // slug -> (displayName, country, continent)

            // 1. Fetch static world-catalog.json FIRST (zero api.github.com rate limit, covers ALL continents & subdivisions!)
            runCatching {
                val catReq = Request.Builder()
                    .url("$baseDl/world-catalog.json")
                    .header("User-Agent", "MonoBeam-Android/6.22")
                    .build()
                val catBody = client.newCall(catReq).execute().use { resp ->
                    if (!resp.isSuccessful) return@runCatching
                    resp.body?.string().orEmpty()
                }
                val arr = JSONObject(catBody).optJSONArray("packs") ?: return@runCatching
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    val slug = o.optString("slug")
                    if (slug.isBlank()) continue
                    val tUrl = o.optString("tilesUrl")
                    val tSize = o.optLong("tilesSize", 0L)
                    val rUrl = o.optString("routingUrl")
                    val rSize = o.optLong("routingSize", 0L)
                    val pUrl = o.optString("placesUrl")
                    val exSize = o.optLong("placesSize", 0L) + o.optLong("demSize", 0L)
                    val upd = o.optString("updatedAt", "").take(10)
                    val disp = o.optString("name", slug.replace("-", " "))
                    val country = o.optString("country", "India")
                    val cont = o.optString("continent", "Asia")
                    if (tUrl.isNotBlank()) tilesMap[slug] = Triple(tUrl, tSize, upd)
                    if (rUrl.isNotBlank()) routeMap[slug] = rUrl to rSize
                    if (pUrl.isNotBlank()) placesMap[slug] = pUrl
                    if (exSize > 0L) extraSizeMap[slug] = exSize
                    metaMap[slug] = Triple(disp, country, cont)
                }
            }
            val releaseUrls = listOf(
                "https://api.github.com/repos/Makarand9/MonoBeam/releases/tags/map-packs",
                "https://api.github.com/repos/Makarand9/QuestMap/releases/tags/map-packs"
            )
            for (relUrl in releaseUrls) {
                runCatching {
                    val req = Request.Builder()
                        .url(relUrl)
                        .header("Accept", "application/vnd.github+json")
                        .header("User-Agent", "MonoBeam-Android/6.13")
                        .build()
                    val body = client.newCall(req).execute().use { resp ->
                        if (!resp.isSuccessful) return@runCatching
                        resp.body?.string().orEmpty()
                    }
                    val assets = JSONObject(body).optJSONArray("assets") ?: return@runCatching
                    for (i in 0 until assets.length()) {
                        val a = assets.getJSONObject(i)
                        val name = a.getString("name")
                        val url = a.getString("browser_download_url")
                        val size = a.getLong("size")
                        val updated = a.optString("updated_at", "").take(10)
                        when {
                            name.endsWith("-tiles.pmtiles") -> {
                                val slug = name.removeSuffix("-tiles.pmtiles")
                                if (relUrl.contains("/MonoBeam/") || !tilesMap.containsKey(slug)) tilesMap[slug] = Triple(url, size, updated)
                            }
                            name.endsWith("-routing.zip") -> {
                                val slug = name.removeSuffix("-routing.zip")
                                if (relUrl.contains("/MonoBeam/") || !routeMap.containsKey(slug)) routeMap[slug] = url to size
                            }
                        }
                    }
                }
            }

            if (tilesMap.isEmpty()) {
                _catalogueStatus.value = "You're offline, and that's fine. Showing maps already on your device."
                loadLocalOnlyPacks()
                return@withContext
            }

            val existingBySlug = _packs.value.associateBy { it.slug }
            val built = tilesMap.keys.sorted().map { slug ->
                val (tUrl, tSize, updatedAt) = tilesMap.getValue(slug)
                val (rUrl, rSize) = routeMap[slug] ?: (null to 0L)
                val localTiles = File(packsRoot, "$slug-tiles.pmtiles")
                val downloaded = localTiles.exists() && localTiles.length() > 1024
                val hasLocalRouting = File(packsRoot, "$slug-routing").let { it.isDirectory && (File(it, "properties").exists() || it.listFiles()?.any { c -> c.isDirectory && File(c, "properties").exists() } == true) }
                val savedDate = store.getPackUpdatedAt(slug)
                val updateAvail = downloaded && ((!rUrl.isNullOrBlank() && !hasLocalRouting) || (savedDate != null && updatedAt.isNotBlank() && savedDate != updatedAt))
                val prev = existingBySlug[slug]
                val isDownloading = activeJobs[slug]?.isActive == true
                val (metaName, metaCountry, metaCont) = metaMap[slug] ?: Triple(
                    slug.split("-").joinToString(" ") { w -> w.replaceFirstChar { it.uppercase() } },
                    "India",
                    "Asia"
                )
                OfflinePack(
                    slug = slug,
                    displayName = metaName,
                    country = metaCountry,
                    continent = metaCont,
                    placesUrl = placesMap[slug],
                    tilesUrl = tUrl,
                    tilesSizeBytes = tSize,
                    routingUrl = rUrl,
                    routingSizeBytes = rSize,
                    extraSizeBytes = extraSizeMap[slug] ?: 0L,
                    updatedAt = updatedAt,
                    downloaded = downloaded,
                    updateAvailable = updateAvail,
                    downloading = isDownloading,
                    progress = if (isDownloading) prev?.progress ?: 0.02f else if (downloaded) 1f else 0f,
                    downloadedBytes = if (isDownloading) prev?.downloadedBytes ?: 0L else 0L,
                    totalDownloadBytes = if (isDownloading) prev?.totalDownloadBytes ?: (tSize + rSize) else (tSize + rSize),
                    statusNote = if (isDownloading) prev?.statusNote.orEmpty() else ""
                )
            }
            _packs.value = built
            _catalogueStatus.value = if (built.any { it.downloaded }) {
                "Your saved maps are ready offline."
            } else {
                "Nothing downloaded yet. Pick an area and we'll keep it ready offline."
            }
            pushOfflineManifestToWatch()
            // Silently backfill full-OSM <slug>-places.gz offline search index for already-downloaded packs (e.g. Maharashtra)
            downloadScope.launch(Dispatchers.IO) {
                _packs.value.filter { it.downloaded }.forEach { p ->
                    downloadPlacesIndexIfMissing(p.slug, p.placesUrl)
                    downloadDemIfMissing(p.slug, p.tilesUrl)
                    if (!WorldOfflineEngine.hasRoadGraphForSlug(context, p.slug)) {
                        WorldOfflineEngine.downloadRoadGraphForState(context, p.slug, p.displayName)
                    }
                }
            }
        } catch (e: Exception) {
            _catalogueStatus.value = "You're offline, and that's fine. Showing maps already on your device."
            loadLocalOnlyPacks()
        } finally {
            _loadingCatalogue.value = false
        }
    }

    init {
        loadLocalOnlyPacks()
    }

    private fun dirSizeBytes(dir: File): Long {
        if (!dir.exists()) return 0L
        return dir.walkTopDown().filter { it.isFile }.sumOf { it.length() }
    }

    private fun loadLocalOnlyPacks() {
        val local = packsRoot.listFiles()
            ?.filter { it.name.endsWith("-tiles.pmtiles") && it.length() > 1024 }
            ?.sortedBy { it.name }
            ?.map { f ->
                val slug = f.name.removeSuffix("-tiles.pmtiles")
                val rDir = File(packsRoot, "$slug-routing")
                val hasLocalRouting = rDir.isDirectory && (File(rDir, "properties").exists() ||
                    rDir.listFiles()?.any { c -> c.isDirectory && File(c, "properties").exists() } == true)
                val rSize = if (hasLocalRouting) dirSizeBytes(rDir) else 0L
                OfflinePack(
                    slug = slug,
                    displayName = slug.split("-").joinToString(" ") { it.replaceFirstChar { c -> c.uppercase() } },
                    tilesUrl = "",
                    tilesSizeBytes = f.length(),
                    routingUrl = if (hasLocalRouting) "local" else null,
                    routingSizeBytes = rSize,
                    updatedAt = store.getPackUpdatedAt(slug) ?: "Saved locally",
                    downloaded = true
                )
            }.orEmpty()
        _packs.value = local
    }

    fun startDownload(pack: OfflinePack, includeRouting: Boolean = true) {
        if (activeJobs[pack.slug]?.isActive == true) return
        val job = downloadScope.launch {
            downloadPack(pack, includeRouting)
        }
        activeJobs[pack.slug] = job
        job.invokeOnCompletion { activeJobs.remove(pack.slug) }
    }

    fun cancelDownload(slug: String) {
        activeJobs.remove(slug)?.cancel()
        val mapReady = File(packsRoot, "$slug-tiles.pmtiles").let { it.exists() && it.length() > 1024 }
        updatePackState(slug) {
            it.copy(
                downloaded = mapReady,
                updateAvailable = mapReady,
                downloading = false,
                progress = if (mapReady) 1f else 0f,
                downloadedBytes = 0L,
                statusNote = if (mapReady) "Paused — tap amber Update to resume routing" else "Paused (partial file kept for resume)"
            )
        }
        _catalogueStatus.value = "Download paused. Tap Update or Download to resume where it left off."
    }

    suspend fun downloadPack(pack: OfflinePack, includeRouting: Boolean = true) = withContext(Dispatchers.IO) {
        val wantRouting = includeRouting && !pack.routingUrl.isNullOrBlank()
        val totalExpected = (pack.tilesSizeBytes + if (wantRouting) pack.routingSizeBytes else 0L).coerceAtLeast(1L)
        val requiredFreeBytes = pack.tilesSizeBytes + (if (wantRouting) pack.routingSizeBytes * 3L else 0L) + 50L * 1024L * 1024L

        if (packsRoot.usableSpace < requiredFreeBytes) {
            val needMb = requiredFreeBytes / (1024L * 1024L)
            val freeMb = availableSpaceMb()
            updatePackState(pack.slug) {
                it.copy(downloading = false, progress = 0f, statusNote = "Need ~${needMb} MB free (${freeMb} MB available)")
            }
            _catalogueStatus.value = "Not enough free storage for ${pack.displayName} (need ~${needMb} MB, have ${freeMb} MB)."
            return@withContext
        }

        updatePackState(pack.slug) {
            it.copy(
                downloading = true,
                progress = 0.01f,
                downloadedBytes = 0L,
                totalDownloadBytes = totalExpected,
                statusNote = "Downloading map tiles..."
            )
        }
        try {
            val tilesFile = File(packsRoot, "${pack.slug}-tiles.pmtiles")
            val tmpTiles = File(packsRoot, "${pack.slug}-tiles.tmp")
            val tilesAlreadyComplete = tilesFile.exists() && pack.tilesSizeBytes > 1024L &&
                kotlin.math.abs(tilesFile.length() - pack.tilesSizeBytes) <= 4096L
            var downloadedSoFar = if (tilesAlreadyComplete) pack.tilesSizeBytes else 0L

            if (!tilesAlreadyComplete) {
                streamToFileResumable(pack.tilesUrl, tmpTiles, pack.tilesSizeBytes) { fileBytes ->
                    downloadedSoFar = fileBytes
                    updatePackState(pack.slug) {
                        it.copy(
                            downloadedBytes = downloadedSoFar,
                            totalDownloadBytes = totalExpected,
                            progress = (downloadedSoFar.toFloat() / totalExpected).coerceIn(0.01f, if (wantRouting) 0.68f else 0.98f),
                            statusNote = "Map tiles"
                        )
                    }
                }
                if (tilesFile.exists()) tilesFile.delete()
                tmpTiles.renameTo(tilesFile)
            } else {
                updatePackState(pack.slug) {
                    it.copy(
                        downloadedBytes = pack.tilesSizeBytes,
                        totalDownloadBytes = totalExpected,
                        progress = if (wantRouting) 0.68f else 0.98f,
                        statusNote = "Map tiles already saved"
                    )
                }
            }
            store.setPackUpdatedAt(pack.slug, pack.updatedAt)

            if (wantRouting && pack.routingUrl.isNullOrBlank()) {
                updatePackState(pack.slug) { it.copy(progress = 0.88f, statusNote = "Downloading offline road network...") }
                WorldOfflineEngine.downloadRoadGraphForState(context, pack.slug, pack.displayName)
            } else if (wantRouting && !pack.routingUrl.isNullOrBlank()) {
                val tmpZip = File(packsRoot, "${pack.slug}-routing.zip.tmp")
                val baseBytes = pack.tilesSizeBytes
                streamToFileResumable(pack.routingUrl, tmpZip, pack.routingSizeBytes) { zipBytes ->
                    val combined = baseBytes + zipBytes
                    updatePackState(pack.slug) {
                        it.copy(
                            downloadedBytes = combined,
                            totalDownloadBytes = totalExpected,
                            progress = (combined.toFloat() / totalExpected).coerceIn(0.68f, 0.95f),
                            statusNote = "Offline routing"
                        )
                    }
                }
                updatePackState(pack.slug) { it.copy(progress = 0.96f, statusNote = "Unpacking routing...") }
                val outDir = File(packsRoot, "${pack.slug}-routing")
                if (outDir.exists()) outDir.deleteRecursively()
                outDir.mkdirs()
                unzip(tmpZip, outDir)
                tmpZip.delete()
            }

            downloadPlacesIndexIfMissing(pack.slug, pack.placesUrl)
            downloadDemIfMissing(pack.slug, pack.tilesUrl)

            updatePackState(pack.slug) {
                it.copy(
                    downloaded = true,
                    updateAvailable = false,
                    downloading = false,
                    progress = 1f,
                    downloadedBytes = totalExpected,
                    totalDownloadBytes = totalExpected,
                    statusNote = ""
                )
            }
            audio.playChime(MonoChime.PACK_DONE)
            _catalogueStatus.value = "All set. ${pack.displayName} is ready offline."
            pushOfflineManifestToWatch()
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            val mapReady = File(packsRoot, "${pack.slug}-tiles.pmtiles").let { it.exists() && it.length() > 1024 }
            val errShort = (e.message ?: e.javaClass.simpleName).take(48)
            updatePackState(pack.slug) {
                it.copy(
                    downloaded = mapReady,
                    updateAvailable = mapReady,
                    downloading = false,
                    progress = if (mapReady) 1f else 0f,
                    statusNote = if (mapReady) "Routing paused ($errShort) — tap amber Update to resume" else "Paused ($errShort) — tap Download to resume"
                )
            }
            _catalogueStatus.value = if (mapReady) {
                "${pack.displayName} map saved; routing paused ($errShort). Tap Update to resume."
            } else {
                "Paused ${pack.displayName}: $errShort. Tap Download to resume."
            }
            if (mapReady) pushOfflineManifestToWatch()
        }
    }

    fun deletePack(pack: OfflinePack) {
        activeJobs.remove(pack.slug)?.cancel()
        File(packsRoot, "${pack.slug}-tiles.pmtiles").delete()
        File(packsRoot, "${pack.slug}-tiles.tmp").delete()
        File(packsRoot, "${pack.slug}-routing.zip.tmp").delete()
        File(packsRoot, "${pack.slug}-routing").deleteRecursively()
        File(packsRoot, "${pack.slug}-places.gz").delete()
        File(packsRoot, "${pack.slug}-dem.pmtiles").delete()
        store.setPackUpdatedAt(pack.slug, null)
        updatePackState(pack.slug) {
            it.copy(downloaded = false, updateAvailable = false, downloading = false, progress = 0f, downloadedBytes = 0L, statusNote = "")
        }
        _catalogueStatus.value = "Removed ${pack.displayName} from this device."
        pushOfflineManifestToWatch()
    }

    fun pushOfflineManifestToWatch() {
        runCatching {
            val arr = JSONArray()
            _packs.value.filter { it.downloaded && it.tilesUrl.isNotBlank() }.forEach { p ->
                arr.put(JSONObject().apply {
                    put("slug", p.slug)
                    put("name", p.displayName)
                    put("tilesUrl", p.tilesUrl)
                    put("tilesSizeBytes", p.tilesSizeBytes)
                    put("updatedAt", p.updatedAt)
                })
            }
            val payload = arr.toString().toByteArray(Charsets.UTF_8)
            Wearable.getNodeClient(context).connectedNodes.addOnSuccessListener { nodes ->
                nodes.forEach { node ->
                    Wearable.getMessageClient(context).sendMessage(node.id, "/monobeam/offline_manifest", payload)
                }
            }
        }
    }

    fun scheduleAutoUpdates(enabled: Boolean) {
        val wm = WorkManager.getInstance(context)
        if (!enabled) {
            wm.cancelUniqueWork("monobeam_pack_auto_update")
            return
        }
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.UNMETERED)
            .build()
        val req = PeriodicWorkRequestBuilder<OfflinePackUpdateWorker>(7, TimeUnit.DAYS)
            .setConstraints(constraints)
            .build()
        wm.enqueueUniquePeriodicWork(
            "monobeam_pack_auto_update",
            ExistingPeriodicWorkPolicy.KEEP,
            req
        )
    }

    private fun downloadDemIfMissing(slug: String, tilesUrl: String? = null) {
        val dest = File(packsRoot, "$slug-dem.pmtiles")
        if (dest.exists() && dest.length() > 1024L) return
        val tmp = File(packsRoot, "$slug-dem.pmtiles.tmp")
        val url = tilesUrl?.takeIf { it.endsWith("-tiles.pmtiles") }
            ?.replace("-tiles.pmtiles", "-dem.pmtiles")
            ?: "https://github.com/Makarand9/MonoBeam/releases/download/map-packs/$slug-dem.pmtiles"
        runCatching {
            val req = Request.Builder().url(url).header("User-Agent", "MonoBeam-Android/6.27").build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@runCatching
                val body = resp.body ?: return@runCatching
                body.byteStream().use { input ->
                    FileOutputStream(tmp).use { output -> input.copyTo(output, 64 * 1024) }
                }
            }
            if (tmp.exists() && tmp.length() > 1024L) {
                if (dest.exists()) dest.delete()
                tmp.renameTo(dest)
            } else {
                tmp.delete()
            }
        }
    }

    private fun downloadPlacesIndexIfMissing(slug: String, customUrl: String? = null) {
        val dest = File(packsRoot, "$slug-places.gz")
        if (dest.exists() && dest.length() > 64L) return
        val tmp = File(packsRoot, "$slug-places.gz.tmp")
        val url = customUrl?.takeIf { it.isNotBlank() } ?: "https://github.com/Makarand9/MonoBeam/releases/download/map-packs/$slug-places.gz"
        runCatching {
            val req = Request.Builder().url(url).header("User-Agent", "MonoBeam-Android/6.21").build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@runCatching
                val body = resp.body ?: return@runCatching
                body.byteStream().use { input ->
                    FileOutputStream(tmp).use { output -> input.copyTo(output, 64 * 1024) }
                }
            }
            if (tmp.exists() && tmp.length() > 64L) {
                if (dest.exists()) dest.delete()
                tmp.renameTo(dest)
            } else {
                tmp.delete()
            }
        }
    }

    private fun updatePackState(slug: String, transform: (OfflinePack) -> OfflinePack) {
        _packs.value = _packs.value.map { if (it.slug == slug) transform(it) else it }
    }

    private suspend fun streamToFileResumable(
        url: String,
        dest: File,
        expectedSize: Long,
        onBytesWritten: (Long) -> Unit
    ) {
        var lastError: Exception? = null
        for (attempt in 1..5) {
            try {
                var existing = if (dest.exists()) dest.length() else 0L
                if (expectedSize > 0 && existing > expectedSize) {
                    dest.delete()
                    existing = 0L
                }
                if (expectedSize > 0 && existing == expectedSize) {
                    onBytesWritten(existing)
                    return
                }
                val reqBuilder = Request.Builder()
                    .url(url)
                    .header("User-Agent", "MonoBeam-Android/6.20")
                if (existing > 0) {
                    reqBuilder.header("Range", "bytes=$existing-")
                }
                client.newCall(reqBuilder.build()).execute().use { resp ->
                    if (resp.code == 416) {
                        dest.delete()
                        error("Range reset (416), retrying")
                    }
                    val isPartial = resp.code == 206
                    if (!resp.isSuccessful && resp.code != 206) {
                        error("HTTP ${resp.code}")
                    }
                    val body = resp.body ?: error("Empty response")
                    val append = isPartial && existing > 0
                    var written = if (append) existing else 0L
                    onBytesWritten(written)
                    body.byteStream().use { input ->
                        FileOutputStream(dest, append).use { output ->
                            val buf = ByteArray(64 * 1024)
                            var read: Int
                            var sinceReport = 0L
                            while (input.read(buf).also { read = it } != -1) {
                                if (!coroutineContext.isActive) throw CancellationException("Download cancelled")
                                output.write(buf, 0, read)
                                written += read
                                sinceReport += read
                                if (sinceReport >= 256 * 1024) {
                                    onBytesWritten(written)
                                    sinceReport = 0L
                                }
                            }
                            onBytesWritten(written)
                        }
                    }
                }
                if (expectedSize > 0 && dest.length() < expectedSize) {
                    error("Incomplete (${dest.length() / (1024 * 1024)}/${expectedSize / (1024 * 1024)} MB)")
                }
                return
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                lastError = e
                if (attempt < 5) delay(1500L * attempt)
            }
        }
        throw lastError ?: IllegalStateException("Download failed")
    }

    private fun unzip(zipFile: File, targetDir: File) {
        java.util.zip.ZipFile(zipFile).use { zf ->
            val entries = zf.entries()
            while (entries.hasMoreElements()) {
                val entry = entries.nextElement()
                val outFile = File(targetDir, entry.name)
                if (!outFile.canonicalPath.startsWith(targetDir.canonicalPath)) continue
                if (entry.isDirectory) {
                    outFile.mkdirs()
                } else {
                    outFile.parentFile?.mkdirs()
                    zf.getInputStream(entry).use { input ->
                        FileOutputStream(outFile).use { fos -> input.copyTo(fos, 64 * 1024) }
                    }
                }
            }
        }
    }
}

class OfflinePackUpdateWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {
    override suspend fun doWork(): Result {
        val app = applicationContext as? MonoBeamApp ?: return Result.success()
        app.packManager.refreshCatalogue()
        app.packManager.packs.value
            .filter { it.downloaded && it.updateAvailable }
            .forEach { app.packManager.downloadPack(it) }
        return Result.success()
    }
}
