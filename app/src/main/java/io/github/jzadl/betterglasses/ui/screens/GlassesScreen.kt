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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Send
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.PhotoCamera
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Videocam
import androidx.compose.material.icons.outlined.VideocamOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.github.jzadl.betterglasses.data.protocol.DeviceText
import io.github.jzadl.betterglasses.data.protocol.Payloads
import io.github.jzadl.betterglasses.domain.ConnectionState
import io.github.jzadl.betterglasses.domain.DeviceSnapshot
import io.github.jzadl.betterglasses.ui.MainUiState
import io.github.jzadl.betterglasses.ui.components.EmptyState
import io.github.jzadl.betterglasses.ui.components.InfoRow
import io.github.jzadl.betterglasses.ui.components.PermissionBanner
import io.github.jzadl.betterglasses.ui.components.SectionTitle
import kotlin.math.roundToInt

private data class PendingWrite(
    val title: String,
    val body: String,
    val action: () -> Unit,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GlassesScreen(
    state: MainUiState,
    missingPermissions: List<String>,
    onGrantPermissions: () -> Unit,
    onConnectLast: () -> Unit,
    onOpenDevices: () -> Unit,
    onSetBrightness: (Int) -> Unit,
    onSetVolume: (Int) -> Unit,
    onSetScreenOn: (Boolean) -> Unit,
    onSetResolution: (Int) -> Unit,
    onSetVideoLimit: (Int) -> Unit,
    onSetAudioLimit: (Int) -> Unit,
    onTakePhoto: () -> Unit,
    onToggleRecording: () -> Unit,
    onPushText: (String) -> Unit,
    onRefresh: () -> Unit,
) {
    var pendingWrite by remember { mutableStateOf<PendingWrite?>(null) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Glasses") },
                actions = {
                    if (state.connection is ConnectionState.Ready) {
                        IconButton(onClick = onRefresh) {
                            Icon(Icons.Outlined.Refresh, contentDescription = "Refresh")
                        }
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
                        icon = Icons.Outlined.Visibility,
                        title = "Glasses are not connected",
                        body = "Device controls become available after the Bluetooth control link is ready.",
                        actionLabel = "Find glasses",
                        onAction = onOpenDevices,
                    )
                }
                if (state.settings.lastAddress != null) {
                    item {
                        FilledTonalButton(
                            onClick = onConnectLast,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text("Reconnect to ${state.settings.lastName ?: "saved glasses"}")
                        }
                    }
                }
            } else {
                val ready = state.connection as ConnectionState.Ready
                item { DeviceInfoCard(state.snapshot, ready) }
                item {
                    DisplayControls(
                        snapshot = state.snapshot,
                        onSetBrightness = onSetBrightness,
                        onSetScreenOn = onSetScreenOn,
                        onSetResolution = onSetResolution,
                        onConfirm = { pendingWrite = it },
                    )
                }
                item {
                    VolumeControls(
                        snapshot = state.snapshot,
                        onSetVolume = onSetVolume,
                        onConfirm = { pendingWrite = it },
                    )
                }
                item { RecordingControls(state, onTakePhoto, onToggleRecording) }
                item { TextPushControls(state, onPushText) }
                item {
                    LimitsControls(
                        snapshot = state.snapshot,
                        onSetVideoLimit = onSetVideoLimit,
                        onSetAudioLimit = onSetAudioLimit,
                        onConfirm = { pendingWrite = it },
                    )
                }
                item {
                    Card(
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.surfaceVariant,
                        ),
                    ) {
                        Text(
                            "Brightness, volume, screen state, resolution, and recording limits are stored on the glasses. Each change asks for confirmation before it is written.",
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.padding(16.dp),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }

    pendingWrite?.let { pending ->
        AlertDialog(
            onDismissRequest = { pendingWrite = null },
            title = { Text(pending.title) },
            text = { Text(pending.body) },
            confirmButton = {
                Button(
                    onClick = {
                        pending.action()
                        pendingWrite = null
                    },
                ) { Text("Apply") }
            },
            dismissButton = {
                TextButton(onClick = { pendingWrite = null }) { Text("Cancel") }
            },
        )
    }
}

@Composable
private fun DeviceInfoCard(
    snapshot: DeviceSnapshot,
    connection: ConnectionState.Ready,
) {
    Card {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    Icons.Outlined.Visibility,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(32.dp),
                )
                Spacer(Modifier.width(12.dp))
                Column {
                    Text(connection.name ?: "Glasses", style = MaterialTheme.typography.titleLarge)
                    Text(
                        "Control link ready",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            Spacer(Modifier.padding(top = 4.dp))
            InfoRow("Battery", snapshot.batteryPercent?.let { "$it%" } ?: "Unknown")
            InfoRow("Firmware", snapshot.firmware ?: "Unknown")
            InfoRow("Model", snapshot.model ?: "Unknown")
            InfoRow("Serial", snapshot.serial ?: "Unknown")
            InfoRow("Resolution", DeviceText.resolutionLabel(snapshot.resolution))
            InfoRow("Wi-Fi support", snapshot.wifiSupported?.let { if (it) "Yes" else "No" } ?: "Unknown")
            snapshot.authorizationState?.let { InfoRow("Authorization", it) }
        }
    }
}

@Composable
private fun DisplayControls(
    snapshot: DeviceSnapshot,
    onSetBrightness: (Int) -> Unit,
    onSetScreenOn: (Boolean) -> Unit,
    onSetResolution: (Int) -> Unit,
    onConfirm: (PendingWrite) -> Unit,
) {
    var brightness by remember(snapshot.brightness) {
        mutableFloatStateOf((snapshot.brightness ?: 50).toFloat())
    }
    val currentBrightness = brightness.roundToInt()
    val changed = snapshot.brightness == null || currentBrightness != snapshot.brightness

    Card {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Display", style = MaterialTheme.typography.titleMedium)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("Brightness", style = MaterialTheme.typography.bodyMedium)
                Text("$currentBrightness%", style = MaterialTheme.typography.bodyMedium)
            }
            Slider(
                value = brightness,
                onValueChange = { brightness = it },
                valueRange = 0f..100f,
                steps = 99,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilledTonalButton(
                    enabled = changed,
                    onClick = {
                        onConfirm(
                            PendingWrite(
                                title = "Apply brightness?",
                                body = "The glasses will store $currentBrightness%. This setting persists after you disconnect.",
                                action = { onSetBrightness(currentBrightness) },
                            ),
                        )
                    },
                ) { Text("Apply") }
                TextButton(
                    onClick = { brightness = (snapshot.brightness ?: 50).toFloat() },
                    enabled = changed,
                ) { Text("Reset") }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Display on", style = MaterialTheme.typography.bodyMedium)
                    Text(
                        "Turns the glasses display on or off.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(
                    checked = snapshot.screenOn ?: true,
                    onCheckedChange = { enabled ->
                        onConfirm(
                            PendingWrite(
                                title = if (enabled) "Turn display on?" else "Turn display off?",
                                body = "This writes the screen state to the glasses.",
                                action = { onSetScreenOn(enabled) },
                            ),
                        )
                    },
                )
            }
            SectionTitle("Resolution")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(0, 1, 2).forEach { mode ->
                    FilterChip(
                        selected = snapshot.resolution == mode,
                        onClick = {
                            onConfirm(
                                PendingWrite(
                                    title = "Apply resolution?",
                                    body = "Set the capture resolution to ${DeviceText.resolutionLabel(mode)}?",
                                    action = { onSetResolution(mode) },
                                ),
                            )
                        },
                        label = { Text(DeviceText.resolutionLabel(mode)) },
                    )
                }
            }
        }
    }
}

