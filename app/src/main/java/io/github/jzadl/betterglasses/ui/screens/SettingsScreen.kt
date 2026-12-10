package io.github.jzadl.betterglasses.ui.screens

import android.os.Build
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.BugReport
import androidx.compose.material.icons.outlined.DeleteForever
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.github.jzadl.betterglasses.BuildConfig
import io.github.jzadl.betterglasses.domain.ConnectionState
import io.github.jzadl.betterglasses.domain.StreamQuality
import io.github.jzadl.betterglasses.domain.ThemeMode
import io.github.jzadl.betterglasses.ui.MainUiState
import io.github.jzadl.betterglasses.ui.components.InfoRow
import io.github.jzadl.betterglasses.ui.components.PermissionBanner
import io.github.jzadl.betterglasses.ui.components.SectionTitle

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    state: MainUiState,
    missingPermissions: List<String>,
    onGrantPermissions: () -> Unit,
    onSetThemeMode: (ThemeMode) -> Unit,
    onSetDynamicColor: (Boolean) -> Unit,
    onSetQuality: (StreamQuality) -> Unit,
    onSetSyncInterval: (Int) -> Unit,
    onSetDeleteAfterSync: (Boolean) -> Unit,
    onSyncNow: () -> Unit,
    onExportDiagnostics: () -> Unit,
    onResetOnboarding: () -> Unit,
    onForgetDevice: () -> Unit,
    onDisconnect: () -> Unit,
) {
    var confirmForget by remember { mutableStateOf(false) }

    Scaffold(
        topBar = { TopAppBar(title = { Text("Settings") }) },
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

            item { SectionTitle("Appearance") }
            item {
                Card {
                    Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Outlined.Palette, contentDescription = null)
                            Spacer(Modifier.width(10.dp))
                            Text("Theme", style = MaterialTheme.typography.titleMedium)
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            ThemeMode.entries.forEach { mode ->
                                FilterChip(
                                    selected = state.settings.themeMode == mode,
                                    onClick = { onSetThemeMode(mode) },
                                    label = {
                                        Text(
                                            when (mode) {
                                                ThemeMode.SYSTEM -> "System"
                                                ThemeMode.LIGHT -> "Light"
                                                ThemeMode.DARK -> "Dark"
                                            },
                                        )
                                    },
                                )
                            }
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text("Material You colours", style = MaterialTheme.typography.bodyMedium)
                                Text(
                                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                                        "Use the wallpaper palette on Android 12 and newer."
                                    } else {
                                        "Requires Android 12 or newer. The built-in teal palette is used."
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Switch(
                                checked = state.settings.dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S,
                                onCheckedChange = onSetDynamicColor,
                                enabled = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S,
                            )
                        }
                    }
                }
            }

            item { SectionTitle("Live video") }
            item {
                Card {
                    Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("Preferred quality", style = MaterialTheme.typography.titleMedium)
                        Text(
                            "The glasses accept five observed profiles. Balanced is the safest starting point.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            StreamQuality.entries.forEach { quality ->
                                FilterChip(
                                    selected = state.settings.quality == quality,
                                    onClick = { onSetQuality(quality) },
                                    label = { Text(quality.label) },
                                )
                            }
                        }
                    }
                }
            }

            item { SectionTitle("Media sync") }
            item {
                Card {
                    Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("Automatic sync", style = MaterialTheme.typography.titleMedium)
                        Text(
                            "Downloads new photos and videos from the glasses over Wi-Fi Direct at this interval while connected. Off disables automatic sync; use Sync now manually.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            listOf(0 to "Off", 15 to "15 min", 60 to "1 hour", 360 to "6 hours").forEach { (minutes, label) ->
                                FilterChip(
                                    selected = state.settings.mediaSyncIntervalMinutes == minutes,
                                    onClick = { onSetSyncInterval(minutes) },
                                    label = { Text(label) },
                                )
                            }
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text("Delete from glasses after download", style = MaterialTheme.typography.bodyMedium)
                                Text(
                                    "Frees glasses storage once a file is safely on this phone.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Switch(
                                checked = state.settings.deleteAfterSync,
                                onCheckedChange = onSetDeleteAfterSync,
                            )
                        }
                        InfoRow(
                            "Last sync",
                            if (state.settings.lastSyncAt == 0L) "Never" else java.text.SimpleDateFormat("yyyy-MM-dd HH:mm", java.util.Locale.US).format(java.util.Date(state.settings.lastSyncAt)),
                        )
                        FilledTonalButton(
                            onClick = onSyncNow,
                            enabled = state.connection is ConnectionState.Ready && !state.media.startingSession && !state.media.transfer.running,
                        ) { Text("Sync now") }
                    }
                }
            }

            item { SectionTitle("Device") }
            item {
                Card {
                    Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        InfoRow(
                            "Saved glasses",
                            state.settings.lastName ?: "None",
                        )
                        InfoRow(
                            "Address",
                            state.settings.lastAddress?.let { it.take(3) + "…" + it.takeLast(2) } ?: "—",
                        )
                        InfoRow(
                            "State",
                            when (val connection = state.connection) {
                                is ConnectionState.Ready -> "Connected"
                                is ConnectionState.Failed -> "Failed"
                                ConnectionState.Connecting -> "Connecting"
                                ConnectionState.Discovering -> "Reading details"
                                ConnectionState.Reconnecting -> "Reconnecting"
                                ConnectionState.Disconnected -> "Disconnected"
                            },
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilledTonalButton(
                                onClick = onDisconnect,
                                enabled = state.connection !is ConnectionState.Disconnected,
                            ) { Text("Disconnect") }
                            TextButton(
                                onClick = { confirmForget = true },
                                enabled = state.settings.lastAddress != null,
                            ) { Text("Forget device") }
                        }
                        Text(
                            "Forgetting removes the saved address from this app only. It does not clear the pairing on the glasses.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            item { SectionTitle("Diagnostics") }
            item {
                Card {
                    Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Outlined.BugReport, contentDescription = null)
                            Spacer(Modifier.width(10.dp))
                            Text("Export a redacted report", style = MaterialTheme.typography.titleMedium)
                        }
                        Text(
                            "Includes app version, Android version, connection state, model, firmware, and media counts. Addresses are shortened and no media or account data is included.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Button(onClick = onExportDiagnostics) { Text("Export diagnostics") }
                    }
                }
            }

            item { SectionTitle("About") }
            item {
                Card {
                    Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        InfoRow("App", "Better Glasses ${BuildConfig.VERSION_NAME}")
                        InfoRow("Commit", BuildConfig.GIT_SHA.take(7))
                        InfoRow("Build", BuildConfig.BUILD_TYPE)
                        InfoRow("Protocol", "Bluetrum ABMate · Bluetrum 0xFDB3")
                        Text(
                            "Not affiliated with the vendor. No firmware updates, factory resets, or pairing wipes are implemented.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        TextButton(onClick = onResetOnboarding) {
                            Icon(Icons.Outlined.Refresh, contentDescription = null)
                            Spacer(Modifier.width(6.dp))
                            Text("Show onboarding again")
                        }
                    }
                }
            }
        }
    }

    if (confirmForget) {
        AlertDialog(
            onDismissRequest = { confirmForget = false },
            title = { Text("Forget the saved glasses?") },
            text = {
                Text(
                    "The app will stop reconnecting to this address. The glasses stay paired in Android and on the device.",
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        confirmForget = false
                        onForgetDevice()
                    },
                ) {
                    Icon(Icons.Outlined.DeleteForever, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text("Forget")
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmForget = false }) { Text("Cancel") }
            },
        )
    }
}
