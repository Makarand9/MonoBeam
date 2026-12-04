package com.monobeam.app.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.text.format.DateFormat
import androidx.activity.ComponentActivity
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
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.filled.History
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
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

    Scaffold(
        bottomBar = {
            if (!navState.navigating) {
                NavigationBar(containerColor = MaterialTheme.colorScheme.surface) {
                    val tabs = listOf(
                        Triple(0, "Map", Icons.Default.Map),
                        Triple(1, "Offline", Icons.Default.CloudDownload),
                        Triple(2, "Saved", Icons.Default.Bookmark),
                        Triple(3, "Settings", Icons.Default.Tune)
                    )
                    tabs.forEach { (idx, label, icon) ->
                        NavigationBarItem(
                            selected = activeTab == idx,
                            onClick = { activeTab = idx },
                            icon = { Icon(icon, label) },
                            label = { Text(label, fontSize = 11.sp) },
                            colors = NavigationBarItemDefaults.colors(
                                selectedIconColor = MaterialTheme.colorScheme.onPrimary,
                                selectedTextColor = MaterialTheme.colorScheme.onSurface,
                                indicatorColor = MaterialTheme.colorScheme.primary,
                                unselectedIconColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.55f),
                                unselectedTextColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.55f)
                            )
                        )
                    }
                }
            }
        }
    ) { innerPadding ->
        Box(Modifier.fillMaxSize().padding(innerPadding)) {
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

    val styleUri = remember(mapTheme, liveTraffic, tomTomKey) {
        MonoBeamStyles.buildNormalStyleUri(
            context, mapTheme, app.packManager.activePmtilesFile(), tomTomKey, liveTraffic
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

    LaunchedEffect(state.currentLocation, state.route, state.navigating, mapRef) {
        val m = mapRef ?: return@LaunchedEffect
        val loc = state.currentLocation
        if (loc != null) {
            m.style?.getSourceAs<GeoJsonSource>("mb-me-src")?.setGeoJson(
                Feature.fromGeometry(Point.fromLngLat(loc.lon, loc.lat))
            )
            if (state.navigating) {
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
                        m.cameraPosition = CameraPosition.Builder()
                            .target(LatLng(19.8762, 75.3433))
                            .zoom(11.5)
                            .build()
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

        // Top Search Bar (Idle) OR Turn-by-Turn Maneuver Banner (Navigating)
        if (!state.navigating) {
            Column(
                Modifier
                    .align(Alignment.TopCenter)
                    .padding(horizontal = 14.dp, vertical = 6.dp)
                    .fillMaxWidth()
            ) {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.96f),
                    tonalElevation = 4.dp,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.onSurface.copy(alpha = 0.14f))
                ) {
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Default.Search, null, tint = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.65f))
                        Spacer(Modifier.width(8.dp))
                        TextField(
                            value = searchQuery,
                            onValueChange = { q ->
                                searchQuery = q
                                scope.launch {
                                    searchResults = if (q.isBlank()) emptyList() else app.router.searchPlaces(q, state.currentLocation)
                                }
                            },
                            placeholder = { Text("Where to? Or press and hold map", fontSize = 14.sp) },
                            singleLine = true,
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
                            colors = TextFieldDefaults.colors(
                                focusedContainerColor = Color.Transparent,
                                unfocusedContainerColor = Color.Transparent,
                                focusedIndicatorColor = Color.Transparent,
                                unfocusedIndicatorColor = Color.Transparent
                            ),
                            modifier = Modifier
                                .weight(1f)
                                .onFocusChanged { searchFocused = it.isFocused }
                        )
                        if (searchQuery.isNotEmpty()) {
                            IconButton(onClick = {
                                searchQuery = ""
                                searchResults = emptyList()
                                keyboardController?.hide()
                                focusManager.clearFocus()
                                searchFocused = false
                            }) {
                                Icon(Icons.Default.Close, "Clear")
                            }
                        }
                        IconButton(onClick = {
                            keyboardController?.hide()
                            focusManager.clearFocus()
                            searchFocused = false
                            launchVoiceInput()
                        }) {
                            Icon(Icons.Default.Mic, "Voice search")
                        }
                    }
                }

                if (searchResults.isNotEmpty()) {
                    Spacer(Modifier.height(6.dp))
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surface,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.onSurface.copy(alpha = 0.14f))
                    ) {
                        LazyColumn(Modifier.heightIn(max = 240.dp)) {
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
                                    Text(item.name, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                                    Text(item.subtitle, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.65f))
                                }
                                HorizontalDivider(color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f))
                            }
                        }
                    }
                } else if (searchFocused && searchQuery.isBlank() && recentSearches.isNotEmpty()) {
                    Spacer(Modifier.height(6.dp))
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surface,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.onSurface.copy(alpha = 0.14f))
                    ) {
                        Column {
                            Row(
                                Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text("Recent searches", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.65f), modifier = Modifier.weight(1f))
                                TextButton(onClick = { app.store.clearRecentSearches() }, contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp)) {
                                    Text("Clear", fontSize = 12.sp)
                                }
                            }
                            HorizontalDivider(color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f))
                            LazyColumn(Modifier.heightIn(max = 220.dp)) {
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
                                        Icon(Icons.Default.History, null, tint = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f), modifier = Modifier.size(18.dp))
                                        Spacer(Modifier.width(10.dp))
                                        Column(Modifier.weight(1f)) {
                                            Text(item.name, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                            if (item.subtitle.isNotBlank()) {
                                                Text(item.subtitle, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.65f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                            }
                                        }
                                        IconButton(onClick = { app.store.removeRecentSearch(item) }, modifier = Modifier.size(28.dp)) {
                                            Icon(Icons.Default.Close, "Remove", modifier = Modifier.size(16.dp))
                                        }
                                    }
                                    HorizontalDivider(color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f))
                                }
                            }
                        }
                    }
                }
            }
        } else {
            val step = state.route?.steps?.getOrNull(state.currentStepIndex + 1)
                ?: state.route?.steps?.getOrNull(state.currentStepIndex)
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.97f),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.onSurface.copy(alpha = 0.18f)),
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(horizontal = 14.dp, vertical = 6.dp)
                    .fillMaxWidth()
            ) {
                Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    val icon = when {
                        step?.modifier?.contains("left") == true -> Icons.Default.TurnLeft
                        step?.modifier?.contains("right") == true -> Icons.Default.TurnRight
                        else -> Icons.Default.Straight
                    }
                    Icon(icon, null, Modifier.size(36.dp))
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            NavigationController.formatDistance(state.distanceToNextTurnMeters, useImperial),
                            fontSize = 26.sp, fontWeight = FontWeight.Bold
                        )
                        Text(
                            step?.instruction ?: "Continue straight",
                            fontSize = 15.sp, maxLines = 2, overflow = TextOverflow.Ellipsis
                        )
                        Spacer(Modifier.height(6.dp))
                        LaneGuidanceBar(step?.modifier ?: "straight")
                    }
                }
            }
        }

        // Right-hand Vertical Rail (OLED Power Saver + Light/Dark Toggle + Tilt + Locate)
        Column(
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .padding(end = 14.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // 1-tap OLED Power Saving switch
            Surface(
                onClick = {
                    context.startActivity(Intent(context, OledNavActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP))
                },
                shape = RoundedCornerShape(14.dp),
                color = Color.Black,
                border = BorderStroke(1.5.dp, Color(0xFFFFB000)),
                modifier = Modifier.size(48.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Canvas(Modifier.size(20.dp)) {
                        drawCircle(color = Color.White, style = Stroke(width = 1.6.dp.toPx()))
                        drawArc(color = Color.White, startAngle = -90f, sweepAngle = 180f, useCenter = true)
                    }
                }
            }

            // Light / Dark Monochrome Toggle
            RailIconButton(
                icon = if (mapTheme == MapTheme.DARK_MONO) Icons.Default.LightMode else Icons.Default.DarkMode,
                label = "Switch monochrome theme",
                onClick = {
                    app.store.toggleMapTheme()
                    val nextMode = if (app.store.mapTheme.value == MapTheme.LIGHT_MONO) "LIGHT" else "DARK"
                    WearSyncManager.sendMapMode(context, nextMode)
                }
            )

            // 2D / 3D Tilt
            RailIconButton(
                icon = Icons.Default.ViewInAr,
                label = "Toggle tilt",
                onClick = {
                    tilted = !tilted
                    val m = mapRef ?: return@RailIconButton
                    m.animateCamera(
                        CameraUpdateFactory.newCameraPosition(
                            CameraPosition.Builder(m.cameraPosition).tilt(if (tilted) 45.0 else 0.0).build()
                        ), 300
                    )
                }
            )

            // Hardware Compass Rose (tap to reset north-up)
            MonoCompassBadge(
                headingDegrees = if (state.navigating) state.headingDegrees else compassHeading,
                onClick = {
                    val m = mapRef ?: return@MonoCompassBadge
                    m.animateCamera(
                        CameraUpdateFactory.newCameraPosition(
                            CameraPosition.Builder(m.cameraPosition).bearing(0.0).build()
                        ), 300
                    )
                }
            )

            // Locate Me
            RailIconButton(
                icon = Icons.Default.MyLocation,
                label = "My location",
                onClick = {
                    val loc = state.currentLocation ?: return@RailIconButton
                    mapRef?.animateCamera(CameraUpdateFactory.newLatLngZoom(LatLng(loc.lat, loc.lon), 15.5), 400)
                }
            )

            // Mute / Chimes / Voice quick toggle right below Locate
            RailIconButton(
                icon = when (voiceMode) {
                    VoiceMode.MUTED -> Icons.Default.VolumeOff
                    VoiceMode.CHIMES_ONLY -> Icons.Default.NotificationsActive
                    VoiceMode.VOICE_AND_CHIMES -> Icons.Default.VolumeUp
                },
                label = "Voice guidance mode",
                onClick = {
                    val next = when (voiceMode) {
                        VoiceMode.VOICE_AND_CHIMES -> VoiceMode.CHIMES_ONLY
                        VoiceMode.CHIMES_ONLY -> VoiceMode.MUTED
                        VoiceMode.MUTED -> VoiceMode.VOICE_AND_CHIMES
                    }
                    app.store.setVoiceMode(next)
                }
            )
        }

        // Homescreen & Normal Nav Monochrome Speedometer with Speed Limit Warning
        if (state.selectedPlace == null || state.navigating) {
            val dispSpeed = NavigationController.formatSpeed(state.speedKmh, useImperial)
            val unitLabel = if (useImperial) "mph" else "km/h"
            val overSpeed = speedWarning && state.speedKmh > speedLimitKmh
            val speedColor = if (overSpeed) Color(0xFFFF5A4D) else MaterialTheme.colorScheme.onSurface
            Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.95f),
                border = BorderStroke(if (overSpeed) 2.5.dp else 1.dp, if (overSpeed) Color(0xFFFF5A4D) else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.18f)),
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(start = 14.dp, bottom = if (state.navigating) 96.dp else 16.dp)
                    .size(58.dp)
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                    Text("$dispSpeed", color = speedColor, fontSize = 20.sp, fontWeight = FontWeight.Bold, lineHeight = 22.sp)
                    Text(unitLabel, color = speedColor.copy(alpha = 0.65f), fontSize = 10.sp, lineHeight = 12.sp)
                }
            }
        }

        // Bottom Route Preview Card OR Active Navigation Bar
        if (state.selectedPlace != null && !state.navigating) {
            Surface(
                shape = RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.onSurface.copy(alpha = 0.14f)),
                modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth()
            ) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(state.selectedPlace.name, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                            Text(
                                if (state.calculatingRoute) "Working out the best way there"
                                else state.route?.let {
                                    "${NavigationController.formatDuration(it.totalDurationSeconds)} · ${NavigationController.formatDistance(it.totalDistanceMeters, useImperial)} · ${it.sourceLabel}"
                                } ?: state.statusMessage,
                                fontSize = 13.sp,
                                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f)
                            )
                        }
                        IconButton(onClick = {
                            app.store.savePlace(
                                SavedPlace(
                                    id = "${state.selectedPlace.lat}_${state.selectedPlace.lon}",
                                    name = state.selectedPlace.name,
                                    subtitle = state.selectedPlace.subtitle,
                                    lat = state.selectedPlace.lat,
                                    lon = state.selectedPlace.lon
                                )
                            )
                        }) {
                            Icon(Icons.Default.BookmarkAdd, "Save place")
                        }
                        IconButton(onClick = { app.navController.clearDestination() }) {
                            Icon(Icons.Default.Close, "Close")
                        }
                    }

                    // Mode selector (Drive / Bike / Walk)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TravelMode.entries.forEach { mode ->
                            FilterChip(
                                selected = state.travelMode == mode,
                                onClick = { app.navController.setTravelMode(mode) },
                                label = { Text(mode.label) }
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
                                fontSize = 12.sp,
                                color = Color(0xFFFFB000),
                                modifier = Modifier.padding(10.dp)
                            )
                        }
                    }

                    Button(
                        onClick = { app.navController.startNavigation() },
                        enabled = state.route != null && !state.calculatingRoute,
                        modifier = Modifier.fillMaxWidth().height(48.dp),
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        Text("Start navigation", fontWeight = FontWeight.Bold)
                    }
                }
            }
        } else if (state.navigating) {
            val arrival = remember(state.remainingSeconds) {
                DateFormat.getTimeFormat(context)
                    .format(Date(System.currentTimeMillis() + (state.remainingSeconds * 1000).toLong()))
            }
            Surface(
                shape = RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.onSurface.copy(alpha = 0.14f)),
                modifier = Modifier.align(Alignment.BottomCenter).navigationBarsPadding().fillMaxWidth()
            ) {
                Row(
                    Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    IconButton(onClick = { app.navController.stopNavigation() }) {
                        Icon(Icons.Default.Close, "End navigation")
                    }
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            NavigationController.formatDuration(state.remainingSeconds),
                            fontSize = 22.sp, fontWeight = FontWeight.Bold
                        )
                        Text(
                            "${NavigationController.formatDistance(state.remainingDistanceMeters, useImperial)} · $arrival · ${state.speedKmh} km/h",
                            fontSize = 13.sp,
                            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f)
                        )
                    }
                    IconButton(onClick = {
                        val next = when (app.store.voiceMode.value) {
                            VoiceMode.VOICE_AND_CHIMES -> VoiceMode.CHIMES_ONLY
                            VoiceMode.CHIMES_ONLY -> VoiceMode.MUTED
                            VoiceMode.MUTED -> VoiceMode.VOICE_AND_CHIMES
                        }
                        app.store.setVoiceMode(next)
                    }) {
                        val vMode by app.store.voiceMode.collectAsStateWithLifecycle()
                        Icon(
                            if (vMode == VoiceMode.MUTED) Icons.Default.VolumeOff else Icons.Default.VolumeUp,
                            "Voice mode"
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun RailIconButton(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.95f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.onSurface.copy(alpha = 0.16f)),
        modifier = Modifier.size(48.dp)
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(icon, label, Modifier.size(22.dp))
        }
    }
}
