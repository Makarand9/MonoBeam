package com.monobeam.wear

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Bundle
import android.hardware.SensorManager
import android.hardware.SensorEventListener
import android.hardware.SensorEvent
import android.hardware.Sensor
import android.speech.RecognizerIntent
import android.text.format.DateFormat
import android.view.HapticFeedbackConstants
import android.view.InputDevice
import android.view.MotionEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import android.view.WindowManager
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.compose.ui.unit.IntOffset
import androidx.wear.ambient.AmbientLifecycleObserver
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.material.icons.filled.Download
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import org.maplibre.android.MapLibre
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style
import org.maplibre.android.style.layers.CircleLayer
import org.maplibre.android.style.layers.SymbolLayer
import org.maplibre.android.style.expressions.Expression
import androidx.compose.foundation.Image
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.layout.ContentScale
import org.maplibre.android.style.layers.LineLayer
import org.maplibre.android.style.layers.Property
import org.maplibre.android.style.layers.PropertyFactory
import org.maplibre.android.style.sources.GeoJsonSource
import org.maplibre.geojson.Feature
import org.maplibre.geojson.LineString
import org.maplibre.geojson.Point
import java.io.File
import java.net.URLEncoder
import java.util.Date
import java.util.concurrent.TimeUnit

private enum class WatchScreen { HUB, MAP, OFFLINE, SETTINGS }

private object WearRotaryController {
    @Volatile
    var onScroll: ((Float) -> Unit)? = null
}

@Composable
private fun BindWearRotaryScroll(scrollState: ScrollState) {
    val scope = rememberCoroutineScope()
    DisposableEffect(scrollState) {
        val handler: (Float) -> Unit = { delta ->
            scope.launch {
                val target = (scrollState.value + (delta * 115f).toInt()).coerceIn(0, scrollState.maxValue)
                scrollState.animateScrollTo(target)
            }
        }
        WearRotaryController.onScroll = handler
        onDispose {
            if (WearRotaryController.onScroll === handler) {
                WearRotaryController.onScroll = null
            }
        }
    }
}
private enum class WatchMapMode(val label: String) { DARK("Dark"), LIGHT("Light"), OLED("") }

