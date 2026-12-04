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
    private var announced500m = false
    private var announced100m = false
    private var lastRerouteMs = 0L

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
                outOfOfflineAreaWarning = null,
                statusMessage = "Ready when you are"
            )
        }
    }

    fun requestRoute() {
        val dest = _state.value.selectedPlace ?: return
        val origin = _state.value.currentLocation ?: LatLon(19.8762, 75.3433)
        scope.launch {
            _state.update { it.copy(calculatingRoute = true, statusMessage = "Working out the best way there") }
            val destLatLon = LatLon(dest.lat, dest.lon)
            var (route, warning) = router.calculateRoute(origin, destLatLon, _state.value.travelMode)
            if (route != null) {
                WorldOfflineEngine.saveRouteToCache(context, origin, destLatLon, _state.value.travelMode, route)
            } else {
                val worldOffline = WorldOfflineEngine.tryRouteOffline(context, origin, destLatLon, _state.value.travelMode)
                if (worldOffline != null) {
                    route = worldOffline
                    warning = null
                }
            }
            _state.update {
                it.copy(
                    calculatingRoute = false,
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

    fun startNavigation() {
        val route = _state.value.route ?: return
        lastAnnouncedStep = -1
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
        val firstLine = route.steps.firstOrNull()?.instruction ?: "Head out on your route"
        speakCue("All set. $firstLine", MonoChime.ROUTE_READY)

        WearSyncManager.sendNavState(
            context = context,
            navigating = true,
            instruction = firstLine,
            distanceText = formatDistance(route.steps.firstOrNull()?.distanceMeters ?: route.totalDistanceMeters),
            remainingText = formatDuration(route.totalDurationSeconds),
            modifier = route.steps.firstOrNull()?.modifier ?: "straight",
            mapMode = currentWearMapMode(),
            routePoints = route.points
        )
        runCatching {
            val svc = Intent(context, MonoBeamNavService::class.java)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) context.startForegroundService(svc)
            else context.startService(svc)
        }
    }

    fun stopNavigation() {
        _state.update { it.copy(navigating = false, arrived = false) }
        WearSyncManager.sendNavState(context, false, "Ready when you are", "", "", "straight", currentWearMapMode())
        context.stopService(Intent(context, MonoBeamNavService::class.java))
    }

    override fun onLocationChanged(location: Location) {
        val pos = LatLon(location.latitude, location.longitude)
        val speedKmh = (location.speed * 3.6f).roundToInt().coerceAtLeast(0)
        val bearing = if (location.hasBearing()) location.bearing else _state.value.headingDegrees

        _state.update {
            it.copy(
                currentLocation = pos,
                speedKmh = speedKmh,
                headingDegrees = bearing,
                gpsAccuracyMeters = location.accuracy,
                gpsReady = true,
                statusMessage = if (it.navigating) it.statusMessage else "Ready"
            )
        }
        if (_state.value.navigating) updateGuidanceProgress(pos)
    }

    private fun updateGuidanceProgress(pos: LatLon) {
        val s = _state.value
        val route = s.route ?: return
        val dest = s.selectedPlace ?: return

        val distToDest = haversineMeters(pos, LatLon(dest.lat, dest.lon))
        if (distToDest < 35.0) {
            _state.update { it.copy(navigating = false, arrived = true, remainingDistanceMeters = 0.0, remainingSeconds = 0.0, statusMessage = "You're here") }
            speakCue("You're here.", MonoChime.ARRIVE)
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
        val avgSpeedMps = (route.totalDistanceMeters / route.totalDurationSeconds.coerceAtLeast(1.0)).coerceIn(2.0, 28.0)
        val remSec = remDist / avgSpeedMps

        _state.update {
            it.copy(
                currentStepIndex = idx,
                distanceToNextTurnMeters = distToTurn,
                remainingDistanceMeters = remDist,
                remainingSeconds = remSec
            )
        }

        WearSyncManager.sendNavState(
            context = context,
            navigating = true,
            instruction = targetStep?.roadName?.ifBlank { targetStep.instruction } ?: "Continue",
            distanceText = formatDistance(distToTurn),
            remainingText = "${formatDuration(remSec)} · ${formatDistance(remDist)}",
            modifier = targetStep?.modifier ?: "straight",
            mapMode = currentWearMapMode()
        )

        // Calm Microsoft-style distance-staged voice cues
        if (targetStep != null) {
            if (idx != lastAnnouncedStep && distToTurn <= 520.0 && distToTurn > 160.0 && !announced500m) {
                announced500m = true
                speakCue("In 500 meters, ${targetStep.instruction}", MonoChime.TURN_PROMPT)
            } else if (distToTurn <= 120.0 && !announced100m) {
                announced100m = true
                lastAnnouncedStep = idx
                speakCue("In 100 meters, ${targetStep.instruction}", MonoChime.TURN_PROMPT)
            }
        }

        // Simple off-route check (>90m from route vertices)
        val minDistToPath = route.points.minOfOrNull { haversineMeters(pos, it) } ?: 0.0
        val now = System.currentTimeMillis()
        if (minDistToPath > 90.0 && now - lastRerouteMs > 15_000L) {
            lastRerouteMs = now
            speakCue("Finding a better way from here.", MonoChime.REROUTE)
            requestRoute()
        }
    }

    companion object {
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
