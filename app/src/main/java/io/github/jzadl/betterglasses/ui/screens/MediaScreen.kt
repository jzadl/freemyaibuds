package io.github.jzadl.betterglasses.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CloudDownload
import androidx.compose.material.icons.outlined.Collections
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.WifiTethering
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.github.jzadl.betterglasses.domain.ConnectionState
import io.github.jzadl.betterglasses.domain.MediaEntry
import io.github.jzadl.betterglasses.ui.MainUiState
import io.github.jzadl.betterglasses.ui.components.EmptyState
import io.github.jzadl.betterglasses.ui.components.ErrorCard
import io.github.jzadl.betterglasses.ui.components.PermissionBanner
import io.github.jzadl.betterglasses.ui.components.SectionTitle
import io.github.jzadl.betterglasses.ui.components.formatBytes

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MediaScreen(
    state: MainUiState,
    missingPermissions: List<String>,
    onGrantPermissions: () -> Unit,
    onOpenDevices: () -> Unit,
    onStartSession: () -> Unit,
    onEndSession: () -> Unit,
    onRefreshCatalogue: () -> Unit,
    onDownload: (String) -> Unit,
    onDownloadAll: () -> Unit,
    onCancelTransfer: () -> Unit,
    onRefreshLibrary: () -> Unit,
    onPlay: (MediaEntry) -> Unit,
    onDelete: (MediaEntry) -> Unit,
    onAutoSyncCheck: () -> Unit,
) {
    LaunchedEffect(Unit) { onAutoSyncCheck() }
    var deleteTarget by remember { mutableStateOf<MediaEntry?>(null) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Media") },
                actions = {
                    IconButton(onClick = onRefreshLibrary) {
                        Icon(Icons.Outlined.Refresh, contentDescription = "Refresh library")
                    }
                },
            )
        },
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .padding(padding)
                .fillMaxWidth(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            if (missingPermissions.isNotEmpty()) {
                item { PermissionBanner(missingPermissions, onGrantPermissions) }
            }

            if (state.connection !is ConnectionState.Ready) {
                item {
                    EmptyState(
                        icon = Icons.Outlined.Collections,
                        title = "Connect the glasses first",
                        body = "The media catalogue is served over a Wi-Fi Direct group created after the Bluetooth link is ready.",
                        actionLabel = "Find glasses",
                        onAction = onOpenDevices,
                    )
                }
            } else {
                item { SessionCard(state, onStartSession, onEndSession, onRefreshCatalogue) }
                state.media.error?.let { error ->
                    item { ErrorCard(error = error, onRetry = onStartSession) }
                }
                if (state.media.baseUrl != null) {
                    item {
                        CatalogueCard(
                            state = state,
                            onDownload = onDownload,
                            onDownloadAll = onDownloadAll,
                            onCancelTransfer = onCancelTransfer,
                        )
                    }
                }
            }

            item { SectionTitle("On this phone") }
            if (state.media.library.isEmpty()) {
                item {
                    Text(
                        "No downloaded media yet. Files are stored in the app's private media folder.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            } else {
                items(state.media.library, key = { it.localPath ?: it.name }) { entry ->
                    LibraryRow(
                        entry = entry,
                        onPlay = { onPlay(entry) },
                        onDelete = { deleteTarget = entry },
                    )
                }
            }
        }
    }

    deleteTarget?.let { entry ->
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            title = { Text("Delete file?") },
            text = { Text("${entry.name} will be removed from this phone. The copy on the glasses is not touched.") },
            confirmButton = {
                Button(
                    onClick = {
                        onDelete(entry)
                        deleteTarget = null
                    },
                ) { Text("Delete") }
            },
            dismissButton = {
                TextButton(onClick = { deleteTarget = null }) { Text("Cancel") }
            },
        )
    }
}

