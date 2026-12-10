package io.github.jzadl.betterglasses.ui.screens

import android.Manifest
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material.icons.outlined.WifiTethering
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
fun OnboardingScreen(
    missingPermissions: List<String>,
    onGrantPermissions: () -> Unit,
    onFinish: () -> Unit,
) {
    var accepted by remember { mutableStateOf(false) }

    Scaffold { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp, vertical = 32.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(72.dp)
                    .background(
                        color = MaterialTheme.colorScheme.primaryContainer,
                        shape = MaterialTheme.shapes.extraLarge,
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    Icons.Outlined.Visibility,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier.size(40.dp),
                )
            }

            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    "Better Glasses",
                    style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    "An independent companion for AI camera glasses. It speaks the same Bluetooth and Wi-Fi protocols as the stock app.",
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            Card(
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceVariant,
                ),
            ) {
                Column(
                    modifier = Modifier.padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    Text("Before you start", style = MaterialTheme.typography.titleMedium)
                    DisclosureRow(
                        icon = { Icon(Icons.Outlined.Security, null, tint = MaterialTheme.colorScheme.primary) },
                        title = "Experimental software",
                        body = "This app was built from static analysis of the stock app. It has not been tested on every firmware revision. Keep the stock app installed while you try it.",
                    )
                    HorizontalDivider()
                    DisclosureRow(
                        icon = { Icon(Icons.Outlined.Visibility, null, tint = MaterialTheme.colorScheme.primary) },
                        title = "Only observed commands",
                        body = "The app replays commands seen in the vendor app. It never runs firmware updates, factory resets, or pair-record wipes.",
                    )
                    HorizontalDivider()
                    DisclosureRow(
                        icon = { Icon(Icons.Outlined.WifiTethering, null, tint = MaterialTheme.colorScheme.primary) },
                        title = "No vendor cloud",
                        body = "No account is required. Audio, video, and photos stay between the glasses and this phone.",
                    )
                }
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(checked = accepted, onCheckedChange = { accepted = it })
                Text(
                    "I understand this is experimental and I am responsible for the commands I send.",
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.weight(1f),
                )
            }

            Card {
                Column(
                    modifier = Modifier.padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text("Permissions", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "Bluetooth finds the glasses. Nearby Wi-Fi joins the live-video group. Notifications keep the connection visible.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (missingPermissions.isEmpty()) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                Icons.Outlined.CheckCircle,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                            )
                            Spacer(Modifier.padding(horizontal = 4.dp))
                            Text("All required permissions are granted.")
                        }
                    } else {
                        missingPermissions.forEach { permission ->
                            Text(
                                "• ${permissionLabel(permission)}",
                                style = MaterialTheme.typography.bodyMedium,
                            )
                        }
                        FilledTonalButton(onClick = onGrantPermissions) {
                            Text("Grant permissions")
                        }
                        Text(
                            "You can continue without them, but scanning will ask again.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            Spacer(Modifier.height(4.dp))
            Button(
                onClick = onFinish,
                enabled = accepted,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text("Get started", fontSize = 16.sp)
            }
        }
    }
}

@Composable
private fun DisclosureRow(
    icon: @Composable () -> Unit,
    title: String,
    body: String,
) {
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Box(Modifier.size(24.dp), contentAlignment = Alignment.Center) { icon() }
        Column {
            Text(title, style = MaterialTheme.typography.titleSmall)
            Text(
                body,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

private fun permissionLabel(permission: String): String = when (permission) {
    Manifest.permission.BLUETOOTH_SCAN -> "Nearby devices (Bluetooth scan)"
    Manifest.permission.BLUETOOTH_CONNECT -> "Nearby devices (Bluetooth connect)"
    Manifest.permission.ACCESS_FINE_LOCATION -> "Location (required for Bluetooth and Wi-Fi scanning on this Android version)"
    Manifest.permission.NEARBY_WIFI_DEVICES -> "Nearby Wi-Fi devices"
    Manifest.permission.POST_NOTIFICATIONS -> "Notifications (connection status)"
    Manifest.permission.WRITE_EXTERNAL_STORAGE -> "Storage (save snapshots on Android 9 and older)"
    else -> permission.substringAfterLast('.')
}
