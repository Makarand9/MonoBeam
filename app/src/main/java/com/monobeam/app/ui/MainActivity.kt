package com.monobeam.app.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.content.Context
import android.content.res.Configuration
import android.net.ConnectivityManager
import android.net.Network
import android.os.Build
import android.os.Bundle
import android.text.format.DateFormat
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.filled.History
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.input.ImeAction
import com.monobeam.app.nav.WearSyncManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.monobeam.app.MonoBeamApp
import com.monobeam.app.data.*
import com.monobeam.app.map.MonoBeamStyles
import com.monobeam.app.map.MonoPoiSprites
import com.monobeam.app.nav.NavigationController
import kotlinx.coroutines.launch
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.maps.MapLibreMap
import android.app.Activity
import android.speech.RecognizerIntent
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style
import org.maplibre.android.style.layers.CircleLayer
import org.maplibre.android.style.layers.LineLayer
import org.maplibre.android.style.layers.Property
import org.maplibre.android.style.layers.PropertyFactory
import org.maplibre.android.style.sources.GeoJsonSource
import org.maplibre.geojson.Feature
import org.maplibre.geojson.LineString
import org.maplibre.geojson.Point
import java.util.Date

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val app = application as MonoBeamApp

        setContent {
            val mapTheme by app.store.mapTheme.collectAsStateWithLifecycle()
            val isDark = mapTheme == MapTheme.DARK_MONO

            val colors = if (isDark) {
                darkColorScheme(
                    background = Color(0xFF0E1012),
                    surface = Color(0xFF16191D),
                    onBackground = Color(0xFFF2F4F7),
                    onSurface = Color(0xFFF2F4F7),
                    primary = Color(0xFFFFFFFF),
                    onPrimary = Color(0xFF0E1012)
                )
            } else {
                lightColorScheme(
                    background = Color(0xFFF4F4F2),
                    surface = Color(0xFFFFFFFF),
                    onBackground = Color(0xFF141619),
                    onSurface = Color(0xFF141619),
                    primary = Color(0xFF141619),
                    onPrimary = Color(0xFFFFFFFF)
                )
            }

            SideEffect {
                WindowCompat.getInsetsController(window, window.decorView).isAppearanceLightStatusBars = !isDark
                WindowCompat.getInsetsController(window, window.decorView).isAppearanceLightNavigationBars = !isDark
            }
            MaterialTheme(colorScheme = colors) {
                MonoBeamRoot(app)
            }
        }
    }
}

