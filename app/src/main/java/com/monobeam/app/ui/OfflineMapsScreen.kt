package com.monobeam.app.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Update
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.monobeam.app.MonoBeamApp
import com.monobeam.app.data.OfflinePack
import kotlinx.coroutines.launch

private enum class BrowseLevel { DOWNLOADED, WORLD, CONTINENT, COUNTRY }

private val WORLD_CONTINENTS = linkedMapOf(
    "Asia" to listOf("India", "Japan", "Singapore", "Thailand", "United Arab Emirates"),
    "Europe" to listOf("Germany", "France", "United Kingdom", "Italy", "Spain"),
    "North America" to listOf("United States", "Canada", "Mexico"),
    "South America" to listOf("Brazil", "Argentina", "Colombia"),
    "Africa" to listOf("South Africa", "Kenya", "Egypt"),
    "Australia & Oceania" to listOf("Australia", "New Zealand")
)

@Composable
fun OfflineMapsScreen(app: MonoBeamApp) {
    val packs by app.packManager.packs.collectAsStateWithLifecycle()
    val loading by app.packManager.loadingCatalogue.collectAsStateWithLifecycle()
    val status by app.packManager.catalogueStatus.collectAsStateWithLifecycle()
    val autoUpdate by app.store.autoUpdateWifiOnly.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()

    var level by remember { mutableStateOf(BrowseLevel.DOWNLOADED) }
    var selectedContinent by remember { mutableStateOf("") }
    var selectedCountry by remember { mutableStateOf("") }
    var includeRouting by remember { mutableStateOf(true) }

    LaunchedEffect(Unit) {
        if (packs.isEmpty()) app.packManager.refreshCatalogue()
    }

    val downloadedPacks = remember(packs) { packs.filter { it.downloaded || it.downloading } }
    val freeSpaceMb = remember(packs) { app.packManager.availableSpaceMb() }

    Column(
        Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp, vertical = 12.dp)
    ) {
        // Header with HERE WeGo-style drill-down navigation
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (level != BrowseLevel.DOWNLOADED) {
                IconButton(onClick = {
                    level = when (level) {
                        BrowseLevel.COUNTRY -> BrowseLevel.CONTINENT
                        BrowseLevel.CONTINENT -> BrowseLevel.WORLD
                        BrowseLevel.WORLD -> BrowseLevel.DOWNLOADED
                        BrowseLevel.DOWNLOADED -> BrowseLevel.DOWNLOADED
                    }
                }) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back")
                }
            }
            Column(Modifier.weight(1f)) {
                val title = when (level) {
                    BrowseLevel.DOWNLOADED -> "Offline maps"
                    BrowseLevel.WORLD -> "World"
                    BrowseLevel.CONTINENT -> selectedContinent
                    BrowseLevel.COUNTRY -> selectedCountry
                }
                Text(title, fontSize = 23.sp, fontWeight = FontWeight.Bold)
                val subtitle = when (level) {
                    BrowseLevel.DOWNLOADED -> "$status · ${freeSpaceMb} MB free"
                    BrowseLevel.WORLD -> "Choose a continent · ${freeSpaceMb} MB free"
                    BrowseLevel.CONTINENT -> "Choose a country"
                    BrowseLevel.COUNTRY -> if (selectedCountry == "India") "${packs.size} states & zones · ${freeSpaceMb} MB free" else "Coming soon"
                }
                Text(subtitle, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.65f))
            }
            IconButton(onClick = { scope.launch { app.packManager.refreshCatalogue() } }) {
                Icon(Icons.Default.Refresh, "Refresh")
            }
        }

        Spacer(Modifier.height(10.dp))

        when (level) {
            BrowseLevel.DOWNLOADED -> {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.onSurface.copy(alpha = 0.12f))
                ) {
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text("Update offline maps automatically", fontWeight = FontWeight.Medium, fontSize = 14.sp)
                            Text("Wi-Fi only · updates only regions you downloaded", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.65f))
                        }
                        Switch(
                            checked = autoUpdate,
                            onCheckedChange = {
                                app.store.setAutoUpdateWifiOnly(it)
                                app.packManager.scheduleAutoUpdates(it)
                            }
                        )
                    }
                }

                Spacer(Modifier.height(12.dp))

                Button(
                    onClick = { level = BrowseLevel.WORLD },
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth().heightIn(min = 50.dp),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp)
                ) {
                    Icon(Icons.Default.Public, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Download maps", fontWeight = FontWeight.SemiBold, fontSize = 14.sp, maxLines = 1)
                }

                Spacer(Modifier.height(14.dp))

                if (downloadedPacks.isEmpty()) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text(
                            "Nothing downloaded yet. Tap Download maps above to choose your region.",
                            fontSize = 14.sp,
                            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f)
                        )
                    }
                } else {
                    LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        items(downloadedPacks, key = { it.slug }) { pack ->
                            PackRowCard(
                                pack = pack,
                                includeRouting = includeRouting,
                                onDownload = { app.packManager.startDownload(pack, includeRouting) },
                                onCancel = { app.packManager.cancelDownload(pack.slug) },
                                onDelete = { app.packManager.deletePack(pack) }
                            )
                        }
                    }
                }
            }

            BrowseLevel.WORLD -> {
                LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    items(WORLD_CONTINENTS.keys.toList()) { continent ->
                        val count = WORLD_CONTINENTS[continent]?.size ?: 0
                        HierarchyRowCard(
                            title = continent,
                            subtitle = "$count countries",
                            onClick = {
                                selectedContinent = continent
                                level = BrowseLevel.CONTINENT
                            }
                        )
                    }
                }
            }

            BrowseLevel.CONTINENT -> {
                val countries = WORLD_CONTINENTS[selectedContinent].orEmpty()
                LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    items(countries) { country ->
                        val stateCount = if (country == "India") packs.size else 0
                        HierarchyRowCard(
                            title = country,
                            subtitle = if (country == "India") "$stateCount states & zones ready to download" else "Packs coming soon",
                            onClick = {
                                selectedCountry = country
                                level = BrowseLevel.COUNTRY
                            }
                        )
                    }
                }
            }

            BrowseLevel.COUNTRY -> {
                if (selectedCountry != "India") {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text(
                            "We haven't added $selectedCountry packs yet. Once published to your map-packs release, they'll show up right here automatically.",
                            fontSize = 14.sp,
                            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f)
                        )
                    }
                } else if (loading && packs.isEmpty()) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            CircularProgressIndicator()
                            Spacer(Modifier.height(10.dp))
                            Text("Getting states ready — just a moment", fontSize = 14.sp)
                        }
                    }
                } else {
                    // Toggle: Include offline turn-by-turn routing (saves ~30-40% size if turned off)
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surface,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.onSurface.copy(alpha = 0.12f))
                    ) {
                        Row(
                            Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text("Include offline routing", fontWeight = FontWeight.Medium, fontSize = 13.sp)
                                Text(
                                    if (includeRouting) "Map + offline turn-by-turn routes" else "Map tiles only (smaller download)",
                                    fontSize = 11.sp,
                                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.65f)
                                )
                            }
                            Switch(checked = includeRouting, onCheckedChange = { includeRouting = it })
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        items(packs, key = { it.slug }) { pack ->
                            PackRowCard(
                                pack = pack,
                                includeRouting = includeRouting,
                                onDownload = { app.packManager.startDownload(pack, includeRouting) },
                                onCancel = { app.packManager.cancelDownload(pack.slug) },
                                onDelete = { app.packManager.deletePack(pack) }
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun HierarchyRowCard(title: String, subtitle: String, onClick: () -> Unit) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.onSurface.copy(alpha = 0.12f)),
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick)
    ) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(title, fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
                Text(subtitle, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.65f))
            }
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null)
        }
    }
}

