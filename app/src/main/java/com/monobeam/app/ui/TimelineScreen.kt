package com.monobeam.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.monobeam.app.MonoBeamApp
import com.monobeam.app.data.MonoBeamStrings
import com.monobeam.app.data.SearchResult
import com.monobeam.app.data.TimelineEntry
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

@Composable
fun TimelineScreen(
    app: MonoBeamApp,
    onClose: () -> Unit,
    onNavigateTo: (SearchResult) -> Unit
) {
    val entries by app.timeline.entries.collectAsStateWithLifecycle()
    val tlLang by app.store.appLanguage.collectAsStateWithLifecycle()
    val fuelLogs by app.timeline.fuelLogs.collectAsStateWithLifecycle()
    val enabled by app.timeline.enabled.collectAsStateWithLifecycle()

    var subTab by remember { mutableIntStateOf(0) } // 0=day, 1=trips, 2=insights, 3=places, 4=cities
    var dayOffset by remember { mutableIntStateOf(0) }
    var statusMsg by remember { mutableStateOf<String?>(null) }
    var editingEntry by remember { mutableStateOf<TimelineEntry?>(null) }
    var noteDraft by remember { mutableStateOf("") }
    var showAddFuel by remember { mutableStateOf(false) }
    var odoDraft by remember { mutableStateOf("") }
    var litersDraft by remember { mutableStateOf("") }
    var costDraft by remember { mutableStateOf("") }

    val dayCal = remember(dayOffset) {
        Calendar.getInstance().apply { add(Calendar.DAY_OF_YEAR, dayOffset) }
    }
    val dayKey = remember(dayOffset) { SimpleDateFormat("yyyy-MM-dd", Locale.US).format(dayCal.time) }
    val dayLabel = remember(dayOffset) {
        when (dayOffset) {
            0 -> "today"
            -1 -> "yesterday"
            else -> SimpleDateFormat("EEE, d MMM", Locale.US).format(dayCal.time).lowercase()
        }
    }
    val timeFmt = remember { SimpleDateFormat("HH:mm", Locale.US) }
    val dateFmt = remember { SimpleDateFormat("d MMM · HH:mm", Locale.US) }

    Column(
        Modifier
            .fillMaxSize()
            .background(Color.Black)
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(horizontal = 18.dp, vertical = 12.dp)
    ) {
        // Header (borderless)
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("MONOBEAM · ON-DEVICE", fontSize = 10.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 1.6.sp, color = Color.White.copy(alpha = 0.45f))
                Text(MonoBeamStrings.t(tlLang, "timeline"), fontSize = 44.sp, fontWeight = FontWeight.Light, color = Color.White)
            }
            Text(
                if (enabled) "active" else "paused",
                fontSize = 12.sp,
                fontWeight = FontWeight.Light,
                color = if (enabled) Color.White else Color.White.copy(alpha = 0.45f),
                modifier = Modifier
                    .background(if (enabled) Color(0xFF1A1D22) else Color(0xFF111317), RoundedCornerShape(16.dp))
                    .clickable { app.timeline.setEnabled(!enabled) }
                    .padding(horizontal = 12.dp, vertical = 6.dp)
            )
            Spacer(Modifier.width(8.dp))
            IconButton(onClick = onClose, modifier = Modifier.size(34.dp)) {
                Icon(Icons.Default.Close, "Close", tint = Color.White, modifier = Modifier.size(20.dp))
            }
        }

        // 5-Tab Metro Pivot Strip: day | trips | insights | places | cities
        Row(
            Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(18.dp)
        ) {
            listOf(MonoBeamStrings.t(tlLang, "day"), MonoBeamStrings.t(tlLang, "trips"), MonoBeamStrings.t(tlLang, "insights"), MonoBeamStrings.t(tlLang, "places"), MonoBeamStrings.t(tlLang, "cities")).forEachIndexed { idx, label ->
                val sel = subTab == idx
                Text(
                    label,
                    fontSize = 18.sp,
                    fontWeight = if (sel) FontWeight.Normal else FontWeight.Light,
                    color = if (sel) Color.White else Color.White.copy(alpha = 0.38f),
                    modifier = Modifier.clickable { subTab = idx }
                )
            }
        }

        if (statusMsg != null) {
            Text(
                statusMsg ?: "",
                fontSize = 12.sp,
                fontWeight = FontWeight.Light,
                color = Color.White.copy(alpha = 0.78f),
                modifier = Modifier.padding(bottom = 8.dp)
            )
        }

        when (subTab) {
            0 -> {
                val dayItems = remember(entries, dayKey) {
                    val df = SimpleDateFormat("yyyy-MM-dd", Locale.US)
                    entries.filter { df.format(Date(it.startMs)) == dayKey }
                }
                Row(
                    Modifier.fillMaxWidth().padding(vertical = 6.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("‹ prev", fontSize = 14.sp, fontWeight = FontWeight.Light, color = Color.White.copy(alpha = 0.72f), modifier = Modifier.clickable { dayOffset-- }.padding(6.dp))
                    Text(dayLabel, fontSize = 17.sp, fontWeight = FontWeight.Light, color = Color.White)
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (dayItems.isNotEmpty()) {
                            Text(
                                "clear day",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Light,
                                color = Color.White.copy(alpha = 0.55f),
                                modifier = Modifier.clickable {
                                    val n = app.timeline.deleteDay(dayKey)
                                    statusMsg = "Deleted $n item(s) from $dayLabel"
                                }
                            )
                        }
                        Text("next ›", fontSize = 14.sp, fontWeight = FontWeight.Light, color = if (dayOffset < 0) Color.White.copy(alpha = 0.72f) else Color.White.copy(alpha = 0.25f), modifier = Modifier.clickable(enabled = dayOffset < 0) { dayOffset++ }.padding(6.dp))
                    }
                }
                if (dayItems.isEmpty()) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.CenterStart) {
                        Text(
                            if (enabled) "no trips logged on $dayLabel yet.\ncompleted navigations appear here automatically—100% private on this phone."
                            else "timeline is paused. tap 'paused' above to resume private local logging.",
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Light,
                            lineHeight = 22.sp,
                            color = Color.White.copy(alpha = 0.5f)
                        )
                    }
                } else {
                    LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxSize()) {
                        items(dayItems, key = { it.id }) { e ->
                            TimelineCard(
                                entry = e,
                                timeText = "${timeFmt.format(Date(e.startMs))} – ${timeFmt.format(Date(e.endMs))}",
                                onRoute = { onNavigateTo(SearchResult(e.placeName, e.cityName, e.lat, e.lon)) },
                                onEditNote = { editingEntry = e; noteDraft = e.note },
                                onDelete = { app.timeline.deleteEntry(e.id) }
                            )
                        }
                    }
                }
            }
            1 -> {
                if (entries.isEmpty()) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.CenterStart) {
                        Text("no trips recorded yet.", fontSize = 15.sp, fontWeight = FontWeight.Light, color = Color.White.copy(alpha = 0.5f))
                    }
                } else {
                    LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxSize()) {
                        items(entries, key = { it.id }) { e ->
                            TimelineCard(
                                entry = e,
                                timeText = dateFmt.format(Date(e.startMs)),
                                onRoute = { onNavigateTo(SearchResult(e.placeName, e.cityName, e.lat, e.lon)) },
                                onEditNote = { editingEntry = e; noteDraft = e.note },
                                onDelete = { app.timeline.deleteEntry(e.id) }
                            )
                        }
                    }
                }
            }
            2 -> {
                val driveKm = entries.filter { it.mode == "DRIVE" }.sumOf { it.distanceKm }
                val bikeKm = entries.filter { it.mode == "BIKE" }.sumOf { it.distanceKm }
                val walkKm = entries.filter { it.mode == "WALK" }.sumOf { it.distanceKm }
                val totalMin = entries.sumOf { it.durationMin }
                val oledMin = entries.sumOf { it.oledMinutes }

                // Real Odometer Fuel Logbook analytics
                val sortedFuel = remember(fuelLogs) { fuelLogs.sortedBy { it.odometerKm } }
                val totalLiters = remember(sortedFuel) { sortedFuel.sumOf { it.liters } }
                val totalSpend = remember(sortedFuel) { sortedFuel.sumOf { it.totalCostInr } }
                val odoSpan = if (sortedFuel.size >= 2) (sortedFuel.last().odometerKm - sortedFuel.first().odometerKm).coerceAtLeast(0.0) else 0.0
                val consumedLiters = if (sortedFuel.size >= 2) sortedFuel.drop(1).sumOf { it.liters } else 0.0
                val avgKmPerL = if (odoSpan > 0.0 && consumedLiters > 0.0) odoSpan / consumedLiters else 0.0
                val costPerKm = if (odoSpan > 0.0 && sortedFuel.size >= 2) sortedFuel.drop(1).sumOf { it.totalCostInr } / odoSpan else 0.0
                val monthsSpan = if (sortedFuel.size >= 2) {
                    val spanMs = (sortedFuel.last().timestampMs - sortedFuel.first().timestampMs).coerceAtLeast(1L)
                    (spanMs / (30.0 * 24.0 * 3600.0 * 1000.0)).coerceAtLeast(1.0)
                } else 1.0
                val avgMonthlyCost = totalSpend / monthsSpan

                LazyColumn(verticalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxSize()) {
                    item {
                        Column(Modifier.fillMaxWidth().background(Color(0xFF0E1014)).padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text("TOTAL DISTANCE & TIME", fontSize = 10.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 1.4.sp, color = Color.White.copy(alpha = 0.45f))
                            Text(String.format(Locale.US, "%.1f km · %d hr %d min", driveKm + bikeKm + walkKm, totalMin / 60, totalMin % 60), fontSize = 24.sp, fontWeight = FontWeight.Light, color = Color.White)
                            Text(String.format(Locale.US, "drive %.1f km · bike %.1f km · walk %.1f km · ~%d min OLED saved", driveKm, bikeKm, walkKm, oledMin), fontSize = 12.sp, fontWeight = FontWeight.Light, color = Color.White.copy(alpha = 0.6f))
                        }
                    }
                    item {
                        Column(Modifier.fillMaxWidth().background(Color(0xFF0E1014)).padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                Text("FUEL LOGBOOK", fontSize = 10.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 1.4.sp, color = Color.White.copy(alpha = 0.45f), modifier = Modifier.weight(1f))
                                Text(
                                    "+ add fill-up",
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Normal,
                                    color = Color.Black,
                                    modifier = Modifier
                                        .background(Color.White)
                                        .clickable { showAddFuel = true }
                                        .padding(horizontal = 10.dp, vertical = 5.dp)
                                )
                            }
                            if (fuelLogs.isEmpty()) {
                                Text("log odometer km, liters & cost to track real km/L and monthly spend.", fontSize = 13.sp, fontWeight = FontWeight.Light, color = Color.White.copy(alpha = 0.58f))
                            } else {
                                Text(
                                    if (avgKmPerL > 0.0) String.format(Locale.US, "%.1f km/L avg · ₹%.2f/km · ₹%.0f/mo", avgKmPerL, costPerKm, avgMonthlyCost)
                                    else String.format(Locale.US, "%.1f L logged · ₹%.0f total (add 1 more fill-up for km/L)", totalLiters, totalSpend),
                                    fontSize = 16.sp,
                                    fontWeight = FontWeight.Light,
                                    color = Color.White
                                )
                                fuelLogs.take(5).forEach { f ->
                                    Row(Modifier.fillMaxWidth().padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                                        Text(
                                            String.format(Locale.US, "%.0f km · %.2f L · ₹%.0f", f.odometerKm, f.liters, f.totalCostInr),
                                            fontSize = 13.sp,
                                            fontWeight = FontWeight.Light,
                                            color = Color.White.copy(alpha = 0.72f),
                                            modifier = Modifier.weight(1f)
                                        )
                                        IconButton(onClick = { app.timeline.deleteFuelFillUp(f.id) }, modifier = Modifier.size(24.dp)) {
                                            Icon(Icons.Default.Delete, "Delete fill-up", tint = Color.White.copy(alpha = 0.4f), modifier = Modifier.size(15.dp))
                                        }
                                    }
                                }
                            }
                        }
                    }
                    item {
                        Column(Modifier.fillMaxWidth().background(Color(0xFF0E1014)).padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Text("MANUAL PRIVACY & BACKUP", fontSize = 10.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 1.4.sp, color = Color.White.copy(alpha = 0.45f))
                            Text("manual cleanup only · 100% stored on this phone", fontSize = 12.sp, fontWeight = FontWeight.Light, color = Color.White.copy(alpha = 0.52f))
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                                Box(
                                    contentAlignment = Alignment.Center,
                                    modifier = Modifier.weight(1f).background(Color(0xFF1A1D22)).clickable {
                                        val n = app.timeline.manualDeleteOlderThan(3)
                                        statusMsg = "Deleted $n item(s) older than 3 months"
                                    }.padding(vertical = 9.dp)
                                ) { Text("delete > 3 mo", fontSize = 12.sp, fontWeight = FontWeight.Light, color = Color.White) }
                                Box(
                                    contentAlignment = Alignment.Center,
                                    modifier = Modifier.weight(1f).background(Color(0xFF1A1D22)).clickable {
                                        val n = app.timeline.manualDeleteOlderThan(12)
                                        statusMsg = "Deleted $n item(s) older than 12 months"
                                    }.padding(vertical = 9.dp)
                                ) { Text("delete > 12 mo", fontSize = 12.sp, fontWeight = FontWeight.Light, color = Color.White) }
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                                Box(
                                    contentAlignment = Alignment.Center,
                                    modifier = Modifier.weight(1f).background(Color(0xFF1A1D22)).clickable { statusMsg = app.timeline.exportToDownloads("gpx") }.padding(vertical = 9.dp)
                                ) { Text("export GPX", fontSize = 12.sp, fontWeight = FontWeight.Light, color = Color.White) }
                                Box(
                                    contentAlignment = Alignment.Center,
                                    modifier = Modifier.weight(1f).background(Color(0xFF1A1D22)).clickable { statusMsg = app.timeline.exportToDownloads("json") }.padding(vertical = 9.dp)
                                ) { Text("export JSON", fontSize = 12.sp, fontWeight = FontWeight.Light, color = Color.White) }
                            }
                        }
                    }
                }
            }
            3 -> {
                val grouped = remember(entries) { entries.groupBy { it.placeName.lowercase() }.values.sortedByDescending { it.size } }
                if (grouped.isEmpty()) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.CenterStart) {
                        Text("no visited places yet.", fontSize = 15.sp, fontWeight = FontWeight.Light, color = Color.White.copy(alpha = 0.5f))
                    }
                } else {
                    LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxSize()) {
                        items(grouped) { grp ->
                            val first = grp.first()
                            Row(
                                Modifier.fillMaxWidth().background(Color(0xFF0E1014)).clickable { onNavigateTo(SearchResult(first.placeName, first.cityName, first.lat, first.lon)) }.padding(14.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(Modifier.weight(1f)) {
                                    Text(first.placeName, fontSize = 17.sp, fontWeight = FontWeight.Light, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text("${grp.size} visit(s) · ${first.cityName}", fontSize = 12.sp, fontWeight = FontWeight.Light, color = Color.White.copy(alpha = 0.55f))
                                }
                            }
                        }
                    }
                }
            }
            4 -> {
                val cities = remember(entries) { entries.filter { it.cityName.isNotBlank() }.groupBy { it.cityName.lowercase() }.values.sortedByDescending { it.size } }
                if (cities.isEmpty()) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.CenterStart) {
                        Text("no visited cities yet.", fontSize = 15.sp, fontWeight = FontWeight.Light, color = Color.White.copy(alpha = 0.5f))
                    }
                } else {
                    LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxSize()) {
                        items(cities) { grp ->
                            val first = grp.first()
                            val km = grp.sumOf { it.distanceKm }
                            Row(
                                Modifier.fillMaxWidth().background(Color(0xFF0E1014)).clickable { onNavigateTo(SearchResult(first.cityName, "Visited city", first.lat, first.lon)) }.padding(14.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(Modifier.weight(1f)) {
                                    Text(first.cityName, fontSize = 18.sp, fontWeight = FontWeight.Light, color = Color.White)
                                    Text(String.format(Locale.US, "%d trip(s) · %.1f km logged", grp.size, km), fontSize = 12.sp, fontWeight = FontWeight.Light, color = Color.White.copy(alpha = 0.55f))
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    // Add Fill-Up Modal (Odometer km + Liters + ₹ Cost)
    if (showAddFuel) {
        Box(
            Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.82f)).clickable { showAddFuel = false },
            contentAlignment = Alignment.Center
        ) {
            Column(
                Modifier.padding(24.dp).fillMaxWidth().background(Color(0xFF0E1014)).clickable(enabled = false) {}.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text("add fuel fill-up", fontSize = 18.sp, fontWeight = FontWeight.Light, color = Color.White)
                OutlinedTextField(value = odoDraft, onValueChange = { odoDraft = it }, placeholder = { Text("odometer reading (km), e.g. 14520", fontSize = 13.sp) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = litersDraft, onValueChange = { litersDraft = it }, placeholder = { Text("fuel added (liters), e.g. 8.5", fontSize = 13.sp) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = costDraft, onValueChange = { costDraft = it }, placeholder = { Text("total fuel cost (₹), e.g. 892", fontSize = 13.sp) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    MetroFlatButton(label = "save fill-up", primary = true, onClick = {
                        val o = odoDraft.toDoubleOrNull() ?: 0.0
                        val l = litersDraft.toDoubleOrNull() ?: 0.0
                        val c = costDraft.toDoubleOrNull() ?: 0.0
                        if (o > 0.0 && l > 0.0 && c > 0.0) {
                            app.timeline.addFuelFillUp(o, l, c)
                            odoDraft = ""; litersDraft = ""; costDraft = ""
                            showAddFuel = false
                        }
                    })
                    MetroFlatButton(label = "cancel", onClick = { showAddFuel = false })
                }
            }
        }
    }

    // Quick Note Editor Modal
    val ed = editingEntry
    if (ed != null) {
        Box(
            Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.82f)).clickable { editingEntry = null },
            contentAlignment = Alignment.Center
        ) {
            Column(
                Modifier.padding(24.dp).fillMaxWidth().background(Color(0xFF0E1014)).clickable(enabled = false) {}.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text("note for ${ed.placeName.lowercase()}", fontSize = 16.sp, fontWeight = FontWeight.Light, color = Color.White)
                OutlinedTextField(value = noteDraft, onValueChange = { noteDraft = it }, placeholder = { Text("e.g. good dhaba, clean parking", fontSize = 13.sp) }, modifier = Modifier.fillMaxWidth())
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    MetroFlatButton(label = "save note", primary = true, onClick = {
                        app.timeline.updateNote(ed.id, noteDraft)
                        editingEntry = null
                    })
                    MetroFlatButton(label = "cancel", onClick = { editingEntry = null })
                }
            }
        }
    }
}

@Composable
private fun TimelineCard(
    entry: TimelineEntry,
    timeText: String,
    onRoute: () -> Unit,
    onEditNote: () -> Unit,
    onDelete: () -> Unit
) {
    Column(
        Modifier.fillMaxWidth().background(Color(0xFF0E1014)).clickable { onRoute() }.padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(entry.placeName, fontSize = 17.sp, fontWeight = FontWeight.Light, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            IconButton(onClick = onEditNote, modifier = Modifier.size(28.dp)) {
                Icon(Icons.Default.Edit, "Note", tint = Color.White.copy(alpha = 0.55f), modifier = Modifier.size(16.dp))
            }
            IconButton(onClick = onDelete, modifier = Modifier.size(28.dp)) {
                Icon(Icons.Default.Delete, "Delete", tint = Color.White.copy(alpha = 0.45f), modifier = Modifier.size(16.dp))
            }
        }
        Text(entry.summary, fontSize = 13.sp, fontWeight = FontWeight.Light, color = Color.White.copy(alpha = 0.78f))
        Text(timeText, fontSize = 11.sp, fontWeight = FontWeight.Light, color = Color.White.copy(alpha = 0.48f))
        if (entry.note.isNotBlank()) {
            Text("“${entry.note}”", fontSize = 12.sp, fontWeight = FontWeight.Light, color = Color.White.copy(alpha = 0.68f))
        }
    }
}
