package com.monobeam.app.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Update
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.monobeam.app.MonoBeamApp
import kotlinx.coroutines.launch

@Composable
fun OfflineMapsScreen(app: MonoBeamApp) {
    val packs by app.packManager.packs.collectAsStateWithLifecycle()
    val loading by app.packManager.loadingCatalogue.collectAsStateWithLifecycle()
    val status by app.packManager.catalogueStatus.collectAsStateWithLifecycle()
    val autoUpdate by app.store.autoUpdateWifiOnly.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var filter by remember { mutableStateOf("") }

    LaunchedEffect(Unit) {
        if (packs.isEmpty()) app.packManager.refreshCatalogue()
    }

    val filtered = remember(packs, filter) {
        if (filter.isBlank()) packs
        else packs.filter { it.displayName.contains(filter.trim(), ignoreCase = true) }
    }

    Column(
        Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .padding(horizontal = 16.dp, vertical = 12.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Offline maps", fontSize = 24.sp, fontWeight = FontWeight.Bold)
                Text(status, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f))
            }
            IconButton(onClick = { scope.launch { app.packManager.refreshCatalogue() } }) {
                Icon(Icons.Default.Refresh, "Refresh catalogue")
            }
        }

        Spacer(Modifier.height(10.dp))

        // Auto-update Wi-Fi only toggle
        Surface(
            shape = RoundedCornerShape(14.dp),
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.onSurface.copy(alpha = 0.12f))
        ) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f)) {
                    Text("Update offline maps automatically", fontWeight = FontWeight.Medium, fontSize = 14.sp)
                    Text("Wi-Fi only · updates only areas you downloaded", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.65f))
                }
                Switch(
                    checked = autoUpdate,
                    onCheckedChange = {
                        app.store.setAutoUpdateWifiOnly(it)
                        app.packManager.scheduleAutoUpdates(it)
                    }
                )
            }
        }

        Spacer(Modifier.height(10.dp))

        OutlinedTextField(
            value = filter,
            onValueChange = { filter = it },
            placeholder = { Text("Search state or region") },
            singleLine = true,
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier.fillMaxWidth()
        )

        Spacer(Modifier.height(10.dp))

        if (loading && packs.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    CircularProgressIndicator()
                    Spacer(Modifier.height(12.dp))
                    Text("Getting the catalogue ready — just a moment", fontSize = 14.sp)
                }
            }
        } else {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                items(filtered, key = { it.slug }) { pack ->
                    val totalMb = (pack.tilesSizeBytes + pack.routingSizeBytes) / (1024.0 * 1024.0)
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surface,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.onSurface.copy(alpha = 0.12f))
                    ) {
                        Column(Modifier.fillMaxWidth().padding(14.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text(pack.displayName, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                                    Text(
                                        String.format("%.1f MB · %s", totalMb, pack.updatedAt.ifBlank { "OSM" }),
                                        fontSize = 12.sp,
                                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.65f)
                                    )
                                }
                                if (pack.downloading) {
                                    Text("${(pack.progress * 100).toInt()}%", fontWeight = FontWeight.Bold, fontSize = 13.sp)
                                } else if (pack.downloaded) {
                                    if (pack.updateAvailable) {
                                        IconButton(onClick = { scope.launch { app.packManager.downloadPack(pack) } }) {
                                            Icon(Icons.Default.Update, "Update", tint = Color(0xFFFFB000))
                                        }
                                    }
                                    IconButton(onClick = { app.packManager.deletePack(pack) }) {
                                        Icon(Icons.Default.Delete, "Delete")
                                    }
                                } else {
                                    IconButton(onClick = { scope.launch { app.packManager.downloadPack(pack) } }) {
                                        Icon(Icons.Default.Download, "Download")
                                    }
                                }
                            }
                            if (pack.downloading) {
                                Spacer(Modifier.height(8.dp))
                                LinearProgressIndicator(progress = { pack.progress }, modifier = Modifier.fillMaxWidth())
                            }
                        }
                    }
                }
            }
        }
    }
}
