package com.monobeam.app.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Work
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.monobeam.app.MonoBeamApp
import com.monobeam.app.data.SavedPlace
import com.monobeam.app.nav.WearSyncManager

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun SavedPlacesScreen(
    app: MonoBeamApp,
    onNextTab: () -> Unit = {},
    onOpenTimeline: () -> Unit = {},
    onSelect: (SavedPlace) -> Unit
) {
    val context = LocalContext.current
    val places by app.store.savedPlaces.collectAsStateWithLifecycle()
    val homePlace by app.store.homePlace.collectAsStateWithLifecycle()
    val workPlace by app.store.workPlace.collectAsStateWithLifecycle()
    val navState by app.navController.state.collectAsStateWithLifecycle()

    Column(
        Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .padding(horizontal = 22.dp, vertical = 14.dp)
    ) {
        MetroPivotHeader(
            activeTitle = "saved",
            nextTitle = "settings",
            onNextClick = onNextTab
        )
        Spacer(Modifier.height(14.dp))

        // Dedicated Home & Work shortcuts (tap to navigate, hold to save current location)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Surface(
                shape = RoundedCornerShape(4.dp),
                color = MaterialTheme.colorScheme.surface,
                contentColor = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier
                    .weight(1f)
                    .combinedClickable(
                        onClick = { homePlace?.let { onSelect(it) } },
                        onLongClick = {
                            val loc = navState.currentLocation ?: return@combinedClickable
                            val p = SavedPlace("home", "Home", String.format("%.4f, %.4f", loc.lat, loc.lon), loc.lat, loc.lon)
                            app.store.setHomePlace(p)
                            WearSyncManager.sendHomeWork(context, p, app.store.workPlace.value)
                        }
                    )
            ) {
                Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.Home, "Home", modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text("home", fontSize = 15.sp, fontWeight = FontWeight.Light)
                        Text(
                            homePlace?.name?.lowercase() ?: "hold to set here",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Light,
                            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.52f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            Surface(
                shape = RoundedCornerShape(4.dp),
                color = MaterialTheme.colorScheme.surface,
                contentColor = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier
                    .weight(1f)
                    .combinedClickable(
                        onClick = { workPlace?.let { onSelect(it) } },
                        onLongClick = {
                            val loc = navState.currentLocation ?: return@combinedClickable
                            val p = SavedPlace("work", "Work", String.format("%.4f, %.4f", loc.lat, loc.lon), loc.lat, loc.lon)
                            app.store.setWorkPlace(p)
                            WearSyncManager.sendHomeWork(context, app.store.homePlace.value, p)
                        }
                    )
            ) {
                Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.Work, "Work", modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text("work", fontSize = 15.sp, fontWeight = FontWeight.Light)
                        Text(
                            workPlace?.name?.lowercase() ?: "hold to set here",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Light,
                            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.52f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }

        Spacer(Modifier.height(10.dp))

        // 1-tap On-Device MonoBeam Timeline button
        Surface(
            onClick = onOpenTimeline,
            shape = RoundedCornerShape(4.dp),
            color = MaterialTheme.colorScheme.surface,
            contentColor = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(Modifier.padding(horizontal = 14.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("timeline", fontSize = 16.sp, fontWeight = FontWeight.Light)
                    Text("your private on-device trips, insights, places & cities", fontSize = 11.sp, fontWeight = FontWeight.Light, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.52f))
                }
                Text("›", fontSize = 20.sp, fontWeight = FontWeight.Light, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.55f))
            }
        }

        Spacer(Modifier.height(14.dp))

        if (places.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.CenterStart) {
                Text(
                    "press and hold anywhere on the map to save a spot, or set home and work.",
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Light,
                    lineHeight = 22.sp,
                    color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.55f)
                )
            }
        } else {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                items(places, key = { it.id }) { place ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onSelect(place) }
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(place.name, fontWeight = FontWeight.Light, fontSize = 20.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            if (place.subtitle.isNotBlank()) {
                                Text(place.subtitle, fontSize = 13.sp, fontWeight = FontWeight.Light, color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.55f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                        IconButton(onClick = { app.store.removePlace(place.id) }) {
                            Icon(Icons.Default.Close, "Remove", tint = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.5f), modifier = Modifier.size(18.dp))
                        }
                    }
                }
            }
        }
    }
}
