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
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Update
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.monobeam.app.MonoBeamApp
import com.monobeam.app.data.OfflinePack
import com.monobeam.app.offline.WorldCountryPack
import com.monobeam.app.offline.WorldOfflineEngine
import kotlinx.coroutines.launch

private enum class BrowseLevel { DOWNLOADED, WORLD, CONTINENT, COUNTRY, STATE }

private data class IndiaDistrictEntry(val district: String, val state: String)

private val INDIA_STATE_PACK_CANDIDATES: Map<String, Pair<String, String>> = linkedMapOf(
    "Andaman and Nicobar Islands" to ("andaman-nicobar" to "india-east"),
    "Andhra Pradesh" to ("andhra-pradesh" to "india-south"),
    "Arunachal Pradesh" to ("arunachal-pradesh" to "india-northeast"),
    "Assam" to ("assam" to "india-northeast"),
    "Bihar" to ("bihar" to "india-east"),
    "Chandigarh" to ("chandigarh" to "india-north"),
    "Chhattisgarh" to ("chhattisgarh" to "india-central"),
    "Dadra and Nagar Haveli and Daman and Diu" to ("dadra-daman" to "india-west"),
    "Delhi" to ("delhi-ncr" to "india-north"),
    "Goa" to ("goa" to "india-west"),
    "Gujarat" to ("gujarat" to "india-west"),
    "Haryana" to ("haryana" to "india-north"),
    "Himachal Pradesh" to ("himachal-pradesh" to "india-north"),
    "Jammu and Kashmir" to ("jammu-kashmir" to "india-north"),
    "Jharkhand" to ("jharkhand" to "india-east"),
    "Karnataka" to ("karnataka" to "india-south"),
    "Kerala" to ("kerala" to "india-south"),
    "Ladakh" to ("ladakh" to "india-north"),
    "Lakshadweep" to ("lakshadweep" to "india-south"),
    "Madhya Pradesh" to ("madhya-pradesh" to "india-central"),
    "Maharashtra" to ("maharashtra" to "india-west"),
    "Manipur" to ("manipur" to "india-northeast"),
    "Meghalaya" to ("meghalaya" to "india-northeast"),
    "Mizoram" to ("mizoram" to "india-northeast"),
    "Nagaland" to ("nagaland" to "india-northeast"),
    "Odisha" to ("odisha" to "india-east"),
    "Puducherry" to ("puducherry" to "india-south"),
    "Punjab" to ("punjab" to "india-north"),
    "Rajasthan" to ("rajasthan" to "india-north"),
    "Sikkim" to ("sikkim" to "india-northeast"),
    "Tamil Nadu" to ("tamil-nadu" to "india-south"),
    "Telangana" to ("telangana" to "india-south"),
    "Tripura" to ("tripura" to "india-northeast"),
    "Uttar Pradesh" to ("uttar-pradesh" to "india-north"),
    "Uttarakhand" to ("uttarakhand" to "india-north"),
    "West Bengal" to ("west-bengal" to "india-east")
)

private fun resolveIndiaPack(stateName: String, packsBySlug: Map<String, OfflinePack>): OfflinePack? {
    val pair = INDIA_STATE_PACK_CANDIDATES[stateName] ?: return null
    return packsBySlug[pair.first] ?: packsBySlug[pair.second] ?: packsBySlug["central-zone"]
}