@Composable
private fun MonoBeamRoot(app: MonoBeamApp) {
    val context = LocalContext.current
    val navState by app.navController.state.collectAsStateWithLifecycle()
    val mapTheme by app.store.mapTheme.collectAsStateWithLifecycle()
    val liveTraffic by app.store.liveTrafficEnabled.collectAsStateWithLifecycle()
    val tomTomKey by app.store.tomTomApiKey.collectAsStateWithLifecycle()
    var activeTab by remember { mutableIntStateOf(0) }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { granted ->
        if (granted[Manifest.permission.ACCESS_FINE_LOCATION] == true ||
            granted[Manifest.permission.ACCESS_COARSE_LOCATION] == true
        ) {
            app.navController.startLocationUpdates(powerSaving = false)
        }
    }

    LaunchedEffect(Unit) {
        val hasFine = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        if (hasFine) {
            app.navController.startLocationUpdates(powerSaving = false)
        } else {
            val perms = buildList {
                add(Manifest.permission.ACCESS_FINE_LOCATION)
                add(Manifest.permission.ACCESS_COARSE_LOCATION)
                if (Build.VERSION.SDK_INT >= 33) add(Manifest.permission.POST_NOTIFICATIONS)
            }
            permissionLauncher.launch(perms.toTypedArray())
        }
    }

    val isLandscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
    val tabs = remember {
        listOf(
            Triple(0, "Map", Icons.Default.Map),
            Triple(1, "Offline", Icons.Default.CloudDownload),
            Triple(2, "Saved", Icons.Default.Bookmark),
            Triple(3, "Settings", Icons.Default.Tune)
        )
    }
    val showNavChrome = !navState.navigating && !(activeTab == 0 && navState.selectedPlace != null)

    BackHandler(enabled = activeTab != 0) {
        activeTab = 0
    }

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background,
        contentColor = MaterialTheme.colorScheme.onBackground
    ) {
        Box(Modifier.fillMaxSize()) {
            val contentModifier = when {
                activeTab == 0 -> Modifier.fillMaxSize()
                isLandscape -> Modifier
                    .fillMaxSize()
                    .displayCutoutPadding()
                    .statusBarsPadding()
                    .navigationBarsPadding()
                    .padding(start = 158.dp)
                else -> Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .navigationBarsPadding()
                    .padding(bottom = 74.dp)
            }

            Box(contentModifier) {
                when (activeTab) {
                    0 -> MapTabScreen(app, navState, mapTheme, liveTraffic, tomTomKey, onOpenOffline = { activeTab = 1 })
                    1 -> OfflineMapsScreen(app)
                    2 -> SavedPlacesScreen(app) { place ->
                        app.navController.selectDestination(SearchResult(place.name, place.subtitle, place.lat, place.lon))
                        activeTab = 0
                    }
                    3 -> SettingsScreen(app)
                }
            }

            if (showNavChrome) {
                if (isLandscape) {
                    // Landscape: Slim floating vertical navigation rail docked cleanly inside the display cutout border
                    Surface(
                        shape = RoundedCornerShape(20.dp),
                        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.96f),
                        contentColor = MaterialTheme.colorScheme.onSurface,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.onSurface.copy(alpha = 0.16f)),
                        tonalElevation = 4.dp,
                        modifier = Modifier
                            .align(if (activeTab == 0) Alignment.BottomStart else Alignment.CenterStart)
                            .displayCutoutPadding()
                            .navigationBarsPadding()
                            .padding(start = 12.dp, bottom = if (activeTab == 0) 10.dp else 0.dp)
                            .width(136.dp)
                    ) {
                        Column(
                            modifier = Modifier.padding(6.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            tabs.forEach { (idx, label, icon) ->
                                val selected = activeTab == idx
                                Surface(
                                    onClick = { activeTab = idx },
                                    shape = RoundedCornerShape(14.dp),
                                    color = if (selected) MaterialTheme.colorScheme.primary else Color.Transparent,
                                    contentColor = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 9.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Icon(
                                            icon,
                                            label,
                                            tint = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.72f),
                                            modifier = Modifier.size(18.dp)
                                        )
                                        Spacer(Modifier.width(9.dp))
                                        Text(
                                            label,
                                            fontSize = 12.sp,
                                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                            color = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.8f),
                                            maxLines = 1
                                        )
                                    }
                                }
                            }
                        }
                    }
                } else {
                    // Portrait: Compact floating rounded bottom pill
                    Surface(
                        shape = RoundedCornerShape(28.dp),
                        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.96f),
                        contentColor = MaterialTheme.colorScheme.onSurface,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.onSurface.copy(alpha = 0.16f)),
                        tonalElevation = 4.dp,
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .navigationBarsPadding()
                            .padding(horizontal = 16.dp, vertical = 10.dp)
                            .fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 5.dp),
                            horizontalArrangement = Arrangement.SpaceEvenly,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            tabs.forEach { (idx, label, icon) ->
                                val selected = activeTab == idx
                                Surface(
                                    onClick = { activeTab = idx },
                                    shape = RoundedCornerShape(22.dp),
                                    color = if (selected) MaterialTheme.colorScheme.primary else Color.Transparent,
                                    contentColor = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Column(
                                        modifier = Modifier.padding(vertical = 6.dp),
                                        horizontalAlignment = Alignment.CenterHorizontally
                                    ) {
                                        Icon(
                                            icon,
                                            label,
                                            tint = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f),
                                            modifier = Modifier.size(19.dp)
                                        )
                                        Text(
                                            label,
                                            fontSize = 10.sp,
                                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                            color = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.75f),
                                            maxLines = 1
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MapTabScreen(
    app: MonoBeamApp,
    state: NavUiState,
    mapTheme: MapTheme,
    liveTraffic: Boolean,
    tomTomKey: String,
    onOpenOffline: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val useImperial by app.store.useImperial.collectAsStateWithLifecycle()
    val speedWarning by app.store.speedWarningEnabled.collectAsStateWithLifecycle()
    val speedLimitKmh by app.store.speedLimitKmh.collectAsStateWithLifecycle()
    val voiceMode by app.store.voiceMode.collectAsStateWithLifecycle()
    var mapRef by remember { mutableStateOf<MapLibreMap?>(null) }
    var searchQuery by remember { mutableStateOf("") }
    var searchResults by remember { mutableStateOf<List<SearchResult>>(emptyList()) }
    var searchFocused by remember { mutableStateOf(false) }
    val recentSearches by app.store.recentSearches.collectAsStateWithLifecycle()
    val keyboardController = LocalSoftwareKeyboardController.current
    val focusManager = LocalFocusManager.current
    var tilted by remember { mutableStateOf(false) }
    val compass = remember { com.monobeam.app.nav.CompassManager(context) }
    val compassHeading by compass.azimuthDegrees.collectAsStateWithLifecycle()
    DisposableEffect(Unit) {
        compass.start()
        onDispose { compass.stop() }
    }

    val voiceLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val spoken = result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()?.trim().orEmpty()
            if (spoken.isNotBlank()) {
                val lower = spoken.lowercase()
                when {
                    lower.contains("oled") || lower.contains("lights down") || lower.contains("power saving") -> {
                        context.startActivity(Intent(context, OledNavActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP))
                    }
                    lower.contains("stop navigation") || lower.contains("end navigation") -> {
                        app.navController.stopNavigation()
                    }
                    lower.contains("mute") && !lower.contains("unmute") -> {
                        app.store.setVoiceMode(VoiceMode.MUTED)
                    }
                    lower.contains("unmute") -> {
                        app.store.setVoiceMode(VoiceMode.VOICE_AND_CHIMES)
                    }
                    lower.contains("how much longer") || lower.contains("eta") -> {
                        val etaText = NavigationController.formatDuration(state.remainingSeconds)
                        app.audio.speak("About $etaText left on your route.")
                    }
                    lower.startsWith("find ") -> {
                        val poi = lower.removePrefix("find ").removeSuffix(" nearby").removeSuffix(" along route").trim()
                        searchQuery = poi
                        scope.launch {
                            searchResults = app.router.searchPlaces(poi, state.currentLocation)
                            app.audio.speak("Showing $poi nearby.")
                        }
                    }
                    else -> {
                        val cleaned = lower.removePrefix("navigate to ").removePrefix("go to ").trim().ifBlank { spoken }
                        searchQuery = cleaned
                        scope.launch {
                            val results = app.router.searchPlaces(cleaned, state.currentLocation)
                            searchResults = results
                            if (lower.startsWith("navigate to ") && results.isNotEmpty()) {
                                val first = results.first()
                                searchResults = emptyList()
                                searchFocused = false
                                keyboardController?.hide()
                                focusManager.clearFocus()
                                app.store.addRecentSearch(first)
                                app.navController.selectDestination(first)
                            }
                        }
                    }
                }
            }
        }
    }

    fun launchVoiceInput() {
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_PROMPT, "Where would you like to go?")
            putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
        }
        runCatching { voiceLauncher.launch(intent) }
    }

    var isOnline by remember { mutableStateOf(MonoBeamStyles.isDeviceOnline(context)) }
    DisposableEffect(context) {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                isOnline = MonoBeamStyles.isDeviceOnline(context)
            }
            override fun onLost(network: Network) {
                isOnline = MonoBeamStyles.isDeviceOnline(context)
            }
            override fun onCapabilitiesChanged(network: Network, networkCapabilities: android.net.NetworkCapabilities) {
                isOnline = MonoBeamStyles.isDeviceOnline(context)
            }
        }
        runCatching { cm?.registerDefaultNetworkCallback(callback) }
        onDispose { runCatching { cm?.unregisterNetworkCallback(callback) } }
    }

    val styleUri = remember(mapTheme, liveTraffic, tomTomKey, isOnline) {
        MonoBeamStyles.buildNormalStyleUri(
            context, mapTheme, app.packManager.activePmtilesFile(), tomTomKey, liveTraffic, isOnline
        )
    }

    LaunchedEffect(styleUri, mapRef) {
        val m = mapRef ?: return@LaunchedEffect
        m.setStyle(Style.Builder().fromUri(styleUri)) { style ->
            MonoPoiSprites.registerAll(style, mapTheme)
            style.addSource(GeoJsonSource("mb-route-src"))
            style.addSource(GeoJsonSource("mb-me-src"))
            val routeHex = if (mapTheme == MapTheme.DARK_MONO) "#FFFFFF" else "#111316"
            style.addLayer(
                LineLayer("mb-route-layer", "mb-route-src").withProperties(
                    PropertyFactory.lineColor(routeHex),
                    PropertyFactory.lineWidth(6.0f),
                    PropertyFactory.lineCap(Property.LINE_CAP_ROUND),
                    PropertyFactory.lineJoin(Property.LINE_JOIN_ROUND)
                )
            )
            style.addLayer(
                CircleLayer("mb-me-layer", "mb-me-src").withProperties(
                    PropertyFactory.circleColor(routeHex),
                    PropertyFactory.circleRadius(8.0f),
                    PropertyFactory.circleStrokeColor(if (mapTheme == MapTheme.DARK_MONO) "#000000" else "#FFFFFF"),
                    PropertyFactory.circleStrokeWidth(3.0f)
                )
            )
        }
    }

    var hasAutoCentered by remember { mutableStateOf(false) }

    BackHandler(enabled = searchFocused || searchResults.isNotEmpty() || searchQuery.isNotEmpty()) {
        searchQuery = ""
        searchResults = emptyList()
        searchFocused = false
        keyboardController?.hide()
        focusManager.clearFocus()
    }

    BackHandler(enabled = state.selectedPlace != null && !state.navigating && !searchFocused && searchResults.isEmpty()) {
        app.navController.clearDestination()
    }

    LaunchedEffect(state.currentLocation, state.route, state.navigating, mapRef) {
        val m = mapRef ?: return@LaunchedEffect
        val loc = state.currentLocation
        if (loc != null) {
            m.style?.getSourceAs<GeoJsonSource>("mb-me-src")?.setGeoJson(
                Feature.fromGeometry(Point.fromLngLat(loc.lon, loc.lat))
            )
            if (state.navigating) {
                hasAutoCentered = true
                m.animateCamera(
                    CameraUpdateFactory.newCameraPosition(
                        CameraPosition.Builder()
                            .target(LatLng(loc.lat, loc.lon))
                            .zoom(16.5)
                            .bearing(state.headingDegrees.toDouble())
                            .tilt(if (tilted) 45.0 else 0.0)
                            .build()
                    ), 500
                )
            } else if (!hasAutoCentered && state.selectedPlace == null) {
                hasAutoCentered = true
                m.animateCamera(
                    CameraUpdateFactory.newLatLngZoom(LatLng(loc.lat, loc.lon), 15.5), 450
                )
            }
        }
        val pts = state.route?.points.orEmpty()
        m.style?.getSourceAs<GeoJsonSource>("mb-route-src")?.setGeoJson(
            if (pts.size >= 2) Feature.fromGeometry(LineString.fromLngLats(pts.map { Point.fromLngLat(it.lon, it.lat) }))
            else Feature.fromGeometry(LineString.fromLngLats(emptyList()))
        )
    }

    Box(Modifier.fillMaxSize()) {
        AndroidView(
            factory = { ctx ->
                MapView(ctx).apply {
                    onCreate(null)
                    onStart()
                    onResume()
                    getMapAsync { m ->
                        mapRef = m
                        m.uiSettings.isLogoEnabled = false
                        m.uiSettings.isAttributionEnabled = false
                        val initialLoc = state.currentLocation
                        if (initialLoc != null) {
                            hasAutoCentered = true
                            m.cameraPosition = CameraPosition.Builder()
                                .target(LatLng(initialLoc.lat, initialLoc.lon))
                                .zoom(15.5)
                                .build()
                        } else {
                            m.cameraPosition = CameraPosition.Builder()
                                .target(LatLng(20.5937, 78.9629))
                                .zoom(4.5)
                                .build()
                        }
                        m.addOnMapClickListener { latLng ->
                            val screenPt = m.projection.toScreenLocation(latLng)
                            val hit = m.queryRenderedFeatures(screenPt, "poi-labels", "place-labels").firstOrNull()
                            val hitName = hit?.getStringProperty("name:en")?.ifBlank { null }
                                ?: hit?.getStringProperty("name")?.ifBlank { null }
                            if (hitName != null) {
                                val cat = hit?.getStringProperty("class")?.replaceFirstChar { it.uppercase() } ?: "Place"
                                app.navController.selectDestination(
                                    SearchResult(name = hitName, subtitle = cat, lat = latLng.latitude, lon = latLng.longitude)
                                )
                                true
                            } else false
                        }
                        m.addOnMapLongClickListener { latLng ->
                            app.navController.selectDestination(
                                SearchResult(
                                    name = "Pinned spot",
                                    subtitle = String.format("%.4f, %.4f", latLng.latitude, latLng.longitude),
                                    lat = latLng.latitude,
                                    lon = latLng.longitude
                                )
                            )
                            true
                        }
                    }
                }
            },
            modifier = Modifier.fillMaxSize()
        )

        val isLandscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE

        // Shared action lambdas
        val openOled: () -> Unit = {
            context.startActivity(Intent(context, OledNavActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP))
        }
        val toggleTheme: () -> Unit = {
            app.store.toggleMapTheme()
            val nextMode = if (app.store.mapTheme.value == MapTheme.LIGHT_MONO) "LIGHT" else "DARK"
            WearSyncManager.sendMapMode(context, nextMode)
        }
        val toggleTilt: () -> Unit = {
            tilted = !tilted
            val m = mapRef
            if (m != null) {
                m.animateCamera(
                    CameraUpdateFactory.newCameraPosition(
                        CameraPosition.Builder(m.cameraPosition).tilt(if (tilted) 45.0 else 0.0).build()
                    ), 300
                )
            }
        }
        val resetNorth: () -> Unit = {
            val m = mapRef
            if (m != null) {
                m.animateCamera(
                    CameraUpdateFactory.newCameraPosition(
                        CameraPosition.Builder(m.cameraPosition).bearing(0.0).build()
                    ), 300
                )
            }
        }
        val recenterMap: () -> Unit = {
            val loc = state.currentLocation
            if (loc != null) {
                mapRef?.animateCamera(CameraUpdateFactory.newLatLngZoom(LatLng(loc.lat, loc.lon), 15.5), 400)
            }
        }
        val cycleVoice: () -> Unit = {
            val next = when (app.store.voiceMode.value) {
                VoiceMode.VOICE_AND_CHIMES -> VoiceMode.CHIMES_ONLY
                VoiceMode.CHIMES_ONLY -> VoiceMode.MUTED
                VoiceMode.MUTED -> VoiceMode.VOICE_AND_CHIMES
            }
            app.store.setVoiceMode(next)
        }
        val voiceIcon = when (voiceMode) {
            VoiceMode.MUTED -> Icons.Default.VolumeOff
            VoiceMode.CHIMES_ONLY -> Icons.Default.NotificationsActive
            VoiceMode.VOICE_AND_CHIMES -> Icons.Default.VolumeUp
        }
        val activeHeading = if (state.navigating) state.headingDegrees else compassHeading

        // =========================================================================
        // A. HOME / BROWSE MODE (Not Navigating)
        // =========================================================================
        if (!state.navigating) {
            // Slim Floating "Where to?" Search Pill (Top-Center in Portrait, Top-Left cutout-safe in Landscape)
            Column(
                Modifier
                    .align(if (isLandscape) Alignment.TopStart else Alignment.TopCenter)
                    .then(if (isLandscape) Modifier.displayCutoutPadding() else Modifier)
                    .statusBarsPadding()
                    .padding(
                        start = 12.dp,
                        end = if (isLandscape) 0.dp else 12.dp,
                        top = 8.dp
                    )
                    .then(if (isLandscape) Modifier.width(248.dp) else Modifier.fillMaxWidth())
            ) {
                Surface(
                    shape = RoundedCornerShape(24.dp),
                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.96f),
                    contentColor = MaterialTheme.colorScheme.onSurface,
                    tonalElevation = 4.dp,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.onSurface.copy(alpha = 0.16f))
                ) {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .height(46.dp)
                            .padding(start = 14.dp, end = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            Icons.Default.Search,
                            null,
                            tint = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.72f),
                            modifier = Modifier.size(19.dp)
                        )
                        Spacer(Modifier.width(10.dp))
                        Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                            if (searchQuery.isEmpty()) {
                                Text(
                                    "Where to?",
                                    fontSize = 14.sp,
                                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f),
                                    maxLines = 1
                                )
                            }
                            BasicTextField(
                                value = searchQuery,
                                onValueChange = { q ->
                                    searchQuery = q
                                    scope.launch {
                                        searchResults = if (q.isBlank()) emptyList() else app.router.searchPlaces(q, state.currentLocation)
                                    }
                                },
                                singleLine = true,
                                textStyle = TextStyle(
                                    color = MaterialTheme.colorScheme.onSurface,
                                    fontSize = 14.sp
                                ),
                                cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                                keyboardActions = KeyboardActions(
                                    onSearch = {
                                        keyboardController?.hide()
                                        focusManager.clearFocus()
                                        if (searchResults.isNotEmpty()) {
                                            val first = searchResults.first()
                                            searchQuery = first.name
                                            searchResults = emptyList()
                                            searchFocused = false
                                            app.store.addRecentSearch(first)
                                            app.navController.selectDestination(first)
                                            mapRef?.animateCamera(
                                                CameraUpdateFactory.newLatLngZoom(LatLng(first.lat, first.lon), 14.0), 450
                                            )
                                        }
                                    }
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .onFocusChanged { searchFocused = it.isFocused }
                            )
                        }
                        if (searchQuery.isNotEmpty()) {
                            IconButton(
                                onClick = {
                                    searchQuery = ""
                                    searchResults = emptyList()
                                    keyboardController?.hide()
                                    focusManager.clearFocus()
                                    searchFocused = false
                                },
                                modifier = Modifier.size(34.dp)
                            ) {
                                Icon(
                                    Icons.Default.Close,
                                    "Clear",
                                    tint = MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                        IconButton(
                            onClick = {
                                keyboardController?.hide()
                                focusManager.clearFocus()
                                searchFocused = false
                                launchVoiceInput()
                            },
                            modifier = Modifier.size(36.dp)
                        ) {
                            Icon(
                                Icons.Default.Mic,
                                "Voice search",
                                tint = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.size(19.dp)
                            )
                        }
                    }
                }

                if (searchResults.isNotEmpty()) {
                    Spacer(Modifier.height(6.dp))
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.98f),
                        contentColor = MaterialTheme.colorScheme.onSurface,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.onSurface.copy(alpha = 0.16f))
                    ) {
                        LazyColumn(Modifier.heightIn(max = if (isLandscape) 180.dp else 240.dp)) {
                            items(searchResults) { item ->
                                Column(
                                    Modifier
                                        .fillMaxWidth()
                                        .clickable {
                                            searchQuery = item.name
                                            searchResults = emptyList()
                                            searchFocused = false
                                            keyboardController?.hide()
                                            focusManager.clearFocus()
                                            app.store.addRecentSearch(item)
                                            app.navController.selectDestination(item)
                                            mapRef?.animateCamera(
                                                CameraUpdateFactory.newLatLngZoom(LatLng(item.lat, item.lon), 14.0), 450
                                            )
                                        }
                                        .padding(horizontal = 14.dp, vertical = 10.dp)
                                ) {
                                    Text(item.name, color = MaterialTheme.colorScheme.onSurface, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(item.subtitle, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                                HorizontalDivider(color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.1f))
                            }
                        }
                    }
                } else if (searchFocused && searchQuery.isBlank() && recentSearches.isNotEmpty()) {
                    Spacer(Modifier.height(6.dp))
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.98f),
                        contentColor = MaterialTheme.colorScheme.onSurface,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.onSurface.copy(alpha = 0.16f))
                    ) {
                        Column {
                            Row(
                                Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text("Recent searches", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f), modifier = Modifier.weight(1f))
                                TextButton(onClick = { app.store.clearRecentSearches() }, contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp)) {
                                    Text("Clear", fontSize = 12.sp, color = MaterialTheme.colorScheme.primary)
                                }
                            }
                            HorizontalDivider(color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.1f))
                            LazyColumn(Modifier.heightIn(max = if (isLandscape) 160.dp else 220.dp)) {
                                items(recentSearches) { item ->
                                    Row(
                                        Modifier
                                            .fillMaxWidth()
                                            .clickable {
                                                searchQuery = item.name
                                                searchResults = emptyList()
                                                searchFocused = false
                                                keyboardController?.hide()
                                                focusManager.clearFocus()
                                                app.store.addRecentSearch(item)
                                                app.navController.selectDestination(item)
                                                mapRef?.animateCamera(
                                                    CameraUpdateFactory.newLatLngZoom(LatLng(item.lat, item.lon), 14.0), 450
                                                )
                                            }
                                            .padding(horizontal = 12.dp, vertical = 8.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Icon(Icons.Default.History, null, tint = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f), modifier = Modifier.size(18.dp))
                                        Spacer(Modifier.width(10.dp))
                                        Column(Modifier.weight(1f)) {
                                            Text(item.name, color = MaterialTheme.colorScheme.onSurface, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                            if (item.subtitle.isNotBlank()) {
                                                Text(item.subtitle, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                            }
                                        }
                                        IconButton(onClick = { app.store.removeRecentSearch(item) }, modifier = Modifier.size(28.dp)) {
                                            Icon(Icons.Default.Close, "Remove", tint = MaterialTheme.colorScheme.onSurface, modifier = Modifier.size(16.dp))
                                        }
                                    }
                                    HorizontalDivider(color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.1f))
                                }
                            }
                        }
                    }
                }
            }

            // Route Preview Card (when a destination is selected before starting nav)
            if (state.selectedPlace != null) {
                Surface(
                    shape = RoundedCornerShape(22.dp),
                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.97f),
                    contentColor = MaterialTheme.colorScheme.onSurface,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.onSurface.copy(alpha = 0.16f)),
                    modifier = Modifier
                        .align(if (isLandscape) Alignment.BottomStart else Alignment.BottomCenter)
                        .then(if (isLandscape) Modifier.displayCutoutPadding() else Modifier)
                        .navigationBarsPadding()
                        .padding(horizontal = 12.dp, vertical = 10.dp)
                        .then(if (isLandscape) Modifier.width(276.dp) else Modifier.fillMaxWidth())
                ) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(
                                    state.selectedPlace.name,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    fontSize = 17.sp,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    if (state.calculatingRoute) "Working out the best way there"
                                    else state.route?.let {
                                        "${NavigationController.formatDuration(it.totalDurationSeconds)} · ${NavigationController.formatDistance(it.totalDistanceMeters, useImperial)} · ${it.sourceLabel}"
                                    } ?: state.statusMessage,
                                    fontSize = 12.sp,
                                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.72f),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            IconButton(
                                onClick = {
                                    app.store.savePlace(
                                        SavedPlace(
                                            id = "${state.selectedPlace.lat}_${state.selectedPlace.lon}",
                                            name = state.selectedPlace.name,
                                            subtitle = state.selectedPlace.subtitle,
                                            lat = state.selectedPlace.lat,
                                            lon = state.selectedPlace.lon
                                        )
                                    )
                                },
                                modifier = Modifier.size(36.dp)
                            ) {
                                Icon(Icons.Default.BookmarkAdd, "Save place", tint = MaterialTheme.colorScheme.onSurface, modifier = Modifier.size(20.dp))
                            }
                            IconButton(
                                onClick = { app.navController.clearDestination() },
                                modifier = Modifier.size(36.dp)
                            ) {
                                Icon(Icons.Default.Close, "Close", tint = MaterialTheme.colorScheme.onSurface, modifier = Modifier.size(20.dp))
                            }
                        }

                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            TravelMode.entries.forEach { mode ->
                                FilterChip(
                                    selected = state.travelMode == mode,
                                    onClick = { app.navController.setTravelMode(mode) },
                                    label = { Text(mode.label, fontSize = 12.sp) }
                                )
                            }
                        }

                        if (state.outOfOfflineAreaWarning != null) {
                            Surface(
                                color = Color(0x22FFB000),
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.fillMaxWidth().clickable { onOpenOffline() }
                            ) {
                                Text(
                                    state.outOfOfflineAreaWarning,
                                    fontSize = 11.sp,
                                    color = Color(0xFFFFB000),
                                    modifier = Modifier.padding(8.dp)
                                )
                            }
                        }

                        Button(
                            onClick = { app.navController.startNavigation() },
                            enabled = state.route != null && !state.calculatingRoute,
                            modifier = Modifier.fillMaxWidth().height(44.dp),
                            shape = RoundedCornerShape(14.dp)
                        ) {
                            Text("Start navigation", fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        } else {
            // =========================================================================
            // B. ACTIVE NAVIGATION MODE (Max-Map Portrait + Cutout-Safe Left-Card Landscape)
            // =========================================================================
            val step = state.route?.steps?.getOrNull(state.currentStepIndex + 1)
                ?: state.route?.steps?.getOrNull(state.currentStepIndex)
            val turnIcon = when {
                step?.modifier?.contains("left") == true -> Icons.Default.TurnLeft
                step?.modifier?.contains("right") == true -> Icons.Default.TurnRight
                else -> Icons.Default.Straight
            }
            val arrival = remember(state.remainingSeconds) {
                DateFormat.getTimeFormat(context)
                    .format(Date(System.currentTimeMillis() + (state.remainingSeconds * 1000).toLong()))
            }
            val dispSpeed = NavigationController.formatSpeed(state.speedKmh, useImperial)
            val unitLabel = if (useImperial) "mph" else "km/h"
            val overSpeed = speedWarning && state.speedKmh > speedLimitKmh
            val speedColor = if (overSpeed) Color(0xFFFF5A4D) else MaterialTheme.colorScheme.onSurface

            if (isLandscape) {
                // LANDSCAPE ACTIVE NAV: Slim floating vertical HUD card docked cleanly inside cutout border
                Surface(
                    shape = RoundedCornerShape(22.dp),
                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.97f),
                    contentColor = MaterialTheme.colorScheme.onSurface,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.onSurface.copy(alpha = 0.16f)),
                    modifier = Modifier
                        .align(Alignment.CenterStart)
                        .displayCutoutPadding()
                        .statusBarsPadding()
                        .navigationBarsPadding()
                        .padding(start = 12.dp, top = 8.dp, bottom = 8.dp)
                        .width(236.dp)
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(turnIcon, null, tint = MaterialTheme.colorScheme.onSurface, modifier = Modifier.size(30.dp))
                            Spacer(Modifier.width(10.dp))
                            Column(Modifier.weight(1f)) {
                                Text(
                                    NavigationController.formatDistance(state.distanceToNextTurnMeters, useImperial),
                                    color = MaterialTheme.colorScheme.onSurface,
                                    fontSize = 21.sp,
                                    fontWeight = FontWeight.Bold,
                                    lineHeight = 23.sp
                                )
                                Text(
                                    step?.instruction ?: "Continue straight",
                                    fontSize = 13.sp,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.85f)
                                )
                            }
                        }
                        LaneGuidanceBar(step?.modifier ?: "straight")

                        HorizontalDivider(color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.14f))

                        Column {
                            Text(
                                NavigationController.formatDuration(state.remainingSeconds),
                                color = MaterialTheme.colorScheme.onSurface,
                                fontSize = 19.sp,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                "${NavigationController.formatDistance(state.remainingDistanceMeters, useImperial)} · $arrival",
                                fontSize = 12.sp,
                                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.72f)
                            )
                        }

                        HorizontalDivider(color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.14f))

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            IconButton(
                                onClick = { app.navController.stopNavigation() },
                                modifier = Modifier.size(38.dp)
                            ) {
                                Icon(Icons.Default.Close, "End navigation", tint = MaterialTheme.colorScheme.onSurface, modifier = Modifier.size(22.dp))
                            }
                            Surface(
                                shape = CircleShape,
                                color = MaterialTheme.colorScheme.background,
                                contentColor = speedColor,
                                border = BorderStroke(
                                    if (overSpeed) 2.dp else 1.dp,
                                    if (overSpeed) Color(0xFFFF5A4D) else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.22f)
                                ),
                                modifier = Modifier.size(46.dp)
                            ) {
                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.Center
                                ) {
                                    Text("$dispSpeed", color = speedColor, fontSize = 16.sp, fontWeight = FontWeight.Bold, lineHeight = 17.sp)
                                    Text(unitLabel, color = speedColor.copy(alpha = 0.7f), fontSize = 8.sp, lineHeight = 9.sp)
                                }
                            }
                        }
                    }
                }
            } else {
                // PORTRAIT ACTIVE NAV: Slim top turn card + circular speedometer + tight floating bottom ETA pill
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.97f),
                    contentColor = MaterialTheme.colorScheme.onSurface,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.onSurface.copy(alpha = 0.16f)),
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .statusBarsPadding()
                        .padding(horizontal = 12.dp, vertical = 6.dp)
                        .fillMaxWidth()
                ) {
                    Row(
                        Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(turnIcon, null, tint = MaterialTheme.colorScheme.onSurface, modifier = Modifier.size(30.dp))
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(
                                NavigationController.formatDistance(state.distanceToNextTurnMeters, useImperial),
                                color = MaterialTheme.colorScheme.onSurface,
                                fontSize = 22.sp,
                                fontWeight = FontWeight.Bold,
                                lineHeight = 24.sp
                            )
                            Text(
                                step?.instruction ?: "Continue straight",
                                fontSize = 14.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.85f)
                            )
                        }
                        Spacer(Modifier.width(8.dp))
                        LaneGuidanceBar(step?.modifier ?: "straight")
                    }
                }

                // Circular Speedometer (bottom-left above ETA pill)
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.96f),
                    contentColor = speedColor,
                    border = BorderStroke(
                        if (overSpeed) 2.5.dp else 1.dp,
                        if (overSpeed) Color(0xFFFF5A4D) else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.2f)
                    ),
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .navigationBarsPadding()
                        .padding(start = 12.dp, bottom = 74.dp)
                        .size(52.dp)
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                        Text("$dispSpeed", color = speedColor, fontSize = 18.sp, fontWeight = FontWeight.Bold, lineHeight = 20.sp)
                        Text(unitLabel, color = speedColor.copy(alpha = 0.7f), fontSize = 9.sp, lineHeight = 10.sp)
                    }
                }

                // Tight Floating Rounded Bottom ETA Pill
                Surface(
                    shape = RoundedCornerShape(26.dp),
                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.97f),
                    contentColor = MaterialTheme.colorScheme.onSurface,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.onSurface.copy(alpha = 0.16f)),
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .navigationBarsPadding()
                        .padding(horizontal = 12.dp, vertical = 10.dp)
                        .fillMaxWidth()
                ) {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        IconButton(
                            onClick = { app.navController.stopNavigation() },
                            modifier = Modifier.size(38.dp)
                        ) {
                            Icon(Icons.Default.Close, "End navigation", tint = MaterialTheme.colorScheme.onSurface, modifier = Modifier.size(21.dp))
                        }
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(
                                NavigationController.formatDuration(state.remainingSeconds),
                                color = MaterialTheme.colorScheme.onSurface,
                                fontSize = 18.sp,
                                fontWeight = FontWeight.Bold,
                                lineHeight = 20.sp
                            )
                            Text(
                                "${NavigationController.formatDistance(state.remainingDistanceMeters, useImperial)} · $arrival",
                                fontSize = 12.sp,
                                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.72f)
                            )
                        }
                        Spacer(Modifier.size(38.dp))
                    }
                }
            }
        }

        // =========================================================================
        // C. ALL 6 RIGHT-SIDE TOGGLES (Available in BOTH Portrait & Landscape,
        //    Home & Active Navigation, safely clear of display cutout & status bar)
        // =========================================================================
        if (isLandscape) {
            // Compact 2x3 cluster on right edge so all 6 toggles fit cleanly in horizontal orientation
            Column(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .displayCutoutPadding()
                    .statusBarsPadding()
                    .padding(top = 10.dp, end = 12.dp),
                verticalArrangement = Arrangement.spacedBy(7.dp),
                horizontalAlignment = Alignment.End
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                    OledRailButton(onClick = openOled)
                    RailIconButton(
                        icon = if (mapTheme == MapTheme.DARK_MONO) Icons.Default.LightMode else Icons.Default.DarkMode,
                        label = "Switch monochrome theme",
                        onClick = toggleTheme
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                    RailIconButton(
                        icon = Icons.Default.ViewInAr,
                        label = "Toggle tilt",
                        onClick = toggleTilt
                    )
                    MonoCompassBadge(
                        headingDegrees = activeHeading,
                        onClick = resetNorth
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                    RailIconButton(
                        icon = Icons.Default.MyLocation,
                        label = "My location",
                        onClick = recenterMap
                    )
                    RailIconButton(
                        icon = voiceIcon,
                        label = "Voice guidance mode",
                        onClick = cycleVoice
                    )
                }
            }
        } else {
            // Portrait: Clean single vertical column of all 6 toggles
            Column(
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .padding(end = 12.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(7.dp)
            ) {
                OledRailButton(onClick = openOled)
                RailIconButton(
                    icon = if (mapTheme == MapTheme.DARK_MONO) Icons.Default.LightMode else Icons.Default.DarkMode,
                    label = "Switch monochrome theme",
                    onClick = toggleTheme
                )
                RailIconButton(
                    icon = Icons.Default.ViewInAr,
                    label = "Toggle tilt",
                    onClick = toggleTilt
                )
                MonoCompassBadge(
                    headingDegrees = activeHeading,
                    onClick = resetNorth
                )
                RailIconButton(
                    icon = Icons.Default.MyLocation,
                    label = "My location",
                    onClick = recenterMap
                )
                RailIconButton(
                    icon = voiceIcon,
                    label = "Voice guidance mode",
                    onClick = cycleVoice
                )
            }
        }
    }
}

@Composable
private fun OledRailButton(onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(13.dp),
        color = Color.Black,
        contentColor = Color.White,
        border = BorderStroke(1.5.dp, Color(0xFFFFB000)),
        modifier = Modifier.size(42.dp)
    ) {
        Box(contentAlignment = Alignment.Center) {
            Canvas(Modifier.size(18.dp)) {
                drawCircle(color = Color.White, style = Stroke(width = 1.6.dp.toPx()))
                drawArc(color = Color.White, startAngle = -90f, sweepAngle = 180f, useCenter = true)
            }
        }
    }
}

@Composable
private fun RailIconButton(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(13.dp),
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.96f),
        contentColor = MaterialTheme.colorScheme.onSurface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.onSurface.copy(alpha = 0.18f)),
        modifier = Modifier.size(42.dp)
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(icon, label, tint = MaterialTheme.colorScheme.onSurface, modifier = Modifier.size(20.dp))
        }
    }
}
