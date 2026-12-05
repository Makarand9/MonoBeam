package com.monobeam.app.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.monobeam.app.MonoBeamApp
import com.monobeam.app.audio.MonoChime
import com.monobeam.app.data.MapTheme
import com.monobeam.app.data.VoiceMode
import kotlin.math.roundToInt

@Composable
fun SettingsScreen(app: MonoBeamApp) {
    val mapTheme by app.store.mapTheme.collectAsStateWithLifecycle()
    val voiceMode by app.store.voiceMode.collectAsStateWithLifecycle()
    val watchVoiceWhenLocked by app.store.watchVoiceWhenLocked.collectAsStateWithLifecycle()
    val useImperial by app.store.useImperial.collectAsStateWithLifecycle()
    val speedWarning by app.store.speedWarningEnabled.collectAsStateWithLifecycle()
    val speedLimitKmh by app.store.speedLimitKmh.collectAsStateWithLifecycle()
    val savedKey by app.store.tomTomApiKey.collectAsStateWithLifecycle()
    val liveTraffic by app.store.liveTrafficEnabled.collectAsStateWithLifecycle()
    var keyDraft by remember(savedKey) { mutableStateOf(savedKey) }

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Text("MONOBEAM", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 1.6.sp, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.5f))
        Text("settings", fontSize = 40.sp, fontWeight = FontWeight.Light, lineHeight = 44.sp)
        Text("MonoBeam 1.2 · Quiet maps that stay out of your way.", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f))

        // Map Appearance
        SettingsCard("Map appearance") {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(if (mapTheme == MapTheme.DARK_MONO) "Dark monochrome" else "Light monochrome", fontWeight = FontWeight.Medium)
                    Text("Switch between matte graphite and crisp paper", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.65f))
                }
                Switch(checked = mapTheme == MapTheme.DARK_MONO, onCheckedChange = { app.store.toggleMapTheme() })
            }
        }

        // Units & Speed Limit Warning
        SettingsCard("Units and speed alerts") {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                FilterChip(
                    selected = !useImperial,
                    onClick = { app.store.setUseImperial(false) },
                    label = { Text("Kilometers (km/h)") }
                )
                FilterChip(
                    selected = useImperial,
                    onClick = { app.store.setUseImperial(true) },
                    label = { Text("Miles (mph)") }
                )
            }
            Spacer(Modifier.height(10.dp))
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Speed limit alert", fontWeight = FontWeight.Medium)
                    val displayLimit = if (useImperial) "${(speedLimitKmh * 0.621371).roundToInt()} mph" else "$speedLimitKmh km/h"
                    Text("Highlight speedometer above $displayLimit", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.65f))
                }
                Switch(checked = speedWarning, onCheckedChange = { app.store.setSpeedWarningEnabled(it) })
            }
            if (speedWarning) {
                Slider(
                    value = speedLimitKmh.toFloat(),
                    onValueChange = { app.store.setSpeedLimitKmh((it / 10f).roundToInt() * 10) },
                    valueRange = 40f..120f,
                    steps = 7
                )
            }
        }

        // Voice & Chimes
        SettingsCard("Voice and chimes") {
            VoiceMode.entries.forEach { mode ->
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    RadioButton(selected = voiceMode == mode, onClick = { app.store.setVoiceMode(mode) })
                    Text(mode.label, fontSize = 14.sp)
                }
            }
            Spacer(Modifier.height(6.dp))
            OutlinedButton(
                onClick = { app.audio.speak("All set. MonoBeam is ready.", MonoChime.ROUTE_READY) },
                shape = RoundedCornerShape(12.dp)
            ) {
                Text("Preview chime then voice")
            }
            Spacer(Modifier.height(10.dp))
            HorizontalDivider(color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.10f))
            Spacer(Modifier.height(10.dp))
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Watch-only voice when locked", fontWeight = FontWeight.Medium, fontSize = 14.sp)
                    Text(
                        "Mute phone when locked and play chime + voice on your Wear OS watch",
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.65f)
                    )
                }
                Spacer(Modifier.width(8.dp))
                Switch(
                    checked = watchVoiceWhenLocked,
                    onCheckedChange = { app.store.setWatchVoiceWhenLocked(it) }
                )
            }
        }

        // Personal Live Traffic
        SettingsCard("Live traffic (optional)") {
            Text(
                "Paste your personal TomTom API key to enable subtle amber traffic highlights, incidents, and TomTom Places in Normal Mode. Your key stays privately on this device.",
                fontSize = 12.sp,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f)
            )
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(
                value = keyDraft,
                onValueChange = { keyDraft = it },
                placeholder = { Text("TomTom API key") },
                singleLine = true,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(8.dp))
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                Button(
                    onClick = { app.store.setTomTomApiKey(keyDraft) },
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Text("Save key")
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Show live traffic", fontSize = 13.sp)
                    Spacer(Modifier.width(8.dp))
                    Switch(
                        checked = liveTraffic,
                        enabled = savedKey.isNotBlank(),
                        onCheckedChange = { app.store.setLiveTrafficEnabled(it) }
                    )
                }
            }
        }
    }
}

@Composable
private fun SettingsCard(title: String, content: @Composable ColumnScope.() -> Unit) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surface,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(Modifier.padding(14.dp)) {
            Text(title, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
            Spacer(Modifier.height(8.dp))
            content()
        }
    }
}