@Composable
fun OfflineMapsScreen(app: MonoBeamApp, onNextTab: () -> Unit = {}) {
    val context = LocalContext.current
    val packs by app.packManager.packs.collectAsStateWithLifecycle()
    val loading by app.packManager.loadingCatalogue.collectAsStateWithLifecycle()
    val status by app.packManager.catalogueStatus.collectAsStateWithLifecycle()
    val autoUpdate by app.store.autoUpdateWifiOnly.collectAsStateWithLifecycle()
    val worldDl by WorldOfflineEngine.downloadStatus.collectAsStateWithLifecycle()
    val worldSaved by WorldOfflineEngine.downloadedSlugs.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()

    var level by remember { mutableStateOf(BrowseLevel.DOWNLOADED) }
    var selectedContinent by remember { mutableStateOf("") }
    var selectedCountry by remember { mutableStateOf("") }
    var selectedState by remember { mutableStateOf("") }
    var searchQuery by remember { mutableStateOf("") }
    var includeRouting by remember { mutableStateOf(true) }

    val indiaDistricts = remember {
        runCatching {
            context.assets.open("india_districts.csv").bufferedReader().useLines { lines ->
                lines.mapNotNull { line ->
                    val p = line.split("|")
                    if (p.size >= 3) IndiaDistrictEntry(district = p[1], state = p[2]) else null
                }.toList()
            }
        }.getOrDefault(emptyList())
    }
    val worldCountries = remember { WorldOfflineEngine.loadWorldCountries(context) }
    val worldBySlug = remember(worldCountries) { worldCountries.associateBy { it.slug } }
    val worldByCountry = remember(worldCountries) { worldCountries.associateBy { it.country } }
    val continents = remember(worldCountries) {
        val map = linkedMapOf<String, MutableList<String>>()
        listOf("Asia", "Europe", "Africa", "North America", "South America", "Oceania", "Antarctica").forEach {
            map[it] = mutableListOf()
        }
        map["Asia"]?.add("India")
        worldCountries.forEach { wc ->
            map.getOrPut(wc.continent) { mutableListOf() }.add(wc.country)
        }
        map.forEach { (_, list) -> list.sort() }
        map
    }
    val districtsByState = remember(indiaDistricts) { indiaDistricts.groupBy { it.state } }
    val packsBySlug = remember(packs) { packs.associateBy { it.slug } }

    LaunchedEffect(Unit) {
        if (packs.isEmpty()) app.packManager.refreshCatalogue()
    }

    val downloadedPacks = remember(packs) { packs.filter { it.downloaded || it.downloading } }
    val downloadedWorld = remember(worldSaved, worldBySlug) { worldSaved.mapNotNull { worldBySlug[it] }.sortedBy { it.country } }
    val freeSpaceMb = remember(packs, worldSaved) { app.packManager.availableSpaceMb() }

    Column(
        Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp, vertical = 12.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (level != BrowseLevel.DOWNLOADED) {
                IconButton(onClick = {
                    searchQuery = ""
                    level = when (level) {
                        BrowseLevel.STATE -> BrowseLevel.COUNTRY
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
                if (level == BrowseLevel.DOWNLOADED) {
                    MetroPivotHeader(
                        activeTitle = "offline",
                        nextTitle = "saved",
                        onNextClick = onNextTab
                    )
                } else {
                    val title = when (level) {
                        BrowseLevel.WORLD -> "world"
                        BrowseLevel.CONTINENT -> selectedContinent.lowercase()
                        BrowseLevel.COUNTRY -> selectedCountry.lowercase()
                        BrowseLevel.STATE -> selectedState.lowercase()
                        BrowseLevel.DOWNLOADED -> "offline"
                    }
                    Text("OFFLINE", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 1.8.sp, color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.5f))
                    Text(title, fontSize = 38.sp, fontWeight = FontWeight.Light, lineHeight = 42.sp, maxLines = 1)
                }
                val subtitle = when (level) {
                    BrowseLevel.DOWNLOADED -> "${downloadedPacks.size + downloadedWorld.size} saved · ${freeSpaceMb} MB free"
                    BrowseLevel.WORLD -> "All 7 continents · ${freeSpaceMb} MB free"
                    BrowseLevel.CONTINENT -> "${continents[selectedContinent]?.size ?: 0} countries & territories"
                    BrowseLevel.COUNTRY -> if (selectedCountry == "India") "All 36 States & UTs · ${indiaDistricts.size} districts" else "Offline map + A* road routing"
                    BrowseLevel.STATE -> "${districtsByState[selectedState]?.size ?: 0} districts covered offline"
                }
                Text(subtitle, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.65f))
            }
            IconButton(onClick = { scope.launch { app.packManager.refreshCatalogue() } }) {
                Icon(Icons.Default.Refresh, "Refresh")
            }
        }

        if (worldDl.activeSlug != null) {
            Spacer(Modifier.height(8.dp))
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.surface
            ) {
                Column(Modifier.fillMaxWidth().padding(12.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(worldDl.label, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                        IconButton(onClick = { WorldOfflineEngine.cancelDownload() }, modifier = Modifier.size(28.dp)) {
                            Icon(Icons.Default.Close, "Cancel", modifier = Modifier.size(16.dp))
                        }
                    }
                    Spacer(Modifier.height(4.dp))
                    LinearProgressIndicator(progress = { worldDl.progress.coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth())
                }
            }
        }

        Spacer(Modifier.height(10.dp))

        when (level) {
            BrowseLevel.DOWNLOADED -> {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surface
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
                    Text("Download maps (All 250 countries)", fontWeight = FontWeight.SemiBold, fontSize = 14.sp, maxLines = 1)
                }

                Spacer(Modifier.height(14.dp))

                if (downloadedPacks.isEmpty() && downloadedWorld.isEmpty()) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text(
                            "Nothing downloaded yet. Tap Download maps above to choose any country or Indian district.",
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
                        items(downloadedWorld, key = { it.slug }) { wp ->
                            WorldCountryRowCard(
                                pack = wp,
                                downloaded = true,
                                busy = worldDl.activeSlug != null,
                                onDownload = { WorldOfflineEngine.startCountryDownload(context, wp, includeRouting) },
                                onDelete = { WorldOfflineEngine.deleteCountry(context, wp.slug) }
                            )
                        }
                    }
                }
            }

            BrowseLevel.WORLD -> {
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    placeholder = { Text("Search any of 250 countries or 735 Indian districts...", fontSize = 13.sp) },
                    leadingIcon = { Icon(Icons.Default.Search, null, Modifier.size(18.dp)) },
                    trailingIcon = {
                        if (searchQuery.isNotEmpty()) {
                            IconButton(onClick = { searchQuery = "" }) {
                                Icon(Icons.Default.Close, "Clear", Modifier.size(18.dp))
                            }
                        }
                    },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(10.dp))
                val q = searchQuery.trim().lowercase()
                if (q.isNotEmpty()) {
                    val matchedCountries = worldCountries.filter { it.country.lowercase().contains(q) || it.state.lowercase().contains(q) }.take(25)
                    val matchedDistricts = indiaDistricts.filter { it.district.lowercase().contains(q) || it.state.lowercase().contains(q) }.take(25)
                    LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        if ("india".contains(q)) {
                            item {
                                HierarchyRowCard("India", "All 36 States & UTs (735 districts)") {
                                    selectedContinent = "Asia"; selectedCountry = "India"; searchQuery = ""; level = BrowseLevel.COUNTRY
                                }
                            }
                        }
                        items(matchedCountries, key = { it.slug }) { wp ->
                            WorldCountryRowCard(
                                pack = wp,
                                downloaded = worldSaved.contains(wp.slug),
                                busy = worldDl.activeSlug != null,
                                onDownload = { WorldOfflineEngine.startCountryDownload(context, wp, includeRouting) },
                                onDelete = { WorldOfflineEngine.deleteCountry(context, wp.slug) }
                            )
                        }
                        items(matchedDistricts) { d ->
                            HierarchyRowCard(d.district, "${d.state}, India") {
                                selectedContinent = "Asia"; selectedCountry = "India"; selectedState = d.state; searchQuery = ""; level = BrowseLevel.STATE
                            }
                        }
                    }
                } else {
                    LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        items(continents.keys.toList()) { continent ->
                            val count = continents[continent]?.size ?: 0
                            HierarchyRowCard(
                                title = continent,
                                subtitle = "$count countries & territories",
                                onClick = {
                                    selectedContinent = continent
                                    level = BrowseLevel.CONTINENT
                                }
                            )
                        }
                    }
                }
            }

            BrowseLevel.CONTINENT -> {
                val countriesList = continents[selectedContinent].orEmpty()
                LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(countriesList) { country ->
                        if (country == "India") {
                            HierarchyRowCard(
                                title = "India",
                                subtitle = "All 36 States & UTs (${indiaDistricts.size} districts) · Vector + GraphHopper",
                                onClick = {
                                    selectedCountry = "India"
                                    level = BrowseLevel.COUNTRY
                                }
                            )
                        } else {
                            val countryPacks = packs.filter { it.country.equals(country, ignoreCase = true) }
                            if (countryPacks.isNotEmpty()) {
                                val dlCount = countryPacks.count { it.downloaded }
                                HierarchyRowCard(
                                    title = country,
                                    subtitle = if (dlCount > 0) "${countryPacks.size} full offline packs ($dlCount saved) · Vector + GraphHopper" else "${countryPacks.size} full offline packs · Vector + GraphHopper",
                                    onClick = {
                                        selectedCountry = country
                                        level = BrowseLevel.COUNTRY
                                    }
                                )
                            } else {
                                val wp = worldByCountry[country]
                                if (wp != null) {
                                    WorldCountryRowCard(
                                        pack = wp,
                                        downloaded = worldSaved.contains(wp.slug),
                                        busy = worldDl.activeSlug != null,
                                        onDownload = { WorldOfflineEngine.startCountryDownload(context, wp, includeRouting) },
                                        onDelete = { WorldOfflineEngine.deleteCountry(context, wp.slug) }
                                    )
                                }
                            }
                        }
                    }
                }
            }

            BrowseLevel.COUNTRY -> {
                if (!selectedCountry.equals("India", ignoreCase = true)) {
                    val countryPacks = packs.filter { it.country.equals(selectedCountry, ignoreCase = true) }
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text("Include offline routing", fontWeight = FontWeight.Medium, fontSize = 13.sp)
                            Text(
                                if (includeRouting) "Vector map + GraphHopper + full place search" else "Map tiles only",
                                fontSize = 11.sp,
                                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f)
                            )
                        }
                        Switch(checked = includeRouting, onCheckedChange = { includeRouting = it })
                    }
                    LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(countryPacks, key = { it.slug }) { pk ->
                            PackRowCard(
                                pack = pk,
                                includeRouting = includeRouting,
                                onDownload = { app.packManager.startDownload(pk, includeRouting) },
                                onCancel = { app.packManager.cancelDownload(pk.slug) },
                                onDelete = { app.packManager.deletePack(pk) }
                            )
                        }
                    }
                } else if (loading && packs.isEmpty()) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            CircularProgressIndicator()
                            Spacer(Modifier.height(10.dp))
                            Text("Getting all 36 Indian states & UTs ready", fontSize = 14.sp)
                        }
                    }
                } else {
                    OutlinedTextField(
                        value = searchQuery,
                        onValueChange = { searchQuery = it },
                        placeholder = { Text("Search any Indian state or district (735)...", fontSize = 13.sp) },
                        leadingIcon = { Icon(Icons.Default.Search, null, Modifier.size(18.dp)) },
                        trailingIcon = {
                            if (searchQuery.isNotEmpty()) {
                                IconButton(onClick = { searchQuery = "" }) {
                                    Icon(Icons.Default.Close, "Clear", Modifier.size(18.dp))
                                }
                            }
                        },
                        singleLine = true,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(8.dp))
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surface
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

                    val q = searchQuery.trim().lowercase()
                    if (q.isNotEmpty()) {
                        val matchedDistricts = indiaDistricts.filter {
                            it.district.lowercase().contains(q) || it.state.lowercase().contains(q)
                        }.take(40)
                        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(matchedDistricts) { d ->
                                val pack = resolveIndiaPack(d.state, packsBySlug)
                                HierarchyRowCard(
                                    title = d.district,
                                    subtitle = "${d.state} · ${if (pack?.downloaded == true) "Downloaded offline" else "Tap to download state pack"}",
                                    onClick = {
                                        selectedState = d.state
                                        level = BrowseLevel.STATE
                                    }
                                )
                            }
                        }
                    } else {
                        val allStates = INDIA_STATE_PACK_CANDIDATES.keys.toList()
                        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(allStates) { stateName ->
                                val dCount = districtsByState[stateName]?.size ?: 0
                                val pack = resolveIndiaPack(stateName, packsBySlug)
                                val statusTag = when {
                                    pack?.downloaded == true -> "Downloaded"
                                    pack?.downloading == true -> "Downloading ${(pack.progress * 100).toInt()}%"
                                    pack != null -> "${pack.displayName} pack"
                                    else -> "Ready"
                                }
                                HierarchyRowCard(
                                    title = stateName,
                                    subtitle = "$dCount districts · $statusTag",
                                    onClick = {
                                        selectedState = stateName
                                        level = BrowseLevel.STATE
                                    }
                                )
                            }
                        }
                    }
                }
            }

            BrowseLevel.STATE -> {
                val pack = resolveIndiaPack(selectedState, packsBySlug)
                val stateDistricts = districtsByState[selectedState].orEmpty()

                if (pack != null) {
                    PackRowCard(
                        pack = pack,
                        includeRouting = includeRouting,
                        onDownload = { app.packManager.startDownload(pack, includeRouting) },
                        onCancel = { app.packManager.cancelDownload(pack.slug) },
                        onDelete = { app.packManager.deletePack(pack) }
                    )
                    Spacer(Modifier.height(10.dp))
                }
                Text(
                    "All ${stateDistricts.size} districts included in $selectedState:",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f)
                )
                Spacer(Modifier.height(6.dp))
                LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(stateDistricts) { d ->
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = MaterialTheme.colorScheme.surface,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(Modifier.padding(horizontal = 14.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text(d.district, fontSize = 14.sp, modifier = Modifier.weight(1f))
                                Text(
                                    if (pack?.downloaded == true) "Offline ready" else "Included",
                                    fontSize = 11.sp,
                                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun WorldCountryRowCard(
    pack: WorldCountryPack,
    downloaded: Boolean,
    busy: Boolean,
    onDownload: () -> Unit,
    onDelete: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surface,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(Modifier.padding(horizontal = 14.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(pack.country, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                Text(
                    if (downloaded) "Saved offline (map + A* road routing)" else "${pack.continent} · Offline map + road routing",
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.65f)
                )
            }
            if (downloaded) {
                IconButton(onClick = onDelete) {
                    Icon(Icons.Default.Delete, "Delete")
                }
            } else {
                IconButton(onClick = onDownload, enabled = !busy) {
                    Icon(Icons.Default.Download, "Download")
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
    val extraMb = pack.extraSizeBytes / (1024.0 * 1024.0)
    val selectedMb = tilesMb + extraMb + if (includeRouting && !pack.routingUrl.isNullOrBlank()) routingMb else 0.0
    val sizeText = if (includeRouting && routingMb > 0.1) {
        if (extraMb > 0.1) {
            String.format("%.1f MB (Map %.1f + Route %.1f + Topo/POI %.1f) · %s", selectedMb, tilesMb, routingMb, extraMb, pack.updatedAt.ifBlank { "OSM" })
        } else {
            String.format("%.1f MB (Map %.1f + Routing %.1f) · %s", selectedMb, tilesMb, routingMb, pack.updatedAt.ifBlank { "OSM" })
        }
    } else {
        String.format("%.1f MB (Map + Topo/POI) · %s", tilesMb + extraMb, pack.updatedAt.ifBlank { "OSM" })
    }

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surface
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