@Composable
private fun VolumeControls(
    snapshot: DeviceSnapshot,
    onSetVolume: (Int) -> Unit,
    onConfirm: (PendingWrite) -> Unit,
) {
    var volume by remember(snapshot.volume?.media) {
        mutableFloatStateOf((snapshot.volume?.media ?: 50).toFloat())
    }
    val currentVolume = volume.roundToInt()
    val changed = snapshot.volume?.media == null || currentVolume != snapshot.volume?.media

    Card {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Volume", style = MaterialTheme.typography.titleMedium)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("Media volume", style = MaterialTheme.typography.bodyMedium)
                Text("$currentVolume%", style = MaterialTheme.typography.bodyMedium)
            }
            Slider(
                value = volume,
                onValueChange = { volume = it },
                valueRange = 0f..100f,
                steps = 99,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilledTonalButton(
                    enabled = changed,
                    onClick = {
                        onConfirm(
                            PendingWrite(
                                title = "Apply volume?",
                                body = "The glasses will store $currentVolume%.",
                                action = { onSetVolume(currentVolume) },
                            ),
                        )
                    },
                ) { Text("Apply") }
                TextButton(
                    onClick = { volume = (snapshot.volume?.media ?: 50).toFloat() },
                    enabled = changed,
                ) { Text("Reset") }
            }
        }
    }
}

