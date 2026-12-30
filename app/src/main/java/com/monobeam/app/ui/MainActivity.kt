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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import android.hardware.SensorManager
import android.hardware.SensorEventListener
import android.hardware.SensorEvent
import android.hardware.Sensor
import android.text.format.DateFormat
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.togetherWith
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.ui.input.pointer.pointerInput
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
import androidx.compose.ui.graphics.Brush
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
import com.monobeam.app.nav.SyncRoomManager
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
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.maps.MapLibreMap
import android.app.Activity
import android.view.WindowManager
import android.speech.RecognizerIntent
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style
import org.maplibre.android.style.layers.CircleLayer
import org.maplibre.android.style.layers.SymbolLayer
import org.maplibre.android.style.expressions.Expression
import org.maplibre.android.style.layers.LineLayer
import org.maplibre.android.style.layers.Property
import org.maplibre.android.style.layers.PropertyFactory
import org.maplibre.android.style.sources.GeoJsonSource
import org.maplibre.geojson.Feature
import org.maplibre.geojson.LineString
import org.maplibre.geojson.Point
import java.util.Date

class MainActivity : ComponentActivity() {
    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= TRIM_MEMORY_UI_HIDDEN) {
            runCatching { (application as? MonoBeamApp)?.router?.releaseOfflineCache() }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val app = application as MonoBeamApp

        setContent {
            val mapTheme by app.store.mapTheme.collectAsStateWithLifecycle()
            val isDark = mapTheme == MapTheme.DARK_MONO

            val colors = if (isDark) {
                darkColorScheme(
                    background = Color(0xFF000000),
                    surface = Color(0xFF101216),
                    onBackground = Color(0xFFFFFFFF),
                    onSurface = Color(0xFFF4F6F9),
                    primary = Color(0xFFFFFFFF),
                    onPrimary = Color(0xFF000000),
                    secondary = Color(0xFFB8C0CC),
                    secondaryContainer = Color(0xFF1A1D22),
                    onSecondaryContainer = Color(0xFFFFFFFF)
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
            MaterialTheme(colorScheme = colors, typography = MetroTypography) {
                ProvideTextStyle(TextStyle(fontFamily = MetroFontFamily)) {
                    MonoBeamRoot(app)
                }
            }
        }
    }
}

@Composable
private fun MonoBeamRoot(app: MonoBeamApp) {
    val context = LocalContext.current
    val navState by app.navController.state.collectAsStateWithLifecycle()
    val syncRoom by app.store.syncRoomCode.collectAsStateWithLifecycle()
    val handoffEvent by SyncRoomManager.incomingHandoff.collectAsStateWithLifecycle()
    val mapTheme by app.store.mapTheme.collectAsStateWithLifecycle()
    val liveTraffic by app.store.liveTrafficEnabled.collectAsStateWithLifecycle()
    val tomTomKey by app.store.tomTomApiKey.collectAsStateWithLifecycle()
    val rootLang by app.store.appLanguage.collectAsStateWithLifecycle()
    val keepScreenOnMode by app.store.keepScreenOnMode.collectAsStateWithLifecycle()
    LaunchedEffect(navState.navigating, keepScreenOnMode) {
        val act = context as? Activity
        if (navState.navigating && keepScreenOnMode == 1) {
            act?.window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        } else {
            act?.window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }
    var activeTab by remember { mutableIntStateOf(0) }
    LaunchedEffect(syncRoom) {
        SyncRoomManager.startAllTransports(
            context = context,
            roomRaw = syncRoom,
            onWatchAutoStart = { ev ->
                if (!app.navController.state.value.navigating) {
                    activeTab = 0
                    app.navController.startFromSyncHandoff(ev)
                }
            },
            onRemoteEnd = { sid -> app.navController.stopFromRemote(sid) },
            onRemoteDynamics = { payload -> app.drivingDynamics.mergeSyncJson(payload) }
        )
    }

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
    val tabs = remember(rootLang) {
        listOf(
            Triple(0, MonoBeamStrings.t(rootLang, "map"), Icons.Default.Map),
            Triple(1, MonoBeamStrings.t(rootLang, "offline"), Icons.Default.CloudDownload),
            Triple(2, MonoBeamStrings.t(rootLang, "saved"), Icons.Default.Bookmark),
            Triple(3, MonoBeamStrings.t(rootLang, "settings"), Icons.Default.Tune)
        )
    }
    var showTimeline by remember { mutableStateOf(false) }
    val showPortraitBottomBar = !isLandscape && !navState.navigating && !(activeTab == 0 && navState.selectedPlace != null)

    LaunchedEffect(navState.navigating) {
        if (navState.navigating) {
            showTimeline = false
            activeTab = 0
        }
    }

    BackHandler(enabled = activeTab != 0) {
        activeTab = 0
    }

    val swipeTabsModifier = Modifier.pointerInput(activeTab) {
        var dragSum = 0f
        detectHorizontalDragGestures(
            onDragStart = { dragSum = 0f },
            onHorizontalDrag = { _, dragAmount -> dragSum += dragAmount },
            onDragEnd = {
                if (dragSum < -70f && activeTab < 3) activeTab += 1
                else if (dragSum > 70f && activeTab > 0) activeTab -= 1
            }
        )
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
                    .padding(start = 16.dp, end = 16.dp)
                    .then(swipeTabsModifier)
                else -> Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .navigationBarsPadding()
                    .padding(bottom = 56.dp)
                    .then(swipeTabsModifier)
            }

            Box(contentModifier) {
                AnimatedContent(
                    targetState = activeTab,
                    transitionSpec = {
                        val forward = targetState > initialState
                        (slideInHorizontally(tween(240)) { if (forward) it / 5 else -it / 5 } + fadeIn(tween(220)))
                            .togetherWith(slideOutHorizontally(tween(200)) { if (forward) -it / 6 else it / 6 } + fadeOut(tween(180)))
                    },
                    label = "MetroTabTransition"
                ) { tab ->
                    when (tab) {
                        0 -> MapTabScreen(
                            app = app,
                            state = navState,
                            mapTheme = mapTheme,
                            liveTraffic = liveTraffic,
                            tomTomKey = tomTomKey,
                            activeTab = activeTab,
                            onSelectTab = { showTimeline = false; activeTab = it }, onOpenTimeline = { showTimeline = true }
                        )
                        1 -> OfflineMapsScreen(app, onNextTab = { activeTab = 2 })
                        2 -> SavedPlacesScreen(app, onNextTab = { activeTab = 3 }, onOpenTimeline = { showTimeline = true }) { place ->
                            app.navController.selectDestination(SearchResult(place.name, place.subtitle, place.lat, place.lon))
                            activeTab = 0
                        }
                        3 -> SettingsScreen(app, onNextTab = { activeTab = 0 })
                    }
                }
            }


            // 3-Device Sync Room Handoff Banner (Keep active / Standby / End all)
            val ev = handoffEvent
            if (ev != null) {
                Surface(
                    shape = RoundedCornerShape(0.dp),
                    color = Color(0xF5000000),
                    contentColor = Color.White,
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .statusBarsPadding()
                        .padding(horizontal = 12.dp, vertical = 10.dp)
                        .fillMaxWidth()
                ) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            "TRIP ON ${ev.source.uppercase()} · ${ev.transport.uppercase()}",
                            fontSize = 10.sp,
                            fontWeight = FontWeight.SemiBold,
                            letterSpacing = 1.4.sp,
                            color = Color.White.copy(alpha = 0.58f)
                        )
                        Text(
                            ev.destName,
                            fontSize = 18.sp,
                            fontWeight = FontWeight.Light,
                            color = Color.White,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier
                                    .weight(1f)
                                    .background(Color.White)
                                    .clickable {
                                        SyncRoomManager.dismissHandoff()
                                        activeTab = 0
                                        app.navController.startFromSyncHandoff(ev)
                                    }
                                    .padding(vertical = 8.dp)
                            ) {
                                Text("keep active", color = Color.Black, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                            }
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier
                                    .weight(1f)
                                    .background(Color(0xFF1F2329))
                                    .clickable { SyncRoomManager.dismissHandoff() }
                                    .padding(vertical = 8.dp)
                            ) {
                                Text("standby", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Light)
                            }
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier
                                    .weight(1f)
                                    .background(Color(0xFF2B1B1B))
                                    .clickable {
                                        SyncRoomManager.dismissHandoff()
                                        app.navController.stopNavigation(notifyWatch = true)
                                        SyncRoomManager.publishEnd(context, syncRoom, ev.sessionId)
                                    }
                                    .padding(vertical = 8.dp)
                            ) {
                                Text("end all", color = Color(0xFFFF8A80), fontSize = 13.sp, fontWeight = FontWeight.Light)
                            }
                        }
                    }
                }
            }


            if (showTimeline) {
                BackHandler(enabled = true) { showTimeline = false }
                Box(Modifier.fillMaxSize().padding(bottom = if (showPortraitBottomBar) 56.dp else 0.dp)) {
                    TimelineScreen(
                        app = app,
                        onClose = { showTimeline = false },
                        onNavigateTo = { res ->
                            showTimeline = false
                            activeTab = 0
                            app.navController.selectDestination(res)
                        }
                    )
                }
            }

            // Portrait: Razor-slim pure Metro bottom App Bar (supports tap OR horizontal swipe!)
            if (showPortraitBottomBar) {
                Surface(
                    shape = RoundedCornerShape(0.dp),
                    color = MaterialTheme.colorScheme.background.copy(alpha = 0.96f),
                    contentColor = MaterialTheme.colorScheme.onBackground,
                    
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .then(swipeTabsModifier)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(52.dp)
                            .padding(horizontal = 8.dp),
                        horizontalArrangement = Arrangement.SpaceEvenly,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        tabs.forEach { (idx, label, icon) ->
                            val selected = activeTab == idx
                            val itemTint by animateColorAsState(
                                targetValue = if (selected) MaterialTheme.colorScheme.onBackground else MaterialTheme.colorScheme.onBackground.copy(alpha = 0.42f),
                                animationSpec = tween(220),
                                label = "TabTint"
                            )
                            val pillBg by animateColorAsState(
                                targetValue = if (selected) MaterialTheme.colorScheme.onBackground.copy(alpha = 0.10f) else Color.Transparent,
                                animationSpec = tween(220),
                                label = "TabBg"
                            )
                            Row(
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxHeight()
                                    .padding(vertical = 6.dp, horizontal = 3.dp)
                                    .background(pillBg, RoundedCornerShape(6.dp))
                                    .clickable { showTimeline = false; activeTab = idx },
                                horizontalArrangement = Arrangement.Center,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(icon, label, tint = itemTint, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(5.dp))
                                Text(
                                    label,
                                    fontSize = 14.sp,
                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Light,
                                    color = itemTint,
                                    maxLines = 1
                                )
                            }
                        }
                    }
                }
            }

            if (isLandscape && activeTab != 0) {
                Surface(
                    onClick = { activeTab = 0 },
                    shape = RoundedCornerShape(6.dp),
                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.95f),
                    contentColor = MaterialTheme.colorScheme.onSurface,
                    
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .displayCutoutPadding()
                        .navigationBarsPadding()
                        .padding(12.dp)
                ) {
                    Row(
                        Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Default.Map, "Back to map", tint = MaterialTheme.colorScheme.onSurface, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("map", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface)
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun MapTabScreen(
    app: MonoBeamApp,
    state: NavUiState,
    mapTheme: MapTheme,
    liveTraffic: Boolean,
    tomTomKey: String,
    activeTab: Int,
    onSelectTab: (Int) -> Unit,
    onOpenTimeline: () -> Unit = {}
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val useImperial by app.store.useImperial.collectAsStateWithLifecycle()
    val speedWarning by app.store.speedWarningEnabled.collectAsStateWithLifecycle()
    val speedLimitKmh by app.store.speedLimitKmh.collectAsStateWithLifecycle()
    val voiceMode by app.store.voiceMode.collectAsStateWithLifecycle()
    val appLanguage by app.store.appLanguage.collectAsStateWithLifecycle()
    var mapRef by remember { mutableStateOf<MapLibreMap?>(null) }
    var searchQuery by remember { mutableStateOf("") }
    var searchResults by remember { mutableStateOf<List<SearchResult>>(emptyList()) }
    var searchFocused by remember { mutableStateOf(false) }
    val recentSearches by app.store.recentSearches.collectAsStateWithLifecycle()
    val savedPlaces by app.store.savedPlaces.collectAsStateWithLifecycle()
    val homePlace by app.store.homePlace.collectAsStateWithLifecycle()
    val workPlace by app.store.workPlace.collectAsStateWithLifecycle()
    var landscapeLeftDrawerOpen by remember { mutableStateOf(false) }
    var landscapeRightFanOpen by remember { mutableStateOf(false) }
    var searchJob by remember { mutableStateOf<Job?>(null) }
    var mapViewRef by remember { mutableStateOf<MapView?>(null) }
    var showNearbyPopup by remember { mutableStateOf(false) }
    var showDirectionsPlanner by remember { mutableStateOf(false) }
    var originQuery by remember { mutableStateOf("") }
    var destQuery by remember { mutableStateOf("") }
    var selectedOrigin by remember { mutableStateOf<SearchResult?>(null) }
    var selectedPlannerDest by remember { mutableStateOf<SearchResult?>(null) }
    var plannerResults by remember { mutableStateOf<List<SearchResult>>(emptyList()) }
    var editingOriginField by remember { mutableStateOf(false) }
    var nearbyStatus by remember { mutableStateOf<String?>(null) }

    DisposableEffect(Unit) {
        onDispose {
            runCatching {
                mapViewRef?.onPause()
                mapViewRef?.onStop()
                mapViewRef?.onDestroy()
            }
        }
    }

    fun triggerDebouncedSearch(q: String) {
        searchQuery = q
        nearbyStatus = null
        searchJob?.cancel()
        if (q.isBlank()) {
            searchResults = emptyList()
            return
        }
        searchJob = scope.launch {
            delay(260L)
            val res = app.router.searchPlaces(q, state.currentLocation)
            if (searchQuery == q) searchResults = res
        }
    }

    fun triggerNearbyCategory(cat: String) {
        showNearbyPopup = false
        landscapeLeftDrawerOpen = false
        searchQuery = cat
        searchFocused = true
        nearbyStatus = "finding nearest ${cat.lowercase()}..."
        searchJob?.cancel()
        searchJob = scope.launch {
            val res = app.router.searchNearbyCategory(cat, state.currentLocation)
            searchResults = res
            nearbyStatus = if (res.isEmpty()) "no ${cat.lowercase()} found within 15 km" else null
        }
    }
    val keyboardController = LocalSoftwareKeyboardController.current
    val focusManager = LocalFocusManager.current
    var tilted by remember { mutableStateOf(false) }
    var topoEnabled by remember { mutableStateOf(false) }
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

    var tomTomQuotaOk by remember(tomTomKey, isOnline) { mutableStateOf(tomTomKey.isNotBlank() && isOnline) }
    LaunchedEffect(tomTomKey, isOnline) {
        if (tomTomKey.isBlank() || !isOnline) {
            tomTomQuotaOk = false
        } else {
            val ok = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                runCatching {
                    val url = java.net.URL("https://api.tomtom.com/map/1/tile/basic/main/12/2904/1816.pbf?key=${tomTomKey.trim()}")
                    val conn = (url.openConnection() as java.net.HttpURLConnection).apply {
                        connectTimeout = 4500
                        readTimeout = 4500
                        requestMethod = "GET"
                    }
                    val code = conn.responseCode
                    conn.disconnect()
                    code in 200..299
                }.getOrDefault(false)
            }
            tomTomQuotaOk = ok
        }
    }

    val styleUri = remember(mapTheme, liveTraffic, tomTomKey, isOnline, tomTomQuotaOk, topoEnabled, appLanguage) {
        MonoBeamStyles.buildNormalStyleUri(
            context, mapTheme, app.packManager.activePmtilesFile(), tomTomKey, liveTraffic, isOnline, tomTomQuotaOk, topoEnabled = topoEnabled, offlineDemFile = app.packManager.activeDemPmtilesFile(), languageCode = appLanguage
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
                LineLayer("mb-route-casing", "mb-route-src").withProperties(
                    PropertyFactory.lineColor(if (mapTheme == MapTheme.DARK_MONO) "#050608" else "#FFFFFF"),
                    PropertyFactory.lineWidth(9.5f),
                    PropertyFactory.lineCap(Property.LINE_CAP_ROUND),
                    PropertyFactory.lineJoin(Property.LINE_JOIN_ROUND)
                )
            )
            style.addLayer(
                LineLayer("mb-route-layer", "mb-route-src").withProperties(
                    PropertyFactory.lineColor(routeHex),
                    PropertyFactory.lineWidth(6.0f),
                    PropertyFactory.lineCap(Property.LINE_CAP_ROUND),
                    PropertyFactory.lineJoin(Property.LINE_JOIN_ROUND)
                )
            )
            style.addImage("mb-nav-puck", createAndroidNavPuckBitmap(mapTheme == MapTheme.DARK_MONO))
            style.addLayer(
                CircleLayer("mb-me-layer", "mb-me-src").withProperties(
                    PropertyFactory.circleColor(routeHex),
                    PropertyFactory.circleRadius(8.5f),
                    PropertyFactory.circleStrokeColor(if (mapTheme == MapTheme.DARK_MONO) "#000000" else "#FFFFFF"),
                    PropertyFactory.circleStrokeWidth(3.0f),
                    PropertyFactory.visibility(if (state.navigating) Property.NONE else Property.VISIBLE)
                )
            )
            style.addLayer(
                SymbolLayer("mb-me-arrow", "mb-me-src").withProperties(
                    PropertyFactory.iconImage("mb-nav-puck"),
                    PropertyFactory.iconAllowOverlap(true),
                    PropertyFactory.iconIgnorePlacement(true),
                    PropertyFactory.iconRotationAlignment(Property.ICON_ROTATION_ALIGNMENT_MAP),
                    PropertyFactory.iconRotate(Expression.get("bearing")),
                    PropertyFactory.visibility(if (state.navigating) Property.VISIBLE else Property.NONE)
                )
            )
            // Populate live location pointer & active route immediately on style ready so puck is NEVER missing
            val curLoc = state.currentLocation
            if (curLoc != null) {
                val initFeat = Feature.fromGeometry(Point.fromLngLat(curLoc.lon, curLoc.lat))
                initFeat.addNumberProperty("bearing", computeAndroidNavBearing(curLoc, state.route?.points.orEmpty(), state.headingDegrees))
                style.getSourceAs<GeoJsonSource>("mb-me-src")?.setGeoJson(initFeat)
            }
            val curPts = state.route?.points.orEmpty()
            if (curPts.size >= 2) {
                style.getSourceAs<GeoJsonSource>("mb-route-src")?.setGeoJson(
                    Feature.fromGeometry(LineString.fromLngLats(curPts.map { Point.fromLngLat(it.lon, it.lat) }))
                )
            }
        }
    }

    var hasAutoCentered by remember { mutableStateOf(false) }
    var lastUserMapGestureMs by remember { mutableStateOf(0L) }
    var compassHeadingMode by remember { mutableStateOf(false) }
    var lastRecenterTapMs by remember { mutableStateOf(0L) }

    DisposableEffect(compassHeadingMode, mapRef) {
        if (!compassHeadingMode) {
            onDispose {}
        } else {
            val sm = context.getSystemService(android.content.Context.SENSOR_SERVICE) as? SensorManager
            val sensor = sm?.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)
            val rotMat = FloatArray(9)
            val orient = FloatArray(3)
            var lastApplied = 0L
            val listener = object : SensorEventListener {
                override fun onSensorChanged(ev: SensorEvent?) {
                    val vals = ev?.values ?: return
                    val now = System.currentTimeMillis()
                    if (now - lastApplied < 90L) return
                    SensorManager.getRotationMatrixFromVector(rotMat, vals)
                    SensorManager.getOrientation(rotMat, orient)
                    val azimuthDeg = ((Math.toDegrees(orient[0].toDouble()) + 360.0) % 360.0)
                    lastApplied = now
                    val m = mapRef ?: return
                    val cur = m.cameraPosition
                    val loc = state.currentLocation
                    val builder = CameraPosition.Builder(cur).bearing(azimuthDeg)
                    if (loc != null) builder.target(LatLng(loc.lat, loc.lon))
                    m.moveCamera(CameraUpdateFactory.newCameraPosition(builder.build()))
                }
                override fun onAccuracyChanged(s: Sensor?, acc: Int) {}
            }
            if (sm != null && sensor != null) {
                sm.registerListener(listener, sensor, SensorManager.SENSOR_DELAY_UI)
            }
            onDispose { sm?.unregisterListener(listener) }
        }
    }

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
        m.style?.let { st ->
            st.getLayer("mb-me-layer")?.setProperties(PropertyFactory.visibility(if (state.navigating) Property.NONE else Property.VISIBLE))
            st.getLayer("mb-me-arrow")?.setProperties(PropertyFactory.visibility(if (state.navigating) Property.VISIBLE else Property.NONE))
        }
        if (loc != null) {
            val meFeat = Feature.fromGeometry(Point.fromLngLat(loc.lon, loc.lat))
            meFeat.addNumberProperty("bearing", computeAndroidNavBearing(loc, state.route?.points.orEmpty(), state.headingDegrees))
            m.style?.getSourceAs<GeoJsonSource>("mb-me-src")?.setGeoJson(meFeat)
            if (state.navigating) {
                val nowMs = System.currentTimeMillis()
                val userRecentlyPanned = (nowMs - lastUserMapGestureMs) < 30_000L
                val isMoving = state.speedKmh >= 4.0
                if (!userRecentlyPanned || isMoving) {
                    hasAutoCentered = true
                    m.animateCamera(
                        CameraUpdateFactory.newCameraPosition(
                            CameraPosition.Builder()
                                .target(LatLng(loc.lat, loc.lon))
                                .zoom(state.recommendedZoom)
                                .bearing(state.headingDegrees.toDouble())
                                .tilt(if (tilted) 45.0 else 0.0)
                                .build()
                        ), 500
                    )
                }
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
                    mapViewRef = this
                    onCreate(null)
                    onStart()
                    onResume()
                    getMapAsync { m ->
                        mapRef = m
                        m.uiSettings.isLogoEnabled = false
                        m.uiSettings.isAttributionEnabled = false
                        m.uiSettings.isCompassEnabled = false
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
                        m.addOnCameraMoveStartedListener { reason ->
                            if (reason == MapLibreMap.OnCameraMoveStartedListener.REASON_API_GESTURE) {
                                lastUserMapGestureMs = System.currentTimeMillis()
                                compassHeadingMode = false
                                landscapeLeftDrawerOpen = false
                                landscapeRightFanOpen = false
                            }
                        }
                        m.addOnMapClickListener { latLng ->
                            if (landscapeLeftDrawerOpen || landscapeRightFanOpen) {
                                landscapeLeftDrawerOpen = false
                                landscapeRightFanOpen = false
                                return@addOnMapClickListener true
                            }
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
        var landscapeTurnCollapsed by remember { mutableStateOf(false) }
    var alongRouteStops by remember { mutableStateOf<List<SearchResult>>(emptyList()) }
    var loadingAlongRoute by remember { mutableStateOf(false) }

        val onOpenOffline: () -> Unit = { onSelectTab(1) }

        BackHandler(enabled = landscapeLeftDrawerOpen || landscapeRightFanOpen) {
            landscapeLeftDrawerOpen = false
            landscapeRightFanOpen = false
        }

        val openOled: () -> Unit = {
            context.startActivity(Intent(context, OledNavActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP))
        }
        val toggleTheme: () -> Unit = {
            app.store.toggleMapTheme()
            val nextMode = if (app.store.mapTheme.value == MapTheme.LIGHT_MONO) "LIGHT" else "DARK"
            WearSyncManager.sendMapMode(context, nextMode)
        }
        val toggleTilt: () -> Unit = {
            when {
                !topoEnabled && !tilted -> { topoEnabled = true; tilted = false }
                topoEnabled && !tilted -> { topoEnabled = true; tilted = true }
                else -> { topoEnabled = false; tilted = false }
            }
            val m = mapRef
            if (m != null) {
                m.animateCamera(
                    CameraUpdateFactory.newCameraPosition(
                        CameraPosition.Builder(m.cameraPosition).tilt(if (tilted) 45.0 else 0.0).build()
                    ), 300
                )
            }
        }
        val cycleThemeAndOled: () -> Unit = {
            if (mapTheme == MapTheme.DARK_MONO) {
                app.store.toggleMapTheme()
                WearSyncManager.sendMapMode(context, "LIGHT")
            } else {
                app.store.toggleMapTheme()
                WearSyncManager.sendMapMode(context, "DARK")
                openOled()
            }
        }
        val resetNorth: () -> Unit = {
            compassHeadingMode = false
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
            val now = System.currentTimeMillis()
            if (compassHeadingMode) {
                compassHeadingMode = false
                mapRef?.let { m -> m.animateCamera(CameraUpdateFactory.newCameraPosition(CameraPosition.Builder(m.cameraPosition).bearing(0.0).build()), 300) }
            } else if (now - lastRecenterTapMs < 4000L && loc != null) {
                compassHeadingMode = true
                lastUserMapGestureMs = 0L
                mapRef?.animateCamera(CameraUpdateFactory.newLatLngZoom(LatLng(loc.lat, loc.lon), 16.0), 300)
            } else if (loc != null) {
                lastRecenterTapMs = now
                lastUserMapGestureMs = 0L
                mapRef?.animateCamera(CameraUpdateFactory.newCameraPosition(CameraPosition.Builder().target(LatLng(loc.lat, loc.lon)).zoom(15.5).bearing(0.0).build()), 380)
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
        val smokedGlassBg = MaterialTheme.colorScheme.surface.copy(alpha = 0.92f)
        val hairlineBorder: BorderStroke? = null

        // =========================================================================
        // A. HOME / BROWSE MODE (Not Navigating)
        // =========================================================================
        if (!state.navigating) {
            if (!isLandscape) {
                // PORTRAIT HOME (~86% Open Map): Single ultra-slim Metro pivot + search strip below punch-hole
                Column(
                    Modifier
                        .align(Alignment.TopCenter)
                        .statusBarsPadding()
                        .padding(horizontal = 12.dp, vertical = 6.dp)
                        .fillMaxWidth()
                ) {
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = smokedGlassBg,
                        contentColor = MaterialTheme.colorScheme.onSurface,
                        border = null,
                        modifier = Modifier.pointerInput(Unit) {
                            var drag = 0f
                            detectHorizontalDragGestures(
                                onDragStart = { drag = 0f },
                                onHorizontalDrag = { _, d -> drag += d },
                                onDragEnd = { if (drag < -60f) onSelectTab(1) }
                            )
                        }
                    ) {
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .padding(start = 12.dp, end = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            IconButton(
                                onClick = onOpenTimeline,
                                modifier = Modifier.size(34.dp)
                            ) {
                                Icon(Icons.Default.History, "Timeline", tint = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.82f), modifier = Modifier.size(20.dp))
                            }
                            Spacer(Modifier.width(2.dp))
                            Box(
                                modifier = Modifier
                                    .combinedClickable(
                                        onClick = { },
                                        onLongClick = { showNearbyPopup = true }
                                    )
                                    .padding(end = 6.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(Icons.Default.Search, "Hold for nearby", tint = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.72f), modifier = Modifier.size(18.dp))
                            }
                            Spacer(Modifier.width(10.dp))
                            Box(Modifier.width(0.8.dp).height(18.dp).background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.16f)))
                            Spacer(Modifier.width(10.dp))
                            Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                                if (searchQuery.isEmpty()) {
                                    Text(MonoBeamStrings.t(appLanguage, "where_to"), fontSize = 16.sp, fontWeight = FontWeight.Light, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.55f), maxLines = 1)
                                }
                                BasicTextField(
                                    value = searchQuery,
                                    onValueChange = { q -> triggerDebouncedSearch(q) },
                                    singleLine = true,
                                    textStyle = TextStyle(fontFamily = MetroFontFamily, fontWeight = FontWeight.Light, color = MaterialTheme.colorScheme.onSurface, fontSize = 16.sp),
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
                                                mapRef?.animateCamera(CameraUpdateFactory.newLatLngZoom(LatLng(first.lat, first.lon), 14.0), 450)
                                            }
                                        }
                                    ),
                                    modifier = Modifier.fillMaxWidth().onFocusChanged { searchFocused = it.isFocused }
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
                                    Icon(Icons.Default.Close, "Clear", tint = MaterialTheme.colorScheme.onSurface, modifier = Modifier.size(17.dp))
                                }
                            }
                            IconButton(
                                onClick = {
                                    keyboardController?.hide()
                                    focusManager.clearFocus()
                                    searchFocused = false
                                    launchVoiceInput()
                                },
                                modifier = Modifier.size(34.dp)
                            ) {
                                Icon(Icons.Default.Mic, "Voice search", tint = MaterialTheme.colorScheme.onSurface, modifier = Modifier.size(18.dp))
                            }
                        }
                    }

                    // Horizontal Quick-Search Strip (restaurants, petrol, hotels + ⋯ more; scrolling past 'more' auto-opens all toggles!)
                    if (!searchFocused && searchResults.isEmpty() && state.selectedPlace == null) {
                        val quickStripScroll = rememberScrollState()
                        LaunchedEffect(quickStripScroll.value, quickStripScroll.maxValue) {
                            if (quickStripScroll.maxValue > 12 && quickStripScroll.value >= quickStripScroll.maxValue - 4 && !showNearbyPopup) {
                                showNearbyPopup = true
                                quickStripScroll.scrollTo(0)
                            }
                        }
                        Spacer(Modifier.height(6.dp))
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(quickStripScroll),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            listOf(
                                "restaurants" to Icons.Default.Restaurant,
                                "petrol" to Icons.Default.LocalGasStation,
                                "hotels" to Icons.Default.Hotel
                            ).forEach { (cat, ic) ->
                                Surface(
                                    onClick = { triggerNearbyCategory(cat) },
                                    shape = RoundedCornerShape(18.dp),
                                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.90f),
                                    contentColor = MaterialTheme.colorScheme.onSurface
                                ) {
                                    Row(
                                        Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Icon(ic, cat, tint = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.85f), modifier = Modifier.size(15.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text(cat, fontSize = 13.sp, fontWeight = FontWeight.Light, color = MaterialTheme.colorScheme.onSurface)
                                    }
                                }
                            }
                            Surface(
                                onClick = { showNearbyPopup = true },
                                shape = RoundedCornerShape(18.dp),
                                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.90f),
                                contentColor = MaterialTheme.colorScheme.onSurface
                            ) {
                                Row(
                                    Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(Icons.Default.MoreHoriz, "More", tint = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.85f), modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("more", fontSize = 13.sp, fontWeight = FontWeight.Light, color = MaterialTheme.colorScheme.onSurface)
                                }
                            }
                            Spacer(Modifier.width(36.dp))
                        }
                    }
                    if (nearbyStatus != null) {
                        Spacer(Modifier.height(4.dp))
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.96f),
                            contentColor = MaterialTheme.colorScheme.onSurface
                        ) {
                            Text(
                                nearbyStatus ?: "",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Light,
                                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.78f),
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp)
                            )
                        }
                    }
                    if (searchResults.isNotEmpty()) {
                        Spacer(Modifier.height(4.dp))
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.98f),
                            contentColor = MaterialTheme.colorScheme.onSurface,
                            border = null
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
                                                mapRef?.animateCamera(CameraUpdateFactory.newLatLngZoom(LatLng(item.lat, item.lon), 14.0), 450)
                                            }
                                            .padding(horizontal = 14.dp, vertical = 10.dp)
                                    ) {
                                        Text(item.name, color = MaterialTheme.colorScheme.onSurface, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        Text(item.subtitle, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.65f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    }
                                    HorizontalDivider(color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.1f))
                                }
                            }
                        }
                    } else if (searchFocused && searchQuery.isBlank() && recentSearches.isNotEmpty()) {
                        Spacer(Modifier.height(4.dp))
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.98f),
                            contentColor = MaterialTheme.colorScheme.onSurface,
                            border = null
                        ) {
                            Column {
                                Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Text("recent", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.65f), modifier = Modifier.weight(1f))
                                    TextButton(onClick = { app.store.clearRecentSearches() }, contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp)) {
                                        Text("clear", fontSize = 12.sp, color = MaterialTheme.colorScheme.primary)
                                    }
                                }
                                HorizontalDivider(color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.1f))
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
                                                    mapRef?.animateCamera(CameraUpdateFactory.newLatLngZoom(LatLng(item.lat, item.lon), 14.0), 450)
                                                }
                                                .padding(horizontal = 12.dp, vertical = 8.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Icon(Icons.Default.History, null, tint = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.65f), modifier = Modifier.size(16.dp))
                                            Spacer(Modifier.width(10.dp))
                                            Column(Modifier.weight(1f)) {
                                                Text(item.name, color = MaterialTheme.colorScheme.onSurface, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                                if (item.subtitle.isNotBlank()) {
                                                    Text(item.subtitle, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.65f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                                }
                                            }
                                            IconButton(onClick = { app.store.removeRecentSearch(item) }, modifier = Modifier.size(28.dp)) {
                                                Icon(Icons.Default.Close, "Remove", tint = MaterialTheme.colorScheme.onSurface, modifier = Modifier.size(15.dp))
                                            }
                                        }
                                        HorizontalDivider(color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.1f))
                                    }
                                }
                            }
                        }
                    }
                }
            } else {
                // ZERO-WASTE LANDSCAPE HOME (~94% Open Map!): Cutout-safe search icon + 4dp swipe handle
                if (!landscapeLeftDrawerOpen) {
                    Row(
                        modifier = Modifier
                            .align(Alignment.CenterStart)
                            .displayCutoutPadding()
                            .padding(start = 6.dp)
                            .pointerInput(Unit) {
                                var drag = 0f
                                detectHorizontalDragGestures(
                                    onDragStart = { drag = 0f },
                                    onHorizontalDrag = { _, d -> drag += d },
                                    onDragEnd = { if (drag > 36f) landscapeLeftDrawerOpen = true }
                                )
                            },
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        MetroVerticalDots(onClick = { landscapeLeftDrawerOpen = true })
                        MetroCircleButton(icon = Icons.Default.Search, label = "Search (hold for nearby)", onClick = { landscapeLeftDrawerOpen = true }, onLongClick = { showNearbyPopup = true })
                    }
                }

                AnimatedVisibility(
                    visible = landscapeLeftDrawerOpen,
                    enter = slideInHorizontally(initialOffsetX = { -it }) + fadeIn(),
                    exit = slideOutHorizontally(targetOffsetX = { -it }) + fadeOut(),
                    modifier = Modifier
                        .align(Alignment.CenterStart)
                        .displayCutoutPadding()
                        .statusBarsPadding()
                        .navigationBarsPadding()
                        .padding(start = 10.dp, top = 8.dp, bottom = 8.dp)
                ) {
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = MaterialTheme.colorScheme.background.copy(alpha = 0.96f),
                        contentColor = MaterialTheme.colorScheme.onBackground,
                        border = null,
                        modifier = Modifier
                            .width(236.dp)
                            .pointerInput(Unit) {
                                var drag = 0f
                                detectHorizontalDragGestures(
                                    onDragStart = { drag = 0f },
                                    onHorizontalDrag = { _, d -> drag += d },
                                    onDragEnd = { if (drag < -40f) landscapeLeftDrawerOpen = false }
                                )
                            }
                    ) {
                        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                                    if (searchQuery.isEmpty()) {
                                        Text(MonoBeamStrings.t(appLanguage, "where_to"), fontSize = 15.sp, fontWeight = FontWeight.Light, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.55f))
                                    }
                                    BasicTextField(
                                        value = searchQuery,
                                        onValueChange = { q -> triggerDebouncedSearch(q) },
                                        singleLine = true,
                                        textStyle = TextStyle(fontFamily = MetroFontFamily, color = MaterialTheme.colorScheme.onSurface, fontSize = 15.sp),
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
                                                    landscapeLeftDrawerOpen = false
                                                    app.store.addRecentSearch(first)
                                                    app.navController.selectDestination(first)
                                                    mapRef?.animateCamera(CameraUpdateFactory.newLatLngZoom(LatLng(first.lat, first.lon), 14.0), 450)
                                                }
                                            }
                                        ),
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                }
                                IconButton(onClick = { launchVoiceInput() }, modifier = Modifier.size(30.dp)) {
                                    Icon(Icons.Default.Mic, "Voice", tint = MaterialTheme.colorScheme.onSurface, modifier = Modifier.size(17.dp))
                                }
                                IconButton(onClick = { landscapeLeftDrawerOpen = false }, modifier = Modifier.size(30.dp)) {
                                    Icon(Icons.Default.Close, "Hide", tint = MaterialTheme.colorScheme.onSurface, modifier = Modifier.size(17.dp))
                                }
                            }
                            if (state.nextTurnPreview.isNotBlank()) {
                                Text(state.nextTurnPreview, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.78f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            if (state.activeLanes.isNotBlank()) {
                                Text(state.activeLanes, fontSize = 11.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface)
                            }
                            HorizontalDivider(color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.14f))

                            if (searchResults.isNotEmpty()) {
                                LazyColumn(Modifier.heightIn(max = 170.dp)) {
                                    items(searchResults) { item ->
                                        Column(
                                            Modifier
                                                .fillMaxWidth()
                                                .clickable {
                                                    searchQuery = item.name
                                                    searchResults = emptyList()
                                                    landscapeLeftDrawerOpen = false
                                                    keyboardController?.hide()
                                                    focusManager.clearFocus()
                                                    app.store.addRecentSearch(item)
                                                    app.navController.selectDestination(item)
                                                    mapRef?.animateCamera(CameraUpdateFactory.newLatLngZoom(LatLng(item.lat, item.lon), 14.0), 450)
                                                }
                                                .padding(vertical = 7.dp)
                                        ) {
                                            Text(item.name, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                            Text(item.subtitle, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        }
                                        HorizontalDivider(color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f))
                                    }
                                }
                            } else {
                                listOf(0 to MonoBeamStrings.t(appLanguage, "map"), 1 to MonoBeamStrings.t(appLanguage, "offline"), 2 to MonoBeamStrings.t(appLanguage, "saved"), 3 to MonoBeamStrings.t(appLanguage, "settings")).forEach { (idx, title) ->
                                    Text(
                                        title,
                                        fontSize = 18.sp,
                                        fontWeight = if (activeTab == idx) FontWeight.SemiBold else FontWeight.Light,
                                        color = if (activeTab == idx) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.62f),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clickable {
                                                landscapeLeftDrawerOpen = false
                                                onSelectTab(idx)
                                            }
                                            .padding(vertical = 4.dp)
                                    )
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                                    Text(
                                        if (homePlace != null) "home" else "set home",
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.Light,
                                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = if (homePlace != null) 0.9f else 0.48f),
                                        modifier = Modifier.combinedClickable(
                                            onClick = {
                                                val h = homePlace
                                                if (h != null) {
                                                    landscapeLeftDrawerOpen = false
                                                    app.navController.selectDestination(SearchResult(h.name, "Home", h.lat, h.lon))
                                                    mapRef?.animateCamera(CameraUpdateFactory.newLatLngZoom(LatLng(h.lat, h.lon), 14.0), 450)
                                                }
                                            },
                                            onLongClick = {
                                                val loc = state.currentLocation ?: return@combinedClickable
                                                val p = SavedPlace("home", "Home", String.format("%.4f, %.4f", loc.lat, loc.lon), loc.lat, loc.lon)
                                                app.store.setHomePlace(p)
                                                WearSyncManager.sendHomeWork(context, p, app.store.workPlace.value)
                                            }
                                        )
                                    )
                                    Text(
                                        if (workPlace != null) "work" else "set work",
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.Light,
                                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = if (workPlace != null) 0.9f else 0.48f),
                                        modifier = Modifier.combinedClickable(
                                            onClick = {
                                                val w = workPlace
                                                if (w != null) {
                                                    landscapeLeftDrawerOpen = false
                                                    app.navController.selectDestination(SearchResult(w.name, "Work", w.lat, w.lon))
                                                    mapRef?.animateCamera(CameraUpdateFactory.newLatLngZoom(LatLng(w.lat, w.lon), 14.0), 450)
                                                }
                                            },
                                            onLongClick = {
                                                val loc = state.currentLocation ?: return@combinedClickable
                                                val p = SavedPlace("work", "Work", String.format("%.4f, %.4f", loc.lat, loc.lon), loc.lat, loc.lon)
                                                app.store.setWorkPlace(p)
                                                WearSyncManager.sendHomeWork(context, app.store.homePlace.value, p)
                                            }
                                        )
                                    )
                                }
                                val quickSpots = remember(savedPlaces, recentSearches) {
                                    val fromSaved = savedPlaces.map { SearchResult(it.name, it.subtitle, it.lat, it.lon) }
                                    (fromSaved + recentSearches).distinctBy { it.name.lowercase() }.take(2)
                                }
                                if (quickSpots.isNotEmpty()) {
                                    Spacer(Modifier.height(6.dp))
                                    Text(
                                        "QUICK TRIPS",
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        letterSpacing = 1.4.sp,
                                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.42f)
                                    )
                                    quickSpots.forEach { spot ->
                                        Text(
                                            spot.name.lowercase(),
                                            fontSize = 14.sp,
                                            fontWeight = FontWeight.Light,
                                            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.78f),
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clickable {
                                                    landscapeLeftDrawerOpen = false
                                                    app.navController.selectDestination(spot)
                                                    mapRef?.animateCamera(CameraUpdateFactory.newLatLngZoom(LatLng(spot.lat, spot.lon), 14.0), 450)
                                                }
                                                .padding(vertical = 2.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            if (state.selectedPlace != null) {
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = MaterialTheme.colorScheme.background.copy(alpha = 0.96f),
                    contentColor = MaterialTheme.colorScheme.onBackground,
                    border = null,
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
                                Text(state.selectedPlace.name, color = MaterialTheme.colorScheme.onSurface, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(
                                    if (state.calculatingRoute) "working out the best route"
                                    else state.route?.let {
                                        "${NavigationController.formatDuration(it.totalDurationSeconds)} · ${NavigationController.formatDistance(it.totalDistanceMeters, useImperial)} · ${it.sourceLabel}"
                                    } ?: state.statusMessage,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Light,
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
                                modifier = Modifier.size(34.dp)
                            ) {
                                Icon(Icons.Default.BookmarkAdd, "Save place", tint = MaterialTheme.colorScheme.onSurface, modifier = Modifier.size(19.dp))
                            }
                            IconButton(onClick = { app.navController.clearDestination() }, modifier = Modifier.size(34.dp)) {
                                Icon(Icons.Default.Close, "Close", tint = MaterialTheme.colorScheme.onSurface, modifier = Modifier.size(19.dp))
                            }
                        }

                        Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                "set home",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Light,
                                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.72f),
                                modifier = Modifier.clickable {
                                    val p = SavedPlace("home", state.selectedPlace.name, state.selectedPlace.subtitle, state.selectedPlace.lat, state.selectedPlace.lon)
                                    app.store.setHomePlace(p)
                                    WearSyncManager.sendHomeWork(context, p, app.store.workPlace.value)
                                }
                            )
                            Text("·", color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.35f))
                            Text(
                                "set work",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Light,
                                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.72f),
                                modifier = Modifier.clickable {
                                    val p = SavedPlace("work", state.selectedPlace.name, state.selectedPlace.subtitle, state.selectedPlace.lat, state.selectedPlace.lon)
                                    app.store.setWorkPlace(p)
                                    WearSyncManager.sendHomeWork(context, app.store.homePlace.value, p)
                                }
                            )
                        }
                        if (state.routeOptions.isNotEmpty() && !state.calculatingRoute) {
                            Row(
                                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                state.routeOptions.forEachIndexed { idx, opt ->
                                    val isSel = idx == state.selectedRouteIndex
                                    Surface(
                                        onClick = { app.navController.selectRouteOption(idx) },
                                        shape = RoundedCornerShape(6.dp),
                                        color = if (isSel) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.surface.copy(alpha = 0.65f),
                                        contentColor = if (isSel) MaterialTheme.colorScheme.surface else MaterialTheme.colorScheme.onSurface,
                                        border = null
                                    ) {
                                        Column(Modifier.padding(horizontal = 10.dp, vertical = 6.dp)) {
                                            Text(
                                                "${opt.routeTag} · ${NavigationController.formatDuration(opt.totalDurationSeconds)}",
                                                fontSize = 11.sp,
                                                fontWeight = if (isSel) FontWeight.Bold else FontWeight.Medium,
                                                maxLines = 1
                                            )
                                            if (opt.badgeNote.isNotBlank()) {
                                                Text(
                                                    "${opt.badgeNote} · ${NavigationController.formatDistance(opt.totalDistanceMeters, useImperial)}",
                                                    fontSize = 9.sp,
                                                    maxLines = 1
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        if (state.waypoints.isNotEmpty()) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    "Stops: ${state.waypoints.joinToString(" -> ") { it.name }}",
                                    fontSize = 11.sp,
                                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.8f),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                                Text(
                                    "clear",
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.clickable { app.navController.clearWaypoints() }.padding(start = 8.dp)
                                )
                            }
                        }

                        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                            TravelMode.entries.forEach { mode ->
                                val sel = state.travelMode == mode
                                Text(
                                    mode.label.lowercase(),
                                    fontSize = 14.sp,
                                    fontWeight = if (sel) FontWeight.Bold else FontWeight.Light,
                                    color = if (sel) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.45f),
                                    modifier = Modifier.clickable { app.navController.setTravelMode(mode) }
                                )
                            }
                        }

                        if (state.outOfOfflineAreaWarning != null) {
                            Surface(
                                color = MaterialTheme.colorScheme.surface,
                                border = null,
                                shape = RoundedCornerShape(4.dp),
                                modifier = Modifier.fillMaxWidth().clickable { onOpenOffline() }
                            ) {
                                Text(state.outOfOfflineAreaWarning, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.85f), modifier = Modifier.padding(8.dp))
                            }
                        }

                        Button(
                            onClick = { app.navController.startNavigation() },
                            enabled = state.route != null && !state.calculatingRoute,
                            modifier = Modifier.fillMaxWidth().height(42.dp),
                            shape = RoundedCornerShape(4.dp)
                        ) {
                            Text("start navigation", fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                        }
                    }
                }
            }
        } else {
            // =========================================================================
            // B. ACTIVE NAVIGATION MODE (Timeless Metro Portrait + Zero-Waste Landscape)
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
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = smokedGlassBg,
                    contentColor = MaterialTheme.colorScheme.onSurface,
                    border = null,
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .displayCutoutPadding()
                        .statusBarsPadding()
                        .padding(start = 10.dp, top = 8.dp)
                        .pointerInput(landscapeTurnCollapsed) {
                            var drag = 0f
                            detectHorizontalDragGestures(
                                onDragStart = { drag = 0f },
                                onHorizontalDrag = { _, d -> drag += d },
                                onDragEnd = {
                                    if (drag < -36f) landscapeTurnCollapsed = true
                                    else if (drag > 36f) landscapeTurnCollapsed = false
                                }
                            )
                        }
                        .combinedClickable(
                            onClick = { if (landscapeTurnCollapsed) landscapeTurnCollapsed = false },
                            onLongClick = openOled
                        )
                ) {
                    AnimatedContent(
                        targetState = landscapeTurnCollapsed,
                        transitionSpec = { fadeIn(tween(200)).togetherWith(fadeOut(tween(160))) },
                        label = "LandscapeTurnCollapse"
                    ) { collapsed ->
                    if (collapsed) {
                        Row(Modifier.padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(turnIcon, null, tint = MaterialTheme.colorScheme.onSurface, modifier = Modifier.size(20.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(NavigationController.formatDistance(state.distanceToNextTurnMeters, useImperial), color = MaterialTheme.colorScheme.onSurface, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                        }
                    } else {
                        Column(
                            Modifier.widthIn(min = 230.dp, max = 300.dp).padding(horizontal = 12.dp, vertical = 9.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(turnIcon, null, tint = MaterialTheme.colorScheme.onSurface, modifier = Modifier.size(24.dp))
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    "${NavigationController.formatDistance(state.distanceToNextTurnMeters, useImperial)} · ${step?.instruction ?: "Continue straight"}",
                                    color = MaterialTheme.colorScheme.onSurface,
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                            HorizontalDivider(color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.14f))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text("$dispSpeed $unitLabel", color = speedColor, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                                Text(NavigationController.formatDistance(state.remainingDistanceMeters, useImperial), color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.8f), fontSize = 13.sp)
                                Text(arrival, color = MaterialTheme.colorScheme.onSurface, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                                IconButton(onClick = { app.navController.stopNavigation() }, modifier = Modifier.size(26.dp)) {
                                    Icon(Icons.Default.Close, "End navigation", tint = MaterialTheme.colorScheme.onSurface, modifier = Modifier.size(16.dp))
                                }
                            }
                        }
                    }
                    }
                }
            } else {
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = smokedGlassBg,
                    contentColor = MaterialTheme.colorScheme.onSurface,
                    border = null,
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .statusBarsPadding()
                        .padding(horizontal = 12.dp, vertical = 6.dp)
                        .fillMaxWidth()
                        .combinedClickable(onClick = {}, onLongClick = openOled)
                ) {
                    Column(Modifier.padding(horizontal = 12.dp, vertical = 9.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(turnIcon, null, tint = MaterialTheme.colorScheme.onSurface, modifier = Modifier.size(28.dp))
                            Spacer(Modifier.width(10.dp))
                            Column(Modifier.weight(1f)) {
                                Text(NavigationController.formatDistance(state.distanceToNextTurnMeters, useImperial), color = MaterialTheme.colorScheme.onSurface, fontSize = 21.sp, fontWeight = FontWeight.SemiBold, lineHeight = 23.sp)
                                Text(step?.instruction ?: "Continue straight", fontSize = 13.sp, fontWeight = FontWeight.Light, maxLines = 1, overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.85f))
                            }
                            Spacer(Modifier.width(6.dp))
                            if (state.activeLanes.isNotBlank()) {
                                Text(state.activeLanes, fontSize = 13.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface)
                            } else {
                                LaneGuidanceBar(step?.modifier ?: "straight")
                            }
                        }
                        if (state.nextTurnPreview.isNotBlank()) {
                            Text(
                                state.nextTurnPreview,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Medium,
                                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.78f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            listOf("Fuel", "Food", "Hospital").forEach { cat ->
                                Text(
                                    "+ $cat",
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.72f),
                                    modifier = Modifier.clickable {
                                        val rPts = state.route?.points.orEmpty()
                                        if (rPts.size >= 2) {
                                            loadingAlongRoute = true
                                            scope.launch {
                                                alongRouteStops = app.router.searchAlongRoute(cat, rPts)
                                                loadingAlongRoute = false
                                            }
                                        }
                                    }
                                )
                            }
                            if (loadingAlongRoute) {
                                Text("finding...", fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.55f))
                            } else if (alongRouteStops.isNotEmpty()) {
                                Text(
                                    "hide",
                                    fontSize = 10.sp,
                                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f),
                                    modifier = Modifier.clickable { alongRouteStops = emptyList() }
                                )
                            }
                        }
                        if (alongRouteStops.isNotEmpty()) {
                            alongRouteStops.take(if (isLandscape) 2 else 3).forEach { stop ->
                                Row(
                                    Modifier.fillMaxWidth().clickable {
                                        app.navController.addWaypoint(stop)
                                        alongRouteStops = emptyList()
                                    }.padding(vertical = 3.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        "${stop.name} · ${stop.subtitle}",
                                        fontSize = 11.sp,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f)
                                    )
                                    Text("+ stop", fontSize = 10.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface)
                                }
                            }
                        }
                    }
                }

                Surface(
                    shape = RoundedCornerShape(0.dp),
                    color = MaterialTheme.colorScheme.background.copy(alpha = 0.96f),
                    contentColor = MaterialTheme.colorScheme.onBackground,
                    border = null,
                    modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth().navigationBarsPadding()
                ) {
                    Row(
                        Modifier.fillMaxWidth().height(50.dp).padding(horizontal = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        IconButton(onClick = { app.navController.stopNavigation() }, modifier = Modifier.size(38.dp)) {
                            Icon(Icons.Default.Close, "End navigation", tint = MaterialTheme.colorScheme.onSurface, modifier = Modifier.size(20.dp))
                        }
                        Row(
                            modifier = Modifier.weight(1f),
                            horizontalArrangement = Arrangement.SpaceEvenly,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("$dispSpeed $unitLabel", color = speedColor, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                            Box(Modifier.width(0.8.dp).height(18.dp).background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.16f)))
                            Text(NavigationController.formatDistance(state.remainingDistanceMeters, useImperial), color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.88f), fontSize = 15.sp)
                            Box(Modifier.width(0.8.dp).height(18.dp).background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.16f)))
                            Text(arrival, color = MaterialTheme.colorScheme.onSurface, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }
        }

        // =========================================================================
        // C. RIGHT-EDGE METRO CIRCLED CONTROLS
        // =========================================================================
        if (isLandscape) {
            Column(
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .displayCutoutPadding()
                    .padding(end = 10.dp)
                    .pointerInput(landscapeRightFanOpen) {
                        var drag = 0f
                        detectHorizontalDragGestures(
                            onDragStart = { drag = 0f },
                            onHorizontalDrag = { _, d -> drag += d },
                            onDragEnd = {
                                if (drag < -30f) landscapeRightFanOpen = true
                                else if (drag > 30f) landscapeRightFanOpen = false
                            }
                        )
                    },
                horizontalAlignment = Alignment.End,
                verticalArrangement = Arrangement.spacedBy(7.dp)
            ) {
                AnimatedContent(
                    targetState = landscapeRightFanOpen,
                    transitionSpec = {
                        (slideInHorizontally(tween(220)) { it / 3 } + fadeIn(tween(200)))
                            .togetherWith(slideOutHorizontally(tween(180)) { it / 3 } + fadeOut(tween(160)))
                    },
                    label = "RightToggleFan"
                ) { fanOpen ->
                Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(7.dp)) {
                if (!fanOpen) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        MetroCircleButton(icon = if (compassHeadingMode) Icons.Default.Navigation else Icons.Default.MyLocation, label = "My location / Compass heading", onClick = recenterMap)
                        MetroVerticalDots(onClick = { landscapeRightFanOpen = true })
                    }
                } else {
                    Row(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                        MetroCircleButton(
                            icon = if (mapTheme == MapTheme.DARK_MONO) Icons.Default.LightMode else Icons.Default.DarkMode,
                            label = if (mapTheme == MapTheme.DARK_MONO) "Switch to Light mode" else "Switch to Dark mode",
                            onClick = toggleTheme
                        )
                        MetroCircleButton(
                            icon = Icons.Default.ViewInAr,
                            label = if (topoEnabled && tilted) "3D Topo" else if (topoEnabled) "2D Topo" else "2D Flat",
                            onClick = toggleTilt,
                            activeTint = topoEnabled || tilted
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                        MetroCircleButton(icon = if (compassHeadingMode) Icons.Default.Navigation else Icons.Default.MyLocation, label = "My location / North-up", onClick = recenterMap)
                        if (state.navigating) {
                            MetroCircleButton(icon = voiceIcon, label = "Voice guidance mode", onClick = cycleVoice)
                            OledRailButton(onClick = openOled)
                        }
                    }
                    MetroCircleButton(icon = Icons.Default.Close, label = "Collapse controls", onClick = { landscapeRightFanOpen = false })
                }
                }
                }
            }
        } else {
            Column(
                modifier = Modifier.align(Alignment.CenterEnd).padding(end = 10.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(7.dp)
            ) {
                MetroCircleButton(
                    icon = if (mapTheme == MapTheme.DARK_MONO) Icons.Default.LightMode else Icons.Default.DarkMode,
                    label = if (mapTheme == MapTheme.DARK_MONO) "Switch to Light mode" else "Switch to Dark mode",
                    onClick = toggleTheme
                )
                MetroCircleButton(
                    icon = Icons.Default.ViewInAr,
                    label = if (topoEnabled && tilted) "3D Topo" else if (topoEnabled) "2D Topo" else "2D Flat",
                    onClick = toggleTilt,
                    activeTint = topoEnabled || tilted
                )
                MetroCircleButton(icon = if (compassHeadingMode) Icons.Default.Navigation else Icons.Default.MyLocation, label = "My location / North-up", onClick = recenterMap)
                if (state.navigating) {
                    OledRailButton(onClick = openOled)
                    MetroCircleButton(icon = voiceIcon, label = "Voice guidance mode", onClick = cycleVoice)
                }
            }
        }


        // Floating Borderless Monochrome Directions (↱) Toggle (Origin -> Destination online + offline)
        if (!state.navigating && state.selectedPlace == null && !showNearbyPopup && !showDirectionsPlanner) {
            Surface(
                onClick = {
                    originQuery = ""
                    destQuery = ""
                    selectedOrigin = null
                    selectedPlannerDest = null
                    plannerResults = emptyList()
                    showDirectionsPlanner = true
                },
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.86f),
                border = BorderStroke(1.dp, Color(0xFFFFB000).copy(alpha = 0.25f)),
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(end = 7.dp, bottom = if (isLandscape) 18.dp else 84.dp)
                    .size(46.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(Icons.Default.Directions, "Directions", tint = Color(0xFFFFB000).copy(alpha = 0.90f), modifier = Modifier.size(22.dp))
                }
            }
        }

        if (topoEnabled && !state.navigating && state.selectedPlace == null && !showDirectionsPlanner) {
            val altText = state.altitudeMeters?.let { "▲ $it m" } ?: "▲ topo"
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.84f),
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(start = 12.dp, bottom = if (isLandscape) 18.dp else 88.dp)
            ) {
                Text(
                    text = altText,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                    letterSpacing = 0.4.sp,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.90f),
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                )
            }
        }

        if (showDirectionsPlanner) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            listOf(Color(0xF5000000), Color(0xEE000000), Color(0xCC000000))
                        )
                    )
                    .statusBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 14.dp)
            ) {
                Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text("directions", fontSize = 28.sp, fontWeight = FontWeight.Light, color = Color.White, modifier = Modifier.weight(1f))
                        IconButton(onClick = { showDirectionsPlanner = false }, modifier = Modifier.size(34.dp)) {
                            Icon(Icons.Default.Close, "Close", tint = Color.White, modifier = Modifier.size(20.dp))
                        }
                    }
                    // Origin Input (searchable online + offline)
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .background(Color(0xFF14171D), RoundedCornerShape(8.dp))
                            .padding(horizontal = 12.dp, vertical = 11.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("from ", fontSize = 13.sp, fontWeight = FontWeight.Light, color = Color.White.copy(alpha = 0.45f))
                        Box(Modifier.weight(1f)) {
                            if (originQuery.isEmpty()) {
                                Text("your location (tap to search)", fontSize = 14.sp, fontWeight = FontWeight.Light, color = Color.White.copy(alpha = 0.65f))
                            }
                            BasicTextField(
                                value = originQuery,
                                onValueChange = { q ->
                                    originQuery = q
                                    editingOriginField = true
                                    scope.launch {
                                        val online = if (q.isBlank()) emptyList() else app.router.searchPlaces(q, state.currentLocation)
                                        val offlineSaved = savedPlaces.filter { it.name.contains(q, ignoreCase = true) }
                                            .map { SearchResult(it.name, "Saved offline", it.lat, it.lon) }
                                        plannerResults = (online + offlineSaved).distinctBy { it.name.lowercase() }.take(8)
                                    }
                                },
                                singleLine = true,
                                textStyle = TextStyle(fontFamily = MetroFontFamily, fontWeight = FontWeight.Light, color = Color.White, fontSize = 15.sp),
                                cursorBrush = SolidColor(Color.White),
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }
                    // Destination Input (searchable online + offline)
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .background(Color(0xFF14171D), RoundedCornerShape(8.dp))
                            .padding(horizontal = 12.dp, vertical = 11.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("to ", fontSize = 13.sp, fontWeight = FontWeight.Light, color = Color.White.copy(alpha = 0.45f))
                        Box(Modifier.weight(1f)) {
                            if (destQuery.isEmpty()) {
                                Text("choose destination", fontSize = 14.sp, fontWeight = FontWeight.Light, color = Color.White.copy(alpha = 0.55f))
                            }
                            BasicTextField(
                                value = destQuery,
                                onValueChange = { q ->
                                    destQuery = q
                                    editingOriginField = false
                                    scope.launch {
                                        val online = if (q.isBlank()) emptyList() else app.router.searchPlaces(q, state.currentLocation)
                                        val offlineSaved = savedPlaces.filter { it.name.contains(q, ignoreCase = true) }
                                            .map { SearchResult(it.name, "Saved offline", it.lat, it.lon) }
                                        plannerResults = (online + offlineSaved).distinctBy { it.name.lowercase() }.take(8)
                                    }
                                },
                                singleLine = true,
                                textStyle = TextStyle(fontFamily = MetroFontFamily, fontWeight = FontWeight.Light, color = Color.White, fontSize = 15.sp),
                                cursorBrush = SolidColor(Color.White),
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }
                    if (selectedPlannerDest != null) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(Color.White, RoundedCornerShape(6.dp))
                                .clickable {
                                    val d = selectedPlannerDest ?: return@clickable
                                    showDirectionsPlanner = false
                                    app.navController.selectOriginAndDestination(selectedOrigin, d)
                                    mapRef?.animateCamera(CameraUpdateFactory.newLatLngZoom(LatLng(d.lat, d.lon), 13.5), 450)
                                }
                                .padding(vertical = 11.dp)
                        ) {
                            Text("get directions", fontSize = 14.sp, fontWeight = FontWeight.Medium, color = Color.Black)
                        }
                    }
                    LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.weight(1f)) {
                        items(plannerResults) { item ->
                            Column(
                                Modifier
                                    .fillMaxWidth()
                                    .background(Color(0xFF0E1014))
                                    .clickable {
                                        if (editingOriginField) {
                                            selectedOrigin = item
                                            originQuery = item.name
                                        } else {
                                            selectedPlannerDest = item
                                            destQuery = item.name
                                        }
                                        plannerResults = emptyList()
                                    }
                                    .padding(horizontal = 12.dp, vertical = 10.dp)
                            ) {
                                Text(item.name, fontSize = 15.sp, fontWeight = FontWeight.Light, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(item.subtitle, fontSize = 12.sp, fontWeight = FontWeight.Light, color = Color.White.copy(alpha = 0.55f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
            }
        }

        // Press-and-Hold Search -> Borderless #000000 Metro Nearby Pop-Up (8 Wear OS categories)
        if (showNearbyPopup) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.74f))
                    .clickable { showNearbyPopup = false },
                contentAlignment = Alignment.Center
            ) {
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = Color(0xFF0A0B0E),
                    contentColor = Color.White,
                    modifier = Modifier
                        .padding(horizontal = 24.dp)
                        .widthIn(max = 340.dp)
                        .clickable(enabled = false) {}
                ) {
                    Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text("NEARBY", fontSize = 10.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 1.6.sp, color = Color.White.copy(alpha = 0.48f))
                                Text("quick search", fontSize = 24.sp, fontWeight = FontWeight.Light, color = Color.White)
                            }
                            IconButton(onClick = { showNearbyPopup = false }, modifier = Modifier.size(32.dp)) {
                                Icon(Icons.Default.Close, "Close", tint = Color.White, modifier = Modifier.size(18.dp))
                            }
                        }
                        val nearbyItems = listOf(
                            "Restaurants" to Icons.Default.Restaurant,
                            "Petrol" to Icons.Default.LocalGasStation,
                            "Hotels" to Icons.Default.Hotel,
                            "Groceries" to Icons.Default.ShoppingCart,
                            "Coffee" to Icons.Default.LocalCafe,
                            "Restrooms" to Icons.Default.Wc,
                            "Parking" to Icons.Default.LocalParking,
                            "Parks" to Icons.Default.Park,
                            "ATM" to Icons.Default.LocalAtm,
                            "Transit" to Icons.Default.DirectionsTransit
                        )
                        nearbyItems.chunked(2).forEach { pair ->
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                pair.forEach { (cat, ic) ->
                                    Surface(
                                        onClick = { triggerNearbyCategory(cat) },
                                        shape = RoundedCornerShape(4.dp),
                                        color = Color(0xFF15181E),
                                        contentColor = Color.White,
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Row(
                                            Modifier.padding(horizontal = 12.dp, vertical = 12.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Icon(ic, cat, tint = Color.White, modifier = Modifier.size(18.dp))
                                            Spacer(Modifier.width(9.dp))
                                            Text(cat.lowercase(), fontSize = 13.sp, fontWeight = FontWeight.Light, color = Color.White, maxLines = 1)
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
}

@Composable
private fun OledRailButton(onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        shape = CircleShape,
        color = Color.Black.copy(alpha = 0.85f),
        contentColor = Color(0xFFFFB000),
        border = BorderStroke(1.dp, Color(0xFFFFB000).copy(alpha = 0.25f)),
        modifier = Modifier.size(40.dp)
    ) {
        Box(contentAlignment = Alignment.Center) {
            Canvas(Modifier.size(17.dp)) {
                drawCircle(color = Color(0xFFFFB000), style = Stroke(width = 1.5.dp.toPx()))
                drawArc(color = Color(0xFFFFB000), startAngle = -90f, sweepAngle = 180f, useCenter = true)
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun MetroCircleButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null,
    activeTint: Boolean = false
) {
    Surface(
        shape = CircleShape,
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.85f),
        contentColor = MaterialTheme.colorScheme.onSurface,
        border = BorderStroke(1.dp, Color(0xFFFFB000).copy(alpha = if (activeTint) 0.40f else 0.22f)),
        modifier = Modifier
            .size(40.dp)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                icon,
                label,
                tint = if (activeTint) Color(0xFFFFB000) else MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.size(19.dp)
            )
        }
    }
}

@Composable
private fun MetroVerticalDots(onClick: () -> Unit) {
    Column(
        modifier = Modifier
            .clickable(onClick = onClick)
            .padding(horizontal = 6.dp, vertical = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        repeat(3) {
            Box(
                Modifier
                    .size(3.5.dp)
                    .background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.58f), CircleShape)
            )
        }
    }
}


private fun computeAndroidNavBearing(loc: LatLon, routePts: List<LatLon>, headingDeg: Float): Float {
    if (headingDeg != 0f) return headingDeg
    if (routePts.size >= 2) {
        var nearestIdx = 0
        var bestD2 = Double.MAX_VALUE
        for (i in routePts.indices) {
            val dLat = routePts[i].lat - loc.lat
            val dLon = routePts[i].lon - loc.lon
            val d2 = dLat * dLat + dLon * dLon
            if (d2 < bestD2) { bestD2 = d2; nearestIdx = i }
        }
        val nextIdx = (nearestIdx + 1).coerceAtMost(routePts.lastIndex)
        val a = routePts[nearestIdx]
        val b = routePts[nextIdx]
        val dLon = Math.toRadians(b.lon - a.lon)
        val lat1 = Math.toRadians(a.lat)
        val lat2 = Math.toRadians(b.lat)
        val y = kotlin.math.sin(dLon) * kotlin.math.cos(lat2)
        val x = kotlin.math.cos(lat1) * kotlin.math.sin(lat2) - kotlin.math.sin(lat1) * kotlin.math.cos(lat2) * kotlin.math.cos(dLon)
        return ((Math.toDegrees(kotlin.math.atan2(y, x)) + 360.0) % 360.0).toFloat()
    }
    return 0f
}

private fun createAndroidNavPuckBitmap(isDark: Boolean): android.graphics.Bitmap {
    val size = 72
    val bmp = android.graphics.Bitmap.createBitmap(size, size, android.graphics.Bitmap.Config.ARGB_8888)
    val c = android.graphics.Canvas(bmp)
    val cx = size * 0.5f
    val cy = size * 0.5f
    val bgPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
        color = if (isDark) android.graphics.Color.parseColor("#16181D") else android.graphics.Color.parseColor("#111316")
        style = android.graphics.Paint.Style.FILL
    }
    val ringPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
        color = android.graphics.Color.WHITE
        style = android.graphics.Paint.Style.STROKE
        strokeWidth = 4.2f
    }
    c.drawCircle(cx, cy, size * 0.40f, bgPaint)
    c.drawCircle(cx, cy, size * 0.40f, ringPaint)
    val arrow = android.graphics.Path().apply {
        moveTo(cx, cy - size * 0.24f)
        lineTo(cx + size * 0.18f, cy + size * 0.18f)
        lineTo(cx, cy + size * 0.08f)
        lineTo(cx - size * 0.18f, cy + size * 0.18f)
        close()
    }
    val arrowPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
        color = android.graphics.Color.WHITE
        style = android.graphics.Paint.Style.FILL
    }
    c.drawPath(arrow, arrowPaint)
    return bmp
}