class WearMainActivity : ComponentActivity(), LocationListener {
    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= TRIM_MEMORY_RUNNING_LOW || level == TRIM_MEMORY_UI_HIDDEN) {
            WearOfflineRouter.releaseOfflineCache()
        }
    }

    private var activeMap: MapLibreMap? = null
    private val locationState = mutableStateOf<LatLng?>(null)
    private val altitudeMetersState = mutableStateOf<Int?>(null)
    private val isAmbientState = mutableStateOf(false)
    private val ambientTickState = mutableIntStateOf(0)
    private val ambientMapSnapState = mutableStateOf<android.graphics.Bitmap?>(null)
    private lateinit var locationManager: LocationManager
    private lateinit var wearAudio: WearAudio

    private val ambientCallback = object : AmbientLifecycleObserver.AmbientLifecycleCallback {
        override fun onEnterAmbient(ambientDetails: AmbientLifecycleObserver.AmbientDetails) {
            if (WearNavBus.state.value.navigating) {
                runCatching {
                    activeMap?.snapshot { bmp ->
                        ambientMapSnapState.value = bmp
                    }
                }
            }
            isAmbientState.value = true
        }
        override fun onUpdateAmbient() {
            ambientTickState.intValue = (ambientTickState.intValue + 1) % 8
        }
        override fun onExitAmbient() {
            isAmbientState.value = false
            ambientMapSnapState.value = null
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        lifecycle.addObserver(AmbientLifecycleObserver(this, ambientCallback))
        MapLibre.getInstance(this)
        locationManager = getSystemService(Context.LOCATION_SERVICE) as LocationManager
        wearAudio = WearAudio(this)

        val startOnMap = intent?.getBooleanExtra("open_map", false) == true || WearNavBus.state.value.navigating

        setContent {
            MaterialTheme(
                colorScheme = darkColorScheme(
                    primary = Color.White,
                    onPrimary = Color.Black,
                    secondary = Color(0xFFFFB000),
                    onSecondary = Color.Black,
                    background = Color.Black,
                    onBackground = Color.White,
                    surface = Color(0xFF14161A),
                    onSurface = Color.White,
                    surfaceVariant = Color(0xFF1C2026),
                    onSurfaceVariant = Color(0xFFB0B6BF)
                ),
                typography = WearMetroTypography
            ) {
                ProvideTextStyle(TextStyle(fontFamily = WearMetroFontFamily)) {
                    WearMonoBeamRoot(
                        wearAudio = wearAudio,
                        initialScreen = if (startOnMap) WatchScreen.MAP else WatchScreen.HUB,
                        currentLatLng = locationState.value,
                        currentAltitudeMeters = altitudeMetersState.value,
                        isAmbient = isAmbientState.value,
                        ambientTick = ambientTickState.intValue,
                        ambientMapSnap = ambientMapSnapState.value,
                        onMapReady = { m -> activeMap = m },
                        onRequestGps = { requestWatchLocation() }
                    )
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        WearNavBus.isActivityVisible = true
    }

    override fun onPause() {
        WearNavBus.isActivityVisible = false
        super.onPause()
    }

    override fun onDestroy() {
        WearNavBus.isActivityVisible = false
        wearAudio.release()
        super.onDestroy()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.getBooleanExtra("open_map", false) || WearNavBus.state.value.navigating) {
            WearNavBus.openMapSignal.value++
        }
    }

    // Universal Wear OS Rotary Support (Samsung Galaxy Watch FE Touch Bezel + Physical Rotating Crowns)
    override fun onGenericMotionEvent(event: MotionEvent): Boolean {
        if (event.action == MotionEvent.ACTION_SCROLL && event.isFromSource(InputDevice.SOURCE_ROTARY_ENCODER)) {
            val delta = -event.getAxisValue(MotionEvent.AXIS_SCROLL)
            val scrollHandler = WearRotaryController.onScroll
            if (scrollHandler != null) {
                scrollHandler(delta)
                runCatching { window.decorView.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK) }
                return true
            }
            val m = activeMap
            if (m != null) {
                val nextZoom = (m.cameraPosition.zoom + delta * 0.85).coerceIn(3.0, 19.0)
                m.animateCamera(CameraUpdateFactory.zoomTo(nextZoom), 120)
                return true
            }
        }
        return super.onGenericMotionEvent(event)
    }

    @SuppressLint("MissingPermission")
    fun requestWatchLocation() {
        runCatching {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED) {
                if (locationManager.isProviderEnabled(LocationManager.GPS_PROVIDER)) {
                    locationManager.requestLocationUpdates(LocationManager.GPS_PROVIDER, 2000L, 3f, this)
                }
                if (locationManager.isProviderEnabled(LocationManager.NETWORK_PROVIDER)) {
                    locationManager.requestLocationUpdates(LocationManager.NETWORK_PROVIDER, 3000L, 5f, this)
                }
                val last = locationManager.getLastKnownLocation(LocationManager.GPS_PROVIDER)
                    ?: locationManager.getLastKnownLocation(LocationManager.NETWORK_PROVIDER)
                if (last != null) {
                    locationState.value = LatLng(last.latitude, last.longitude)
                    if (last.hasAltitude()) altitudeMetersState.value = last.altitude.toInt()
                }
            }
        }
    }

    override fun onLocationChanged(location: Location) {
        val raw = LatLng(location.latitude, location.longitude)
        val prev = locationState.value
        val acc = location.accuracy
        if (location.hasAltitude()) altitudeMetersState.value = location.altitude.toInt()
        if (WearNavBus.state.value.navigating) {
            WearDrivingDynamics.get(this).recordLiveSampleAndComputeRemainingSeconds(
                remainingDistanceMeters = 1000.0,
                baseRouteSpeedMps = 11.0,
                currentSpeedMps = if (location.hasSpeed()) location.speed else 0f,
                currentAltMeters = if (location.hasAltitude()) location.altitude else null,
                mode = "drive",
                nowMs = System.currentTimeMillis()
            )
        }
        if (prev != null && acc > 45f) return
        val movedM = prev?.distanceTo(raw) ?: 999.0
        val moving = location.hasSpeed() && location.speed >= 1.2f
        if (prev != null && !moving && movedM < 8.0) return
        if (prev != null && movedM > 250.0 && acc > 25f) return
        locationState.value = if (prev == null) raw else {
            val alpha = if (moving) 0.55 else 0.30
            LatLng(
                prev.latitude + (raw.latitude - prev.latitude) * alpha,
                prev.longitude + (raw.longitude - prev.longitude) * alpha
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun WearMonoBeamRoot(
    wearAudio: WearAudio,
    initialScreen: WatchScreen,
    currentLatLng: LatLng?,
    currentAltitudeMeters: Int? = null,
    isAmbient: Boolean = false,
    ambientTick: Int = 0,
    ambientMapSnap: android.graphics.Bitmap? = null,
    onMapReady: (MapLibreMap?) -> Unit,
    onRequestGps: () -> Unit
) {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("monobeam_wear", Context.MODE_PRIVATE) }
    val scope = rememberCoroutineScope()
    val http = remember { OkHttpClient.Builder().connectTimeout(12, TimeUnit.SECONDS).readTimeout(20, TimeUnit.SECONDS).retryOnConnectionFailure(true).build() }

    val nav by WearNavBus.state.collectAsState()
    val handoff by WearSyncRoom.incomingHandoff.collectAsState()
    LaunchedEffect(Unit) {
        val savedRoom = prefs.getString("sync_room_code", "") ?: ""
        if (savedRoom.isNotBlank()) {
            WearSyncRoom.startPolling(savedRoom, onRemoteDynamics = { WearDrivingDynamics.get(context).mergeSyncJson(it) }) {
                WearNavBus.state.value = WearNavState()
                WearNavBus.syncedRoute.value = emptyList()
                WearOngoingNavService.stop(context)
            }
        }
    }
    val syncStatus by WearNavBus.syncStatus.collectAsState()
    val openMapSignal by WearNavBus.openMapSignal.collectAsState()
    val syncedModeStr by WearNavBus.syncedMode.collectAsState()
    val syncedRoutePts by WearNavBus.syncedRoute.collectAsState()
    val incomingVoiceCue by WearNavBus.voiceCue.collectAsState()

    var screen by remember { mutableStateOf(initialScreen) }
    var mapMode by remember {
        val initial = syncedModeStr ?: prefs.getString("synced_map_mode", null) ?: prefs.getString("watch_map_mode", "DARK")!!
        mutableStateOf(runCatching { WatchMapMode.valueOf(initial) }.getOrDefault(WatchMapMode.DARK))
    }
    var recentPlaces by remember { mutableStateOf(loadWatchRecentPlaces(prefs)) }
    var autoLaunch by remember { mutableStateOf(prefs.getBoolean("auto_launch", true)) }
    var useMiles by remember { mutableStateOf(prefs.getBoolean("use_miles", false)) }
    var voiceMode by remember { mutableIntStateOf(prefs.getInt("watch_voice_mode", 0)) } // 0=Voice+Chimes, 1=Chimes, 2=Muted
    var recents by remember {
        mutableStateOf((prefs.getString("watch_recents", "") ?: "").split("|").filter { it.isNotBlank() })
    }
    var watchRoutePts by remember { mutableStateOf<List<LatLng>>(emptyList()) }
    var watchBannerText by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(currentLatLng) {
        val loc = currentLatLng ?: return@LaunchedEffect
        prefs.edit().putFloat("last_gps_lat", loc.latitude.toFloat()).putFloat("last_gps_lon", loc.longitude.toFloat()).apply()
    }

    LaunchedEffect(syncedModeStr) {
        val target = when (syncedModeStr) {
            "LIGHT" -> WatchMapMode.LIGHT
            "DARK" -> WatchMapMode.DARK
            "OLED" -> WatchMapMode.OLED
            else -> null
        }
        if (target != null) {
            mapMode = target
            prefs.edit().putString("watch_map_mode", target.name).apply()
        }
    }
    LaunchedEffect(syncedRoutePts) {
        watchRoutePts = if (syncedRoutePts.size >= 3) syncedRoutePts else emptyList()
    }
    var keepScreenMode by remember { mutableIntStateOf(prefs.getInt("keep_screen_on_mode", 0)) }
    LaunchedEffect(nav.navigating, mapMode, keepScreenMode, isAmbient) {
        val act = context as? Activity
        val shouldKeepOn = nav.navigating && !isAmbient && (
            (keepScreenMode == 0 && mapMode == WatchMapMode.OLED) ||
            keepScreenMode == 1
        )
        if (shouldKeepOn) {
            act?.window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        } else {
            act?.window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
        if (!nav.navigating) {
            watchRoutePts = emptyList()
            watchBannerText = null
        }
    }
    // Physical Back button / swipe-right in OLED mode exits OLED back to Normal Dark mode first (never closes app!)
    BackHandler(enabled = screen != WatchScreen.HUB) {
        if (screen == WatchScreen.MAP && mapMode == WatchMapMode.OLED) {
            mapMode = WatchMapMode.DARK
            prefs.edit().putString("watch_map_mode", WatchMapMode.DARK.name).apply()
        } else {
            screen = WatchScreen.HUB
        }
    }
    LaunchedEffect(incomingVoiceCue) {
        val cue = incomingVoiceCue ?: return@LaunchedEffect
        wearAudio.speakWithChime(cue.second, voiceMode, isRouteStart = cue.third)
    }

    var clockText by remember { mutableStateOf(DateFormat.getTimeFormat(context).format(Date())) }
    LaunchedEffect(Unit) {
        while (true) {
            clockText = DateFormat.getTimeFormat(context).format(Date())
            delay(15_000L)
        }
    }

    LaunchedEffect(openMapSignal, nav.navigating) {
        if (openMapSignal > 0 || nav.navigating) screen = WatchScreen.MAP
    }
    LaunchedEffect(screen) {
        if (screen != WatchScreen.MAP) onMapReady(null)
    }

    val permLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { onRequestGps() }

    LaunchedEffect(Unit) {
        val hasFine = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        val needNotif = android.os.Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        if (hasFine) {
            onRequestGps()
        }
        if (!hasFine || needNotif) {
            val perms = buildList {
                if (!hasFine) {
                    add(Manifest.permission.ACCESS_FINE_LOCATION)
                    add(Manifest.permission.ACCESS_COARSE_LOCATION)
                }
                if (needNotif) add(Manifest.permission.POST_NOTIFICATIONS)
            }
            permLauncher.launch(perms.toTypedArray())
        }
    }

    var travelMode by remember { mutableStateOf(prefs.getString("watch_travel_mode", "drive") ?: "drive") }

    fun navigateToQuery(query: String) {
        screen = WatchScreen.MAP
        watchBannerText = "Searching $query..."
        scope.launch {
            val dest = searchPlaceOnWatch(http, query, currentLatLng, context)
            if (dest != null) {
                watchBannerText = dest.first
                val updatedRecents = (listOf(dest.first) + recents.filterNot { it == dest.first }).take(5)
                recents = updatedRecents
                prefs.edit().putString("watch_recents", updatedRecents.joinToString("|")).apply()

                val origin = currentLatLng ?: LatLng(prefs.getFloat("last_gps_lat", 19.8762f).toDouble(), prefs.getFloat("last_gps_lon", 75.3433f).toDouble())
                val ttKey = prefs.getString("tomtom_api_key", "") ?: ""
                val (pts, realDurSec) = routeOnWatchWithEta(http, origin, dest.second, ttKey, context, travelMode)
                recentPlaces = saveWatchRecentPlace(prefs, dest.first, dest.second.latitude, dest.second.longitude)
                val routeList = pts.ifEmpty { listOf(origin, dest.second) }
                watchRoutePts = routeList
                val newSid = java.util.UUID.randomUUID().toString()
                val distMeters = origin.distanceTo(dest.second)
                val estSec = realDurSec.coerceAtLeast(60.0)
                val etaClk = java.text.SimpleDateFormat("HH:mm", java.util.Locale.US)
                    .format(java.util.Date(System.currentTimeMillis() + (estSec * 1000.0).toLong()))
                val mins = (estSec / 60.0).toInt().coerceAtLeast(1)
                val durLbl = if (mins < 60) "$mins min" else "${mins / 60} hr ${mins % 60} min"
                val distLbl = if (distMeters < 1000.0) "${distMeters.toInt()} m" else String.format(java.util.Locale.US, "%.1f km", distMeters / 1000.0)
                WearNavBus.state.value = WearNavState(
                    navigating = true,
                    instruction = "Head to ${dest.first}",
                    distance = distLbl,
                    remaining = durLbl,
                    modifier = "straight",
                    sessionId = newSid,
                    destination = dest.first,
                    etaClock = etaClk,
                    remainingDist = distLbl,
                    syncedWithPhone = true
                )
                WearOngoingNavService.startOrUpdate(context, etaClk, "Head to ${dest.first}")
                WearNavBus.sendWatchStartToPhone(context, newSid, dest.first, dest.second.latitude, dest.second.longitude, "DRIVE", routeList)
                val rCodeNav = prefs.getString("sync_room_code", "") ?: ""
                if (rCodeNav.isNotBlank()) WearSyncRoom.publishStart(rCodeNav, newSid, dest.first, dest.second.latitude, dest.second.longitude)
                // Chime FIRST, then clean 1.15s pause, then Voice!
                val wl1 = prefs.getString("watch_language", "en") ?: "en"
                wearAudio.speakWithChime("${WearStrings.t(wl1, "all_set")} ${WearStrings.formatHeadingTo(wl1, dest.first)}", voiceMode, isRouteStart = true)
            } else {
                watchBannerText = "Nothing found nearby for $query"
            }
        }
    }

    val voiceLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { res ->
        if (res.resultCode == Activity.RESULT_OK) {
            val query = res.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()?.trim()
            if (!query.isNullOrBlank()) navigateToQuery(query)
        }
    }

    fun startVoiceSearch(prompt: String = "Where to?") {
        val i = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_PROMPT, prompt)
        }
        runCatching { voiceLauncher.launch(i) }
    }

    if (isAmbient && nav.navigating) {
        WearAmbientOledRouteScreen(
            nav = nav,
            routePts = watchRoutePts,
            currentLatLng = currentLatLng,
            ambientTick = ambientTick,
            ambientMapSnap = ambientMapSnap
        )
        return
    }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        AnimatedContent(
            targetState = screen,
            transitionSpec = {
                (slideInHorizontally(tween(220)) { it / 5 } + fadeIn(tween(200)))
                    .togetherWith(slideOutHorizontally(tween(180)) { -it / 6 } + fadeOut(tween(160)))
            },
            label = "WearScreenTransition"
        ) { currentScreen ->
        when (currentScreen) {
            // Exact Google Maps Wear OS Home Screen layout in MonoBeam Monochrome!
            WatchScreen.HUB -> {
                val hubScroll = rememberScrollState()
                BindWearRotaryScroll(hubScroll)
                Column(
                    Modifier
                        .fillMaxSize()
                        .verticalScroll(hubScroll)
                        .padding(horizontal = 18.dp, vertical = 26.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(clockText, color = Color(0xFFD0D4DA), fontSize = 12.sp, fontWeight = FontWeight.Medium)

                    // Row 1: Wide bright Map pill + Search circle (exact Google Maps Wear OS geometry)
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Surface(
                            onClick = { screen = WatchScreen.MAP },
                            shape = RoundedCornerShape(26.dp),
                            color = Color.White,
                            modifier = Modifier.weight(1.75f).height(48.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(Icons.Default.Map, "Open map", tint = Color.Black, modifier = Modifier.size(22.dp))
                            }
                        }
                        Surface(
                            onClick = { startVoiceSearch("Search a place") },
                            shape = CircleShape,
                            color = Color(0xFF282C33),
                            modifier = Modifier.size(48.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(Icons.Default.Search, "Search", tint = Color.White, modifier = Modifier.size(22.dp))
                            }
                        }
                    }

                    // Row 2: Two equal pills — Home & Work (tap to route, press & hold to save current GPS & sync to phone)
                    var hwRefreshTick by remember { mutableStateOf(0) }
                    val hasHomeSaved = remember(hwRefreshTick) { prefs.contains("home_lat") && prefs.contains("home_lon") }
                    val hasWorkSaved = remember(hwRefreshTick) { prefs.contains("work_lat") && prefs.contains("work_lon") }
                    fun launchDirectWearRoute(label: String, dest: LatLng) {
                        scope.launch {
                            watchBannerText = "Routing to $label..."
                            val origin = currentLatLng ?: LatLng(prefs.getFloat("last_gps_lat", 19.8762f).toDouble(), prefs.getFloat("last_gps_lon", 75.3433f).toDouble())
                            val ttKey = prefs.getString("tomtom_api_key", "") ?: ""
                            val (pts, realDurSec) = routeOnWatchWithEta(http, origin, dest, ttKey, context, travelMode)
                            if (pts.size >= 3) watchRoutePts = pts
                            val newSid = java.util.UUID.randomUUID().toString()
                            val estSec = realDurSec.coerceAtLeast(60.0)
                            val etaClk = java.text.SimpleDateFormat("HH:mm", java.util.Locale.US).format(java.util.Date(System.currentTimeMillis() + (estSec * 1000.0).toLong()))
                            val mins = (estSec / 60.0).toInt().coerceAtLeast(1)
                            val durLbl = if (mins < 60) "$mins min" else "${mins / 60} hr ${mins % 60} min"
                            val distLbl = if (origin.distanceTo(dest) < 1000.0) "${origin.distanceTo(dest).toInt()} m" else String.format(java.util.Locale.US, "%.0f km", origin.distanceTo(dest) / 1000.0)
                            WearNavBus.state.value = WearNavState(
                                navigating = true,
                                instruction = "Head toward $label",
                                distance = distLbl,
                                remaining = durLbl,
                                modifier = "straight",
                                sessionId = newSid,
                                destination = label,
                                etaClock = etaClk,
                                remainingDist = distLbl,
                                syncedWithPhone = true
                            )
                            WearOngoingNavService.startOrUpdate(context, etaClk, "Head toward $label")
                            WearNavBus.sendWatchStartToPhone(context, newSid, label, dest.latitude, dest.longitude, "DRIVE", pts)
                            val rCode = prefs.getString("sync_room_code", "") ?: ""
                            if (rCode.isNotBlank()) WearSyncRoom.publishStart(rCode, newSid, label, dest.latitude, dest.longitude)
                            watchBannerText = label
                            screen = WatchScreen.MAP
                            val wl2 = prefs.getString("watch_language", "en") ?: "en"
                            wearAudio.speakWithChime("${WearStrings.t(wl2, "all_set")} ${WearStrings.formatHeadingTo(wl2, label)}", voiceMode, isRouteStart = true)
                        }
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .weight(1f)
                                .height(44.dp)
                                .clip(RoundedCornerShape(24.dp))
                                .background(if (hasHomeSaved) Color(0xFF282D35) else Color(0xFF1A1D22))
                                .combinedClickable(
                                    onClick = {
                                        if (prefs.contains("home_lat") && prefs.contains("home_lon")) {
                                            val hLat = prefs.getFloat("home_lat", 0f).toDouble()
                                            val hLon = prefs.getFloat("home_lon", 0f).toDouble()
                                            val hName = prefs.getString("home_name", "Home") ?: "Home"
                                            launchDirectWearRoute(hName, LatLng(hLat, hLon))
                                        } else {
                                            val home = prefs.getString("home_query", null)
                                            if (home != null) navigateToQuery(home) else startVoiceSearch("Say your Home place")
                                        }
                                    },
                                    onLongClick = {
                                        val loc = currentLatLng ?: LatLng(prefs.getFloat("last_gps_lat", 19.8762f).toDouble(), prefs.getFloat("last_gps_lon", 75.3433f).toDouble())
                                        prefs.edit()
                                            .putString("home_name", "Home")
                                            .putFloat("home_lat", loc.latitude.toFloat())
                                            .putFloat("home_lon", loc.longitude.toFloat())
                                            .apply()
                                        hwRefreshTick++
                                        watchBannerText = "Home saved"
                                        val j = org.json.JSONObject().apply {
                                            put("homeName", "Home")
                                            put("homeLat", loc.latitude)
                                            put("homeLon", loc.longitude)
                                        }
                                        WearNavBus.sendToPhone(context, "/monobeam/home_work", j.toString().toByteArray(Charsets.UTF_8))
                                    }
                                )
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                                Icon(Icons.Default.Home, "Home", tint = if (hasHomeSaved) Color.White else Color(0xFF8E959F), modifier = Modifier.size(18.dp))
                                Text("home", color = if (hasHomeSaved) Color.White else Color(0xFF8E959F), fontSize = 12.sp, fontWeight = FontWeight.Light)
                            }
                        }
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .weight(1f)
                                .height(44.dp)
                                .clip(RoundedCornerShape(24.dp))
                                .background(if (hasWorkSaved) Color(0xFF282D35) else Color(0xFF1A1D22))
                                .combinedClickable(
                                    onClick = {
                                        if (prefs.contains("work_lat") && prefs.contains("work_lon")) {
                                            val wLat = prefs.getFloat("work_lat", 0f).toDouble()
                                            val wLon = prefs.getFloat("work_lon", 0f).toDouble()
                                            val wName = prefs.getString("work_name", "Work") ?: "Work"
                                            launchDirectWearRoute(wName, LatLng(wLat, wLon))
                                        } else {
                                            val work = prefs.getString("work_query", null)
                                            if (work != null) navigateToQuery(work) else startVoiceSearch("Say your Work place")
                                        }
                                    },
                                    onLongClick = {
                                        val loc = currentLatLng ?: LatLng(prefs.getFloat("last_gps_lat", 19.8762f).toDouble(), prefs.getFloat("last_gps_lon", 75.3433f).toDouble())
                                        prefs.edit()
                                            .putString("work_name", "Work")
                                            .putFloat("work_lat", loc.latitude.toFloat())
                                            .putFloat("work_lon", loc.longitude.toFloat())
                                            .apply()
                                        hwRefreshTick++
                                        watchBannerText = "Work saved"
                                        val j = org.json.JSONObject().apply {
                                            put("workName", "Work")
                                            put("workLat", loc.latitude)
                                            put("workLon", loc.longitude)
                                        }
                                        WearNavBus.sendToPhone(context, "/monobeam/home_work", j.toString().toByteArray(Charsets.UTF_8))
                                    }
                                )
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                                Icon(Icons.Default.Work, "Work", tint = if (hasWorkSaved) Color.White else Color(0xFF8E959F), modifier = Modifier.size(18.dp))
                                Text("work", color = if (hasWorkSaved) Color.White else Color(0xFF8E959F), fontSize = 12.sp, fontWeight = FontWeight.Light)
                            }
                        }
                    }

                    // Travel mode selector (drive / bike / walk — works both online & offline!)
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(top = 2.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        listOf("drive", "bike", "walk").forEach { m ->
                            val selected = travelMode == m
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier
                                    .weight(1f)
                                    .height(30.dp)
                                    .clip(RoundedCornerShape(16.dp))
                                    .background(if (selected) Color.White else Color(0xFF1A1D22))
                                    .clickable {
                                        travelMode = m
                                        prefs.edit().putString("watch_travel_mode", m).apply()
                                    }
                            ) {
                                Text(
                                    m,
                                    color = if (selected) Color.Black else Color(0xFF9FA6B0),
                                    fontSize = 11.sp,
                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Light
                                )
                            }
                        }
                    }

                    // Single unified Recents section (zero duplicates, 1-tap delete + auto-syncs to Phone!)
                    Text("Recents", color = Color(0xFF9FA6B0), fontSize = 12.sp, fontWeight = FontWeight.Medium, modifier = Modifier.padding(top = 4.dp))
                    if (recentPlaces.isEmpty() && recents.isEmpty()) {
                        Text("No recent trips yet", color = Color(0xFF6B727C), fontSize = 11.sp)
                    } else if (recentPlaces.isNotEmpty()) {
                        recentPlaces.take(5).forEach { rp ->
                            Surface(
                                onClick = {
                                    scope.launch {
                                        watchBannerText = "Routing to ${rp.first}..."
                                        val origin = currentLatLng ?: LatLng(prefs.getFloat("last_gps_lat", 19.8762f).toDouble(), prefs.getFloat("last_gps_lon", 75.3433f).toDouble())
                                        val ttKey = prefs.getString("tomtom_api_key", "") ?: ""
                                        val (pts, realDurSec) = routeOnWatchWithEta(http, origin, rp.second, ttKey, context, travelMode)
                                        if (pts.size >= 3) watchRoutePts = pts
                                        val newSid = java.util.UUID.randomUUID().toString()
                                        val estSec = realDurSec.coerceAtLeast(60.0)
                                        val etaClk = java.text.SimpleDateFormat("HH:mm", java.util.Locale.US).format(java.util.Date(System.currentTimeMillis() + (estSec * 1000.0).toLong()))
                                        val mins = (estSec / 60.0).toInt().coerceAtLeast(1)
                                        val durLbl = if (mins < 60) "$mins min" else "${mins / 60} hr ${mins % 60} min"
                                        val distLbl = if (origin.distanceTo(rp.second) < 1000.0) "${origin.distanceTo(rp.second).toInt()} m" else String.format(java.util.Locale.US, "%.0f km", origin.distanceTo(rp.second) / 1000.0)
                                        WearNavBus.state.value = WearNavState(
                                            navigating = true,
                                            instruction = "Head toward ${rp.first}",
                                            distance = distLbl,
                                            remaining = durLbl,
                                            modifier = "straight",
                                            sessionId = newSid,
                                            destination = rp.first,
                                            etaClock = etaClk,
                                            remainingDist = distLbl,
                                            syncedWithPhone = true
                                        )
                                        WearOngoingNavService.startOrUpdate(context, etaClk, "Head toward ${rp.first}")
                                        WearNavBus.sendWatchStartToPhone(context, newSid, rp.first, rp.second.latitude, rp.second.longitude, "DRIVE", pts)
                                        val rCodeRp = prefs.getString("sync_room_code", "") ?: ""
                                        if (rCodeRp.isNotBlank()) WearSyncRoom.publishStart(rCodeRp, newSid, rp.first, rp.second.latitude, rp.second.longitude)
                                        watchBannerText = rp.first
                                        screen = WatchScreen.MAP
                                        val wl3 = prefs.getString("watch_language", "en") ?: "en"
                                        wearAudio.speakWithChime("${WearStrings.t(wl3, "all_set")} ${WearStrings.formatHeadingTo(wl3, rp.first)}", voiceMode, isRouteStart = true)
                                    }
                                },
                                shape = RoundedCornerShape(18.dp),
                                color = Color(0xFF1A1D22),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(Modifier.padding(horizontal = 10.dp, vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Icon(Icons.Default.History, null, tint = Color(0xFFB0B6BE), modifier = Modifier.size(15.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text(rp.first, color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                                    IconButton(
                                        onClick = {
                                            recentPlaces = removeWatchRecentPlace(prefs, rp.first)
                                            recents = recents.filterNot { it.equals(rp.first, ignoreCase = true) }
                                        },
                                        modifier = Modifier.size(22.dp)
                                    ) {
                                        Icon(Icons.Default.Close, "Remove", tint = Color(0xFF888888), modifier = Modifier.size(13.dp))
                                    }
                                }
                            }
                        }
                    } else {
                        recents.take(5).forEach { place ->
                            HubActionRow(Icons.Default.History, place) { navigateToQuery(place) }
                        }
                    }

                    // Nearby quick-search 2-column grid (Restaurants, Groceries, Coffee, Restrooms, Parking, Parks, ATM, Transit)
                    Text("Nearby", color = Color(0xFF9FA6B0), fontSize = 11.sp, fontWeight = FontWeight.Medium, modifier = Modifier.padding(top = 4.dp))
                    val nearbyRows = listOf(
                        listOf("Restaurants" to Icons.Default.Restaurant, "Groceries" to Icons.Default.ShoppingCart),
                        listOf("Coffee" to Icons.Default.LocalCafe, "Restrooms" to Icons.Default.Wc),
                        listOf("Parking" to Icons.Default.LocalParking, "Parks" to Icons.Default.Park),
                        listOf("ATM" to Icons.Default.LocalAtm, "Transit" to Icons.Default.DirectionsTransit)
                    )
                    nearbyRows.forEach { pair ->
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            pair.forEach { (label, ic) ->
                                Surface(
                                    onClick = { navigateToQuery(label) },
                                    shape = RoundedCornerShape(18.dp),
                                    color = Color(0xFF1A1D22),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Column(
                                        Modifier.padding(vertical = 8.dp, horizontal = 4.dp),
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        verticalArrangement = Arrangement.spacedBy(3.dp)
                                    ) {
                                        Icon(ic, label, tint = Color.White, modifier = Modifier.size(18.dp))
                                        Text(label, color = Color(0xFFE0E4EA), fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    }
                                }
                            }
                        }
                    }

                    // Offline maps & Settings pills
                    HubActionRow(Icons.Default.CloudOff, "Offline maps") { screen = WatchScreen.OFFLINE }
                    HubActionRow(Icons.Default.Settings, WearStrings.t(prefs.getString("watch_language", "en") ?: "en", "settings")) { screen = WatchScreen.SETTINGS }
                }
            }

            WatchScreen.MAP -> {
                WatchMapScreen(
                    context = context,
                    mode = mapMode,
                    currentLatLng = currentLatLng,
                    currentAltitudeMeters = currentAltitudeMeters,
                    nav = nav,
                    routePts = watchRoutePts,
                    bannerOverride = watchBannerText,
                    onMapReady = onMapReady,
                    onCloseToHub = { screen = WatchScreen.HUB },
                    onCycleMode = {
                        val next = if (nav.navigating) {
                            if (mapMode == WatchMapMode.OLED) WatchMapMode.DARK else WatchMapMode.OLED
                        } else {
                            if (mapMode == WatchMapMode.DARK) WatchMapMode.LIGHT else WatchMapMode.DARK
                        }
                        mapMode = next
                        prefs.edit().putString("watch_map_mode", next.name).apply()
                        if (next == WatchMapMode.OLED) wearAudio.playOledChime(voiceMode)
                    },
                    onLocate = { onRequestGps() }
                )
            }

            WatchScreen.OFFLINE -> {
                val packsDir = WatchOfflineDownloader.packsDir(context)
                var packRefresh by remember { mutableIntStateOf(0) }
                var browseOnline by remember { mutableStateOf(false) }
                val dlState by WatchOfflineDownloader.downloadState.collectAsState()
                val remoteCatalogue by WatchOfflineDownloader.catalogue.collectAsState()
                val worldPrebuiltCatalogue by WatchOfflineDownloader.worldCatalogue.collectAsState()
                val loadingCat by WatchOfflineDownloader.loadingCatalogue.collectAsState()

                val localPacks = remember(syncStatus, packRefresh, dlState.activeSlug) {
                    packsDir.listFiles()?.filter { it.name.endsWith("-tiles.pmtiles") && it.length() > 1024 }.orEmpty()
                }
                val freeMb = remember(packRefresh, dlState.activeSlug) { WatchOfflineDownloader.freeSpaceMb(context) }

                val offlineScroll = rememberScrollState()
                BindWearRotaryScroll(offlineScroll)
                Column(
                    Modifier
                        .fillMaxSize()
                        .verticalScroll(offlineScroll)
                        .padding(horizontal = 16.dp, vertical = 28.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = {
                            if (browseOnline) browseOnline = false else screen = WatchScreen.HUB
                        }, modifier = Modifier.size(32.dp)) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back", tint = Color.White, modifier = Modifier.size(18.dp))
                        }
                        Text(if (browseOnline) "Download map" else "Offline maps", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                    }
                    Text(
                        "${freeMb} MB free on watch",
                        color = Color(0xFF9FA6B0),
                        fontSize = 10.sp
                    )
                    if (syncStatus.isNotBlank()) {
                        Text(syncStatus, color = Color(0xFFFFB000), fontSize = 11.sp)
                    }

                    if (dlState.activeSlug != null) {
                        Surface(shape = RoundedCornerShape(16.dp), color = Color(0xFF1A1D22), modifier = Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Column(Modifier.weight(1f)) {
                                        Text(dlState.activeName, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        Text(dlState.status, color = Color(0xFFFFB000), fontSize = 10.sp)
                                    }
                                    IconButton(onClick = { WatchOfflineDownloader.cancelDownload() }, modifier = Modifier.size(28.dp)) {
                                        Icon(Icons.Default.Close, "Pause", tint = Color.White, modifier = Modifier.size(16.dp))
                                    }
                                }
                                LinearProgressIndicator(progress = { dlState.progress }, color = Color(0xFFFFB000), trackColor = Color(0xFF262A30), modifier = Modifier.fillMaxWidth())
                            }
                        }
                    }

                    if (!browseOnline) {
                        Button(
                            onClick = {
                                browseOnline = true
                                if (worldPrebuiltCatalogue.isEmpty() || remoteCatalogue.size < 36) WatchOfflineDownloader.refreshCatalogue()
                            },
                            shape = RoundedCornerShape(20.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = Color.White, contentColor = Color.Black),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(Icons.Default.Download, null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Download maps", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        }

                        if (localPacks.isEmpty()) {
                            Text(
                                "No maps saved yet. Tap Download maps above on Wi-Fi to pick any Indian state or world country.",
                                color = Color(0xFFB0B6BE),
                                fontSize = 11.sp
                            )
                        } else {
                            localPacks.forEach { f ->
                                val mb = f.length() / (1024.0 * 1024.0)
                                Surface(shape = RoundedCornerShape(16.dp), color = Color(0xFF1A1D22), modifier = Modifier.fillMaxWidth()) {
                                    Row(Modifier.padding(horizontal = 10.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                                        Column(Modifier.weight(1f)) {
                                            Text(f.name.removeSuffix("-tiles.pmtiles").replace("-", " ").replaceFirstChar { it.uppercase() }, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                            Text(String.format("%.1f MB · Ready", mb), color = Color(0xFF9FA6B0), fontSize = 10.sp)
                                        }
                                        IconButton(
                                            onClick = {
                                                f.delete()
                                                packRefresh++
                                                WearNavBus.syncStatus.value = "Removed map from watch"
                                            },
                                            modifier = Modifier.size(32.dp)
                                        ) {
                                            Icon(Icons.Default.Delete, "Delete map", tint = Color(0xFFFFB000), modifier = Modifier.size(18.dp))
                                        }
                                    }
                                }
                            }
                        }

                        OutlinedButton(
                            onClick = {
                                WearNavBus.syncStatus.value = "Phone sync queued (charger + Wi-Fi)"
                                WearOfflineSyncWorker.enqueueWhenChargingOnWifi(context)
                            },
                            shape = RoundedCornerShape(20.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("Sync from phone", color = Color.White, fontSize = 11.sp)
                        }
                    } else {
                        var showWorldList by remember { mutableStateOf(false) }
                        val worldList = remember { WatchWorldOffline.loadCountries(context) }
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                            OutlinedButton(
                                onClick = { showWorldList = false },
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier.weight(1f),
                                contentPadding = PaddingValues(4.dp)
                            ) { Text(if (remoteCatalogue.isNotEmpty()) "India (${remoteCatalogue.size})" else "India", fontSize = 10.sp, color = if (!showWorldList) Color(0xFFFFB000) else Color.White) }
                            OutlinedButton(
                                onClick = { showWorldList = true },
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier.weight(1f),
                                contentPadding = PaddingValues(4.dp)
                            ) { Text("World (${worldPrebuiltCatalogue.size + worldList.size})", fontSize = 10.sp, color = if (showWorldList) Color(0xFFFFB000) else Color.White) }
                        }
                        if (showWorldList) {
                            var selectedCont by remember { mutableStateOf("") }
                            val savedSlugs = remember(packRefresh, dlState.activeSlug) {
                                packsDir.listFiles()
                                    ?.filter { it.name.startsWith("world_") && it.name.endsWith(".done") }
                                    ?.map { it.name.removePrefix("world_").removeSuffix(".done") }
                                    ?.toSet() ?: emptySet()
                            }
                            if (selectedCont.isEmpty()) {
                                val byCont = remember(worldList) { worldList.groupBy { it.continent } }
                                val prebuiltByCont = remember(worldPrebuiltCatalogue) { worldPrebuiltCatalogue.groupBy { it.continent } }
                                listOf("Asia", "Europe", "Africa", "North America", "South America", "Oceania", "Antarctica").forEach { cont ->
                                    val pbCnt = prebuiltByCont[cont]?.size ?: 0
                                    val cnt = (byCont[cont]?.size ?: 0) + pbCnt
                                    if (cnt > 0) {
                                        Surface(
                                            onClick = { selectedCont = cont },
                                            shape = RoundedCornerShape(16.dp),
                                            color = Color(0xFF1A1D22),
                                            modifier = Modifier.fillMaxWidth()
                                        ) {
                                            Row(Modifier.padding(horizontal = 12.dp, vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) {
                                                Text(cont, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                                                Text("$cnt", color = Color(0xFF9FA6B0), fontSize = 11.sp)
                                            }
                                        }
                                    }
                                }
                            } else {
                                OutlinedButton(
                                    onClick = { selectedCont = "" },
                                    shape = RoundedCornerShape(14.dp),
                                    modifier = Modifier.fillMaxWidth(),
                                    contentPadding = PaddingValues(4.dp)
                                ) { Text("← Continents ($selectedCont)", fontSize = 10.sp, color = Color.White) }
                                val prebuiltInCont = worldPrebuiltCatalogue.filter { it.continent == selectedCont }
                                val prebuiltSlugs = prebuiltInCont.map { it.slug.lowercase() }.toSet()
                                if (prebuiltInCont.isNotEmpty()) {
                                    Text("READY PACKS (${prebuiltInCont.size})", color = Color(0xFFFFB000), fontSize = 9.sp, fontWeight = FontWeight.SemiBold)
                                    prebuiltInCont.forEach { rp ->
                                        val localFile = File(packsDir, "${rp.slug}-tiles.pmtiles")
                                        val isSaved = localFile.exists() && localFile.length() > 1024
                                        val mb = (rp.tilesSizeBytes + rp.extraSizeBytes) / (1024.0 * 1024.0)
                                        Surface(shape = RoundedCornerShape(16.dp), color = Color(0xFF1A1D22), modifier = Modifier.fillMaxWidth()) {
                                            Row(Modifier.padding(horizontal = 10.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                                                Column(Modifier.weight(1f)) {
                                                    Text(rp.name, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                                    Text(String.format("%.1f MB · Full offline", mb), color = Color(0xFF9FA6B0), fontSize = 10.sp)
                                                }
                                                if (isSaved) {
                                                    IconButton(onClick = {
                                                        localFile.delete()
                                                        packRefresh++
                                                        WearNavBus.syncStatus.value = "Removed ${rp.name}"
                                                    }, modifier = Modifier.size(32.dp)) {
                                                        Icon(Icons.Default.Delete, "Delete", tint = Color(0xFFFFB000), modifier = Modifier.size(18.dp))
                                                    }
                                                } else {
                                                    IconButton(
                                                        onClick = { WatchOfflineDownloader.startDirectDownload(context, rp) },
                                                        enabled = dlState.activeSlug == null,
                                                        modifier = Modifier.size(32.dp)
                                                    ) {
                                                        Icon(Icons.Default.Download, "Download", tint = Color.White, modifier = Modifier.size(18.dp))
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                                worldList.filter { it.continent == selectedCont && !prebuiltSlugs.contains(it.slug.lowercase()) }.forEach { wc ->
                                    val saved = savedSlugs.contains(wc.slug)
                                    Surface(shape = RoundedCornerShape(16.dp), color = Color(0xFF1A1D22), modifier = Modifier.fillMaxWidth()) {
                                        Row(Modifier.padding(horizontal = 10.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                                            Column(Modifier.weight(1f)) {
                                                Text(wc.country, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                                Text(if (saved) "Saved offline" else "Offline map", color = Color(0xFF9FA6B0), fontSize = 10.sp)
                                            }
                                            if (saved) {
                                                IconButton(onClick = {
                                                    WatchWorldOffline.markerFile(context, wc.slug).delete()
                                                    File(packsDir, "world_${wc.slug}").deleteRecursively()
                                                    packRefresh++
                                                }, modifier = Modifier.size(32.dp)) {
                                                    Icon(Icons.Default.Delete, "Delete", tint = Color(0xFFFFB000), modifier = Modifier.size(18.dp))
                                                }
                                            } else {
                                                IconButton(
                                                    onClick = { WatchWorldOffline.downloadCountry(context, wc) },
                                                    enabled = dlState.activeSlug == null,
                                                    modifier = Modifier.size(32.dp)
                                                ) {
                                                    Icon(Icons.Default.Download, "Download", tint = Color.White, modifier = Modifier.size(18.dp))
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        } else if (loadingCat && remoteCatalogue.isEmpty()) {
                            CircularProgressIndicator(modifier = Modifier.size(24.dp), color = Color.White)
                            Text("Loading Indian states...", color = Color(0xFFB0B6BE), fontSize = 11.sp)
                        } else if (remoteCatalogue.isEmpty()) {
                            Text("Connect watch to Wi-Fi and tap Retry.", color = Color(0xFFB0B6BE), fontSize = 11.sp)
                            Button(onClick = { WatchOfflineDownloader.refreshCatalogue() }) {
                                Text("Retry", fontSize = 12.sp)
                            }
                        } else {
                            remoteCatalogue.forEach { rp ->
                                val localFile = File(packsDir, "${rp.slug}-tiles.pmtiles")
                                val isSaved = localFile.exists() && localFile.length() > 1024
                                val mb = (rp.tilesSizeBytes + rp.extraSizeBytes) / (1024.0 * 1024.0)
                                Surface(shape = RoundedCornerShape(16.dp), color = Color(0xFF1A1D22), modifier = Modifier.fillMaxWidth()) {
                                    Row(Modifier.padding(horizontal = 10.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                                        Column(Modifier.weight(1f)) {
                                            Text(rp.name, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                            Text(String.format("%.1f MB · %s", mb, rp.zoneLabel.ifBlank { "Full offline" }), color = Color(0xFF9FA6B0), fontSize = 10.sp)
                                        }
                                        if (isSaved) {
                                            IconButton(onClick = {
                                                localFile.delete()
                                                packRefresh++
                                                WearNavBus.syncStatus.value = "Removed ${rp.name}"
                                            }, modifier = Modifier.size(32.dp)) {
                                                Icon(Icons.Default.Delete, "Delete", tint = Color(0xFFFFB000), modifier = Modifier.size(18.dp))
                                            }
                                        } else {
                                            IconButton(
                                                onClick = { WatchOfflineDownloader.startDirectDownload(context, rp) },
                                                enabled = dlState.activeSlug == null,
                                                modifier = Modifier.size(32.dp)
                                            ) {
                                                Icon(Icons.Default.Download, "Download", tint = Color.White, modifier = Modifier.size(18.dp))
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                    Spacer(Modifier.height(16.dp))
                }
            }

            WatchScreen.SETTINGS -> {
                val settingsScroll = rememberScrollState()
                BindWearRotaryScroll(settingsScroll)
                Column(
                    Modifier
                        .fillMaxSize()
                        .verticalScroll(settingsScroll)
                        .padding(horizontal = 18.dp, vertical = 28.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = { screen = WatchScreen.HUB }, modifier = Modifier.size(32.dp)) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back", tint = Color.White, modifier = Modifier.size(18.dp))
                        }
                        Text(WearStrings.t(prefs.getString("watch_language", "en") ?: "en", "settings"), color = Color.White, fontWeight = FontWeight.Light, fontSize = 22.sp)
                    }

                    HubActionRow(
                        Icons.Default.Watch,
                        if (autoLaunch) "Auto-launch: ON" else "Auto-launch: OFF"
                    ) {
                        autoLaunch = !autoLaunch
                        prefs.edit().putBoolean("auto_launch", autoLaunch).apply()
                    }

                    val voiceLabel = when (voiceMode) { 1 -> "Audio: Chimes only"; 2 -> "Audio: Muted"; else -> "Audio: Chime + Voice" }
                    if (nav.navigating) HubActionRow(Icons.Default.VolumeUp, voiceLabel) {
                        voiceMode = (voiceMode + 1) % 3
                        prefs.edit().putInt("watch_voice_mode", voiceMode).apply()
                        val wl4 = prefs.getString("watch_language", "en") ?: "en"
                        wearAudio.speakWithChime(WearStrings.t(wl4, "ready"), voiceMode, isRouteStart = true)
                    }

                    HubActionRow(Icons.Default.Contrast, "Theme: ${if (mapMode == WatchMapMode.LIGHT) "Light" else "Dark"}") {
                        val next = if (mapMode == WatchMapMode.LIGHT) WatchMapMode.DARK else WatchMapMode.LIGHT
                        mapMode = next
                        prefs.edit().putString("watch_map_mode", next.name).apply()
                    }
                    if (nav.navigating) {
                        HubActionRow(Icons.Default.Contrast, if (mapMode == WatchMapMode.OLED) "Exit OLED Power Save" else "OLED Power Save") {
                            val next = if (mapMode == WatchMapMode.OLED) WatchMapMode.DARK else WatchMapMode.OLED
                            mapMode = next
                            prefs.edit().putString("watch_map_mode", next.name).apply()
                            if (next == WatchMapMode.OLED) wearAudio.playOledChime(voiceMode)
                        }
                    }
                    var watchTopo by remember { mutableStateOf(prefs.getBoolean("watch_topo", false)) }
                    HubActionRow(Icons.Default.Terrain, if (watchTopo) "Topography: ON" else "Topography: OFF") {
                        watchTopo = !watchTopo
                        prefs.edit().putBoolean("watch_topo", watchTopo).apply()
                    }

                    HubActionRow(
                        Icons.Default.Straighten,
                        if (useMiles) "Units: Miles" else "Units: Kilometers"
                    ) {
                        useMiles = !useMiles
                        prefs.edit().putBoolean("use_miles", useMiles).apply()
                    }

                    val keepLabel = when (keepScreenMode) {
                        1 -> "Always nav"
                        2 -> "System"
                        else -> "Ambient/OLED"
                    }
                    HubActionRow(Icons.Default.Visibility, "Screen: $keepLabel") {
                        keepScreenMode = (keepScreenMode + 1) % 3
                        prefs.edit().putInt("keep_screen_on_mode", keepScreenMode).apply()
                    }

                    var watchLang by remember { mutableStateOf(prefs.getString("watch_language", "en") ?: "en") }
                    var showLangList by remember { mutableStateOf(false) }
                    val curLangOpt = WearDrivingDynamics.WORLD_LANGUAGES.firstOrNull { it.code == watchLang }
                        ?: WearDrivingDynamics.WORLD_LANGUAGES.first()
                    HubActionRow(
                        Icons.Default.Language,
                        "Lang: ${curLangOpt.nativeLabel}"
                    ) { showLangList = !showLangList }
                    if (showLangList) {
                        WearDrivingDynamics.WORLD_LANGUAGES.forEach { opt ->
                            val isSel = opt.code == watchLang
                            Surface(
                                onClick = {
                                    watchLang = opt.code
                                    prefs.edit().putString("watch_language", opt.code).apply()
                                    showLangList = false
                                },
                                shape = RoundedCornerShape(4.dp),
                                color = if (isSel) Color(0xFF2B220E) else Color(0xFF141619),
                                modifier = Modifier.fillMaxWidth().height(34.dp)
                            ) {
                                Row(Modifier.padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                                    Text(
                                        "${opt.nativeLabel} (${opt.englishName})",
                                        color = if (isSel) Color(0xFFFFB000) else Color.White,
                                        fontSize = 10.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }

                    // DRIVING DYNAMICS (Quiet read-only telemetry — separate from Timeline)
                    val dyn by WearDrivingDynamics.get(context).snapshot.collectAsState()
                    val carDay = (dyn.carDayHwy + dyn.carDayCity) / 2.0
                    val bikeDay = (dyn.bikeDayHwy + dyn.bikeDayCity) / 2.0
                    val stopPct = (dyn.stopRatio * 100.0).toInt()
                    Spacer(Modifier.height(4.dp))
                    Text(WearStrings.t(watchLang, "driving_dynamics"), color = Color(0xFFFFB000), fontSize = 11.sp, fontWeight = FontWeight.Medium)
                    Text(
                        String.format(java.util.Locale.US, "Car %.2fx · Bike %.2fx · Stops %d%%", carDay, bikeDay, stopPct),
                        color = Color(0xFFB8C0CC),
                        fontSize = 10.sp
                    )
                    Text(
                        "Climbed ▲ ${dyn.totalElevationGainM} m · ${dyn.completedTrips} trips",
                        color = Color(0xFF8A929E),
                        fontSize = 10.sp
                    )
                    HubActionRow(Icons.Default.Refresh, WearStrings.t(watchLang, "reset_dynamics")) {
                        WearDrivingDynamics.get(context).reset()
                    }
                }
            }
        }
        }
    
        val hev = handoff
        LaunchedEffect(hev?.sessionId, nav.navigating) {
            val ev = hev ?: return@LaunchedEffect
            if (nav.navigating && (nav.sessionId == ev.sessionId || ev.source.equals("Android", ignoreCase = true))) {
                WearSyncRoom.dismiss()
            } else if (!nav.navigating && ev.source.equals("Android", ignoreCase = true)) {
                WearSyncRoom.dismiss()
                val origin = currentLatLng ?: LatLng(prefs.getFloat("last_gps_lat", 19.8762f).toDouble(), prefs.getFloat("last_gps_lon", 75.3433f).toDouble())
                val dest = LatLng(ev.destLat, ev.destLon)
                val pts = routeOnWatch(http, origin, dest)
                if (pts.size >= 3) watchRoutePts = pts
                val estSec = (origin.distanceTo(dest) / 11.0).coerceAtLeast(60.0)
                val etaClk = java.text.SimpleDateFormat("HH:mm", java.util.Locale.US).format(java.util.Date(System.currentTimeMillis() + (estSec * 1000.0).toLong()))
                val mins = (estSec / 60.0).toInt().coerceAtLeast(1)
                val durLbl = if (mins < 60) "$mins min" else "${mins / 60} hr ${mins % 60} min"
                val distLbl = if (origin.distanceTo(dest) < 1000.0) "${origin.distanceTo(dest).toInt()} m" else String.format(java.util.Locale.US, "%.0f km", origin.distanceTo(dest) / 1000.0)
                WearNavBus.state.value = WearNavState(
                    navigating = true,
                    instruction = "Head toward ${ev.destName}",
                    distance = distLbl,
                    remaining = durLbl,
                    modifier = "straight",
                    sessionId = ev.sessionId,
                    destination = ev.destName,
                    etaClock = etaClk,
                    remainingDist = distLbl,
                    syncedWithPhone = true
                )
                WearOngoingNavService.startOrUpdate(context, etaClk, "Head toward ${ev.destName}")
                screen = WatchScreen.MAP
            }
        }
        if (hev != null && !(nav.navigating && nav.sessionId == hev.sessionId)) {
            Box(
                Modifier
                    .fillMaxSize()
                    .background(Color(0xF5000000))
                    .padding(horizontal = 16.dp, vertical = 22.dp),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        "TRIP ON ${hev.source.uppercase()}",
                        color = Color(0xFF9FA6B0),
                        fontSize = 9.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1
                    )
                    Text(
                        hev.destName,
                        color = Color.White,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Light,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Button(
                        onClick = {
                            WearSyncRoom.dismiss()
                            scope.launch {
                                val origin = currentLatLng ?: LatLng(prefs.getFloat("last_gps_lat", 19.8762f).toDouble(), prefs.getFloat("last_gps_lon", 75.3433f).toDouble())
                                val dest = LatLng(hev.destLat, hev.destLon)
                                val pts = routeOnWatch(http, origin, dest)
                                if (pts.size >= 3) watchRoutePts = pts
                                val estSec = (origin.distanceTo(dest) / 11.0).coerceAtLeast(60.0)
                                val etaClk = java.text.SimpleDateFormat("HH:mm", java.util.Locale.US).format(java.util.Date(System.currentTimeMillis() + (estSec * 1000.0).toLong()))
                                val mins = (estSec / 60.0).toInt().coerceAtLeast(1)
                                val durLbl = if (mins < 60) "$mins min" else "${mins / 60} hr ${mins % 60} min"
                                val distLbl = if (origin.distanceTo(dest) < 1000.0) "${origin.distanceTo(dest).toInt()} m" else String.format(java.util.Locale.US, "%.0f km", origin.distanceTo(dest) / 1000.0)
                                WearNavBus.state.value = WearNavState(
                                    navigating = true,
                                    instruction = "Head toward ${hev.destName}",
                                    distance = distLbl,
                                    remaining = durLbl,
                                    modifier = "straight",
                                    sessionId = hev.sessionId,
                                    destination = hev.destName,
                                    etaClock = etaClk,
                                    remainingDist = distLbl,
                                    syncedWithPhone = true
                                )
                                WearOngoingNavService.startOrUpdate(context, etaClk, "Head toward ${hev.destName}")
                                screen = WatchScreen.MAP
                            }
                        },
                        shape = RoundedCornerShape(18.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = Color.White, contentColor = Color.Black),
                        modifier = Modifier.fillMaxWidth().height(34.dp)
                    ) { Text("Keep active", fontSize = 11.sp, fontWeight = FontWeight.Medium) }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Button(
                            onClick = { WearSyncRoom.dismiss() },
                            shape = RoundedCornerShape(18.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF20242A), contentColor = Color.White),
                            modifier = Modifier.weight(1f).height(32.dp)
                        ) { Text("Standby", fontSize = 10.sp, fontWeight = FontWeight.Light) }
                        Button(
                            onClick = {
                                WearSyncRoom.dismiss()
                                WearNavBus.state.value = WearNavState()
                                WearNavBus.syncedRoute.value = emptyList()
                                WearOngoingNavService.stop(context)
                                WearNavBus.sendEndNavToPhone(context, hev.sessionId)
                                val rCode = prefs.getString("sync_room_code", "") ?: ""
                                if (rCode.isNotBlank()) WearSyncRoom.publishEnd(rCode, hev.sessionId)
                            },
                            shape = RoundedCornerShape(18.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF2B1B1B), contentColor = Color(0xFFFF8A80)),
                            modifier = Modifier.weight(1f).height(32.dp)
                        ) { Text("End all", fontSize = 10.sp, fontWeight = FontWeight.Light) }
                    }
                }
            }
        }
    }
}

@Composable
private fun HubActionRow(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(4.dp),
        color = Color(0xFF1A1D22),
        modifier = Modifier.fillMaxWidth().height(42.dp)
    ) {
        Row(Modifier.padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Icon(icon, null, tint = Color.White, modifier = Modifier.size(18.dp))
            Text(label, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun WatchMapScreen(
    context: Context,
    mode: WatchMapMode,
    currentLatLng: LatLng?,
    currentAltitudeMeters: Int? = null,
    nav: WearNavState,
    routePts: List<LatLng>,
    bannerOverride: String?,
    onMapReady: (MapLibreMap?) -> Unit,
    onCloseToHub: () -> Unit,
    onCycleMode: () -> Unit,
    onLocate: () -> Unit
) {
    var mapRef by remember { mutableStateOf<MapLibreMap?>(null) }
    val lifecycleOwner = LocalLifecycleOwner.current
    val syncedTtKey by WearNavBus.tomTomKey.collectAsState()
    val watchTopoPref = mode != WatchMapMode.OLED && context.getSharedPreferences("monobeam_wear", Context.MODE_PRIVATE).getBoolean("watch_topo", false)
    val styleUri = remember(mode, syncedTtKey, watchTopoPref) { buildWatchStyleUri(context, mode) }
    var phoneConnected by remember { mutableStateOf(true) }
    LaunchedEffect(nav.navigating) {
        while (nav.navigating) {
            runCatching {
                com.google.android.gms.wearable.Wearable.getNodeClient(context).connectedNodes
                    .addOnSuccessListener { nodes -> phoneConnected = nodes.isNotEmpty() }
                    .addOnFailureListener { phoneConnected = false }
            }
            delay(8000L)
        }
    }

    val mapView = remember {
        MapView(context).apply {
            onCreate(null)
        }
    }

    // Properly bind and destroy MapView OpenGL context so Wear OS never runs out of RAM/EGL memory!
    DisposableEffect(lifecycleOwner, mapView) {
        val observer = LifecycleEventObserver { _, event ->
            runCatching {
                when (event) {
                    Lifecycle.Event.ON_START -> mapView.onStart()
                    Lifecycle.Event.ON_RESUME -> mapView.onResume()
                    Lifecycle.Event.ON_PAUSE -> mapView.onPause()
                    Lifecycle.Event.ON_STOP -> mapView.onStop()
                    else -> Unit
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        runCatching {
            mapView.onStart()
            mapView.onResume()
        }
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            onMapReady(null)
            mapRef = null
            runCatching {
                mapView.onPause()
                mapView.onStop()
                mapView.onDestroy()
            }
        }
    }

    LaunchedEffect(mode, mapView, mapRef) {
        val isOled = mode == WatchMapMode.OLED
        runCatching { mapView.setMaximumFps(if (isOled) 5 else 30) }
        runCatching {
            mapRef?.uiSettings?.apply {
                isScrollGesturesEnabled = !isOled
                isZoomGesturesEnabled = !isOled
                isDoubleTapGesturesEnabled = !isOled
                isRotateGesturesEnabled = !isOled
                isTiltGesturesEnabled = false
            }
        }
    }

    LaunchedEffect(styleUri, mapRef) {
        val m = mapRef ?: return@LaunchedEffect
        runCatching {
            m.setStyle(Style.Builder().fromUri(styleUri)) { style ->
                runCatching {
                    if (style.getSource("w-route-src") == null) style.addSource(GeoJsonSource("w-route-src"))
                    if (style.getSource("w-me-src") == null) style.addSource(GeoJsonSource("w-me-src"))
                    val routeColor = if (mode == WatchMapMode.LIGHT) "#111316" else "#FFFFFF"
                    if (style.getLayer("w-route-layer") == null) {
                        style.addLayer(
                            LineLayer("w-route-layer", "w-route-src").withProperties(
                                PropertyFactory.lineColor(routeColor),
                                PropertyFactory.lineWidth(5.5f),
                                PropertyFactory.lineCap(Property.LINE_CAP_ROUND),
                                PropertyFactory.lineJoin(Property.LINE_JOIN_ROUND)
                            )
                        )
                    }
                    style.addImage("w-nav-puck", createWearNavPuckBitmap(mode == WatchMapMode.LIGHT))
                    if (style.getLayer("w-me-layer") == null) {
                        style.addLayer(
                            CircleLayer("w-me-layer", "w-me-src").withProperties(
                                PropertyFactory.circleColor(routeColor),
                                PropertyFactory.circleRadius(6.5f),
                                PropertyFactory.circleStrokeColor(if (mode == WatchMapMode.LIGHT) "#FFFFFF" else "#000000"),
                                PropertyFactory.circleStrokeWidth(2.5f),
                                PropertyFactory.visibility(if (nav.navigating) Property.NONE else Property.VISIBLE)
                            )
                        )
                    }
                    if (style.getLayer("w-me-arrow") == null) {
                        style.addLayer(
                            SymbolLayer("w-me-arrow", "w-me-src").withProperties(
                                PropertyFactory.iconImage("w-nav-puck"),
                                PropertyFactory.iconAllowOverlap(true),
                                PropertyFactory.iconIgnorePlacement(true),
                                PropertyFactory.iconRotationAlignment(Property.ICON_ROTATION_ALIGNMENT_MAP),
                                PropertyFactory.iconRotate(Expression.get("bearing")),
                                PropertyFactory.visibility(if (nav.navigating) Property.VISIBLE else Property.NONE)
                            )
                        )
                    }
                    if (routePts.size >= 2) {
                        style.getSourceAs<GeoJsonSource>("w-route-src")?.setGeoJson(
                            Feature.fromGeometry(LineString.fromLngLats(routePts.map { Point.fromLngLat(it.longitude, it.latitude) }))
                        )
                    }
                    currentLatLng?.let { loc ->
                        val wf = Feature.fromGeometry(Point.fromLngLat(loc.longitude, loc.latitude))
                        wf.addNumberProperty("bearing", computeWearNavBearing(loc, routePts))
                        style.getSourceAs<GeoJsonSource>("w-me-src")?.setGeoJson(wf)
                    }
                }
            }
        }
    }

    LaunchedEffect(currentLatLng, routePts, nav.navigating, mapRef) {
        val m = mapRef ?: return@LaunchedEffect
        runCatching {
            m.style?.let { st ->
                st.getLayer("w-me-layer")?.setProperties(PropertyFactory.visibility(if (nav.navigating) Property.NONE else Property.VISIBLE))
                st.getLayer("w-me-arrow")?.setProperties(PropertyFactory.visibility(if (nav.navigating) Property.VISIBLE else Property.NONE))
                val loc = currentLatLng ?: routePts.firstOrNull()
                if (loc != null) {
                    val wf = Feature.fromGeometry(Point.fromLngLat(loc.longitude, loc.latitude))
                    wf.addNumberProperty("bearing", computeWearNavBearing(loc, routePts))
                    st.getSourceAs<GeoJsonSource>("w-me-src")?.setGeoJson(wf)
                }
            }
        }
    }

    LaunchedEffect(routePts, mapRef) {
        val m = mapRef ?: return@LaunchedEffect
        runCatching {
            m.style?.getSourceAs<GeoJsonSource>("w-route-src")?.setGeoJson(
                if (routePts.size >= 2) Feature.fromGeometry(LineString.fromLngLats(routePts.map { Point.fromLngLat(it.longitude, it.latitude) }))
                else Feature.fromGeometry(LineString.fromLngLats(emptyList()))
            )
            if (routePts.isNotEmpty()) {
                m.animateCamera(CameraUpdateFactory.newLatLngZoom(routePts.first(), 15.0), 300)
            }
        }
    }

    Box(Modifier.fillMaxSize().background(if (mode == WatchMapMode.LIGHT) Color(0xFFF4F4F2) else Color.Black)) {
        AndroidView(
            factory = {
                mapView.apply {
                    setMaximumFps(if (mode == WatchMapMode.OLED) 5 else 30)
                    getMapAsync { m ->
                        mapRef = m
                        runCatching { m.setPrefetchesTiles(false) }
                        onMapReady(m)
                        m.uiSettings.apply {
                            isLogoEnabled = false
                            isAttributionEnabled = false
                            isCompassEnabled = false
                            isTiltGesturesEnabled = false
                            isZoomGesturesEnabled = true
                            isScrollGesturesEnabled = true
                            isDoubleTapGesturesEnabled = true
                            isRotateGesturesEnabled = true
                        }
                        val sp = context.getSharedPreferences("monobeam_wear", Context.MODE_PRIVATE)
                        val target = currentLatLng ?: LatLng(sp.getFloat("last_gps_lat", 19.8762f).toDouble(), sp.getFloat("last_gps_lon", 75.3433f).toDouble())
                        m.cameraPosition = CameraPosition.Builder().target(target).zoom(14.0).build()
                    }
                }
            },
            modifier = Modifier.fillMaxSize()
        )

        // Dynamic Wear OS Curved Top Arc: shown in Dark, Light, and OLED modes with solid black mask in OLED!
        if (nav.navigating) {
            val clockNow = remember(nav.remaining, nav.distance, phoneConnected) {
                DateFormat.format("HH:mm", System.currentTimeMillis()).toString()
            }
            val timePart = nav.etaClock.ifBlank { clockNow }
            val baseArc = if (nav.remaining.isNotBlank()) "${nav.remaining} · $timePart" else timePart
            val arcLabel = if (!phoneConnected) "\u2601\u0338 $baseArc" else baseArc
            WearCurvedTopArc(text = arcLabel, solidBlack = (mode == WatchMapMode.OLED))
        }

        // Toggle between Live Map View, Clean Turn-by-Turn Card View, All Steps, and Trip Controls (Google Maps Wear OS flow)
        var navViewMode by remember { mutableStateOf(0) }
    var watchCompassMode by remember { mutableStateOf(false) }
    var lastWatchRecenterMs by remember { mutableStateOf(0L) }
    DisposableEffect(watchCompassMode, mapRef) {
        if (!watchCompassMode) {
            onDispose {}
        } else {
            val sm = context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
            val sensor = sm?.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)
            val rotMat = FloatArray(9)
            val orient = FloatArray(3)
            var lastApplied = 0L
            val listener = object : SensorEventListener {
                override fun onSensorChanged(ev: SensorEvent?) {
                    val vals = ev?.values ?: return
                    val now = System.currentTimeMillis()
                    if (now - lastApplied < 110L) return
                    SensorManager.getRotationMatrixFromVector(rotMat, vals)
                    SensorManager.getOrientation(rotMat, orient)
                    val az = ((Math.toDegrees(orient[0].toDouble()) + 360.0) % 360.0)
                    lastApplied = now
                    val m = mapRef ?: return
                    val cur = m.cameraPosition
                    val b = CameraPosition.Builder(cur).bearing(az)
                    currentLatLng?.let { b.target(it) }
                    m.moveCamera(CameraUpdateFactory.newCameraPosition(b.build()))
                }
                override fun onAccuracyChanged(s: Sensor?, acc: Int) {}
            }
            if (sm != null && sensor != null) sm.registerListener(listener, sensor, SensorManager.SENSOR_DELAY_UI)
            onDispose { sm?.unregisterListener(listener) }
        }
    } // 0=Map, 1=TurnCard+Controls, 2=AllSteps
        if (nav.navigating && navViewMode == 0) {
            val isOled = mode == WatchMapMode.OLED
            var oledShiftIdx by remember { mutableIntStateOf(0) }
            LaunchedEffect(mode) {
                if (mode == WatchMapMode.OLED) {
                    while (true) {
                        delay(60_000L)
                        oledShiftIdx = (oledShiftIdx + 1) % 8
                    }
                }
            }
            val oledShiftOffsets = listOf(0 to 0, 2 to 0, 2 to 2, 0 to 2, -2 to 2, -2 to 0, -2 to -2, 0 to -2)
            val (odx, ody) = if (isOled) oledShiftOffsets[oledShiftIdx] else (0 to 0)

            if (isOled) {
                // Full-screen static shield in OLED Power Saving mode: zero pan/scroll/zoom; single tap exits OLED!
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .combinedClickable(onClick = onCycleMode, onLongClick = onCycleMode)
                )
                // Tiny very dim bottom-left X to exit OLED mode
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .offset { IntOffset(odx, ody) }
                        .padding(start = 18.dp, bottom = 52.dp)
                        .size(28.dp)
                        .combinedClickable(onClick = onCycleMode, onLongClick = onCycleMode),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        Icons.Default.Close,
                        contentDescription = "Exit OLED mode",
                        tint = Color.White.copy(alpha = 0.28f),
                        modifier = Modifier.size(15.dp)
                    )
                }
            } else {
                Row(
                    Modifier
                        .align(Alignment.Center)
                        .fillMaxWidth()
                        .padding(horizontal = 10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    SmallWatchCircleBtn(
                        icon = Icons.Default.Close,
                        desc = "Trip controls (Hold for OLED)",
                        ringColor = Color(0xFFFFB000),
                        onLongClick = onCycleMode,
                        onClick = { navViewMode = 1 }
                    )
                    SmallWatchCircleBtn(if (watchCompassMode) Icons.Default.Navigation else Icons.Default.MyLocation, "Recenter / Compass") {
                        val nowR = System.currentTimeMillis()
                        val loc = currentLatLng
                        if (watchCompassMode) {
                            watchCompassMode = false
                            mapRef?.let { m -> m.animateCamera(CameraUpdateFactory.newCameraPosition(CameraPosition.Builder(m.cameraPosition).bearing(0.0).build()), 280) }
                        } else if (nowR - lastWatchRecenterMs < 4000L && loc != null) {
                            watchCompassMode = true
                            mapRef?.animateCamera(CameraUpdateFactory.newLatLngZoom(loc, 16.0), 250)
                        } else if (loc != null) {
                            lastWatchRecenterMs = nowR
                            mapRef?.animateCamera(CameraUpdateFactory.newCameraPosition(CameraPosition.Builder().target(loc).zoom(16.0).bearing(0.0).build()), 250)
                        }
                    }
                }
            }

            // Matching dynamic curved bottom arc (mirror of WearCurvedTopArc -> seamless rim-to-rim watch look & max map space!)
            val turnGlyph = when {
                nav.modifier.contains("left", ignoreCase = true) -> "\u21B0"
                nav.modifier.contains("right", ignoreCase = true) -> "\u21B1"
                else -> "\u2191"
            }
            val bottomParts = listOf(nav.distance, nav.instruction.ifBlank { nav.destination }).filter { it.isNotBlank() }
            val bottomArcText = "$turnGlyph " + bottomParts.joinToString(" · ").ifBlank { "Navigating" }
            Box(modifier = Modifier.fillMaxSize().offset { IntOffset(odx, ody) }) {
                WearCurvedBottomArc(text = bottomArcText, solidBlack = isOled)
            }
            // Invisible bottom-rim hit zone: tap = Trip controls (or exit OLED), long-press = toggle OLED
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth(0.76f)
                    .height(44.dp)
                    .combinedClickable(
                        onClick = { if (isOled) onCycleMode() else navViewMode = 1 },
                        onLongClick = onCycleMode
                    )
            )
        } else if (nav.navigating && navViewMode == 1) {
            // Fullscreen Turn-by-Turn Card + Scroll-down Trip Controls (arc auto-hides on scroll so zero overlap!)
            Box(Modifier.fillMaxSize().background(Color.Black)) {
                val subScroll = rememberScrollState()
                BindWearRotaryScroll(subScroll)
                val clockNow = DateFormat.format("HH:mm", System.currentTimeMillis()).toString()
                val baseArc = if (nav.remaining.isNotBlank()) "${nav.remaining} · $clockNow" else clockNow
                val arcLabel = if (!phoneConnected) "\u2601\u0338 $baseArc" else baseArc
                Column(
                    Modifier
                        .fillMaxSize()
                        .verticalScroll(subScroll)
                        .padding(horizontal = 18.dp, vertical = 38.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(
                        when {
                            nav.modifier.contains("left") -> Icons.Default.TurnLeft
                            nav.modifier.contains("right") -> Icons.Default.TurnRight
                            else -> Icons.Default.Straight
                        },
                        null,
                        tint = Color.White,
                        modifier = Modifier.size(34.dp)
                    )
                    if (nav.distance.isNotBlank()) {
                        Text(nav.distance, color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                    }
                    Text(nav.instruction, color = Color(0xFFE0E4EA), fontSize = 13.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    if (nav.lanes.isNotBlank()) {
                        Text(nav.lanes, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                    }
                    if (nav.nextTurn.isNotBlank()) {
                        Text(nav.nextTurn, color = Color(0xFFB8C0CC), fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    if (nav.routeTag.isNotBlank()) {
                        Text(nav.routeTag, color = Color(0xFFFFB000), fontSize = 10.sp, fontWeight = FontWeight.SemiBold)
                    }
                    // Map icon pill button
                    Surface(
                        onClick = { navViewMode = 0 },
                        shape = RoundedCornerShape(4.dp),
                        color = Color(0xFF2B2E36),
                        modifier = Modifier.width(84.dp).height(38.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(Icons.Default.Map, "Show map", tint = Color.White, modifier = Modifier.size(20.dp))
                        }
                    }
                    // "See all steps" outlined pill
                    OutlinedButton(
                        onClick = { navViewMode = 2 },
                        shape = RoundedCornerShape(4.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) { Text("See all steps", color = Color.White, fontSize = 12.sp) }

                    HorizontalDivider(color = Color.White.copy(alpha = 0.14f))
                    val telemetryLine = listOf(nav.remaining, nav.remainingDist, nav.etaClock).filter { it.isNotBlank() }.joinToString("  |  ")
                    if (telemetryLine.isNotBlank()) {
                        Text(telemetryLine, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    HorizontalDivider(color = Color.White.copy(alpha = 0.14f))

                    Spacer(Modifier.height(6.dp))
                    // Destination pill (Sirwel · ETA 17:14)
                    Surface(shape = RoundedCornerShape(4.dp), color = Color(0xFF20252E), modifier = Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(horizontal = 14.dp, vertical = 10.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(nav.destination.ifBlank { "Active trip" }, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            if (nav.etaClock.isNotBlank()) {
                                Text("ETA ${nav.etaClock}", color = Color(0xFFB8C0CC), fontSize = 11.sp)
                            }
                        }
                    }
                    // "✕ Exit" pill (stops BOTH Watch and Phone if synced!)
                    Button(
                        onClick = {
                            val sid = nav.sessionId
                            val synced = nav.syncedWithPhone
                            WearNavBus.state.value = WearNavState()
                            WearNavBus.syncedRoute.value = emptyList()
                            WearOngoingNavService.stop(context)
                            WearNavBus.sendEndNavToPhone(context, sid)
                            val rCode = context.getSharedPreferences("monobeam_wear", Context.MODE_PRIVATE).getString("sync_room_code", "") ?: ""
                            if (rCode.isNotBlank()) {
                                WearSyncRoom.publishEnd(rCode, sid)
                                WearDrivingDynamics.get(context).finishTripTelemetry(180.0)
                                WearSyncRoom.publishDynamics(rCode, WearDrivingDynamics.get(context).exportSyncJson())
                            }
                            navViewMode = 0
                            onCloseToHub()
                        },
                        shape = RoundedCornerShape(4.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFE57373), contentColor = Color.Black),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Default.Close, null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Exit", fontWeight = FontWeight.Bold, fontSize = 13.sp)
                    }
                    Spacer(Modifier.height(16.dp))
                }
                if (subScroll.value <= 20) {
                    WearCurvedTopArc(text = arcLabel)
                }
            }
        } else if (nav.navigating && navViewMode == 2) {
            // "See all steps" full scrollable list
            Box(Modifier.fillMaxSize().background(Color.Black)) {
                val stepsScroll = rememberScrollState()
                BindWearRotaryScroll(stepsScroll)
                Column(
                    Modifier
                        .fillMaxSize()
                        .verticalScroll(stepsScroll)
                        .padding(horizontal = 16.dp, vertical = 32.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(onClick = { navViewMode = 1 }, shape = RoundedCornerShape(18.dp), modifier = Modifier.fillMaxWidth()) {
                        Text("Back", color = Color.White, fontSize = 12.sp)
                    }
                    val listSteps = if (nav.steps.isNotEmpty()) nav.steps else listOf("${nav.distance} · ${nav.instruction}")
                    listSteps.forEach { st ->
                        Surface(shape = RoundedCornerShape(14.dp), color = Color(0xFF1A1D22), modifier = Modifier.fillMaxWidth()) {
                            Text(st, color = Color.White, fontSize = 12.sp, modifier = Modifier.padding(10.dp))
                        }
                    }
                    Spacer(Modifier.height(14.dp))
                }
            }
        }

        // Top compact turn pill (if navigating or searching)
        if (!nav.navigating && bannerOverride != null) {
            Surface(
                color = Color(0xE6000000),
                shape = RoundedCornerShape(16.dp),
                
                modifier = Modifier.align(Alignment.TopCenter).padding(top = 12.dp, start = 24.dp, end = 24.dp)
            ) {
                Row(Modifier.padding(horizontal = 10.dp, vertical = 5.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (nav.navigating) {
                        val icon = when {
                            nav.modifier.contains("left") -> Icons.Default.TurnLeft
                            nav.modifier.contains("right") -> Icons.Default.TurnRight
                            else -> Icons.Default.Straight
                        }
                        Icon(icon, null, tint = Color.White, modifier = Modifier.size(16.dp))
                    }
                    Text(
                        text = if (nav.navigating) "${nav.distance} ${nav.instruction}".trim() else (bannerOverride ?: ""),
                        color = Color.White,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }

        val watchTopoActive = mode != WatchMapMode.OLED && context.getSharedPreferences("monobeam_wear", Context.MODE_PRIVATE).getBoolean("watch_topo", false)
        if (watchTopoActive && !nav.navigating && bannerOverride == null) {
            val altLbl = currentAltitudeMeters?.let { "▲ $it m" } ?: "▲ topo"
            Surface(
                color = Color(0x99000000),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.align(Alignment.TopCenter).padding(top = 10.dp)
            ) {
                Text(altLbl, color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.Medium, modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp))
            }
        }

        // Google Maps Wear OS Left "X" button (browse mode only)
        if (!nav.navigating) Surface(
            onClick = onCloseToHub,
            shape = CircleShape,
            color = Color(0x660C0E12),
            
            modifier = Modifier.align(Alignment.CenterStart).padding(start = 10.dp).size(34.dp)
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(Icons.Default.Close, "Close map", tint = Color.White, modifier = Modifier.size(18.dp))
            }
        }

        // Google Maps Wear OS Right "Locate" crosshair button (browse mode: tap = recenter, long-press = switch Dark/OLED/Light!)
        if (!nav.navigating) Surface(
            shape = CircleShape,
            color = Color(0x660C0E12),
            
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .padding(end = 10.dp)
                .size(34.dp)
                .combinedClickable(
                    onClick = {
                        onLocate()
                        val loc = currentLatLng
                        val nowR = System.currentTimeMillis()
                        if (watchCompassMode) {
                            watchCompassMode = false
                            mapRef?.let { m -> m.animateCamera(CameraUpdateFactory.newCameraPosition(CameraPosition.Builder(m.cameraPosition).bearing(0.0).build()), 280) }
                        } else if (nowR - lastWatchRecenterMs < 4000L && loc != null) {
                            watchCompassMode = true
                            mapRef?.animateCamera(CameraUpdateFactory.newLatLngZoom(loc, 16.0), 280)
                        } else if (loc != null) {
                            lastWatchRecenterMs = nowR
                            mapRef?.animateCamera(CameraUpdateFactory.newCameraPosition(CameraPosition.Builder().target(loc).zoom(15.5).bearing(0.0).build()), 350)
                        }
                    },
                    onLongClick = onCycleMode
                )
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(if (watchCompassMode) Icons.Default.Navigation else Icons.Default.MyLocation, "My location / Compass", tint = Color.White, modifier = Modifier.size(18.dp))
            }
        }


    }
}

@Composable
@OptIn(ExperimentalFoundationApi::class)
private fun SmallWatchCircleBtn(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    desc: String,
    ringColor: Color? = null,
    onLongClick: (() -> Unit)? = null,
    onClick: () -> Unit
) {
    Surface(
        shape = CircleShape,
        color = Color(0x880C0E12),
        border = ringColor?.let { BorderStroke(1.2.dp, it) },
        modifier = Modifier
            .size(28.dp)
            .clip(CircleShape)
            .combinedClickable(
                onClick = onClick,
                onLongClick = onLongClick
            )
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                icon,
                desc,
                tint = if (ringColor != null) Color.White else Color(0xB8FFFFFF),
                modifier = Modifier.size(15.dp)
            )
        }
    }
}

private fun buildWatchStyleUri(context: Context, mode: WatchMapMode): String {
    val packsDir = File(context.filesDir, "monobeam_watch_packs")
    val localTiles = packsDir.listFiles()?.firstOrNull { it.name.endsWith("-tiles.pmtiles") && it.length() > 1024 }
    val topoOn = mode != WatchMapMode.OLED && context.getSharedPreferences("monobeam_wear", Context.MODE_PRIVATE).getBoolean("watch_topo", false)
    val localDem = packsDir.listFiles()?.firstOrNull { it.name.endsWith("-dem.pmtiles") && it.length() > 1024 }
    val vectorSource = if (localTiles != null) {
        "\"url\": \"pmtiles://file://${localTiles.absolutePath}\""
    } else {
        "\"url\": \"https://tiles.openfreemap.org/planet\""
    }
    val bg = when (mode) { WatchMapMode.LIGHT -> "#F4F4F2"; WatchMapMode.DARK -> "#111316"; WatchMapMode.OLED -> "#000000" }
    val water = when (mode) { WatchMapMode.LIGHT -> "#DCDCD8"; WatchMapMode.DARK -> "#090B0D"; WatchMapMode.OLED -> "#000000" }
    val roadMinor = when (mode) { WatchMapMode.LIGHT -> "#CFCFCB"; WatchMapMode.DARK -> "#363C44"; WatchMapMode.OLED -> "#1E1E1E" }
    val roadMajor = when (mode) { WatchMapMode.LIGHT -> "#1C1E22"; WatchMapMode.DARK -> "#E6E8EB"; WatchMapMode.OLED -> "#484848" }
    val textCol = if (mode == WatchMapMode.LIGHT) "#1A1C20" else "#D8DCE2"
    val haloCol = bg
    val ttKey = WearNavBus.tomTomKey.value.ifBlank {
        context.getSharedPreferences("monobeam_wear", Context.MODE_PRIVATE).getString("tomtom_api_key", "").orEmpty().trim()
    }
    val langBase = context.getSharedPreferences("monobeam_wear", Context.MODE_PRIVATE)
        .getString("watch_language", "en").orEmpty().trim().lowercase().substringBefore("-").ifBlank { "en" }
    val langKey = "name:$langBase"
    val trafficSlow = if (mode == WatchMapMode.LIGHT) "#B87A14" else "#C8922E"
    val trafficJam = if (mode == WatchMapMode.LIGHT) "#D98200" else "#FFB000"
    val trafficSourceBlock = if (ttKey.isNotEmpty() && mode != WatchMapMode.OLED) {
        ",\n    \"tomtom_traffic\": { \"type\": \"vector\", \"tiles\": [\"https://api.tomtom.com/traffic/map/4/tile/flow/relative/{z}/{x}/{y}.pbf?key=$ttKey\"], \"minzoom\": 6, \"maxzoom\": 18 }"
    } else ""
    val trafficLayerBlock = if (ttKey.isNotEmpty() && mode != WatchMapMode.OLED) {
        ",\n    { \"id\": \"watch-traffic-amber\", \"type\": \"line\", \"source\": \"tomtom_traffic\", \"source-layer\": \"Traffic flow\", \"filter\": [\"<\", [\"get\", \"traffic_level\"], 0.72], \"layout\": { \"line-cap\": \"round\", \"line-join\": \"round\" }, \"paint\": { \"line-color\": [\"case\", [\"<\", [\"get\", \"traffic_level\"], 0.42], \"$trafficJam\", \"$trafficSlow\"], \"line-width\": [\"interpolate\", [\"linear\"], [\"zoom\"], 9, 2.0, 14, 4.2, 18, 7.0], \"line-opacity\": 0.90 } }"
    } else ""

    val peaksLayerBlock = if (topoOn) {
        """,
    {
      "id": "watch-peaks",
      "type": "symbol",
      "source": "openmaptiles",
      "source-layer": "mountain_peak",
      "minzoom": 8,
      "layout": {
        "text-field": ["case", ["has", "ele"], ["concat", "▲ ", ["coalesce", ["get", "$langKey"], ["get", "name:en"], ["get", "name"], ""], " ", ["to-string", ["round", ["get", "ele"]]], " m"], ["concat", "▲ ", ["coalesce", ["get", "$langKey"], ["get", "name:en"], ["get", "name"], ""]]],
        "text-font": ["Noto Sans Regular"],
        "text-size": 10,
        "text-optional": true
      },
      "paint": { "text-color": "$textCol", "text-halo-color": "$haloCol", "text-halo-width": 1.2 }
    }"""
    } else ""

    val demProp = if (localDem != null) "\"url\": \"pmtiles://file://${localDem.absolutePath}\"" else "\"tiles\": [\"https://s3.amazonaws.com/elevation-tiles-prod/terrarium/{z}/{x}/{y}.png\"]"
    val demSourceBlock = if (topoOn) {
        """,
    "monobeam-dem": {
      "type": "raster-dem",
      $demProp,
      "tileSize": 256,
      "encoding": "terrarium",
      "maxzoom": 13
    }"""
    } else ""

    val sh = if (mode == WatchMapMode.LIGHT) "#7C7C7C" else "#000000"
    val hi = if (mode == WatchMapMode.LIGHT) "#FFFFFF" else "#666666"
    val ac = if (mode == WatchMapMode.LIGHT) "#BDBDBD" else "#2A2A2A"
    val ex = if (mode == WatchMapMode.LIGHT) "0.62" else "0.72"
    val hillshadeLayerBlock = if (topoOn) {
        """
    { "id": "watch-hillshade", "type": "hillshade", "source": "monobeam-dem", "paint": { "hillshade-shadow-color": "$sh", "hillshade-highlight-color": "$hi", "hillshade-accent-color": "$ac", "hillshade-exaggeration": $ex } },"""
    } else ""

    val labelsBlock = if (mode != WatchMapMode.OLED) {
        """,
    {
      "id": "watch-road-labels",
      "type": "symbol",
      "source": "openmaptiles",
      "source-layer": "transportation_name",
      "minzoom": 13,
      "layout": {
        "symbol-placement": "line",
        "text-field": ["coalesce", ["get", "$langKey"], ["get", "name:en"], ["get", "name"]],
        "text-font": ["Noto Sans Regular"],
        "text-size": 10
      },
      "paint": { "text-color": "$textCol", "text-halo-color": "$haloCol", "text-halo-width": 1.2 }
    }$peaksLayerBlock,
    {
      "id": "watch-place-labels",
      "type": "symbol",
      "source": "openmaptiles",
      "source-layer": "place",
      "layout": {
        "text-field": ["coalesce", ["get", "$langKey"], ["get", "name:en"], ["get", "name"]],
        "text-font": ["Noto Sans Regular"],
        "text-size": 11
      },
      "paint": { "text-color": "$textCol", "text-halo-color": "$haloCol", "text-halo-width": 1.4 }
    }"""
    } else ""

    val json = """
{
  "version": 8,
  "name": "MonoBeam-Watch-${mode.name}",
  "sources": {
    "openmaptiles": {
      "type": "vector",
      $vectorSource
    }$trafficSourceBlock$demSourceBlock
  },
  "glyphs": "https://tiles.openfreemap.org/fonts/{fontstack}/{range}.pbf",
  "layers": [
    { "id": "bg", "type": "background", "paint": { "background-color": "$bg" } },$hillshadeLayerBlock
    { "id": "water", "type": "fill", "source": "openmaptiles", "source-layer": "water", "paint": { "fill-color": "$water" } },
    {
      "id": "watch-roads-minor",
      "type": "line",
      "source": "openmaptiles",
      "source-layer": "transportation",
      "filter": ["in", "class", "minor", "tertiary", "secondary"],
      "paint": { "line-color": "$roadMinor", "line-width": 1.6 }
    },
    {
      "id": "watch-roads-major",
      "type": "line",
      "source": "openmaptiles",
      "source-layer": "transportation",
      "filter": ["in", "class", "primary", "trunk", "motorway"],
      "paint": { "line-color": "$roadMajor", "line-width": 2.8 }
    }$labelsBlock$trafficLayerBlock
  ]
}
    """.trimIndent()
    val topoTag = if (topoOn) "topo" else "flat"
    val f = File(context.cacheDir, "monobeam_watch_${mode.name.lowercase()}_${topoTag}_${langBase}.json")
    f.writeText(json)
    return "file://${f.absolutePath}"
}

private suspend fun searchPlaceOnWatch(client: OkHttpClient, query: String, bias: LatLng?, context: Context? = null): Pair<String, LatLng>? = withContext(Dispatchers.IO) {
    val qLower = query.trim().lowercase()
    val overpassFilter = when (qLower) {
        "restaurants", "restaurant" -> """["amenity"~"restaurant|fast_food|dhaba"]"""
        "groceries", "grocery" -> """["shop"~"supermarket|convenience|greengrocer|general"]"""
        "coffee", "cafe" -> """["amenity"~"cafe|coffee_shop"]"""
        "restrooms", "toilets" -> """["amenity"="toilets"]"""
        "parking" -> """["amenity"="parking"]"""
        "parks", "park" -> """["leisure"="park"]"""
        "atm" -> """["amenity"~"atm|bank"]"""
        "transit", "transit stations", "transit station" -> """["public_transport"~"station|stop_position"]"""
        else -> null
    }
    // Strict local-radius category search (1.5 km -> 5 km -> 15 km max). NEVER routes thousands of km away!
    if (overpassFilter != null) {
        val loc = bias ?: return@withContext null
        for (radius in listOf(1500, 5000, 15000)) {
            val oq = "[out:json][timeout:10];(node$overpassFilter(around:$radius,${loc.latitude},${loc.longitude});way$overpassFilter(around:$radius,${loc.latitude},${loc.longitude}););out center 15;"
            val enc = URLEncoder.encode(oq, "UTF-8")
            val best = runCatching {
                val url = "https://overpass-api.de/api/interpreter?data=$enc"
                val body = client.newCall(Request.Builder().url(url).header("User-Agent", "MonoBeam-Wear/11.6").build()).execute().use { it.body?.string().orEmpty() }
                val elems = JSONObject(body).optJSONArray("elements") ?: return@runCatching null
                var closest: Pair<Double, Pair<String, LatLng>>? = null
                for (i in 0 until elems.length()) {
                    val el = elems.getJSONObject(i)
                    val lat = el.optDouble("lat", el.optJSONObject("center")?.optDouble("lat", Double.NaN) ?: Double.NaN)
                    val lon = el.optDouble("lon", el.optJSONObject("center")?.optDouble("lon", Double.NaN) ?: Double.NaN)
                    if (lat.isNaN() || lon.isNaN()) continue
                    val pt = LatLng(lat, lon)
                    val d = loc.distanceTo(pt)
                    if (d > 15_000.0) continue
                    val tags = el.optJSONObject("tags")
                    val name = tags?.optString("name:en")?.ifBlank { null }
                        ?: tags?.optString("name")?.ifBlank { null }
                        ?: query
                    if (closest == null || d < closest.first) {
                        closest = d to (name to pt)
                    }
                }
                closest?.second
            }.getOrNull()
            if (best != null) return@withContext best
        }
        return@withContext null
    }

    // Standard named-place search: fetch top 5 and prefer closest match
    runCatching {
        val enc = URLEncoder.encode(query, "UTF-8")
        val biasPart = if (bias != null) "&lat=${bias.latitude}&lon=${bias.longitude}" else ""
        val url = "https://photon.komoot.io/api/?q=$enc&limit=5$biasPart"
        val body = client.newCall(Request.Builder().url(url).header("User-Agent", "MonoBeam-Wear/11.6").build()).execute().use { it.body?.string().orEmpty() }
        val arr = JSONObject(body).optJSONArray("features") ?: return@runCatching null
        if (arr.length() == 0) return@runCatching null
        val candidates = (0 until arr.length()).mapNotNull { i ->
            val f = arr.getJSONObject(i)
            val props = f.getJSONObject("properties")
            val coords = f.getJSONObject("geometry").getJSONArray("coordinates")
            val pt = LatLng(coords.getDouble(1), coords.getDouble(0))
            val name = props.optString("name").ifBlank { query }
            name to pt
        }
        if (bias != null) candidates.minByOrNull { bias.distanceTo(it.second) } else candidates.firstOrNull()
    }.getOrNull() ?: if (context != null) {
        val qLow = query.trim().lowercase()
        var foundOffline: Pair<String, LatLng>? = null
        if (qLow.length >= 2) {
            val watchPackDir = WatchOfflineDownloader.packsDir(context)
            val placesFiles = watchPackDir.listFiles()?.filter { it.isFile && it.name.endsWith("-places.gz") && it.length() > 64L }.orEmpty()
            var bestTier = 99
            var bestRank = 99
            var bestDist = Double.MAX_VALUE
            for (pf in placesFiles) {
                runCatching {
                    java.io.BufferedReader(java.io.InputStreamReader(java.util.zip.GZIPInputStream(pf.inputStream().buffered(64 * 1024)), Charsets.UTF_8)).useLines { lines ->
                        for (line in lines) {
                            val b1 = line.indexOf('|')
                            if (b1 <= 0) continue
                            val nm = line.substring(0, b1)
                            val nl = nm.lowercase(java.util.Locale.US)
                            val tier = if (nl == qLow) 0 else if (nl.startsWith(qLow)) 1 else if (nl.contains(qLow)) 2 else continue
                            val p = line.split('|')
                            if (p.size < 4) continue
                            val lat = p[2].toDoubleOrNull() ?: continue
                            val lon = p[3].toDoubleOrNull() ?: continue
                            val rank = p.getOrNull(4)?.toIntOrNull() ?: 3
                            val ll = LatLng(lat, lon)
                            val d = if (bias != null) bias.distanceTo(ll) else 0.0
                            if (tier < bestTier || (tier == bestTier && rank < bestRank) || (tier == bestTier && rank == bestRank && d < bestDist)) {
                                bestTier = tier; bestRank = rank; bestDist = d
                                foundOffline = nm to ll
                            }
                        }
                    }
                }
            }
            if (foundOffline != null) return@withContext foundOffline
            val majorCities = listOf(
                "Mumbai" to LatLng(19.0760, 72.8777), "Pune" to LatLng(18.5204, 73.8567),
                "Nagpur" to LatLng(21.1458, 79.0882), "Nashik" to LatLng(19.9975, 73.7898),
                "Chhatrapati Sambhajinagar" to LatLng(19.8762, 75.3433), "Aurangabad" to LatLng(19.8762, 75.3433),
                "Jalgaon" to LatLng(21.0077, 75.5626), "Solapur" to LatLng(17.6599, 75.9064),
                "Kolhapur" to LatLng(16.7050, 74.2433), "Amravati" to LatLng(20.9320, 77.7523),
                "Bengaluru" to LatLng(12.9716, 77.5946), "Hyderabad" to LatLng(17.3850, 78.4867),
                "Chennai" to LatLng(13.0827, 80.2707), "Kolkata" to LatLng(22.5726, 88.3639),
                "New Delhi" to LatLng(28.6139, 77.2090), "Ahmedabad" to LatLng(23.0225, 72.5714),
                "Surat" to LatLng(21.1702, 72.8311), "Jaipur" to LatLng(26.9124, 75.7873),
                "London" to LatLng(51.5074, -0.1278), "New York" to LatLng(40.7128, -74.0060),
                "Tokyo" to LatLng(35.6762, 139.6503), "Paris" to LatLng(48.8566, 2.3522),
                "Dubai" to LatLng(25.2048, 55.2708), "Singapore" to LatLng(1.3521, 103.8198),
                "Sydney" to LatLng(-33.8688, 151.2093), "Berlin" to LatLng(52.5200, 13.4050)
            )
            foundOffline = majorCities.firstOrNull { it.first.lowercase() == qLow }
                ?: majorCities.firstOrNull { it.first.lowercase().startsWith(qLow) }
                ?: majorCities.firstOrNull { it.first.lowercase().contains(qLow) }
            for (asset in listOf("india_districts.csv", "world_countries.csv")) {
                if (foundOffline != null) break
                foundOffline = runCatching {
                    context.assets.open(asset).bufferedReader().useLines { lines ->
                        lines.firstOrNull { it.lowercase().contains(qLow) }?.let { line ->
                            val p = line.split('|')
                            if (asset == "india_districts.csv" && p.size >= 7) {
                                val lat = ((p[3].toDoubleOrNull() ?: 0.0) + (p[5].toDoubleOrNull() ?: 0.0)) * 0.5
                                val lon = ((p[4].toDoubleOrNull() ?: 0.0) + (p[6].toDoubleOrNull() ?: 0.0)) * 0.5
                                p[1].trim() to LatLng(lat, lon)
                            } else if (asset == "world_countries.csv" && p.size >= 9) {
                                val lat = ((p[5].toDoubleOrNull() ?: 0.0) + (p[7].toDoubleOrNull() ?: 0.0)) * 0.5
                                val lon = ((p[6].toDoubleOrNull() ?: 0.0) + (p[8].toDoubleOrNull() ?: 0.0)) * 0.5
                                (p[4].trim().ifBlank { p[3].trim() }) to LatLng(lat, lon)
                            } else null
                        }
                    }
                }.getOrNull()
            }
        }
        foundOffline
    } else null
}


private suspend fun routeOnWatchWithEta(client: OkHttpClient, from: LatLng, to: LatLng, tomTomKey: String, context: Context? = null, mode: String = "drive"): Pair<List<LatLng>, Double> = withContext(Dispatchers.IO) {
    val m = mode.lowercase(java.util.Locale.US)
    val ttMode = when (m) {
        "walk" -> "pedestrian"
        "bike" -> "motorcycle"
        else -> "car"
    }
    val osrmProfile = if (m == "walk") "foot" else "driving"
    val fallbackSpd = if (m == "walk") 1.4 else if (m == "bike") 10.0 else 11.0
    if (tomTomKey.isNotBlank()) {
        val tt = runCatching {
            val langCode = context?.getSharedPreferences("monobeam_wear", Context.MODE_PRIVATE)?.getString("watch_language", "en").orEmpty().ifBlank { "en" }
            val ttLang = WearDrivingDynamics.toTomTomLanguage(langCode)
            val url = "https://api.tomtom.com/routing/1/calculateRoute/${from.latitude},${from.longitude}:${to.latitude},${to.longitude}/json?travelMode=$ttMode&traffic=true&language=$ttLang&key=$tomTomKey"
            val body = executeWatchCallWithRetry(client, Request.Builder().url(url).header("User-Agent", "MonoBeam-Wear/0.0.2").build())
            val r0 = JSONObject(body).getJSONArray("routes").getJSONObject(0)
            val summary = r0.getJSONObject("summary")
            val distM = summary.optDouble("lengthInMeters", from.distanceTo(to))
            val rawDurSec = summary.optDouble("travelTimeInSeconds", 0.0)
            val durSec = if (context != null && rawDurSec > 0.0) {
                WearDrivingDynamics.get(context).calibrateRouteDurationSeconds(distM, rawDurSec, m, 6, hasLiveTraffic = true)
            } else rawDurSec
            val ptsArr = r0.getJSONArray("legs").getJSONObject(0).getJSONArray("points")
            val pts = ArrayList<LatLng>(ptsArr.length())
            for (i in 0 until ptsArr.length()) {
                val p = ptsArr.getJSONObject(i)
                pts.add(LatLng(p.getDouble("latitude"), p.getDouble("longitude")))
            }
            if (pts.size >= 3 && durSec > 0.0) pts to durSec else null
        }.getOrNull()
        if (tt != null) return@withContext tt
    }
    runCatching {
        val url = "https://router.project-osrm.org/route/v1/$osrmProfile/${from.longitude},${from.latitude};${to.longitude},${to.latitude}?overview=full&geometries=geojson"
        val body = executeWatchCallWithRetry(client, Request.Builder().url(url).header("User-Agent", "MonoBeam-Wear/0.0.2").build())
        val r0 = JSONObject(body).getJSONArray("routes").getJSONObject(0)
        val distM = r0.optDouble("distance", from.distanceTo(to))
        val rawDur = r0.optDouble("duration", (distM / fallbackSpd).coerceAtLeast(60.0))
        val durSec = if (context != null) {
            WearDrivingDynamics.get(context).calibrateRouteDurationSeconds(distM, rawDur, m, 8, hasLiveTraffic = false)
        } else if (m == "bike") rawDur * 1.15 else rawDur
        val coords = r0.getJSONObject("geometry").getJSONArray("coordinates")
        val pts = ArrayList<LatLng>(coords.length())
        for (i in 0 until coords.length()) {
            val c = coords.getJSONArray(i)
            pts.add(LatLng(c.getDouble(1), c.getDouble(0)))
        }
        pts to durSec.coerceAtLeast(60.0)
    }.getOrElse {
        val offline = if (context != null) WearOfflineRouter.tryRouteOffline(context, from, to, m) else null
        offline ?: (emptyList<LatLng>() to (from.distanceTo(to) / fallbackSpd).coerceAtLeast(60.0))
    }
}

private suspend fun routeOnWatch(client: OkHttpClient, from: LatLng, to: LatLng): List<LatLng> = withContext(Dispatchers.IO) {
    runCatching {
        val url = "https://router.project-osrm.org/route/v1/driving/${from.longitude},${from.latitude};${to.longitude},${to.latitude}?overview=full&geometries=geojson"
        val body = client.newCall(Request.Builder().url(url).header("User-Agent", "MonoBeam-Wear/1.2").build()).execute().use { it.body?.string().orEmpty() }
        val coords = JSONObject(body).getJSONArray("routes").getJSONObject(0).getJSONObject("geometry").getJSONArray("coordinates")
        (0 until coords.length()).map { i ->
            val c = coords.getJSONArray(i)
            LatLng(c.getDouble(1), c.getDouble(0))
        }
    }.getOrDefault(emptyList())
}


private fun loadWatchRecentPlaces(prefs: android.content.SharedPreferences): List<Pair<String, LatLng>> {
    val raw = prefs.getString("watch_recent_places", null) ?: return emptyList()
    return runCatching {
        val arr = JSONArray(raw)
        (0 until arr.length()).mapNotNull { i ->
            val o = arr.getJSONObject(i)
            val name = o.optString("name", "")
            if (name.isBlank()) null else name to LatLng(o.optDouble("lat", 0.0), o.optDouble("lon", 0.0))
        }
    }.getOrDefault(emptyList())
}

private fun saveWatchRecentPlace(
    prefs: android.content.SharedPreferences,
    name: String,
    lat: Double,
    lon: Double
): List<Pair<String, LatLng>> {
    val existing = loadWatchRecentPlaces(prefs).filterNot { it.first.equals(name, ignoreCase = true) }
    val updated = (listOf(name to LatLng(lat, lon)) + existing).take(8)
    val arr = JSONArray()
    updated.forEach { (n, pt) ->
        arr.put(JSONObject().apply {
            put("name", n)
            put("lat", pt.latitude)
            put("lon", pt.longitude)
        })
    }
    prefs.edit().putString("watch_recent_places", arr.toString()).apply()
    return updated
}

private fun removeWatchRecentPlace(
    prefs: android.content.SharedPreferences,
    name: String
): List<Pair<String, LatLng>> {
    val updated = loadWatchRecentPlaces(prefs).filterNot { it.first == name }
    val arr = JSONArray()
    updated.forEach { (n, pt) ->
        arr.put(JSONObject().apply {
            put("name", n)
            put("lat", pt.latitude)
            put("lon", pt.longitude)
        })
    }
    prefs.edit().putString("watch_recent_places", arr.toString()).apply()
    return updated
}


@Composable
private fun WearCurvedTopArc(text: String, solidBlack: Boolean = false) {
    val ctx = LocalContext.current
    val metroTypeface = remember(ctx) {
        runCatching { androidx.core.content.res.ResourcesCompat.getFont(ctx, R.font.selawik_light) }.getOrNull()
    }
    androidx.compose.foundation.Canvas(modifier = Modifier.fillMaxSize()) {
        val pad = size.minDimension * 0.085f
        val radius = (size.minDimension - pad * 2f) * 0.5f
        val rect = android.graphics.RectF(pad, pad, size.width - pad, size.height - pad)
        val textPaint = android.graphics.Paint().apply {
            isAntiAlias = true
            color = android.graphics.Color.WHITE
            textSize = size.minDimension * 0.066f
            textAlign = android.graphics.Paint.Align.CENTER
            typeface = metroTypeface ?: android.graphics.Typeface.DEFAULT
            isFakeBoldText = metroTypeface == null
        }
        // Tight dynamic pill sweep fitted exactly to the measured text width (+ tiny breathing padding)
        val textPx = textPaint.measureText(text)
        val rawDeg = ((textPx / radius.coerceAtLeast(1f)) * (180f / Math.PI.toFloat())) + 10f
        val sweepDeg = rawDeg.coerceIn(36f, 128f)
        val startDeg = 270f - (sweepDeg * 0.5f)
        val path = android.graphics.Path().apply {
            addArc(rect, startDeg, sweepDeg)
        }
        val bgPaint = android.graphics.Paint().apply {
            isAntiAlias = true
            color = if (solidBlack) android.graphics.Color.BLACK else android.graphics.Color.argb(230, 10, 12, 16)
            style = android.graphics.Paint.Style.STROKE
            strokeWidth = size.minDimension * 0.095f
            strokeCap = android.graphics.Paint.Cap.ROUND
        }
        drawContext.canvas.nativeCanvas.drawPath(path, bgPaint)
        drawContext.canvas.nativeCanvas.drawTextOnPath(text, path, 0f, textPaint.textSize * 0.34f, textPaint)
    }
}


private fun executeWatchCallWithRetry(client: OkHttpClient, req: Request, maxAttempts: Int = 2): String {
    for (attempt in 1..maxAttempts) {
        try {
            return client.newCall(req).execute().use { it.body?.string().orEmpty() }
        } catch (e: java.io.IOException) {
            if (attempt == maxAttempts) throw e
            try { Thread.sleep(350L) } catch (_: InterruptedException) {}
        }
    }
    return ""
}


@Composable
private fun WearAmbientOledRouteScreen(
    nav: WearNavState,
    routePts: List<LatLng>,
    currentLatLng: LatLng?,
    ambientTick: Int,
    ambientMapSnap: android.graphics.Bitmap? = null
) {
    // 8-point +/-2px AMOLED burn-in pixel shift updated on each 60-second ambient tick
    val shiftOffsets = listOf(0 to 0, 2 to 0, 2 to 2, 0 to 2, -2 to 2, -2 to 0, -2 to -2, 0 to -2)
    val (dx, dy) = shiftOffsets[ambientTick % shiftOffsets.size]

    val clockNow = DateFormat.format("HH:mm", System.currentTimeMillis()).toString()
    val timePart = nav.etaClock.ifBlank { clockNow }
    val arcText = if (nav.remaining.isNotBlank()) "${nav.remaining} · $timePart" else timePart
    val turnGlyph = when {
        nav.modifier.contains("left", ignoreCase = true) -> "\u21B0"
        nav.modifier.contains("right", ignoreCase = true) -> "\u21B1"
        else -> "\u2191"
    }
    val bottomParts = listOf(nav.distance, nav.instruction.ifBlank { nav.destination }).filter { it.isNotBlank() }
    val bottomArcText = "$turnGlyph " + bottomParts.joinToString(" · ").ifBlank { "Navigating" }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
    ) {
        // Optional 1-frame static monochrome surrounding street snapshot captured once on onEnterAmbient (0 continuous GPU!)
        if (ambientMapSnap != null) {
            val monoMatrix = remember { ColorMatrix().apply { setToSaturation(0f) } }
            Image(
                bitmap = ambientMapSnap.asImageBitmap(),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                colorFilter = ColorFilter.colorMatrix(monoMatrix),
                alpha = 0.24f,
                modifier = Modifier
                    .fillMaxSize()
                    .offset { IntOffset(dx, dy) }
            )
        }

        // 1 Hz Zero-OpenGL / Zero-GPU-tile-decoding 2D Compose Canvas matching Wear OS OLED Power-Saving Mode!
        // Expanded middle route viewport cleanly clipped between top and bottom curved bezel arcs!
        androidx.compose.foundation.Canvas(
            modifier = Modifier
                .fillMaxSize()
                .offset { IntOffset(dx, dy) }
        ) {
            val w = size.width
            val h = size.height
            val topClip = h * 0.20f
            val bottomClip = h * 0.80f
            val cx = w * 0.5f
            val cy = h * 0.66f
            val minDim = minOf(w, h)

            clipRect(left = 0f, top = topClip, right = w, bottom = bottomClip) {
                if (routePts.size >= 2) {
                    val anchor = currentLatLng ?: routePts.first()
                    var nearestIdx = 0
                    var bestD2 = Double.MAX_VALUE
                    for (i in routePts.indices) {
                        val dLat = routePts[i].latitude - anchor.latitude
                        val dLon = routePts[i].longitude - anchor.longitude
                        val d2 = dLat * dLat + dLon * dLon
                        if (d2 < bestD2) {
                            bestD2 = d2
                            nearestIdx = i
                        }
                    }
                    val origin = currentLatLng ?: routePts[nearestIdx]
                    val mPerDegLat = 111320.0
                    val mPerDegLon = 111320.0 * kotlin.math.cos(Math.toRadians(origin.latitude)).coerceAtLeast(0.1)

                    var lookIdx = (nearestIdx + 1).coerceAtMost(routePts.lastIndex)
                    for (i in (nearestIdx + 1)..routePts.lastIndex) {
                        val east = (routePts[i].longitude - origin.longitude) * mPerDegLon
                        val north = (routePts[i].latitude - origin.latitude) * mPerDegLat
                        lookIdx = i
                        if (kotlin.math.hypot(east, north) >= 75.0) break
                    }
                    val lookEast = (routePts[lookIdx].longitude - origin.longitude) * mPerDegLon
                    val lookNorth = (routePts[lookIdx].latitude - origin.latitude) * mPerDegLat
                    val headingRad = if (kotlin.math.hypot(lookEast, lookNorth) > 1.0) {
                        kotlin.math.atan2(lookEast, lookNorth)
                    } else {
                        0.0
                    }
                    val cosH = kotlin.math.cos(headingRad)
                    val sinH = kotlin.math.sin(headingRad)
                    val pxPerMeter = (minDim * 0.45f) / 300f

                    fun project(pt: LatLng): Offset {
                        val east = (pt.longitude - origin.longitude) * mPerDegLon
                        val north = (pt.latitude - origin.latitude) * mPerDegLat
                        val rx = (east * cosH - north * sinH).toFloat()
                        val ry = (east * sinH + north * cosH).toFloat()
                        return Offset(cx + rx * pxPerMeter, cy - ry * pxPerMeter)
                    }

                    // Bold pure #FFFFFF white upcoming route line (matches Wear OS OLED Mode!)
                    val endHead = (nearestIdx + 120).coerceAtMost(routePts.lastIndex)
                    if (endHead > nearestIdx) {
                        val aheadPath = Path()
                        val p0 = project(routePts[nearestIdx])
                        aheadPath.moveTo(p0.x, p0.y)
                        for (i in (nearestIdx + 1)..endHead) {
                            val p = project(routePts[i])
                            aheadPath.lineTo(p.x, p.y)
                        }
                        drawPath(
                            path = aheadPath,
                            color = Color.White,
                            style = Stroke(width = 4.2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                        )
                    }
                } else {
                    drawLine(
                        color = Color.White,
                        start = Offset(cx, cy),
                        end = Offset(cx, topClip + 14.dp.toPx()),
                        strokeWidth = 4.0.dp.toPx(),
                        cap = StrokeCap.Round
                    )
                }

                // Crisp directional navigation arrow inside dark circular puck with white ring (matches Android & W10M!)
                val puckR = 11.5.dp.toPx()
                drawCircle(color = Color(0xFF141414), radius = puckR, center = Offset(cx, cy))
                drawCircle(color = Color.White, radius = puckR, center = Offset(cx, cy), style = Stroke(width = 1.6.dp.toPx()))
                val arrowR = 6.8.dp.toPx()
                val chevron = Path().apply {
                    moveTo(cx, cy - arrowR * 1.15f)
                    lineTo(cx + arrowR * 0.85f, cy + arrowR * 0.85f)
                    lineTo(cx, cy + arrowR * 0.42f)
                    lineTo(cx - arrowR * 0.85f, cy + arrowR * 0.85f)
                    close()
                }
                drawPath(path = chevron, color = Color.White)
            }
        }

        // Top & bottom matching dynamic curved bezel arcs with solid #000000 masks (zero color, zero overlap!)
        Box(modifier = Modifier.fillMaxSize().offset { IntOffset(dx, dy) }) {
            WearCurvedTopArc(text = arcText, solidBlack = true)
            WearCurvedBottomArc(text = bottomArcText, solidBlack = true)
        }
    }
}

@Composable
private fun WearCurvedBottomArc(text: String, solidBlack: Boolean = false) {
    val ctx = LocalContext.current
    val metroTypeface = remember(ctx) {
        runCatching { androidx.core.content.res.ResourcesCompat.getFont(ctx, R.font.selawik_light) }.getOrNull()
    }
    androidx.compose.foundation.Canvas(modifier = Modifier.fillMaxSize()) {
        val pad = size.minDimension * 0.085f
        val radius = (size.minDimension - pad * 2f) * 0.5f
        val rect = android.graphics.RectF(pad, pad, size.width - pad, size.height - pad)
        val textPaint = android.graphics.Paint().apply {
            isAntiAlias = true
            color = android.graphics.Color.WHITE
            textSize = size.minDimension * 0.066f
            textAlign = android.graphics.Paint.Align.CENTER
            typeface = metroTypeface ?: android.graphics.Typeface.DEFAULT
            isFakeBoldText = metroTypeface == null
        }
        // Dynamically fit and ellipsize so bottom arc expands/shrinks tightly like top arc and never hits left/right edge buttons
        val maxArcPx = radius * (132f * Math.PI.toFloat() / 180f)
        var label = text
        if (textPaint.measureText(label) > maxArcPx && label.length > 6) {
            while (label.length > 6 && textPaint.measureText("$label\u2026") > maxArcPx) {
                label = label.dropLast(1)
            }
            label = "${label.trimEnd()}\u2026"
        }
        val textPx = textPaint.measureText(label)
        val rawDeg = ((textPx / radius.coerceAtLeast(1f)) * (180f / Math.PI.toFloat())) + 12f
        val sweepDeg = rawDeg.coerceIn(36f, 138f)
        // Counter-clockwise arc from bottom-left to bottom-right renders upright left-to-right text along the bottom bezel
        val startDeg = 90f + (sweepDeg * 0.5f)
        val path = android.graphics.Path().apply {
            addArc(rect, startDeg, -sweepDeg)
        }
        val bgPaint = android.graphics.Paint().apply {
            isAntiAlias = true
            color = if (solidBlack) android.graphics.Color.BLACK else android.graphics.Color.argb(230, 10, 12, 16)
            style = android.graphics.Paint.Style.STROKE
            strokeWidth = size.minDimension * 0.095f
            strokeCap = android.graphics.Paint.Cap.ROUND
        }
        drawContext.canvas.nativeCanvas.drawPath(path, bgPaint)
        drawContext.canvas.nativeCanvas.drawTextOnPath(label, path, 0f, textPaint.textSize * 0.34f, textPaint)
    }
}


private fun computeWearNavBearing(loc: LatLng, routePts: List<LatLng>): Float {
    if (routePts.size >= 2) {
        var nearestIdx = 0
        var bestD2 = Double.MAX_VALUE
        for (i in routePts.indices) {
            val dLat = routePts[i].latitude - loc.latitude
            val dLon = routePts[i].longitude - loc.longitude
            val d2 = dLat * dLat + dLon * dLon
            if (d2 < bestD2) { bestD2 = d2; nearestIdx = i }
        }
        val nextIdx = (nearestIdx + 1).coerceAtMost(routePts.lastIndex)
        val a = routePts[nearestIdx]
        val b = routePts[nextIdx]
        val dLon = Math.toRadians(b.longitude - a.longitude)
        val lat1 = Math.toRadians(a.latitude)
        val lat2 = Math.toRadians(b.latitude)
        val y = kotlin.math.sin(dLon) * kotlin.math.cos(lat2)
        val x = kotlin.math.cos(lat1) * kotlin.math.sin(lat2) - kotlin.math.sin(lat1) * kotlin.math.cos(lat2) * kotlin.math.cos(dLon)
        return ((Math.toDegrees(kotlin.math.atan2(y, x)) + 360.0) % 360.0).toFloat()
    }
    return 0f
}

private fun createWearNavPuckBitmap(isLight: Boolean): android.graphics.Bitmap {
    val size = 56
    val bmp = android.graphics.Bitmap.createBitmap(size, size, android.graphics.Bitmap.Config.ARGB_8888)
    val c = android.graphics.Canvas(bmp)
    val cx = size * 0.5f
    val cy = size * 0.5f
    val bgPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
        color = if (isLight) android.graphics.Color.parseColor("#111316") else android.graphics.Color.parseColor("#141414")
        style = android.graphics.Paint.Style.FILL
    }
    val ringPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
        color = android.graphics.Color.WHITE
        style = android.graphics.Paint.Style.STROKE
        strokeWidth = 3.5f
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
