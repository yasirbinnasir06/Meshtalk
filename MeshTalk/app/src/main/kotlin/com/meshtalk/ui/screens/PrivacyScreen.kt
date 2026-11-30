package com.meshtalk.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.meshtalk.ui.components.RelaySwitchCard
import com.meshtalk.ui.viewmodel.SettingsViewModel
import com.meshtalk.ui.viewmodel.appViewModel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PrivacyScreen(onBack: () -> Unit) {
    val vm = appViewModel { SettingsViewModel(it.profileRepository, it.settingsRepository, it.deleteAllLocalData) }
    val relay by vm.relayEnabled.collectAsStateWithLifecycle()
    var confirmDelete by remember { mutableStateOf(false) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Privacy and security") },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } },
            )
        },
    ) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            InfoCard(
                "Your data stays on this phone",
                "MeshTalk has no account, no server and no analytics, and the app does not request internet access. " +
                    "Your username and contacts are stored only on this device and are excluded from Android backups.",
            )
            InfoCard(
                "Why Bluetooth permissions are needed",
                "Nearby devices (Android 12+): find, advertise to, and connect to nearby phones. " +
                    "Location (Android 11 and older): required by Android for Bluetooth scanning only; MeshTalk does not read your location.",
            )
            RelaySwitchCard(relay, vm::setRelayEnabled)
            InfoCard(
                "How messages are protected",
                "Messages are end-to-end encrypted (ECDH P-256 key agreement, AES-256-GCM). Your public key is shared " +
                    "only through the pairing QR code, in person, and your private key is protected by the Android Keystore. " +
                    "Only people you paired with can message you.\n\n" +
                    "Limits: keys are long-lived (no forward secrecy yet), and relays and nearby phones can see routing details " +
                    "such as sender and recipient IDs, but not message text. Messages are stored unencrypted in this app's private storage on your phone.",
            )
            OutlinedButton(onClick = { confirmDelete = true }, modifier = Modifier.fillMaxWidth()) {
                Icon(Icons.Default.Delete, null)
                Text("  Delete all data on this device")
            }
        }
    }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Delete all data?") },
            text = { Text("This removes your identity keys, username, contacts, messages and settings from this phone and returns MeshTalk to the welcome screen. It cannot be undone.") },
            confirmButton = { TextButton(onClick = { confirmDelete = false; vm.deleteAllLocalData() }) { Text("Delete") } },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun InfoCard(title: String, body: String) {
    Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(body, style = MaterialTheme.typography.bodyMedium)
        }
    }
}
