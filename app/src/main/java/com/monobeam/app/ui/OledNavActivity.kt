package com.monobeam.app.ui

import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.text.format.DateFormat
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BrightnessAuto
import androidx.compose.material.icons.filled.BrightnessHigh
import androidx.compose.material.icons.filled.BrightnessLow
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.TurnLeft
import androidx.compose.material.icons.filled.TurnRight
import androidx.compose.material.icons.filled.Straight
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.monobeam.app.MonoBeamApp
import com.monobeam.app.audio.MonoChime
import com.monobeam.app.map.MonoBeamStyles
import com.monobeam.app.data.MapTheme
import com.monobeam.app.nav.NavigationController
import com.monobeam.app.nav.WearSyncManager
import kotlinx.coroutines.delay
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style
import org.maplibre.android.style.layers.LineLayer
import org.maplibre.android.style.layers.Property
import org.maplibre.android.style.layers.PropertyFactory
import org.maplibre.android.style.sources.GeoJsonSource
import org.maplibre.geojson.Feature
import org.maplibre.geojson.LineString
import org.maplibre.geojson.Point
import java.util.Date

class OledNavActivity : ComponentActivity() {
    private val brightnessSteps = floatArrayOf(
        WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE,
        0.10f,
        0.85f
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        }
        val app = application as MonoBeamApp
        if (app.store.keepScreenOnMode.value != 2) {
            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
        applyBrightness(brightnessSteps[0])
        app.audio.playChime(MonoChime.OLED_TOGGLE)
        app.navController.startLocationUpdates(powerSaving = true)
        WearSyncManager.sendMapMode(this, "OLED")

        setContent {
            val state by app.navController.state.collectAsStateWithLifecycle()
            val useImperial by app.store.useImperial.collectAsStateWithLifecycle()
            val speedWarning by app.store.speedWarningEnabled.collectAsStateWithLifecycle()
            val speedLimitKmh by app.store.speedLimitKmh.collectAsStateWithLifecycle()
            val overSpeed = speedWarning && state.speedKmh > speedLimitKmh
            var brightnessIndex by remember { mutableIntStateOf(0) }
            var driftStep by remember { mutableIntStateOf(0) }

            // 8-point AMOLED burn-in drift every 45 seconds
            LaunchedEffect(Unit) {
                while (true) {
                    delay(60_000L)
                    driftStep = (driftStep + 1) % 8
                }
            }

            val driftOffsets = listOf(0 to 0, 2 to 0, 2 to 2, 0 to 2, -2 to 2, -2 to 0, -2 to -2, 0 to -2)
            val (dx, dy) = driftOffsets[driftStep]

            val context = LocalContext.current
            var mapRef by remember { mutableStateOf<MapLibreMap?>(null) }
            val styleUri = remember {
                MonoBeamStyles.buildOledStyleUri(context, app.packManager.activePmtilesFile())
            }

            // Capped low-refresh camera & route sync (~5 fps max / on map ready or position change)
            LaunchedEffect(mapRef, state.currentLocation, state.headingDegrees, state.route) {
                val m = mapRef ?: return@LaunchedEffect
                val loc = state.currentLocation ?: state.route?.points?.firstOrNull()
                if (loc != null) {
                    m.cameraPosition = CameraPosition.Builder()
                        .target(LatLng(loc.lat, loc.lon))
                        .zoom(16.2)
                        .bearing(state.headingDegrees.toDouble())
                        .tilt(0.0)
                        .build()
                }
                val pts = state.route?.points.orEmpty()
                m.style?.getSourceAs<GeoJsonSource>("oled-route-src")?.setGeoJson(
                    if (pts.size >= 2) {
                        Feature.fromGeometry(LineString.fromLngLats(pts.map { Point.fromLngLat(it.lon, it.lat) }))
                    } else {
                        Feature.fromGeometry(LineString.fromLngLats(emptyList()))
                    }
                )
            }

            MaterialTheme(typography = MetroTypography) {
            ProvideTextStyle(TextStyle(fontFamily = MetroFontFamily)) {
            Box(Modifier.fillMaxSize().background(Color.Black)) {
                AndroidView(
                    factory = { ctx ->
                        MapView(ctx).apply {
                            onCreate(null)
                            onStart()
                            onResume()
                            setMaximumFps(5)
                            getMapAsync { m ->
                                mapRef = m
                                m.uiSettings.apply {
                                    isCompassEnabled = false
                                    isLogoEnabled = false
                                    isAttributionEnabled = false
                                    isTiltGesturesEnabled = false
                                }
                                m.setStyle(Style.Builder().fromUri(styleUri)) { style ->
                                    val routeSrc = GeoJsonSource("oled-route-src")
                                    style.addSource(routeSrc)
                                    style.addLayer(
                                        LineLayer("oled-route-layer", "oled-route-src").withProperties(
                                            PropertyFactory.lineColor("#FFFFFF"),
                                            PropertyFactory.lineWidth(7.5f),
                                            PropertyFactory.lineCap(Property.LINE_CAP_ROUND),
                                            PropertyFactory.lineJoin(Property.LINE_JOIN_ROUND)
                                        )
                                    )
                                    // Immediately populate route & snap camera on first frame so OLED map is NEVER blank!
                                    val liveState = app.navController.state.value
                                    val initPts = liveState.route?.points.orEmpty()
                                    if (initPts.size >= 2) {
                                        routeSrc.setGeoJson(
                                            Feature.fromGeometry(LineString.fromLngLats(initPts.map { Point.fromLngLat(it.lon, it.lat) }))
                                        )
                                    }
                                    val initLoc = liveState.currentLocation ?: initPts.firstOrNull()
                                    if (initLoc != null) {
                                        m.cameraPosition = CameraPosition.Builder()
                                            .target(LatLng(initLoc.lat, initLoc.lon))
                                            .zoom(16.2)
                                            .bearing(liveState.headingDegrees.toDouble())
                                            .tilt(0.0)
                                            .build()
                                    }
                                }
                            }
                        }
                    },
                    modifier = Modifier.fillMaxSize()
                )
                // True static OLED Power Saving: block all map scroll/pan/zoom; tapping OLED screen or dim X exits immediately to Normal mode
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .clickable {
                            app.navController.startLocationUpdates(powerSaving = false)
                            startActivity(Intent(this@OledNavActivity, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP))
                            finish()
                        }
                )

                // Top Maneuver Banner + "Then" chip
                val currentStep = state.route?.steps?.getOrNull(state.currentStepIndex + 1)
                    ?: state.route?.steps?.getOrNull(state.currentStepIndex)
                val thenStep = state.route?.steps?.getOrNull(state.currentStepIndex + 2)

                Column(
                    Modifier
                        .align(Alignment.TopCenter)
                        .statusBarsPadding()
                        .padding(horizontal = 16.dp, vertical = 12.dp)
                        .offset(x = dx.dp, y = dy.dp)
                        .fillMaxWidth()
                ) {
                    Surface(
                        color = Color(0xFF0E0E0E),
                        shape = RoundedCornerShape(18.dp),
                        border = null,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            val icon = when {
                                currentStep?.modifier?.contains("left") == true -> Icons.Default.TurnLeft
                                currentStep?.modifier?.contains("right") == true -> Icons.Default.TurnRight
                                else -> Icons.Default.Straight
                            }
                            Icon(icon, null, tint = Color.White, modifier = Modifier.size(34.dp))
                            Spacer(Modifier.width(14.dp))
                            Column(Modifier.weight(1f)) {
                                Text(
                                    text = if (state.navigating) NavigationController.formatDistance(state.distanceToNextTurnMeters, useImperial)
                                    else "Lights down",
                                    color = Color.White,
                                    fontSize = 24.sp,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1
                                )
                                Text(
                                    text = if (state.navigating) (currentStep?.roadName?.ifBlank { currentStep.instruction } ?: "Continue")
                                    else "We'll keep guiding you.",
                                    color = Color(0xFFB8B8B8),
                                    fontSize = 15.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }

                        }
                    }

                    if (state.navigating && thenStep != null) {
                        Spacer(Modifier.height(6.dp))
                        Surface(
                            color = Color(0xFF141414),
                            shape = RoundedCornerShape(12.dp),
                            border = null
                        ) {
                            Row(
                                Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text("Then", color = Color(0xFF9E9E9E), fontSize = 13.sp)
                                val tIcon = when {
                                    thenStep.modifier.contains("left") -> Icons.Default.TurnLeft
                                    thenStep.modifier.contains("right") -> Icons.Default.TurnRight
                                    else -> Icons.Default.Straight
                                }
                                Icon(tIcon, null, tint = Color.White, modifier = Modifier.size(18.dp))
                            }
                        }
                    }
                }

                // Pure white navigation arrow puck (centered above bottom ETA, Pixel Power Saving layout)
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(bottom = 114.dp)
                        .offset(x = dx.dp, y = dy.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(54.dp)
                            .clip(CircleShape)
                            .background(Color(0xFF161616)),
                        contentAlignment = Alignment.Center
                    ) {
                        Canvas(Modifier.size(22.dp)) {
                            val path = Path().apply {
                                moveTo(size.width / 2f, 0f)
                                lineTo(size.width * 0.90f, size.height)
                                lineTo(size.width / 2f, size.height * 0.72f)
                                lineTo(size.width * 0.10f, size.height)
                                close()
                            }
                            drawPath(path, color = Color.White)
                        }
                    }
                    val curRoad = currentStep?.roadName.orEmpty().trim()
                    if (state.navigating && curRoad.isNotEmpty()) {
                        Spacer(Modifier.height(6.dp))
                        Surface(
                            color = Color(0xFF1A1A1A),
                            shape = RoundedCornerShape(10.dp),
                            border = null
                        ) {
                            Text(
                                text = curRoad,
                                color = Color(0xFFDADADA),
                                fontSize = 11.sp,
                                maxLines = 1,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp)
                            )
                        }
                    }
                }

                // Ultra-minimal bottom bar: Centered ETA + tiny very dim bottom-left exit icon (Pixel Power Saving style)
                val arrivalClock = remember(state.remainingSeconds) {
                    DateFormat.getTimeFormat(context)
                        .format(Date(System.currentTimeMillis() + (state.remainingSeconds * 1000).toLong()))
                }
                Box(
                    Modifier
                        .align(Alignment.BottomCenter)
                        .navigationBarsPadding()
                        .padding(horizontal = 18.dp, vertical = 18.dp)
                        .offset(x = dx.dp, y = dy.dp)
                        .fillMaxWidth()
                ) {
                    // Small, very dim icon in bottom-left corner to exit OLED Power Saving Mode
                    Box(
                        modifier = Modifier
                            .align(Alignment.BottomStart)
                            .size(36.dp)
                            .clip(CircleShape)
                            .clickable {
                                app.navController.startLocationUpdates(powerSaving = false)
                                startActivity(Intent(this@OledNavActivity, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP))
                                finish()
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            Icons.Default.Close,
                            contentDescription = "Exit OLED mode",
                            tint = Color.White.copy(alpha = 0.28f),
                            modifier = Modifier.size(18.dp)
                        )
                    }

                    // Centered minimal ETA (or quiet OLED label when idle)
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier.align(Alignment.Center)
                    ) {
                        if (state.navigating) {
                            Text(
                                text = NavigationController.formatDuration(state.remainingSeconds),
                                color = Color.White,
                                fontSize = 24.sp,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = "${NavigationController.formatDistance(state.remainingDistanceMeters, useImperial)} · $arrivalClock",
                                color = Color(0xFF9E9E9E),
                                fontSize = 13.sp
                            )
                        } else {
                            Text(
                                text = "",
                                color = Color.White.copy(alpha = 0.35f),
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Medium
                            )
                        }
                    }
                }
            }
            }
            }
        }
    }

    override fun onDestroy() {
        runCatching {
            val app = application as MonoBeamApp
            val restored = if (app.store.mapTheme.value == MapTheme.LIGHT_MONO) "LIGHT" else "DARK"
            WearSyncManager.sendMapMode(this, restored)
        }
        (application as? MonoBeamApp)?.navController?.startLocationUpdates(powerSaving = false)
        super.onDestroy()
    }

    private fun applyBrightness(value: Float) {
        val lp = window.attributes
        lp.screenBrightness = value
        window.attributes = lp
    }
}
