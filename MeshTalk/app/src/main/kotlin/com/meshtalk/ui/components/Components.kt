package com.meshtalk.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bluetooth
import androidx.compose.material.icons.filled.BluetoothDisabled
import androidx.compose.material.icons.filled.BluetoothSearching
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.meshtalk.domain.model.ConnectionStatus

@Composable
fun EmptyState(
    icon: ImageVector,
    title: String,
    message: String,
    modifier: Modifier = Modifier.fillMaxSize(),
    actions: @Composable ColumnScope.() -> Unit = {},
) {
    Column(
        modifier = modifier.padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Box(
            Modifier.size(96.dp).background(MaterialTheme.colorScheme.primaryContainer, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, null, Modifier.size(44.dp), tint = MaterialTheme.colorScheme.onPrimaryContainer)
        }
        Spacer(Modifier.height(24.dp))
        Text(title, style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center)
        Spacer(Modifier.height(8.dp))
        Text(
            message,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(24.dp))
        actions()
    }
}

@Composable
fun Avatar(name: String, modifier: Modifier = Modifier, size: Int = 44) {
    Box(
        modifier.size(size.dp).background(MaterialTheme.colorScheme.secondaryContainer, CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            name.trim().take(1).uppercase().ifEmpty { "?" },
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSecondaryContainer,
        )
    }
}

private data class StatusStyle(val icon: ImageVector, val label: String, val container: Color, val content: Color)

/** Always-visible Bluetooth state. It never claims a peer is "connected": peer links do not exist yet. */
@Composable
fun BluetoothStatusChip(status: ConnectionStatus, modifier: Modifier = Modifier, onClick: (() -> Unit)? = null) {
    val c = MaterialTheme.colorScheme
    val style = when (status) {
        ConnectionStatus.READY -> StatusStyle(Icons.Default.Bluetooth, "Bluetooth ready", c.primaryContainer, c.onPrimaryContainer)
        ConnectionStatus.ACTIVE -> StatusStyle(Icons.Default.BluetoothSearching, "Bluetooth active", c.tertiaryContainer, c.onTertiaryContainer)
        ConnectionStatus.BLUETOOTH_OFF -> StatusStyle(Icons.Default.BluetoothDisabled, "Bluetooth off", c.errorContainer, c.onErrorContainer)
        ConnectionStatus.PERMISSION_NEEDED -> StatusStyle(Icons.Default.Warning, "Permission needed", c.errorContainer, c.onErrorContainer)
        ConnectionStatus.UNSUPPORTED -> StatusStyle(Icons.Default.BluetoothDisabled, "BLE not supported", c.surfaceVariant, c.onSurfaceVariant)
    }
    val clickMod = if (onClick != null) Modifier.clickable(role = Role.Button, onClick = onClick) else Modifier
    Row(
        modifier
            .clip(RoundedCornerShape(50))
            .background(style.container)
            .then(clickMod)
            .semantics { contentDescription = "Bluetooth status: ${style.label}" }
            .padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Icon(style.icon, null, Modifier.size(16.dp), tint = style.content)
        Text(style.label, style = MaterialTheme.typography.labelMedium, color = style.content)
    }
}

/** Relay Mode switch. OFF by default; turning it ON asks for explicit confirmation. */
@Composable
fun RelaySwitchCard(enabled: Boolean, onToggle: (Boolean) -> Unit, modifier: Modifier = Modifier) {
    var confirming by remember { mutableStateOf(false) }

    Card(
        modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = if (enabled) MaterialTheme.colorScheme.tertiaryContainer else MaterialTheme.colorScheme.surfaceVariant,
        ),
    ) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Default.Share, null, Modifier.size(28.dp))
            Column(Modifier.weight(1f).padding(horizontal = 16.dp)) {
                Text("Relay Mode", style = MaterialTheme.typography.titleMedium)
                Text(
                    if (enabled) "ON — you allow relaying for others" else "OFF — your phone only handles your own chats",
                    style = MaterialTheme.typography.bodyMedium,
                )
                Text(
                    "When ON, your phone can pass other people's encrypted messages onward while MeshTalk is open. You cannot read them.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Switch(
                checked = enabled,
                onCheckedChange = { wantOn -> if (wantOn) confirming = true else onToggle(false) },
                modifier = Modifier.semantics { contentDescription = "Relay Mode switch" },
            )
        }
    }

    if (confirming) {
        AlertDialog(
            onDismissRequest = { confirming = false },
            icon = { Icon(Icons.Default.Share, null) },
            title = { Text("Turn on Relay Mode?") },
            text = {
                Text(
                    "Relay Mode lets your phone carry messages for other MeshTalk users and pass them to the next phone it meets. " +
                        "It uses more battery. Relayed messages are end-to-end encrypted, so you cannot read them, " +
                        "but your phone will handle their routing details (who it is from and for). You can turn it off at any time.",
                )
            },
            confirmButton = { TextButton(onClick = { confirming = false; onToggle(true) }) { Text("Turn on") } },
            dismissButton = { TextButton(onClick = { confirming = false }) { Text("Keep off") } },
        )
    }
}

/** Explains WHY Bluetooth permissions are needed before the system dialog is shown. */
@Composable
fun PermissionRationale(
    onGrant: () -> Unit,
    showOpenSettings: Boolean,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Card(modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Default.Lock, null)
                Text("Nearby devices permission", style = MaterialTheme.typography.titleMedium)
            }
            Text(
                "MeshTalk talks to people near you over Bluetooth Low Energy. Android needs your permission to " +
                    "find nearby devices, make your phone visible to them, and connect to them. " +
                    "On Android 11 and older, the system calls this \"Location\" because of how Bluetooth scanning was designed. " +
                    "MeshTalk does not read your location and has no internet access.",
                style = MaterialTheme.typography.bodyMedium,
            )
            Button(onClick = onGrant, modifier = Modifier.fillMaxWidth()) { Text("Allow Bluetooth access") }
            if (showOpenSettings) {
                Text(
                    "If the permission prompt does not appear, enable it in the app settings.",
                    style = MaterialTheme.typography.bodySmall,
                )
                OutlinedButton(onClick = onOpenSettings, modifier = Modifier.fillMaxWidth()) { Text("Open app settings") }
            }
        }
    }
}

@Composable
fun SectionLabel(text: String, modifier: Modifier = Modifier) {
    Text(
        text,
        modifier = modifier.padding(horizontal = 16.dp, vertical = 8.dp),
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.primary,
    )
}
