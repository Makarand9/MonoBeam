package com.monobeam.wear

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.speech.RecognizerIntent
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Brightness2
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Straight
import androidx.compose.material.icons.filled.TurnLeft
import androidx.compose.material.icons.filled.TurnRight
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import org.maplibre.android.MapLibre
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style
import java.io.File

class WearMainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        MapLibre.getInstance(this)
        setContent {
            val context = LocalContext.current
            val nav by WearNavBus.state.collectAsState()
            val syncStatus by WearNavBus.syncStatus.collectAsState()
            var oledPure by remember { mutableStateOf(false) }
            var mapRef by remember { mutableStateOf<MapLibreMap?>(null) }

            val voiceLauncher = rememberLauncherForActivityResult(
                ActivityResultContracts.StartActivityForResult()
            ) { res ->
                if (res.resultCode == Activity.RESULT_OK) {
                    val text = res.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()
                    if (!text.isNullOrBlank()) {
                        WearNavBus.syncStatus.value = "Heading to $text"
                    }
                }
            }

            val styleUri = remember(oledPure) {
                buildWatchStyleUri(context, oledPure)
            }

            LaunchedEffect(styleUri, mapRef) {
                mapRef?.setStyle(Style.Builder().fromUri(styleUri))
            }

            Box(Modifier.fillMaxSize().background(Color.Black)) {
                // Full interactive monochrome vector map on your Wear OS watch
                AndroidView(
                    factory = { ctx ->
                        MapView(ctx).apply {
                            onCreate(null)
                            onStart()
                            onResume()
                            setMaximumFps(if (oledPure) 5 else 30)
                            getMapAsync { m ->
                                mapRef = m
                                m.uiSettings.isLogoEnabled = false
                                m.uiSettings.isAttributionEnabled = false
                                m.uiSettings.isCompassEnabled = false
                                m.cameraPosition = CameraPosition.Builder()
                                    .target(LatLng(19.8762, 75.3433))
                                    .zoom(13.5)
                                    .build()
                                m.setStyle(Style.Builder().fromUri(styleUri))
                            }
                        }
                    },
                    modifier = Modifier.fillMaxSize()
                )

                // Top compact turn-by-turn pill when navigating
                if (nav.navigating) {
                    Surface(
                        color = Color(0xE6000000),
                        shape = RoundedCornerShape(16.dp),
                        border = BorderStroke(1.dp, Color(0xFF333333)),
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .padding(top = 14.dp, start = 20.dp, end = 20.dp)
                    ) {
                        Row(
                            Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            val icon = when {
                                nav.modifier.contains("left") -> Icons.Default.TurnLeft
                                nav.modifier.contains("right") -> Icons.Default.TurnRight
                                else -> Icons.Default.Straight
                            }
                            Icon(icon, null, tint = Color.White, modifier = Modifier.size(18.dp))
                            Column {
                                Text(nav.distance, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 13.sp, maxLines = 1)
                                Text(nav.instruction, color = Color(0xFFCCCCCC), fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                } else if (syncStatus.isNotBlank()) {
                    Surface(
                        color = Color(0xCC000000),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.align(Alignment.TopCenter).padding(top = 14.dp, start = 24.dp, end = 24.dp)
                    ) {
                        Text(syncStatus, color = Color.White, fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp))
                    }
                }

                // Bottom compact Voice + OLED toggle buttons over the live watch map
                Row(
                    Modifier.align(Alignment.BottomCenter).padding(bottom = 14.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Surface(
                        onClick = {
                            val i = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                                putExtra(RecognizerIntent.EXTRA_PROMPT, "Where to?")
                            }
                            runCatching { voiceLauncher.launch(i) }
                        },
                        shape = CircleShape,
                        color = Color(0xE6141414),
                        border = BorderStroke(1.dp, Color(0xFF444444)),
                        modifier = Modifier.size(38.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(Icons.Default.Mic, "Voice search", tint = Color.White, modifier = Modifier.size(18.dp))
                        }
                    }

                    Surface(
                        onClick = { oledPure = !oledPure },
                        shape = CircleShape,
                        color = Color.Black,
                        border = BorderStroke(1.5.dp, if (oledPure) Color(0xFFFFB000) else Color(0xFF555555)),
                        modifier = Modifier.size(38.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(Icons.Default.Brightness2, "OLED mode", tint = if (oledPure) Color(0xFFFFB000) else Color.White, modifier = Modifier.size(18.dp))
                        }
                    }
                }
            }
        }
    }

    private fun buildWatchStyleUri(context: android.content.Context, oledPure: Boolean): String {
        val packsDir = File(context.filesDir, "monobeam_watch_packs")
        val localTiles = packsDir.listFiles()?.firstOrNull { it.name.endsWith("-tiles.pmtiles") && it.length() > 1024 }
        val vectorSource = if (localTiles != null) {
            "\"url\": \"pmtiles://file://${localTiles.absolutePath}\""
        } else {
            "\"url\": \"https://tiles.openfreemap.org/planet\""
        }
        val bg = if (oledPure) "#000000" else "#111316"
        val roadMinor = if (oledPure) "#1E1E1E" else "#3A4048"
        val roadMajor = if (oledPure) "#484848" else "#E6E8EB"
        val json = """
{
  "version": 8,
  "name": "MonoBeam-Watch",
  "sources": {
    "openmaptiles": {
      "type": "vector",
      $vectorSource
    }
  },
  "layers": [
    { "id": "bg", "type": "background", "paint": { "background-color": "$bg" } },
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
    }
  ]
}
        """.trimIndent()
        val f = File(context.cacheDir, "monobeam_watch_style_${if (oledPure) "oled" else "norm"}.json")
        f.writeText(json)
        return "file://${f.absolutePath}"
    }
}
