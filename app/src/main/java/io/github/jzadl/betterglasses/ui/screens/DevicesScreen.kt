package io.github.jzadl.betterglasses.ui.screens

import android.os.Build
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Bluetooth
import androidx.compose.material.icons.outlined.BluetoothSearching
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.Headphones
import androidx.compose.material.icons.outlined.Speaker
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material.icons.outlined.WifiTethering
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.github.jzadl.betterglasses.domain.BondedDevice
import io.github.jzadl.betterglasses.domain.DiscoveredDevice
import io.github.jzadl.betterglasses.domain.PairingState
import io.github.jzadl.betterglasses.ui.MainUiState
import io.github.jzadl.betterglasses.ui.components.ErrorCard
import io.github.jzadl.betterglasses.ui.components.PermissionBanner
import io.github.jzadl.betterglasses.ui.components.ScanRadar
import io.github.jzadl.betterglasses.ui.components.SectionTitle
import io.github.jzadl.betterglasses.ui.components.StatusPill

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DevicesScreen(
    state: MainUiState,
    missingPermissions: List<String>,
    onGrantPermissions: () -> Unit,
    onStartScan: () -> Unit,
    onStopScan: () -> Unit,
    onConnect: (DiscoveredDevice) -> Unit,
    onConnectBonded: (BondedDevice) -> Unit,
    onPair: (String) -> Unit,
    onCancelPairing: () -> Unit,
    onClearPairing: () -> Unit,
    onSelectOutput: (Int) -> Unit,
    onClearOutput: () -> Unit,
    onDiscoverP2p: () -> Unit,
    onConnectP2p: (String) -> Unit,
    onRemoveP2pGroup: () -> Unit,
) {
    Scaffold(
        topBar = { TopAppBar(title = { Text("Devices") }) },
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

            item {
                Card {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text("Nearby glasses", style = MaterialTheme.typography.titleMedium)
                                Text(
                                    "Bluetooth LE scan for the fdb3 control service.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            IconButton(onClick = if (state.scan.scanning) onStopScan else onStartScan) {
                                Icon(
                                    if (state.scan.scanning) Icons.Outlined.Stop else Icons.Outlined.BluetoothSearching,
                                    contentDescription = if (state.scan.scanning) "Stop scan" else "Start scan",
                                )
                            }
                        }

                        if (state.scan.scanning) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                ScanRadar(active = true, modifier = Modifier.size(88.dp))
                                Spacer(Modifier.width(12.dp))
                                Column {
                                    Text("Scanning…", style = MaterialTheme.typography.titleSmall)
                                    Text(
                                        "Keep the glasses awake and close to the phone.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }

                        state.scan.error?.let { error ->
                            ErrorCard(error = error, onRetry = onStartScan)
                        }

                        if (state.scan.results.isEmpty() && !state.scan.scanning) {
                            Text(
                                "No devices yet. Start a scan to look for the glasses.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }

            if (state.scan.results.isNotEmpty()) {
                item { SectionTitle("Scan results") }
                items(state.scan.results, key = { it.address }) { device ->
                    ScanResultRow(
                        device = device,
                        connecting = state.connection is io.github.jzadl.betterglasses.domain.ConnectionState.Connecting,
                        onConnect = { onConnect(device) },
                        onPair = { onPair(device.address) },
                    )
                }
            }

            when (val pairing = state.pairing) {
                PairingState.Idle -> Unit
                is PairingState.Pairing -> item {
                    Card {
                        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                            CircularProgressIndicator(modifier = Modifier.size(26.dp), strokeWidth = 3.dp)
                            Spacer(Modifier.width(14.dp))
                            Column(Modifier.weight(1f)) {
                                Text("Pairing ${pairing.name}", style = MaterialTheme.typography.titleSmall)
                                Text(
                                    "Confirm the request on the glasses if prompted.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            TextButton(onClick = onCancelPairing) { Text("Hide") }
                        }
                    }
                }

                is PairingState.Paired -> item {
                    Card(
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.primaryContainer,
                        ),
                    ) {
                        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Outlined.Bluetooth, contentDescription = null)
                            Spacer(Modifier.width(12.dp))
                            Text("Paired with ${pairing.name}", modifier = Modifier.weight(1f))
                            TextButton(onClick = onClearPairing) { Text("Dismiss") }
                        }
                    }
                }

                is PairingState.Failed -> item {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        ErrorCard(
                            error = pairing.error,
                            onRetry = { onPair(pairing.address) },
                        )
                        TextButton(onClick = onClearPairing) { Text("Dismiss") }
                    }
                }
            }

            item { SectionTitle("Paired Bluetooth devices") }
            if (state.bonded.isEmpty()) {
                item {
                    Text(
                        "No bonded devices. Pair the glasses from a scan result first.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            } else {
                items(state.bonded, key = { it.address }) { device ->
                    Card {
                        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                if (device.isGlassesCandidate) Icons.Outlined.Visibility else Icons.Outlined.Headphones,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                            )
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Text(device.name, style = MaterialTheme.typography.titleSmall)
                                Text(
                                    "${device.typeLabel} · ${device.address.takeLast(5)}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    StatusPill(
                                        if (device.a2dpConnected) "Audio connected" else "Audio idle",
                                        if (device.a2dpConnected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
                                    )
                                    StatusPill(
                                        if (device.hfpConnected) "Calls connected" else "Calls idle",
                                        if (device.hfpConnected) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.outline,
                                    )
                                }
                                // A system pairing alone never connects the
                                // control link; offer the GATT connect here
                                // too, not only on scan results.
                                if (device.isGlassesCandidate) {
                                    Spacer(Modifier.height(6.dp))
                                    FilledTonalButton(
                                        onClick = { onConnectBonded(device) },
                                        enabled = state.connection !is io.github.jzadl.betterglasses.domain.ConnectionState.Connecting &&
                                            state.connection !is io.github.jzadl.betterglasses.domain.ConnectionState.Discovering,
                                    ) {
                                        Text("Connect glasses")
                                    }
                                }
                            }
                        }
                    }
                }
            }

            item { SectionTitle("Audio output") }
            item {
                Card {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                                "Choose the call-audio device. Media playback follows the system Bluetooth selection."
                            } else {
                                "Android 11 and older route call audio from system settings. Media playback uses the system Bluetooth selection."
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        if (state.outputs.isEmpty()) {
                            Text("No audio outputs reported.", style = MaterialTheme.typography.bodySmall)
                        }
                        state.outputs.forEach { output ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable(enabled = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                                        onSelectOutput(output.id)
                                    }
                                    .padding(vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(
                                    if (output.typeLabel.contains("Bluetooth")) Icons.Outlined.Headphones else Icons.Outlined.Speaker,
                                    contentDescription = null,
                                    modifier = Modifier.size(20.dp),
                                )
                                Spacer(Modifier.width(10.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(output.name, style = MaterialTheme.typography.bodyMedium)
                                    Text(
                                        output.typeLabel,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                                    RadioButton(
                                        selected = output.isCommunication,
                                        onClick = { onSelectOutput(output.id) },
                                    )
                                } else if (output.isCommunication) {
                                    StatusPill("Active", MaterialTheme.colorScheme.primary)
                                }
                            }
                        }
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                            TextButton(onClick = onClearOutput) { Text("Use the phone's default route") }
                        }
                    }
                }
            }

            item { SectionTitle("Wi-Fi Direct") }
            item {
                Card {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Outlined.WifiTethering, contentDescription = null)
                            Spacer(Modifier.width(10.dp))
                            Column(Modifier.weight(1f)) {
                                Text(
                                    when {
                                        !state.p2p.supported -> "Not supported on this phone"
                                        state.p2p.connected -> "Group formed"
                                        state.p2p.enabled -> "Ready"
                                        else -> "Wi-Fi is off"
                                    },
                                    style = MaterialTheme.typography.titleSmall,
                                )
                                Text(
                                    state.p2p.groupOwnerAddress?.let { "Group owner: $it" }
                                        ?: "Used only for live video and media transfer.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                        state.p2p.error?.let { error ->
                            ErrorCard(error = error, onRetry = onDiscoverP2p)
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilledTonalButton(onClick = onDiscoverP2p, enabled = state.p2p.supported) {
                                Text("Discover")
                            }
                            FilledTonalButton(
                                onClick = onRemoveP2pGroup,
                                enabled = state.p2p.connected,
                            ) {
                                Text("Leave group")
                            }
                        }
                        if (state.p2p.peers.isNotEmpty()) {
                            HorizontalDivider(Modifier.padding(vertical = 4.dp))
                            state.p2p.peers.forEach { peer ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Column(Modifier.weight(1f)) {
                                        Text(peer.name, style = MaterialTheme.typography.bodyMedium)
                                        Text(
                                            "${peer.address} · ${peer.status}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                    TextButton(onClick = { onConnectP2p(peer.address) }) { Text("Join") }
                                }
                            }
                        }
                    }
                }
            }

            item {
                Card(
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceVariant,
                    ),
                ) {
                    Text(
                        "Pairing and connection state come from Android. Better Glasses never clears the glasses' own pairing records.",
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(16.dp),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@Composable
private fun ScanResultRow(
    device: DiscoveredDevice,
    connecting: Boolean,
    onConnect: () -> Unit,
    onPair: () -> Unit,
) {
    Card {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(
                Icons.Outlined.Bluetooth,
                contentDescription = null,
                tint = if (device.likelyGlasses) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
            )
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(device.name ?: "Unnamed device", style = MaterialTheme.typography.titleSmall)
                Text(
                    "${device.address} · ${rssiLabel(device.rssi)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (device.likelyGlasses || device.bonded) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        if (device.likelyGlasses) {
                            StatusPill("Glasses", MaterialTheme.colorScheme.primary)
                        }
                        if (device.bonded) {
                            StatusPill("Paired", MaterialTheme.colorScheme.tertiary)
                        }
                    }
                }
            }
            if (!device.bonded) {
                TextButton(onClick = onPair) { Text("Pair") }
            }
            FilledTonalButton(onClick = onConnect, enabled = !connecting) {
                Text(if (connecting) "…" else "Connect")
            }
        }
    }
}

private fun rssiLabel(rssi: Int): String = when {
    rssi >= -55 -> "Excellent signal"
    rssi >= -67 -> "Good signal"
    rssi >= -80 -> "Weak signal"
    else -> "Very weak signal"
}