@Composable
private fun PackRowCard(
    pack: OfflinePack,
    includeRouting: Boolean,
    onDownload: () -> Unit,
    onCancel: () -> Unit,
    onDelete: () -> Unit
) {
    val tilesMb = pack.tilesSizeBytes / (1024.0 * 1024.0)
    val routingMb = pack.routingSizeBytes / (1024.0 * 1024.0)
    val selectedMb = tilesMb + if (includeRouting && !pack.routingUrl.isNullOrBlank()) routingMb else 0.0
    val sizeText = if (includeRouting && routingMb > 0.1) {
        String.format("%.1f MB (Map %.1f + Routing %.1f) · %s", selectedMb, tilesMb, routingMb, pack.updatedAt.ifBlank { "OSM" })
    } else {
        String.format("%.1f MB (Map only) · %s", tilesMb, pack.updatedAt.ifBlank { "OSM" })
    }

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.onSurface.copy(alpha = 0.12f))
    ) {
        Column(Modifier.fillMaxWidth().padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(pack.displayName, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                    Text(
                        sizeText,
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.65f)
                    )
                    if (pack.statusNote.isNotBlank()) {
                        Text(
                            pack.statusNote,
                            fontSize = 11.sp,
                            color = Color(0xFFFFB000)
                        )
                    }
                }
                if (pack.downloading) {
                    val dlMb = pack.downloadedBytes / (1024.0 * 1024.0)
                    val totMb = pack.totalDownloadBytes.coerceAtLeast(1L) / (1024.0 * 1024.0)
                    Column(horizontalAlignment = Alignment.End) {
                        Text("${(pack.progress * 100).toInt()}%", fontWeight = FontWeight.Bold, fontSize = 13.sp)
                        Text(String.format("%.0f/%.0f MB", dlMb, totMb), fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.65f))
                    }
                    IconButton(onClick = onCancel) {
                        Icon(Icons.Default.Close, "Pause download")
                    }
                } else if (pack.downloaded) {
                    if (pack.updateAvailable) {
                        IconButton(onClick = onDownload) {
                            Icon(Icons.Default.Update, "Update", tint = Color(0xFFFFB000))
                        }
                    }
                    IconButton(onClick = onDelete) {
                        Icon(Icons.Default.Delete, "Delete")
                    }
                } else {
                    IconButton(onClick = onDownload) {
                        Icon(Icons.Default.Download, "Download")
                    }
                }
            }
            if (pack.downloading) {
                Spacer(Modifier.height(8.dp))
                LinearProgressIndicator(progress = { pack.progress }, modifier = Modifier.fillMaxWidth())
            }
        }
    }
}
