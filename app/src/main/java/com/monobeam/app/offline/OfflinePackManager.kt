package com.monobeam.app.offline

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.monobeam.app.MonoBeamApp
import com.monobeam.app.audio.MonoBeamAudio
import com.monobeam.app.audio.MonoChime
import com.monobeam.app.data.MonoBeamStore
import com.monobeam.app.data.OfflinePack
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.TimeUnit
import java.util.zip.ZipInputStream

class OfflinePackManager(
    private val context: Context,
    private val store: MonoBeamStore,
    private val audio: MonoBeamAudio
) {
    private val client = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(120, TimeUnit.SECONDS)
        .build()

    private val packsRoot = File(context.filesDir, "monobeam_packs").apply { mkdirs() }

    private val _packs = MutableStateFlow<List<OfflinePack>>(emptyList())
    val packs: StateFlow<List<OfflinePack>> = _packs.asStateFlow()

    private val _loadingCatalogue = MutableStateFlow(false)
    val loadingCatalogue: StateFlow<Boolean> = _loadingCatalogue.asStateFlow()

    private val _catalogueStatus = MutableStateFlow("Nothing downloaded yet. Pick an area and we'll keep it ready offline.")
    val catalogueStatus: StateFlow<String> = _catalogueStatus.asStateFlow()

    fun activePmtilesFile(): File? =
        packsRoot.listFiles()?.firstOrNull { it.name.endsWith("-tiles.pmtiles") && it.length() > 1024 }

    fun activeRoutingDirs(): List<File> =
        packsRoot.listFiles()?.filter { it.isDirectory && it.name.endsWith("-routing") } ?: emptyList()

    fun hasAnyDownloadedPack(): Boolean = activePmtilesFile() != null

    suspend fun refreshCatalogue() = withContext(Dispatchers.IO) {
        _loadingCatalogue.value = true
        _catalogueStatus.value = "Checking available offline maps — just a moment"
        try {
            val req = Request.Builder()
                .url("https://api.github.com/repos/Makarand9/QuestMap/releases/tags/map-packs")
                .header("Accept", "application/vnd.github+json")
                .header("User-Agent", "MonoBeam-Android/1.0")
                .build()
            val body = client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) error("Catalogue unavailable (${resp.code})")
                resp.body?.string().orEmpty()
            }
            val assets = JSONObject(body).optJSONArray("assets")
            val tilesMap = mutableMapOf<String, Triple<String, Long, String>>()
            val routeMap = mutableMapOf<String, Pair<String, Long>>()

            if (assets != null) {
                for (i in 0 until assets.length()) {
                    val a = assets.getJSONObject(i)
                    val name = a.getString("name")
                    val url = a.getString("browser_download_url")
                    val size = a.getLong("size")
                    val updated = a.optString("updated_at", "").take(10)
                    when {
                        name.endsWith("-tiles.pmtiles") -> {
                            val slug = name.removeSuffix("-tiles.pmtiles")
                            tilesMap[slug] = Triple(url, size, updated)
                        }
                        name.endsWith("-routing.zip") -> {
                            val slug = name.removeSuffix("-routing.zip")
                            routeMap[slug] = url to size
                        }
                    }
                }
            }

            val built = tilesMap.keys.sorted().map { slug ->
                val (tUrl, tSize, updatedAt) = tilesMap.getValue(slug)
                val (rUrl, rSize) = routeMap[slug] ?: (null to 0L)
                val localTiles = File(packsRoot, "$slug-tiles.pmtiles")
                val downloaded = localTiles.exists() && localTiles.length() > 1024
                val savedDate = store.getPackUpdatedAt(slug)
                val updateAvail = downloaded && savedDate != null && updatedAt.isNotBlank() && savedDate != updatedAt
                OfflinePack(
                    slug = slug,
                    displayName = slug.split("-").joinToString(" ") { w ->
                        w.replaceFirstChar { it.uppercase() }
                    },
                    tilesUrl = tUrl,
                    tilesSizeBytes = tSize,
                    routingUrl = rUrl,
                    routingSizeBytes = rSize,
                    updatedAt = updatedAt,
                    downloaded = downloaded,
                    updateAvailable = updateAvail
                )
            }
            _packs.value = built
            _catalogueStatus.value = if (built.any { it.downloaded }) {
                "Your saved maps are ready offline."
            } else {
                "Nothing downloaded yet. Pick an area and we'll keep it ready offline."
            }
        } catch (e: Exception) {
            _catalogueStatus.value = "You're offline, and that's fine. Showing maps already on your device."
            loadLocalOnlyPacks()
        } finally {
            _loadingCatalogue.value = false
        }
    }

    private fun loadLocalOnlyPacks() {
        val local = packsRoot.listFiles()
            ?.filter { it.name.endsWith("-tiles.pmtiles") }
            ?.map { f ->
                val slug = f.name.removeSuffix("-tiles.pmtiles")
                OfflinePack(
                    slug = slug,
                    displayName = slug.split("-").joinToString(" ") { it.replaceFirstChar { c -> c.uppercase() } },
                    tilesUrl = "",
                    tilesSizeBytes = f.length(),
                    routingUrl = null,
                    routingSizeBytes = 0L,
                    updatedAt = store.getPackUpdatedAt(slug) ?: "Saved locally",
                    downloaded = true
                )
            }.orEmpty()
        if (local.isNotEmpty()) _packs.value = local
    }

    suspend fun downloadPack(pack: OfflinePack) = withContext(Dispatchers.IO) {
        updatePackState(pack.slug) { it.copy(downloading = true, progress = 0.02f) }
        try {
            val tilesFile = File(packsRoot, "${pack.slug}-tiles.pmtiles")
            val tmpTiles = File(packsRoot, "${pack.slug}-tiles.tmp")
            val totalExpected = (pack.tilesSizeBytes + pack.routingSizeBytes).coerceAtLeast(1L)
            var downloadedSoFar = 0L

            streamToFile(pack.tilesUrl, tmpTiles) { delta ->
                downloadedSoFar += delta
                updatePackState(pack.slug) { it.copy(progress = (downloadedSoFar.toFloat() / totalExpected).coerceIn(0.02f, 0.96f)) }
            }
            if (tilesFile.exists()) tilesFile.delete()
            tmpTiles.renameTo(tilesFile)

            if (!pack.routingUrl.isNullOrBlank()) {
                val tmpZip = File(packsRoot, "${pack.slug}-routing.zip")
                streamToFile(pack.routingUrl, tmpZip) { delta ->
                    downloadedSoFar += delta
                    updatePackState(pack.slug) { it.copy(progress = (downloadedSoFar.toFloat() / totalExpected).coerceIn(0.02f, 0.98f)) }
                }
                val outDir = File(packsRoot, "${pack.slug}-routing")
                if (outDir.exists()) outDir.deleteRecursively()
                outDir.mkdirs()
                unzip(tmpZip, outDir)
                tmpZip.delete()
            }

            store.setPackUpdatedAt(pack.slug, pack.updatedAt)
            updatePackState(pack.slug) {
                it.copy(downloaded = true, updateAvailable = false, downloading = false, progress = 1f)
            }
            audio.playChime(MonoChime.PACK_DONE)
            com.monobeam.app.nav.WearSyncManager.sendOfflinePackManifest(context, _packs.value)
            _catalogueStatus.value = "All set. ${pack.displayName} is ready offline."
        } catch (e: Exception) {
            updatePackState(pack.slug) { it.copy(downloading = false, progress = 0f) }
            _catalogueStatus.value = "Couldn't finish ${pack.displayName} right now. Check your connection and try again."
        }
    }

    fun deletePack(pack: OfflinePack) {
        File(packsRoot, "${pack.slug}-tiles.pmtiles").delete()
        File(packsRoot, "${pack.slug}-routing").deleteRecursively()
        store.setPackUpdatedAt(pack.slug, null)
        updatePackState(pack.slug) { it.copy(downloaded = false, updateAvailable = false, progress = 0f) }
        _catalogueStatus.value = "Removed ${pack.displayName} from this device."
        com.monobeam.app.nav.WearSyncManager.sendOfflinePackManifest(context, _packs.value)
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

    private fun updatePackState(slug: String, transform: (OfflinePack) -> OfflinePack) {
        _packs.value = _packs.value.map { if (it.slug == slug) transform(it) else it }
    }

    private fun streamToFile(url: String, dest: File, onDelta: (Long) -> Unit) {
        val req = Request.Builder().url(url).header("User-Agent", "MonoBeam-Android/1.0").build()
        client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) error("Download failed (${resp.code})")
            val body = resp.body ?: error("Empty body")
            body.byteStream().use { input ->
                FileOutputStream(dest).use { output ->
                    val buf = ByteArray(16 * 1024)
                    var read: Int
                    var acc = 0L
                    while (input.read(buf).also { read = it } != -1) {
                        output.write(buf, 0, read)
                        acc += read
                        if (acc >= 256 * 1024) {
                            onDelta(acc)
                            acc = 0L
                        }
                    }
                    if (acc > 0) onDelta(acc)
                }
            }
        }
    }

    private fun unzip(zipFile: File, targetDir: File) {
        ZipInputStream(zipFile.inputStream().buffered()).use { zis ->
            var entry = zis.nextEntry
            while (entry != null) {
                val outFile = File(targetDir, entry.name)
                if (entry.isDirectory) {
                    outFile.mkdirs()
                } else {
                    outFile.parentFile?.mkdirs()
                    FileOutputStream(outFile).use { fos -> zis.copyTo(fos) }
                }
                zis.closeEntry()
                entry = zis.nextEntry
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
