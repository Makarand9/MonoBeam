package com.monobeam.app.ui
import com.monobeam.app.bt.LumiaBluetoothBridgeService
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.compose.rememberLauncherForActivityResult
import android.os.Build
import android.Manifest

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
import com.monobeam.app.data.DrivingDynamicsEngine
import com.monobeam.app.data.MapTheme
import com.monobeam.app.data.MonoBeamStrings
import com.monobeam.app.data.VoiceMode
import java.util.Locale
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
    val appLanguage by app.store.appLanguage.collectAsStateWithLifecycle()
    val keepScreenMode by app.store.keepScreenOnMode.collectAsStateWithLifecycle()
    val dynamics by app.drivingDynamics.snapshot.collectAsStateWithLifecycle()
    var showLanguagePicker by remember { mutableStateOf(false) }
    var langQuery by remember { mutableStateOf("") }

    Column(
        Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 22.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp)
    ) {
        MetroPivotHeader(
            activeTitle = MonoBeamStrings.t(appLanguage, "settings"),
            nextTitle = MonoBeamStrings.t(appLanguage, "map"),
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
                placeholder = { Text("enter TomTom API key", fontSize = 13.sp) },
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


        // KEEP SCREEN ON DURING NAVIGATION (3-mode)
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            MetroSectionLabel("keep screen on")
            Text(
                "oled mode only saves ~2.5x battery with 60s anti-burn-in pixel shift.",
                fontSize = 12.sp,
                fontWeight = FontWeight.Light,
                color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.58f)
            )
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                listOf(0 to "oled only", 1 to "always nav", 2 to "system").forEach { (mIdx, mLabel) ->
                    val sel = keepScreenMode == mIdx
                    Text(
                        mLabel,
                        fontSize = 13.sp,
                        fontWeight = if (sel) FontWeight.SemiBold else FontWeight.Light,
                        color = if (sel) Color(0xFFFFB000) else MaterialTheme.colorScheme.onBackground.copy(alpha = 0.72f),
                        modifier = Modifier
                            .clickable { app.store.setKeepScreenOnMode(mIdx) }
                            .padding(vertical = 6.dp, horizontal = 4.dp)
                    )
                }
            }
        }

        // 3-DEVICE SYNC ROOM (Android + Wear OS + Windows 10 Mobile)
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            MetroSectionLabel(MonoBeamStrings.t(appLanguage, "sync_room"))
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

        // WORLD LANGUAGE (Map labels, Voice TTS, Routing instructions)
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            MetroSectionLabel(MonoBeamStrings.t(appLanguage, "language"))
            val activeLangObj = DrivingDynamicsEngine.WORLD_LANGUAGES.firstOrNull { it.code == appLanguage }
                ?: DrivingDynamicsEngine.WORLD_LANGUAGES.first()
            Row(
                Modifier
                    .fillMaxWidth()
                    .clickable { showLanguagePicker = !showLanguagePicker }
                    .padding(vertical = 6.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(
                        activeLangObj.nativeLabel,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Normal,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                    Text(
                        "${activeLangObj.englishName} · map labels, voice & routing",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Light,
                        color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.58f)
                    )
                }
                Text(
                    if (showLanguagePicker) "hide" else "change",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                    color = Color(0xFFFFB000)
                )
            }
            if (showLanguagePicker) {
                OutlinedTextField(
                    value = langQuery,
                    onValueChange = { langQuery = it },
                    placeholder = { Text("search 30 world languages", fontSize = 13.sp) },
                    singleLine = true,
                    shape = RoundedCornerShape(0.dp),
                    modifier = Modifier.fillMaxWidth()
                )
                val q = langQuery.trim().lowercase()
                val filteredLangs = DrivingDynamicsEngine.WORLD_LANGUAGES.filter {
                    q.isBlank() || it.englishName.lowercase().contains(q) || it.nativeLabel.lowercase().contains(q) || it.code.lowercase().contains(q)
                }
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    filteredLangs.forEach { lang ->
                        val selected = lang.code == appLanguage
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clickable {
                                    app.store.setAppLanguage(lang.code)
                                    showLanguagePicker = false
                                    langQuery = ""
                                }
                                .padding(vertical = 7.dp, horizontal = 4.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                "${lang.nativeLabel}  (${lang.englishName})",
                                fontSize = 13.sp,
                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Light,
                                color = if (selected) Color(0xFFFFB000) else MaterialTheme.colorScheme.onBackground
                            )
                            if (selected) {
                                Text("active", fontSize = 11.sp, color = Color(0xFFFFB000))
                            }
                        }
                    }
                }
            }
        }

        // DRIVING DYNAMICS (Quiet read-only self-learning ETA telemetry — separate from Timeline)
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            MetroSectionLabel(MonoBeamStrings.t(appLanguage, "driving_dynamics"))
            Text(
                "on-device pace model learned from your real car & bike drives (day/night, stops & ghat climbs). syncs privately across your 3 devices.",
                fontSize = 12.sp,
                fontWeight = FontWeight.Light,
                color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.58f)
            )
            val carDayAvg = (dynamics.carDayHwy + dynamics.carDayCity) / 2.0
            val carNightAvg = (dynamics.carNightHwy + dynamics.carNightCity) / 2.0
            val bikeDayAvg = (dynamics.bikeDayHwy + dynamics.bikeDayCity) / 2.0
            val bikeNightAvg = (dynamics.bikeNightHwy + dynamics.bikeNightCity) / 2.0
            val stopPct = (dynamics.stopRatio * 100.0).roundToInt()
            val statusText = if (dynamics.samplesCount < 15) "calibrating (${dynamics.samplesCount} pts)" else "learned (${dynamics.completedTrips} trips)"
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    "status · $statusText",
                    fontSize = 13.sp,
                    color = Color(0xFFFFB000)
                )
                Text(
                    String.format(Locale.US, "car pace · day %.2fx · night %.2fx", carDayAvg, carNightAvg),
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Light,
                    color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.85f)
                )
                Text(
                    String.format(Locale.US, "bike pace · day %.2fx · night %.2fx", bikeDayAvg, bikeNightAvg),
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Light,
                    color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.85f)
                )
                Text(
                    String.format(Locale.US, "stop pressure · %d%% · climbed ▲ %d m", stopPct, dynamics.totalElevationGainM),
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Light,
                    color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.85f)
                )
                if (dynamics.completedTrips > 0) {
                    Text(
                        String.format(Locale.US, "eta accuracy · ±%.1f min avg", dynamics.avgEtaErrorMin),
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Light,
                        color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.65f)
                    )
                }
            }
            MetroFlatButton(
                label = MonoBeamStrings.t(appLanguage, "reset_dynamics"),
                primary = false,
                onClick = { app.drivingDynamics.reset() }
            )
        }


        // UNIVERSAL BLUETOOTH BRIDGE (ANY LUMIA / W10M)
        run {
            val ctx = LocalContext.current
            val btState = LumiaBluetoothBridgeService.state.collectAsState().value
            val btPermLauncher = rememberLauncherForActivityResult(
                ActivityResultContracts.RequestPermission()
            ) { granted ->
                if (granted) LumiaBluetoothBridgeService.start(ctx)
            }
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    "UNIVERSAL BLUETOOTH BRIDGE",
                    fontSize = 11.sp,
                    letterSpacing = 1.4.sp,
                    color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.55f)
                )
                Text(
                    "shares this phone's internet with any paired Lumia running MonoBeam over Bluetooth RFCOMM — supports search, routing, live tiles & offline maps with zero Wi-Fi or SIM.",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Light,
                    color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.65f)
                )
                Text(
                    "status · ${btState.statusMessage}",
                    fontSize = 13.sp,
                    color = Color(0xFFFFB000)
                )
                MetroFlatButton(
                    label = if (btState.running) "stop bluetooth bridge" else "start bluetooth bridge",
                    primary = !btState.running,
                    onClick = {
                        if (btState.running) {
                            LumiaBluetoothBridgeService.stop(ctx)
                        } else {
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && !LumiaBluetoothBridgeService.hasBluetoothPermission(ctx)) {
                                btPermLauncher.launch(Manifest.permission.BLUETOOTH_CONNECT)
                            } else {
                                LumiaBluetoothBridgeService.start(ctx)
                            }
                        }
                    }
                )
            }
        }

        Spacer(Modifier.height(28.dp))
    }
}
