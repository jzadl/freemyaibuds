package io.github.jzadl.betterglasses.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BatteryFull
import androidx.compose.material.icons.outlined.Bluetooth
import androidx.compose.material.icons.outlined.Collections
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.LiveTv
import androidx.compose.material.icons.outlined.PhotoCamera
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Videocam
import androidx.compose.material.icons.outlined.VideocamOff
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import io.github.jzadl.betterglasses.domain.ConnectionState
import io.github.jzadl.betterglasses.domain.DeviceSnapshot
import io.github.jzadl.betterglasses.domain.LiveState
import io.github.jzadl.betterglasses.ui.MainUiState
import io.github.jzadl.betterglasses.ui.components.ErrorCard
import io.github.jzadl.betterglasses.ui.components.PermissionBanner
import io.github.jzadl.betterglasses.ui.components.SectionTitle
import io.github.jzadl.betterglasses.ui.components.StatusPill
import io.github.jzadl.betterglasses.ui.components.connectionLabel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    state: MainUiState,
    missingPermissions: List<String>,
    onGrantPermissions: () -> Unit,
    onConnectLast: () -> Unit,
    onOpenDevices: () -> Unit,
    onOpenLive: () -> Unit,
    onOpenMedia: () -> Unit,
    onTakePhoto: () -> Unit,
    onToggleRecording: () -> Unit,
    onRefresh: () -> Unit,
) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Better Glasses") },
                actions = {
                    val connection = state.connection
                    if (connection is ConnectionState.Ready) {
                        StatusPill(
                            text = connectionLabel(connection),
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(end = 12.dp),
                        )
                    }
                },
            )
        },
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .padding(padding)
                .fillMaxWidth(),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(
                start = 16.dp,
                end = 16.dp,
                top = 8.dp,
                bottom = 24.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            if (missingPermissions.isNotEmpty()) {
                item {
                    PermissionBanner(missingPermissions, onGrantPermissions)
                }
            }

            when (val connection = state.connection) {
                is ConnectionState.Ready -> {
                    item { ConnectedCard(connection, state.snapshot, state.commandBusy, onRefresh) }
                    item { QuickActions(state, onOpenLive, onOpenMedia, onTakePhoto, onToggleRecording) }
                    item { LiveStatusCard(state.live, onOpenLive) }
                }

                ConnectionState.Connecting,
                ConnectionState.Discovering,
                ConnectionState.Reconnecting,
                -> item { ConnectingCard(connectionLabel(connection)) }

                is ConnectionState.Failed -> {
                    item {
                        ErrorCard(
                            error = connection.error,
                            onRetry = onConnectLast.takeIf { state.settings.lastAddress != null },
                        )
                    }
                    item { DisconnectedCard(onOpenDevices, onConnectLast) }
                }

                ConnectionState.Disconnected -> item {
                    DisconnectedCard(onOpenDevices, onConnectLast)
                }
            }

            item {
                Card(
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceVariant,
                    ),
                ) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("Hardware note", style = MaterialTheme.typography.titleSmall)
                        Text(
                            "Live video and media transfer were reconstructed from the vendor app and are marked untested until a physical pair confirms them. Device commands are limited to observed opcodes.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ConnectedCard(
    connection: ConnectionState.Ready,
    snapshot: DeviceSnapshot,
    busy: Boolean,
    onRefresh: () -> Unit,
) {
    Card {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    Icons.Outlined.Visibility,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(36.dp),
                )
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text(connection.name ?: "Glasses", style = MaterialTheme.typography.titleLarge)
                    Text(
                        "Connected · ${connection.address.takeLast(5)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (busy) {
                    CircularProgressIndicator(modifier = Modifier.size(28.dp))
                } else {
                    IconButton(onClick = onRefresh) {
                        Icon(Icons.Outlined.Refresh, contentDescription = "Refresh device details")
                    }
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                SnapshotMetric(
                    icon = Icons.Filled.BatteryFull,
                    label = "Battery",
                    value = snapshot.batteryPercent?.let { "$it%" } ?: "—",
                    modifier = Modifier.weight(1f),
                )
                SnapshotMetric(
                    icon = Icons.Outlined.Bluetooth,
                    label = "Firmware",
                    value = snapshot.firmware ?: "—",
                    modifier = Modifier.weight(1f),
                )
            }
            Text(
                listOfNotNull(snapshot.model, snapshot.serial).joinToString(" · ").ifBlank { "Waiting for device details…" },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun SnapshotMetric(
    icon: ImageVector,
    label: String,
    value: String,
    modifier: Modifier = Modifier,
) {
    Card(
        modifier = modifier,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(8.dp))
            Column {
                Text(label, style = MaterialTheme.typography.labelSmall)
                Text(value, style = MaterialTheme.typography.titleMedium)
            }
        }
    }
}

@Composable
private fun QuickActions(
    state: MainUiState,
    onOpenLive: () -> Unit,
    onOpenMedia: () -> Unit,
    onTakePhoto: () -> Unit,
    onToggleRecording: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("Actions", style = MaterialTheme.typography.titleMedium)
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            QuickAction(
                icon = Icons.Outlined.LiveTv,
                title = "Live view",
                subtitle = "RTSP camera feed",
                onClick = onOpenLive,
                modifier = Modifier.weight(1f),
            )
            QuickAction(
                icon = Icons.Outlined.Collections,
                title = "Media",
                subtitle = "Browse and download",
                onClick = onOpenMedia,
                modifier = Modifier.weight(1f),
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            QuickAction(
                icon = Icons.Outlined.PhotoCamera,
                title = "Take photo",
                subtitle = "Capture on the glasses",
                enabled = !state.capture.busy,
                onClick = onTakePhoto,
                modifier = Modifier.weight(1f),
            )
            QuickAction(
                icon = if (state.capture.recording) Icons.Outlined.VideocamOff else Icons.Outlined.Videocam,
                title = if (state.capture.recording) "Stop recording" else "Record video",
                subtitle = if (state.capture.recording) "Saving on the glasses" else "Start a recording",
                enabled = !state.capture.busy,
                onClick = onToggleRecording,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun QuickAction(
    icon: ImageVector,
    title: String,
    subtitle: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    Card(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant,
        ),
    ) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Icon(
                icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(28.dp),
            )
            Text(title, style = MaterialTheme.typography.titleSmall, maxLines = 2)
            Text(
                subtitle,
                style = MaterialTheme.typography.bodySmall,
                maxLines = 2,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun LiveStatusCard(
    live: LiveState,
    onOpenLive: () -> Unit,
) {
    when (live) {
        LiveState.Idle -> Unit
        is LiveState.Preparing -> Card {
            Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(modifier = Modifier.size(22.dp), strokeWidth = 2.dp)
                Spacer(Modifier.width(12.dp))
                Text(live.stage, style = MaterialTheme.typography.bodyMedium)
            }
        }

        is LiveState.Playing -> Card(
            onClick = onOpenLive,
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
        ) {
            Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Outlined.LiveTv, contentDescription = null)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text("Live view is running", style = MaterialTheme.typography.titleSmall)
                    Text("Tap to return to the camera.", style = MaterialTheme.typography.bodySmall)
                }
            }
        }

        is LiveState.Failed -> ErrorCard(error = live.error, onRetry = onOpenLive)
    }
}

@Composable
private fun ConnectingCard(label: String) {
    Card {
        Row(Modifier.padding(20.dp), verticalAlignment = Alignment.CenterVertically) {
            CircularProgressIndicator(modifier = Modifier.size(28.dp), strokeWidth = 3.dp)
            Spacer(Modifier.width(16.dp))
            Column {
                Text(label, style = MaterialTheme.typography.titleMedium)
                Text(
                    "Keep the glasses nearby and awake.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun DisconnectedCard(
    onOpenDevices: () -> Unit,
    onConnectLast: () -> Unit,
) {
    Card {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Icon(
                Icons.Outlined.Visibility,
                contentDescription = null,
                modifier = Modifier.size(56.dp),
                tint = MaterialTheme.colorScheme.primary,
            )
            Text("Connect your glasses", style = MaterialTheme.typography.titleLarge)
            Text(
                "Scan for the Bluetooth control service, pair once, then connect. The glasses keep working with the stock app.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            )
            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Card(
                    onClick = onOpenDevices,
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primary),
                ) {
                    Row(
                        Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(Icons.Outlined.Bluetooth, contentDescription = null, tint = MaterialTheme.colorScheme.onPrimary)
                        Spacer(Modifier.width(8.dp))
                        Text("Find glasses", color = MaterialTheme.colorScheme.onPrimary)
                    }
                }
                Card(
                    onClick = onConnectLast,
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
                ) {
                    Row(
                        Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(Icons.Outlined.Refresh, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text("Reconnect")
                    }
                }
            }
        }
    }
}
