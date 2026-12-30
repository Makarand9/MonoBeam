package com.monobeam.app.nav

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.app.KeyguardManager
import android.os.Build
import android.os.PowerManager
import com.monobeam.app.audio.MonoBeamAudio
import com.monobeam.app.audio.MonoChime
import com.monobeam.app.data.LatLon
import com.monobeam.app.data.MonoBeamStrings
import com.monobeam.app.data.NavUiState
import com.monobeam.app.data.SearchResult
import com.monobeam.app.data.TravelMode
import com.monobeam.app.offline.WorldOfflineEngine
import com.monobeam.app.routing.MonoBeamRouter
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.Locale
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

class NavigationController(
    private val context: Context,
    private val router: MonoBeamRouter,
    private val audio: MonoBeamAudio
) : LocationListener {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val locationManager = context.getSystemService(Context.LOCATION_SERVICE) as LocationManager

    private val _state = MutableStateFlow(NavUiState())
    val state: StateFlow<NavUiState> = _state.asStateFlow()

    private var lastAnnouncedStep = -1
    private var navStartedAtMs = 0L
    private var actualNavDistMeters = 0.0
    private var lastNavTrackLoc: LatLon? = null
    private var navStartDistKm = 0.0
    private var lastSnapToRoadMs = 0L
    private var lastSnapLoc: LatLon? = null
    private var announced500m = false
    private var announced100m = false
    private var lastRerouteMs = 0L
    private var offRouteStreak = 0
    private var lastZoomUpdateMs = 0L
    private var lastZoomSpeedKmh = -1
    private var lastGpsFixMs = 0L
    private var tunnelCoastJob: kotlinx.coroutines.Job? = null
    private var reroutingInFlight = false
    @Volatile private var activeSessionId: String = "" 

    @SuppressLint("MissingPermission")
    fun startLocationUpdates(powerSaving: Boolean = false) {
        _state.update { it.copy(oledPowerSavingActive = powerSaving) }
        runCatching { locationManager.removeUpdates(this) }
        val minTimeMs = if (powerSaving) 3000L else 1000L
        val minDistM = if (powerSaving) 10f else 2f

        runCatching {
            if (locationManager.isProviderEnabled(LocationManager.GPS_PROVIDER)) {
                locationManager.requestLocationUpdates(LocationManager.GPS_PROVIDER, minTimeMs, minDistM, this)
            }
            if (locationManager.isProviderEnabled(LocationManager.NETWORK_PROVIDER)) {
                locationManager.requestLocationUpdates(LocationManager.NETWORK_PROVIDER, minTimeMs * 2, minDistM * 2, this)
            }
            val last = locationManager.getLastKnownLocation(LocationManager.GPS_PROVIDER)
                ?: locationManager.getLastKnownLocation(LocationManager.NETWORK_PROVIDER)
            if (last != null) onLocationChanged(last)
        }
    }

    fun selectOriginAndDestination(originPlace: SearchResult?, dest: SearchResult) {
        _state.update { it.copy(selectedPlace = dest, route = null, calculatingRoute = true, statusMessage = "Working out the best way there") }
        scope.launch {
            val origin = if (originPlace != null) LatLon(originPlace.lat, originPlace.lon) else (_state.value.currentLocation ?: LatLon(19.8762, 75.3433))
            val destLatLon = LatLon(dest.lat, dest.lon)
            val (primaryRoute, primaryWarning) = router.calculateRoute(origin, destLatLon, _state.value.travelMode)
            val route = if (primaryRoute != null) {
                WorldOfflineEngine.saveRouteToCache(context, origin, destLatLon, _state.value.travelMode, primaryRoute)
                primaryRoute
            } else {
                WorldOfflineEngine.tryRouteOffline(context, origin, destLatLon, _state.value.travelMode)
            }
            _state.update {
                it.copy(
                    route = route,
                    calculatingRoute = false,
                    statusMessage = when {
                        route != null && !primaryWarning.isNullOrBlank() -> primaryWarning
                        route != null -> "Route ready"
                        else -> "Couldn't find a route right now"
                    }
                )
            }
        }
    }

    fun selectDestination(place: SearchResult) {
        _state.update {
            it.copy(
                selectedPlace = place,
                route = null,
                navigating = false,
                arrived = false,
                outOfOfflineAreaWarning = null,
                statusMessage = "Working out the best way there"
            )
        }
        requestRoute()
    }

    fun setTravelMode(mode: TravelMode) {
        _state.update { it.copy(travelMode = mode) }
        if (_state.value.selectedPlace != null) requestRoute()
    }

    fun clearDestination() {
        stopNavigation()
        _state.update {
            it.copy(
                selectedPlace = null,
                route = null,
                routeOptions = emptyList(),
                selectedRouteIndex = 0,
                waypoints = emptyList(),
                nextTurnPreview = "",
                activeLanes = "",
                outOfOfflineAreaWarning = null,
                statusMessage = "Ready when you are"
            )
        }
    }

    fun selectRouteOption(index: Int) {
        val opts = _state.value.routeOptions
        if (index !in opts.indices) return
        val picked = opts[index]
        _state.update {
            it.copy(
                selectedRouteIndex = index,
                route = picked,
                remainingDistanceMeters = picked.totalDistanceMeters,
                remainingSeconds = picked.totalDurationSeconds,
                currentStepIndex = 0
            )
        }
    }

    fun addWaypoint(place: SearchResult) {
        val cur = _state.value.waypoints
        if (cur.size >= 3) return
        _state.update { it.copy(waypoints = cur + place) }
        requestRoute()
    }

    fun clearWaypoints() {
        if (_state.value.waypoints.isEmpty()) return
        _state.update { it.copy(waypoints = emptyList()) }
        requestRoute()
    }

    fun requestRoute() {
        val dest = _state.value.selectedPlace ?: return
        val origin = _state.value.currentLocation ?: LatLon(19.8762, 75.3433)
        val wps = _state.value.waypoints.map { LatLon(it.lat, it.lon) }
        scope.launch {
            _state.update { it.copy(calculatingRoute = true, statusMessage = "Working out the best way there") }
            val destLatLon = LatLon(dest.lat, dest.lon)
            val (options, primaryWarning) = router.calculateRouteOptions(origin, destLatLon, _state.value.travelMode, wps)
            val finalOptions = if (options.isNotEmpty()) {
                options
            } else {
                val fallback = WorldOfflineEngine.tryRouteOffline(context, origin, destLatLon, _state.value.travelMode)
                if (fallback != null) listOf(fallback) else emptyList()
            }
            val route = finalOptions.firstOrNull()
            val warning = if (route != null) null else primaryWarning
            _state.update {
                it.copy(
                    calculatingRoute = false,
                    routeOptions = finalOptions,
                    selectedRouteIndex = 0,
                    route = route,
                    outOfOfflineAreaWarning = warning,
                    remainingDistanceMeters = route?.totalDistanceMeters ?: 0.0,
                    remainingSeconds = route?.totalDurationSeconds ?: 0.0,
                    currentStepIndex = 0,
                    statusMessage = if (route != null) "All set" else (warning ?: "Couldn't find a route")
                )
            }
        }
    }

    private fun isPhoneScreenLocked(): Boolean {
        val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
        val km = context.getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager
        val screenOff = pm != null && !pm.isInteractive
        val locked = km != null && km.isKeyguardLocked
        return screenOff || locked
    }

    private fun speakCue(text: String, chime: MonoChime) {
        val prefs = context.getSharedPreferences("monobeam_prefs", Context.MODE_PRIVATE)
        val watchOnlyWhenLocked = prefs.getBoolean("watch_voice_when_locked", true)
        if (watchOnlyWhenLocked && isPhoneScreenLocked()) {
            val chimeKind = when (chime) {
                MonoChime.ROUTE_READY -> "ROUTE_READY"
                MonoChime.REROUTE -> "REROUTE"
                MonoChime.ARRIVE -> "ARRIVE"
                else -> "TURN"
            }
            WearSyncManager.sendVoiceCue(context, text, chimeKind)
        } else {
            audio.speak(text, chime)
        }
    }

    private fun currentWearMapMode(): String {
        if (_state.value.oledPowerSavingActive) return "OLED"
        val theme = context.getSharedPreferences("monobeam_prefs", Context.MODE_PRIVATE)
            .getString("map_theme", "DARK_MONO")
        return if (theme == "LIGHT_MONO") "LIGHT" else "DARK"
    }

    private fun currentTomTomKey(): String =
        context.getSharedPreferences("monobeam_prefs", Context.MODE_PRIVATE)
            .getString("tomtom_api_key", "").orEmpty().trim()

    private fun formatEtaClock(remainingSec: Double): String {
        val safeSec = remainingSec.coerceAtLeast(60.0)
        val ms = System.currentTimeMillis() + (safeSec * 1000.0).toLong()
        val clk = java.text.SimpleDateFormat("HH:mm", Locale.US).format(java.util.Date(ms))
        val days = (safeSec / 86400.0).toInt()
        return if (days >= 1) "$clk (+${days}d)" else clk
    }

    fun startSyncedFromWatch(
        place: SearchResult,
        mode: TravelMode,
        sessionId: String,
        syncedPoints: List<LatLon>
    ) {
        scope.launch {
            activeSessionId = sessionId.ifBlank { java.util.UUID.randomUUID().toString() }
            _state.update { it.copy(selectedPlace = place, travelMode = mode, calculatingRoute = true) }
            val origin = _state.value.currentLocation ?: syncedPoints.firstOrNull() ?: LatLon(19.8762, 75.3433)
            val dest = LatLon(place.lat, place.lon)
            val (calcRoute, _) = router.calculateRoute(origin, dest, mode)
            val finalRoute = when {
                calcRoute != null && calcRoute.points.size >= 3 -> calcRoute
                syncedPoints.size >= 3 -> com.monobeam.app.data.NavRoute(
                    points = syncedPoints,
                    steps = listOf(com.monobeam.app.data.RouteStep("Follow route to ${place.name}", place.name, "turn", "straight", haversineMeters(origin, dest), haversineMeters(origin, dest) / 11.0, dest)),
                    totalDistanceMeters = haversineMeters(origin, dest),
                    totalDurationSeconds = (haversineMeters(origin, dest) / 11.0).coerceAtLeast(60.0),
                    sourceLabel = "Synced from Watch"
                )
                else -> calcRoute
            }
            if (finalRoute != null) {
                _state.update { it.copy(calculatingRoute = false, route = finalRoute) }
                startNavigation(existingSessionId = activeSessionId, pushToWatch = (calcRoute != null && calcRoute.points.size >= 3))
            } else {
                _state.update { it.copy(calculatingRoute = false) }
            }
        }
    }

    fun startNavigation(existingSessionId: String? = null, pushToWatch: Boolean = true) {
        val route = _state.value.route ?: return
        activeSessionId = existingSessionId?.takeIf { it.isNotBlank() } ?: java.util.UUID.randomUUID().toString()
        lastAnnouncedStep = -1
        navStartedAtMs = System.currentTimeMillis()
        actualNavDistMeters = 0.0
        lastNavTrackLoc = _state.value.currentLocation
        navStartDistKm = route.totalDistanceMeters / 1000.0
        offRouteStreak = 0
        reroutingInFlight = false
        announced500m = false
        announced100m = false
        _state.update {
            it.copy(
                navigating = true,
                arrived = false,
                currentStepIndex = 0,
                distanceToNextTurnMeters = route.steps.firstOrNull()?.distanceMeters ?: route.totalDistanceMeters,
                remainingDistanceMeters = route.totalDistanceMeters,
                remainingSeconds = route.totalDurationSeconds,
                statusMessage = "All set"
            )
        }
        val appCtx = context.applicationContext as? com.monobeam.app.MonoBeamApp
        appCtx?.drivingDynamics?.startTripTelemetry(
            predictedSeconds = route.totalDurationSeconds,
            initialAltMeters = _state.value.altitudeMeters?.toDouble()
        )
        val firstLine = route.steps.firstOrNull()?.instruction ?: "Head out on your route"
        val lCode = (context.applicationContext as? com.monobeam.app.MonoBeamApp)?.store?.appLanguage?.value ?: "en"
        speakCue("${MonoBeamStrings.t(lCode, "all_set")} $firstLine", MonoChime.ROUTE_READY)

        val roomCode = (context.applicationContext as com.monobeam.app.MonoBeamApp).store.syncRoomCode.value
        val destPlace = _state.value.selectedPlace
        if (pushToWatch && destPlace != null) {
            SyncRoomManager.publishStart(context, roomCode, activeSessionId, destPlace.name, destPlace.lat, destPlace.lon, _state.value.travelMode.name)
        }
        if (pushToWatch) {
            WearSyncManager.sendNavState(
                context = context,
                navigating = true,
                instruction = firstLine,
                distanceText = formatDistance(route.steps.firstOrNull()?.distanceMeters ?: route.totalDistanceMeters),
                remainingText = formatDuration(route.totalDurationSeconds),
                modifier = route.steps.firstOrNull()?.modifier ?: "straight",
                mapMode = currentWearMapMode(),
                routePoints = route.points,
                sessionId = activeSessionId,
                destinationName = _state.value.selectedPlace?.name ?: "Destination",
                etaClock = formatEtaClock(route.totalDurationSeconds),
                remainingDistText = formatDistance(route.totalDistanceMeters),
                stepsSummary = route.steps.map { "${formatDistance(it.distanceMeters)} · ${it.instruction}" },
                tomTomKey = currentTomTomKey()
            )
        }
        lastGpsFixMs = System.currentTimeMillis()
        startTunnelCoastLoop()
        runCatching {
            val svc = Intent(context, MonoBeamNavService::class.java)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) context.startForegroundService(svc)
            else context.startService(svc)
        }
    }

    fun startFromSyncHandoff(ev: SyncHandoffEvent) {
        val mode = runCatching { TravelMode.valueOf(ev.mode) }.getOrDefault(TravelMode.DRIVE)
        setTravelMode(mode)
        val place = SearchResult(ev.destName, "Synced from ${ev.source}", ev.destLat, ev.destLon)
        _state.update { it.copy(selectedPlace = place, route = null, statusMessage = "Joining ${ev.source} trip...") }
        scope.launch {
            val origin = _state.value.currentLocation ?: LatLon(19.8762, 75.3433)
            val (route, _) = router.calculateRoute(origin, LatLon(ev.destLat, ev.destLon), mode)
            if (route != null) {
                _state.update { it.copy(route = route, statusMessage = "All set") }
                startNavigation(existingSessionId = ev.sessionId, pushToWatch = false)
            }
        }
    }

    fun stopFromRemote(sessionId: String) {
        if (_state.value.navigating && (sessionId.isBlank() || activeSessionId.isBlank() || activeSessionId == sessionId)) {
            stopNavigation(notifyWatch = false)
        }
    }

    fun stopNavigation(notifyWatch: Boolean = true) {
        val endedSession = activeSessionId
        val st = _state.value
        val dest = st.selectedPlace
        if (st.navigating && dest != null && navStartedAtMs > 0L) {
            val endMs = System.currentTimeMillis()
            val elapsedMs = endMs - navStartedAtMs
            val durMin = (elapsedMs / 60000L).toInt().coerceAtLeast(1)
            if (actualNavDistMeters >= 150.0 || elapsedMs >= 120_000L) {
                val movedKm = (actualNavDistMeters / 1000.0).coerceAtLeast(0.1)
                val app = context.applicationContext as? com.monobeam.app.MonoBeamApp
                app?.drivingDynamics?.finishTripTelemetry(elapsedMs / 1000.0)
                if (app != null) {
                    SyncRoomManager.publishDynamics(context, app.store.syncRoomCode.value, app.drivingDynamics.exportSyncJson())
                }
                app?.timeline?.recordTrip(
                    placeName = dest.name,
                    subtitle = dest.subtitle,
                    lat = dest.lat,
                    lon = dest.lon,
                    distanceKm = movedKm,
                    durationMin = durMin,
                    mode = st.travelMode,
                    startMs = navStartedAtMs,
                    endMs = endMs,
                    oledMinutes = durMin / 2
                )
            }
            navStartedAtMs = 0L
            actualNavDistMeters = 0.0
            lastNavTrackLoc = null
        }
        activeSessionId = ""
        offRouteStreak = 0
        reroutingInFlight = false
        _state.update { it.copy(navigating = false, arrived = false) }
        if (notifyWatch && endedSession.isNotBlank()) {
            WearSyncManager.sendEndNav(context, endedSession)
            val roomCode = (context.applicationContext as com.monobeam.app.MonoBeamApp).store.syncRoomCode.value
            SyncRoomManager.publishEnd(context, roomCode, endedSession)
        }
        tunnelCoastJob?.cancel()
        tunnelCoastJob = null
        context.stopService(Intent(context, MonoBeamNavService::class.java))
    }

    override fun onLocationChanged(location: Location) {
        lastGpsFixMs = System.currentTimeMillis()
        val rawFix = LatLon(location.latitude, location.longitude)
        val activePts = if (_state.value.navigating) _state.value.route?.points.orEmpty() else emptyList()
        val raw = if (activePts.size >= 2) snapToRoutePolyline(rawFix, activePts, 35.0) else rawFix
        if (_state.value.navigating) {
            val prevTrack = lastNavTrackLoc
            if (prevTrack != null) {
                val stepM = haversineMeters(prevTrack, raw)
                if (stepM in 3.0..2500.0) actualNavDistMeters += stepM
            }
            lastNavTrackLoc = raw
        }
        val prev = _state.value.currentLocation
        val acc = location.accuracy
        // 1. Reject noisy indoor/multipath spikes once we already have a GPS lock
        if (prev != null && acc > 45f) return

        val movedM = if (prev != null) haversineMeters(prev, raw) else 999.0
        val moving = location.hasSpeed() && location.speed >= 1.2f

        // 2. Stationary deadband: if barely moving (<4.3 km/h) and drift < 8m, hold position & heading rock-steady!
        val pos = when {
            prev == null -> raw
            !moving && movedM < 8.0 -> prev
            movedM > 250.0 && acc > 25f -> return // ignore impossible teleport glitch
            else -> {
                // Smooth EMA blend to eliminate micro-jitter while keeping road tracking snappy
                val alpha = if (moving) 0.55 else 0.30
                LatLon(
                    prev.lat + (raw.lat - prev.lat) * alpha,
                    prev.lon + (raw.lon - prev.lon) * alpha
                )
            }
        }

        val speedKmh = if (moving) (location.speed * 3.6f).roundToInt().coerceAtLeast(0) else 0
        // 3. Only update compass/map bearing when actually moving (>= 5.4 km/h) so map never spins at traffic lights!
        val bearing = if (location.hasBearing() && location.hasSpeed() && location.speed >= 1.5f) {
            location.bearing
        } else {
            _state.value.headingDegrees
        }

        _state.update {
            it.copy(
                currentLocation = pos,
                speedKmh = speedKmh,
                headingDegrees = bearing,
                gpsAccuracyMeters = acc,
                altitudeMeters = if (location.hasAltitude()) location.altitude.roundToInt() else it.altitudeMeters,
                gpsReady = true,
                statusMessage = if (it.navigating) it.statusMessage else "Ready"
            )
        }
        if (_state.value.navigating) updateGuidanceProgress(pos)
    }

    private fun updateGuidanceProgress(pos: LatLon) {
        val nowSnap = System.currentTimeMillis()
        val prevSnap = lastSnapLoc
        if (nowSnap - lastSnapToRoadMs >= 45_000L && (prevSnap == null || haversineMeters(prevSnap, pos) >= 250.0)) {
            lastSnapToRoadMs = nowSnap
            lastSnapLoc = pos
            scope.launch {
                val posted = router.fetchPostedSpeedLimitKmh(pos.lat, pos.lon)
                if (posted != null) {
                    val app = context.applicationContext as? com.monobeam.app.MonoBeamApp
                    app?.store?.setSpeedLimitKmh(posted)
                }
            }
        }
        val s = _state.value
        val route = s.route ?: return
        val dest = s.selectedPlace ?: return

        val distToDest = haversineMeters(pos, LatLon(dest.lat, dest.lon))
        if (distToDest < 35.0) {
            val appFin = context.applicationContext as? com.monobeam.app.MonoBeamApp
            if (navStartedAtMs > 0L) {
                val elapsedSec = (System.currentTimeMillis() - navStartedAtMs) / 1000.0
                appFin?.drivingDynamics?.finishTripTelemetry(elapsedSec)
                if (appFin != null) {
                    SyncRoomManager.publishDynamics(context, appFin.store.syncRoomCode.value, appFin.drivingDynamics.exportSyncJson())
                }
            }
            _state.update { it.copy(navigating = false, arrived = true, remainingDistanceMeters = 0.0, remainingSeconds = 0.0, statusMessage = "You're here") }
            val lArr = (context.applicationContext as? com.monobeam.app.MonoBeamApp)?.store?.appLanguage?.value ?: "en"
            speakCue(MonoBeamStrings.t(lArr, "arrived"), MonoChime.ARRIVE)
            context.stopService(Intent(context, MonoBeamNavService::class.java))
            return
        }

        val steps = route.steps
        var idx = s.currentStepIndex.coerceIn(0, (steps.size - 1).coerceAtLeast(0))
        if (idx + 1 < steps.size) {
            val nextTurnLoc = steps[idx + 1].location
            val dNext = haversineMeters(pos, nextTurnLoc)
            if (dNext < 28.0) {
                idx++
                announced500m = false
                announced100m = false
            }
        }

        val targetStep = steps.getOrNull(idx + 1) ?: steps.lastOrNull()
        val distToTurn = if (targetStep != null) haversineMeters(pos, targetStep.location) else distToDest
        val remDist = distToDest.coerceAtLeast(distToTurn)
        val baseSpeedMps = (route.totalDistanceMeters / route.totalDurationSeconds.coerceAtLeast(1.0)).coerceIn(2.0, 32.0)
        val appDyn = (context.applicationContext as? com.monobeam.app.MonoBeamApp)?.drivingDynamics
        val liveSpdMps = s.speedKmh / 3.6f
        val remSec = appDyn?.recordLiveSampleAndComputeRemainingSeconds(
            speedMps = liveSpdMps,
            altitudeMeters = s.altitudeMeters?.toDouble(),
            segmentDistMeters = 20.0,
            remainingDistMeters = remDist,
            routeBaselineSpeedMps = baseSpeedMps,
            mode = s.travelMode
        ) ?: (remDist / baseSpeedMps)

        val followingStep = steps.getOrNull(idx + 2)
        val nextTurnText = if (followingStep != null && targetStep != null && followingStep.maneuverType != "arrive" &&
            targetStep.distanceMeters in 1.0..220.0
        ) {
            "Then ${followingStep.instruction}"
        } else ""
        val laneArrows = targetStep?.lanes.orEmpty()

        // Throttled Speed-Adaptive Auto-Zoom (paused in OLED Power-Saving Mode to protect battery)
        var nextZoom = s.recommendedZoom
        if (!s.oledPowerSavingActive) {
            val nowZ = System.currentTimeMillis()
            val nearTurn = distToTurn <= 220.0
            val speedDelta = kotlin.math.abs(s.speedKmh - lastZoomSpeedKmh)
            if (nearTurn || (nowZ - lastZoomUpdateMs >= 4500L && speedDelta >= 12)) {
                nextZoom = when {
                    nearTurn -> 17.4
                    s.speedKmh >= 75 -> 15.2
                    s.speedKmh >= 45 -> 16.0
                    else -> 16.6
                }
                lastZoomUpdateMs = nowZ
                lastZoomSpeedKmh = s.speedKmh
            }
        } else {
            nextZoom = 16.5
        }

        _state.update {
            it.copy(
                currentStepIndex = idx,
                distanceToNextTurnMeters = distToTurn,
                remainingDistanceMeters = remDist,
                remainingSeconds = remSec,
                nextTurnPreview = nextTurnText,
                activeLanes = laneArrows,
                recommendedZoom = nextZoom
            )
        }

        WearSyncManager.sendNavState(
            context = context,
            navigating = true,
            instruction = targetStep?.roadName?.ifBlank { targetStep.instruction } ?: "Continue",
            distanceText = formatDistance(distToTurn),
            remainingText = formatDuration(remSec),
            modifier = targetStep?.modifier ?: "straight",
            mapMode = currentWearMapMode(),
            sessionId = activeSessionId,
            destinationName = dest.name,
            etaClock = formatEtaClock(remSec),
            remainingDistText = formatDistance(remDist),
            tomTomKey = currentTomTomKey(),
            nextTurn = nextTurnText,
            lanes = laneArrows,
            routeTag = route.routeTag
        )

        // Speed-adaptive turn announcements (highway ~24s look-ahead, action ~7.5s warning)
        if (targetStep != null) {
            val spdMps = liveSpdMps
            val (earlyWarnM, actionWarnM) = appDyn?.computeTurnWarnDistancesMeters(spdMps, s.travelMode) ?: (500.0 to 120.0)
            if (idx != lastAnnouncedStep && distToTurn <= earlyWarnM && distToTurn > actionWarnM * 1.35 && !announced500m) {
                announced500m = true
                val spokenDist = ((distToTurn / 50.0).roundToInt() * 50).coerceAtLeast(100)
                val lTurn = (context.applicationContext as? com.monobeam.app.MonoBeamApp)?.store?.appLanguage?.value ?: "en"
                speakCue(MonoBeamStrings.formatInMeters(lTurn, spokenDist, targetStep.instruction), MonoChime.TURN_PROMPT)
            } else if (distToTurn <= actionWarnM && !announced100m) {
                announced100m = true
                lastAnnouncedStep = idx
                val spokenDist = ((distToTurn / 10.0).roundToInt() * 10).coerceAtLeast(40)
                val lTurn = (context.applicationContext as? com.monobeam.app.MonoBeamApp)?.store?.appLanguage?.value ?: "en"
                speakCue(MonoBeamStrings.formatInMeters(lTurn, spokenDist, targetStep.instruction), MonoChime.TURN_PROMPT)
            }
        }

        // Google Maps-style seamless perpendicular off-route detection (no false reroutes on straight highways!)
        val minDistToSeg = distanceToPolylineMeters(pos, route.points)
        val goodAccuracy = s.gpsAccuracyMeters <= 0f || s.gpsAccuracyMeters <= 35f
        if (goodAccuracy && minDistToSeg > 65.0) {
            offRouteStreak++
        } else {
            offRouteStreak = 0
        }
        val now = System.currentTimeMillis()
        if (offRouteStreak >= 2 && !reroutingInFlight && now - lastRerouteMs > 12_000L) {
            offRouteStreak = 0
            lastRerouteMs = now
            reroutingInFlight = true
            val lRe = (context.applicationContext as? com.monobeam.app.MonoBeamApp)?.store?.appLanguage?.value ?: "en"
            speakCue(MonoBeamStrings.t(lRe, "rerouting"), MonoChime.REROUTE)
            scope.launch {
                try {
                    val destLL = LatLon(dest.lat, dest.lon)
                    val (fresh, _) = router.calculateRoute(pos, destLL, s.travelMode)
                    val candidate = fresh ?: WorldOfflineEngine.tryRouteOffline(context, pos, destLL, s.travelMode)
                    // Never replace a real road polyline with a 2-point straight line!
                    if (candidate != null && candidate.points.size >= 3 && _state.value.navigating) {
                        WorldOfflineEngine.saveRouteToCache(context, pos, destLL, s.travelMode, candidate)
                        lastAnnouncedStep = -1
                        announced500m = false
                        announced100m = false
                        _state.update {
                            it.copy(
                                route = candidate,
                                currentStepIndex = 0,
                                remainingDistanceMeters = candidate.totalDistanceMeters,
                                remainingSeconds = candidate.totalDurationSeconds
                            )
                        }
                        WearSyncManager.sendNavState(
                            context = context,
                            navigating = true,
                            instruction = candidate.steps.firstOrNull()?.instruction ?: "Continue on new route",
                            distanceText = formatDistance(candidate.steps.firstOrNull()?.distanceMeters ?: candidate.totalDistanceMeters),
                            remainingText = formatDuration(candidate.totalDurationSeconds),
                            modifier = candidate.steps.firstOrNull()?.modifier ?: "straight",
                            mapMode = currentWearMapMode(),
                            routePoints = candidate.points,
                            sessionId = activeSessionId,
                            destinationName = dest.name,
                            etaClock = formatEtaClock(candidate.totalDurationSeconds),
                            remainingDistText = formatDistance(candidate.totalDistanceMeters),
                            stepsSummary = candidate.steps.map { "${formatDistance(it.distanceMeters)} · ${it.instruction}" },
                            tomTomKey = currentTomTomKey()
                        )
                    }
                } finally {
                    reroutingInFlight = false
                }
            }
        }
    }

    
    private fun snapToRoutePolyline(pos: LatLon, pts: List<LatLon>, maxSnapMeters: Double): LatLon {
        var bestLat = pos.lat
        var bestLon = pos.lon
        var bestDist = Double.POSITIVE_INFINITY
        val cosLat = kotlin.math.cos(Math.toRadians(pos.lat)).coerceAtLeast(0.1)
        for (i in 0 until pts.size - 1) {
            val ax = pts[i].lon * cosLat; val ay = pts[i].lat
            val bx = pts[i + 1].lon * cosLat; val by = pts[i + 1].lat
            val px = pos.lon * cosLat; val py = pos.lat
            val dx = bx - ax; val dy = by - ay
            val len2 = dx * dx + dy * dy
            val t = if (len2 > 1e-12) (((px - ax) * dx + (py - ay) * dy) / len2).coerceIn(0.0, 1.0) else 0.0
            val projLat = ay + t * dy
            val projLon = (ax + t * dx) / cosLat
            val d = haversineMeters(pos, LatLon(projLat, projLon))
            if (d < bestDist) {
                bestDist = d
                bestLat = projLat
                bestLon = projLon
            }
        }
        return if (bestDist <= maxSnapMeters) LatLon(bestLat, bestLon) else pos
    }

    private fun startTunnelCoastLoop() {
        tunnelCoastJob?.cancel()
        tunnelCoastJob = scope.launch {
            while (_state.value.navigating) {
                kotlinx.coroutines.delay(1000L)
                val st = _state.value
                val silenceMs = System.currentTimeMillis() - lastGpsFixMs
                // Math-only dead reckoning (2.5s..8s of GPS tunnel loss while moving >= 22 km/h; zero extra sensors)
                if (silenceMs in 2500L..8000L && st.speedKmh >= 22 && st.currentLocation != null) {
                    val cur = st.currentLocation
                    val spdMps = st.speedKmh / 3.6
                    val rad = Math.toRadians(st.headingDegrees.toDouble())
                    val dLat = (spdMps * kotlin.math.cos(rad)) / 111320.0
                    val dLon = (spdMps * kotlin.math.sin(rad)) / (111320.0 * kotlin.math.cos(Math.toRadians(cur.lat)).coerceAtLeast(0.1))
                    val rawEst = LatLon(cur.lat + dLat, cur.lon + dLon)
                    val pts = st.route?.points.orEmpty()
                    val snapped = if (pts.size >= 2) snapToRoutePolyline(rawEst, pts, 60.0) else rawEst
                    _state.update { it.copy(currentLocation = snapped) }
                }
            }
        }
    }

    companion object {
        fun distanceToPolylineMeters(p: LatLon, pts: List<LatLon>): Double {
            if (pts.isEmpty()) return 0.0
            if (pts.size == 1) return haversineMeters(p, pts[0])
            var best = Double.MAX_VALUE
            val cosLat = cos(Math.toRadians(p.lat))
            for (i in 0 until pts.size - 1) {
                val a = pts[i]
                val b = pts[i + 1]
                val ax = (a.lon - p.lon) * cosLat
                val ay = (a.lat - p.lat)
                val bx = (b.lon - p.lon) * cosLat
                val by = (b.lat - p.lat)
                val dx = bx - ax
                val dy = by - ay
                val lenSq = dx * dx + dy * dy
                val t = if (lenSq > 1e-14) (((-ax) * dx + (-ay) * dy) / lenSq).coerceIn(0.0, 1.0) else 0.0
                val projLat = a.lat + t * (b.lat - a.lat)
                val projLon = a.lon + t * (b.lon - a.lon)
                val d = haversineMeters(p, LatLon(projLat, projLon))
                if (d < best) best = d
            }
            return best
        }
        fun haversineMeters(a: LatLon, b: LatLon): Double {
            val r = 6371000.0
            val dLat = Math.toRadians(b.lat - a.lat)
            val dLon = Math.toRadians(b.lon - a.lon)
            val s = sin(dLat / 2) * sin(dLat / 2) +
                cos(Math.toRadians(a.lat)) * cos(Math.toRadians(b.lat)) *
                sin(dLon / 2) * sin(dLon / 2)
            return 2 * r * atan2(sqrt(s), sqrt(1 - s))
        }

        fun formatDistance(meters: Double, imperial: Boolean = false): String = if (imperial) {
            val feet = meters * 3.28084
            if (feet < 1000.0) "${(feet / 50.0).roundToInt() * 50} ft"
            else String.format(Locale.US, "%.1f mi", meters / 1609.344)
        } else {
            if (meters < 1000.0) "${(meters / 10.0).roundToInt() * 10} m"
            else String.format(Locale.US, "%.1f km", meters / 1000.0)
        }

        fun formatSpeed(kmh: Int, imperial: Boolean): Int =
            if (imperial) (kmh * 0.621371).roundToInt() else kmh

        fun formatDuration(seconds: Double): String {
            val mins = (seconds / 60.0).roundToInt().coerceAtLeast(1)
            return if (mins < 60) "$mins min" else "${mins / 60} hr ${mins % 60} min"
        }
    }
}