@Composable
private fun SessionCard(
    state: MainUiState,
    onStartSession: () -> Unit,
    onEndSession: () -> Unit,
    onRefreshCatalogue: () -> Unit,
) {
    Card {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    Icons.Outlined.WifiTethering,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                )
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text("Wi-Fi media server", style = MaterialTheme.typography.titleMedium)
                    Text(
                        if (state.media.baseUrl == null) {
                            "Not connected"
                        } else {
                            "Connected · ${state.media.baseUrl}"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            if (state.media.startingSession) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(modifier = Modifier.size(22.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.width(12.dp))
                    Text(
                        state.media.sessionStage ?: "Preparing…",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            } else if (state.media.baseUrl == null) {
                Text(
                    "Better Glasses asks the glasses to start Wi-Fi Direct, joins the group, then reads the HTTP file catalogue. The stock app uses the same sequence.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                FilledTonalButton(onClick = onStartSession) { Text("Start media session") }
            } else {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilledTonalButton(onClick = onRefreshCatalogue) { Text("Refresh catalogue") }
                    TextButton(onClick = onEndSession) { Text("End session") }
                }
            }
        }
    }
}

@Composable
private fun CatalogueCard(
    state: MainUiState,
    onDownload: (String) -> Unit,
    onDownloadAll: () -> Unit,
    onCancelTransfer: () -> Unit,
) {
    val transfer = state.media.transfer
    Card {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Glasses catalogue", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "${state.media.catalogue.size} file(s)",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                FilledTonalButton(
                    onClick = onDownloadAll,
                    enabled = state.media.catalogue.isNotEmpty() && !transfer.running,
                ) {
                    Icon(Icons.Outlined.CloudDownload, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Download all")
                }
            }

            if (transfer.running || transfer.message != null || transfer.error != null) {
                Card(
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.secondaryContainer,
                    ),
                ) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(
                                    transfer.fileName.ifBlank { "Transfer" },
                                    style = MaterialTheme.typography.titleSmall,
                                )
                                Text(
                                    if (transfer.fileCount > 0) {
                                        "File ${transfer.fileIndex} of ${transfer.fileCount}"
                                    } else {
                                        "Preparing"
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                )
                            }
                            if (transfer.running) {
                                TextButton(onClick = onCancelTransfer) { Text("Cancel") }
                            }
                        }
                        if (transfer.running) {
                            if (transfer.totalBytes > 0) {
                                LinearProgressIndicator(
                                    progress = { transfer.fraction },
                                    modifier = Modifier.fillMaxWidth(),
                                )
                                Text(
                                    "${formatBytes(transfer.bytes)} / ${formatBytes(transfer.totalBytes)}",
                                    style = MaterialTheme.typography.labelSmall,
                                )
                            } else {
                                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                                Text(
                                    formatBytes(transfer.bytes),
                                    style = MaterialTheme.typography.labelSmall,
                                )
                            }
                        } else {
                            Text(
                                transfer.error?.userMessage ?: transfer.message.orEmpty(),
                                style = MaterialTheme.typography.bodySmall,
                                color = if (transfer.error != null) {
                                    MaterialTheme.colorScheme.error
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                            )
                        }
                    }
                }
            }

            if (state.media.catalogue.isEmpty()) {
                Text(
                    "The catalogue is empty. Capture a photo or video on the glasses, then refresh.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            state.media.catalogue.forEach { name ->
                val downloaded = state.media.library.any { it.name.substringAfterLast('/') == name }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        name,
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.weight(1f),
                    )
                    if (downloaded) {
                        Text(
                            "Downloaded",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    } else {
                        IconButton(
                            onClick = { onDownload(name) },
                            enabled = !transfer.running,
                        ) {
                            Icon(Icons.Outlined.Download, contentDescription = "Download $name")
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun LibraryRow(
    entry: MediaEntry,
    onPlay: () -> Unit,
    onDelete: () -> Unit,
) {
    Card {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    entry.name.substringAfterLast('/'),
                    style = MaterialTheme.typography.bodyMedium,
                )
                Text(
                    formatBytes(entry.sizeBytes),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            IconButton(onClick = onPlay) {
                Icon(Icons.Outlined.PlayArrow, contentDescription = "Play ${entry.name}")
            }
            IconButton(onClick = onDelete) {
                Icon(Icons.Outlined.Delete, contentDescription = "Delete ${entry.name}")
            }
        }
    }
}
