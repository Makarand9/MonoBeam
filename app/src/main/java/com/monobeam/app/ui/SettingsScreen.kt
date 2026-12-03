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

@Composable
fun SettingsScreen(app: MonoBeamApp) {
    val mapTheme by app.store.mapTheme.collectAsStateWithLifecycle()
    val voiceMode by app.store.voiceMode.collectAsStateWithLifecycle()
    val savedKey by app.store.tomTomApiKey.collectAsStateWithLifecycle()
    val liveTraffic by app.store.liveTrafficEnabled.collectAsStateWithLifecycle()
    var keyDraft by remember(savedKey) { mutableStateOf(savedKey) }

    Column(
        Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Text("Settings", fontSize = 24.sp, fontWeight = FontWeight.Bold)
        Text("MonoBeam 1.0 · Quiet maps that stay out of your way.", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f))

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
                Text("Preview voice and chime")
            }
        }

        // Personal Live Traffic (TomTom API key stored privately on device only)
        SettingsCard("Live traffic (optional)") {
            Text(
                "Paste your personal TomTom API key to enable subtle amber traffic highlights in Normal Mode. Your key stays privately on this device.",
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
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.onSurface.copy(alpha = 0.12f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(Modifier.padding(14.dp)) {
            Text(title, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
            Spacer(Modifier.height(8.dp))
            content()
        }
    }
}