@Composable
private fun RecordingControls(
    state: MainUiState,
    onTakePhoto: () -> Unit,
    onToggleRecording: () -> Unit,
) {
    Card {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Capture", style = MaterialTheme.typography.titleMedium)
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                FilledTonalButton(
                    onClick = onTakePhoto,
                    enabled = !state.capture.busy,
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(Icons.Outlined.PhotoCamera, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Photo")
                }
                FilledTonalButton(
                    onClick = onToggleRecording,
                    enabled = !state.capture.busy,
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(
                        if (state.capture.recording) Icons.Outlined.VideocamOff else Icons.Outlined.Videocam,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(if (state.capture.recording) "Stop" else "Record")
                }
            }
            Text(
                if (state.capture.recording) {
                    "Recording on the glasses. Stop before transferring files."
                } else {
                    "Photos and videos are saved on the glasses, then appear in the media catalogue."
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun TextPushControls(
    state: MainUiState,
    onPushText: (String) -> Unit,
) {
    var text by remember { mutableStateOf("") }
    val trimmed = text.trim()
    val byteCount = trimmed.toByteArray(Charsets.UTF_8).size
    val tooLong = byteCount > Payloads.MAX_PUSH_TEXT_BYTES
    val canSend = trimmed.isNotEmpty() && !tooLong && !state.textPush.busy

    Card {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Text to glasses", style = MaterialTheme.typography.titleMedium)
            Text(
                "Shows a short message on the glasses display. The text is sent as UTF-8; " +
                    "the glasses send no reply, so success means the write completed.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                label = { Text("Message") },
                singleLine = false,
                minLines = 2,
                maxLines = 4,
                isError = tooLong,
                supportingText = {
                    Text(
                        if (tooLong) {
                            "$byteCount UTF-8 bytes — limit is ${Payloads.MAX_PUSH_TEXT_BYTES}. Shorten the message."
                        } else {
                            "$byteCount of ${Payloads.MAX_PUSH_TEXT_BYTES} UTF-8 bytes"
                        },
                    )
                },
                modifier = Modifier.fillMaxWidth(),
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilledTonalButton(
                    enabled = canSend,
                    onClick = { onPushText(trimmed) },
                ) {
                    Icon(Icons.Outlined.Send, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(if (state.textPush.busy) "Sending…" else "Send")
                }
                TextButton(
                    onClick = { text = "" },
                    enabled = text.isNotEmpty() && !state.textPush.busy,
                ) { Text("Clear") }
            }
            state.textPush.lastText?.let { last ->
                Text(
                    "Last sent: $last",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun LimitsControls(
    snapshot: DeviceSnapshot,
    onSetVideoLimit: (Int) -> Unit,
    onSetAudioLimit: (Int) -> Unit,
    onConfirm: (PendingWrite) -> Unit,
) {
    Card {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Recording limits", style = MaterialTheme.typography.titleMedium)
            Text(
                "Video limit",
                style = MaterialTheme.typography.bodyMedium,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(1, 5, 10, 30, 60).forEach { minutes ->
                    FilterChip(
                        selected = snapshot.videoLimitMinutes == minutes,
                        onClick = {
                            onConfirm(
                                PendingWrite(
                                    title = "Set video limit?",
                                    body = "Stop video recordings after $minutes minute(s). This is stored on the glasses.",
                                    action = { onSetVideoLimit(minutes) },
                                ),
                            )
                        },
                        label = { Text("$minutes") },
                    )
                }
            }
            Text("Audio limit", style = MaterialTheme.typography.bodyMedium)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(5, 10, 30, 60, 120).forEach { minutes ->
                    FilterChip(
                        selected = snapshot.audioLimitMinutes == minutes,
                        onClick = {
                            onConfirm(
                                PendingWrite(
                                    title = "Set audio limit?",
                                    body = "Stop audio recordings after $minutes minute(s). This is stored on the glasses.",
                                    action = { onSetAudioLimit(minutes) },
                                ),
                            )
                        },
                        label = { Text("$minutes") },
                    )
                }
            }
        }
    }
}
