package com.monobeam.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.monobeam.app.MonoBeamApp
import com.monobeam.app.nav.WearSyncManager
import com.monobeam.app.audio.MonoChime
import com.monobeam.app.data.MapTheme
import com.monobeam.app.data.VoiceMode
import kotlin.math.roundToInt

@Composable
fun SettingsScreen(app: MonoBeamApp, onNextTab: () -> Unit = {}) {
    val mapTheme by app.store.mapTheme.collectAsStateWithLifecycle()
    val voiceMode by app.store.voiceMode.collectAsStateWithLifecycle()
    val watchVoiceWhenLocked by app.store.watchVoiceWhenLocked.collectAsStateWithLifecycle()
    val useImperial by app.store.useImperial.collectAsStateWithLifecycle()
    val speedWarning by app.store.speedWarningEnabled.collectAsStateWithLifecycle()
    val speedLimitKmh by app.store.speedLimitKmh.collectAsStateWithLifecycle()
    val savedKey by app.store.tomTomApiKey.collectAsStateWithLifecycle()
    val savedRoom by app.store.syncRoomCode.collectAsStateWithLifecycle()
    var roomDraft by remember(savedRoom) { mutableStateOf(savedRoom) }
    val ctx = LocalContext.current
    val liveTraffic by app.store.liveTrafficEnabled.collectAsStateWithLifecycle()
    var keyDraft by remember(savedKey) { mutableStateOf(savedKey) }

    Column(
        Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 22.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp)
    ) {
        MetroPivotHeader(
            activeTitle = "settings",
            nextTitle = "map",
            onNextClick = onNextTab
        )
        Text(
            "quiet monochrome maps built for clarity and battery.",
            fontSize = 13.sp,
            fontWeight = FontWeight.Light,
            color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.58f)
        )

        // MAP APPEARANCE
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            MetroSectionLabel("map appearance")
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("dark monochrome", fontSize = 18.sp, fontWeight = FontWeight.Normal)
                    Text("pure emissive black and crisp paper light", fontSize = 12.sp, fontWeight = FontWeight.Light, color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.58f))
                }
                MetroSwitch(
                    checked = mapTheme == MapTheme.DARK_MONO,
                    onCheckedChange = { app.store.toggleMapTheme() }
                )
            }
        }

        // UNITS AND SPEED ALERTS
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            MetroSectionLabel("units and speed alerts")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                MetroSegmentedOption(
                    label = "kilometers (km/h)",
                    selected = !useImperial,
                    onClick = { app.store.setUseImperial(false) },
                    modifier = Modifier.weight(1f)
                )
                MetroSegmentedOption(
                    label = "miles (mph)",
                    selected = useImperial,
                    onClick = { app.store.setUseImperial(true) },
                    modifier = Modifier.weight(1f)
                )
            }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("speed limit alert", fontSize = 18.sp, fontWeight = FontWeight.Normal)
                    val dispLim = if (useImperial) "${(speedLimitKmh * 0.621371).roundToInt()} mph" else "$speedLimitKmh km/h"
                    Text("highlight speed above $dispLim", fontSize = 12.sp, fontWeight = FontWeight.Light, color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.58f))
                }
                MetroSwitch(
                    checked = speedWarning,
                    onCheckedChange = { app.store.setSpeedWarningEnabled(it) }
                )
            }
            if (speedWarning) {
                Slider(
                    value = speedLimitKmh.toFloat(),
                    onValueChange = { app.store.setSpeedLimitKmh(it.roundToInt()) },
                    valueRange = 40f..140f,
                    steps = 9,
                    colors = SliderDefaults.colors(
                        thumbColor = MaterialTheme.colorScheme.primary,
                        activeTrackColor = MaterialTheme.colorScheme.primary,
                        inactiveTrackColor = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.2f),
                        activeTickColor = Color.Transparent,
                        inactiveTickColor = Color.Transparent
                    )
                )
            }
        }

        // VOICE AND CHIMES
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            MetroSectionLabel("voice and chimes")
            VoiceMode.entries.forEach { mode ->
                val sel = voiceMode == mode
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clickable { app.store.setVoiceMode(mode) }
                        .padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        Modifier
                            .size(10.dp)
                            .background(
                                if (sel) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onBackground.copy(alpha = 0.2f),
                                RoundedCornerShape(0.dp)
                            )
                    )
                    Spacer(Modifier.width(12.dp))
                    Text(
                        mode.label.lowercase(),
                        fontSize = 17.sp,
                        fontWeight = if (sel) FontWeight.SemiBold else FontWeight.Light,
                        color = if (sel) MaterialTheme.colorScheme.onBackground else MaterialTheme.colorScheme.onBackground.copy(alpha = 0.58f)
                    )
                }
            }
            MetroFlatButton(
                label = "preview chime then voice",
                onClick = { app.audio.speak("All set. MonoBeam is ready.", MonoChime.ROUTE_READY) }
            )
            Spacer(Modifier.height(4.dp))
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("watch-only voice when locked", fontSize = 18.sp, fontWeight = FontWeight.Normal)
                    Text("speak turns on watch when phone screen is off", fontSize = 12.sp, fontWeight = FontWeight.Light, color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.58f))
                }
                MetroSwitch(
                    checked = watchVoiceWhenLocked,
                    onCheckedChange = { app.store.setWatchVoiceWhenLocked(it) }
                )
            }
        }

        // LIVE TRAFFIC
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            MetroSectionLabel("live amber-gold traffic")
            Text(
                "add your free TomTom API key to display real-time amber-gold slowdowns on phone and watch.",
                fontSize = 12.sp,
                fontWeight = FontWeight.Light,
                color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.6f)
            )
            OutlinedTextField(
                value = keyDraft,
                onValueChange = { keyDraft = it },
                placeholder = { Text("paste TomTom API key", fontSize = 13.sp) },
                singleLine = true,
                shape = RoundedCornerShape(0.dp),
                modifier = Modifier.fillMaxWidth()
            )
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                MetroFlatButton(
                    label = "save key",
                    primary = true,
                    onClick = { app.store.setTomTomApiKey(keyDraft) }
                )
                MetroSwitch(
                    checked = liveTraffic,
                    onCheckedChange = { app.store.setLiveTrafficEnabled(it) }
                )
            }
        }


        // 3-DEVICE SYNC ROOM (Android + Wear OS + Windows 10 Mobile)
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            MetroSectionLabel("3-device sync room")
            Text(
                "enter the same short private room code on Android and Windows 10 Mobile (Wear OS syncs automatically) to hand off active trips between devices.",
                fontSize = 12.sp,
                fontWeight = FontWeight.Light,
                color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.6f)
            )
            OutlinedTextField(
                value = roomDraft,
                onValueChange = { roomDraft = it },
                placeholder = { Text("e.g. makarand99", fontSize = 13.sp) },
                singleLine = true,
                shape = RoundedCornerShape(0.dp),
                modifier = Modifier.fillMaxWidth()
            )
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                MetroFlatButton(
                    label = "save room",
                    primary = true,
                    onClick = {
                        app.store.setSyncRoomCode(roomDraft)
                        WearSyncManager.sendSyncRoom(ctx, app.store.syncRoomCode.value)
                    }
                )
                Text(
                    if (savedRoom.isNotBlank()) "active: $savedRoom" else "not set",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Light,
                    color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.55f)
                )
            }
        }

        Spacer(Modifier.height(28.dp))
    }
}
