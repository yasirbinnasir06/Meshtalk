package com.meshtalk.ui.screens

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.filled.Bluetooth
import androidx.compose.material.icons.filled.Contacts
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Badge
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.meshtalk.bluetooth.BluetoothPermissions
import com.meshtalk.domain.model.ConnectionStatus
import com.meshtalk.ui.components.PermissionRationale
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.meshtalk.domain.model.ThemeMode
import com.meshtalk.ui.components.Avatar
import com.meshtalk.ui.components.BluetoothStatusChip
import com.meshtalk.ui.components.EmptyState
import com.meshtalk.ui.components.RelaySwitchCard
import com.meshtalk.ui.components.SectionLabel
import com.meshtalk.ui.viewmodel.BluetoothStatusViewModel
import com.meshtalk.ui.viewmodel.ChatsViewModel
import com.meshtalk.ui.viewmodel.ContactsViewModel
import com.meshtalk.ui.viewmodel.SettingsViewModel
import com.meshtalk.ui.viewmodel.appViewModel
import java.text.DateFormat
import java.util.Date

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    onOpenChat: (String) -> Unit,
    onOpenDevices: () -> Unit,
    onOpenPairing: () -> Unit,
    onOpenPrivacy: () -> Unit,
) {
    var tab by rememberSaveable { mutableIntStateOf(0) }
    val statusVm = appViewModel { BluetoothStatusViewModel(it.observeConnectionStatus, it.bluetoothRepository) }
    val status by statusVm.status.collectAsStateWithLifecycle()
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { statusVm.refresh() }
    val context = LocalContext.current
    var askedPermission by rememberSaveable { mutableStateOf(false) }
    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        askedPermission = true
        statusVm.refresh()
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("MeshTalk") },
                actions = { BluetoothStatusChip(status, Modifier.padding(end = 12.dp), onClick = onOpenDevices) },
            )
        },
        bottomBar = {
            NavigationBar {
                NavigationBarItem(tab == 0, { tab = 0 }, { Icon(Icons.AutoMirrored.Filled.Chat, null) }, label = { Text("Chats") })
                NavigationBarItem(tab == 1, { tab = 1 }, { Icon(Icons.Default.Contacts, null) }, label = { Text("Contacts") })
                NavigationBarItem(tab == 2, { tab = 2 }, { Icon(Icons.Default.Settings, null) }, label = { Text("Settings") })
            }
        },
        floatingActionButton = {
            when (tab) {
                0 -> FloatingActionButton(onClick = { tab = 1 }) { Icon(Icons.AutoMirrored.Filled.Chat, "New chat") }
                1 -> FloatingActionButton(onClick = onOpenPairing) { Icon(Icons.Default.PersonAdd, "Add contact") }
                else -> {}
            }
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            when (tab) {
                0 -> ChatsTab(
                    status = status,
                    askedPermission = askedPermission,
                    onRequestPermission = { permissionLauncher.launch(BluetoothPermissions.required()) },
                    onOpenAppSettings = {
                        context.startActivity(
                            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null)),
                        )
                    },
                    onOpenChat = onOpenChat,
                    onPair = onOpenPairing,
                )
                1 -> ContactsTab(onOpenChat, onOpenPairing, onOpenDevices)
                else -> SettingsTab(onOpenDevices, onOpenPairing, onOpenPrivacy)
            }
        }
    }
}

@Composable
private fun ChatsTab(
    status: ConnectionStatus,
    askedPermission: Boolean,
    onRequestPermission: () -> Unit,
    onOpenAppSettings: () -> Unit,
    onOpenChat: (String) -> Unit,
    onPair: () -> Unit,
) {
    val vm = appViewModel { ChatsViewModel(it.observeConversations, it.messageTransport, it.settingsRepository) }
    val conversations by vm.conversations.collectAsStateWithLifecycle()
    val running by vm.messagingRunning.collectAsStateWithLifecycle()
    val enabled by vm.messagingEnabled.collectAsStateWithLifecycle()

    Column(Modifier.fillMaxSize()) {
        when {
            status == ConnectionStatus.PERMISSION_NEEDED -> PermissionRationale(
                onGrant = onRequestPermission,
                showOpenSettings = askedPermission,
                onOpenSettings = onOpenAppSettings,
                modifier = Modifier.padding(16.dp),
            )
            status == ConnectionStatus.BLUETOOTH_OFF -> InfoBanner("Bluetooth is off. Turn it on to send and receive messages.")
            status == ConnectionStatus.UNSUPPORTED -> InfoBanner("This phone does not support Bluetooth Low Energy, so MeshTalk cannot work.")
            !enabled -> InfoBanner("Bluetooth messaging is switched off in Settings.")
            running -> InfoBanner("Bluetooth messaging is on. Keep MeshTalk open on both phones: background delivery is not built yet.")
        }
        if (conversations.isEmpty()) {
            EmptyState(
                icon = Icons.AutoMirrored.Filled.Chat,
                title = "No chats yet",
                message = "Pair with someone nearby by scanning each other's QR codes, then open them from Contacts to start a chat.",
            ) {
                Button(onClick = onPair) { Text("Pair a contact") }
            }
        } else {
            LazyColumn(Modifier.fillMaxSize()) {
                items(conversations, key = { it.contact.id }) { c ->
                    val last = c.lastMessage
                    val mine = last != null && last.senderId != c.contact.id
                    ListItem(
                        modifier = Modifier.clickable { onOpenChat(c.contact.id) },
                        leadingContent = { Avatar(c.contact.displayName) },
                        headlineContent = { Text(c.contact.displayName) },
                        supportingContent = { Text((if (mine) "You: " else "") + (last?.text ?: ""), maxLines = 1) },
                        trailingContent = {
                            Column(horizontalAlignment = Alignment.End) {
                                last?.let {
                                    Text(DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(it.timestampMillis)), style = MaterialTheme.typography.labelSmall)
                                }
                                if (c.unreadCount > 0) Badge { Text(c.unreadCount.toString()) }
                            }
                        },
                    )
                    HorizontalDivider()
                }
            }
        }
    }
}

@Composable
private fun InfoBanner(text: String) {
    Card(
        Modifier.fillMaxWidth().padding(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer),
    ) {
        Row(Modifier.padding(12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Default.Info, null)
            Text(text, style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
private fun ContactsTab(onOpenChat: (String) -> Unit, onPair: () -> Unit, onOpenDevices: () -> Unit) {
    val vm = appViewModel { ContactsViewModel(it.contactRepository) }
    val contacts by vm.contacts.collectAsStateWithLifecycle()

    if (contacts.isEmpty()) {
        EmptyState(
            icon = Icons.Default.Contacts,
            title = "No contacts yet",
            message = "Contacts are added by exchanging pairing codes in person. Nothing is uploaded anywhere.",
        ) {
            Button(onClick = onPair) { Text("Add via QR code") }
            Spacer(Modifier.height(8.dp))
            OutlinedButton(onClick = onOpenDevices) { Text("Bluetooth devices") }
        }
    } else {
        LazyColumn(Modifier.fillMaxSize()) {
            items(contacts, key = { it.id }) { c ->
                ListItem(
                    modifier = Modifier.clickable { onOpenChat(c.id) },
                    leadingContent = { Avatar(c.displayName) },
                    headlineContent = { Text(c.displayName) },
                    supportingContent = { Text("Paired in person") },
                )
                HorizontalDivider()
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SettingsTab(onOpenDevices: () -> Unit, onOpenPairing: () -> Unit, onOpenPrivacy: () -> Unit) {
    val vm = appViewModel { SettingsViewModel(it.profileRepository, it.settingsRepository, it.deleteAllLocalData) }
    val profile by vm.profile.collectAsStateWithLifecycle()
    val relay by vm.relayEnabled.collectAsStateWithLifecycle()
    val messaging by vm.messagingEnabled.collectAsStateWithLifecycle()
    val theme by vm.themeMode.collectAsStateWithLifecycle()

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        ListItem(
            leadingContent = { Avatar(profile?.username.orEmpty(), size = 56) },
            headlineContent = { Text(profile?.username ?: "…", style = MaterialTheme.typography.titleLarge) },
            supportingContent = { Text("Your name on MeshTalk") },
        )
        RelaySwitchCard(relay, vm::setRelayEnabled, Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
        ListItem(
            leadingContent = { Icon(Icons.Default.Bluetooth, null) },
            headlineContent = { Text("Bluetooth messaging") },
            supportingContent = { Text("Send and receive messages while MeshTalk is open") },
            trailingContent = { Switch(checked = messaging, onCheckedChange = vm::setMessagingEnabled) },
        )

        SectionLabel("Connections")
        ListItem(
            modifier = Modifier.clickable(onClick = onOpenDevices),
            leadingContent = { Icon(Icons.Default.Bluetooth, null) },
            headlineContent = { Text("Bluetooth devices") },
            supportingContent = { Text("Find nearby MeshTalk phones") },
        )
        ListItem(
            modifier = Modifier.clickable(onClick = onOpenPairing),
            leadingContent = { Icon(Icons.Default.QrCode2, null) },
            headlineContent = { Text("QR pairing") },
            supportingContent = { Text("Show your code or add a contact") },
        )

        SectionLabel("Privacy")
        ListItem(
            modifier = Modifier.clickable(onClick = onOpenPrivacy),
            leadingContent = { Icon(Icons.Default.Security, null) },
            headlineContent = { Text("Privacy and security") },
            supportingContent = { Text("Permissions, data on this device, delete data") },
        )

        SectionLabel("Appearance")
        Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ThemeMode.entries.forEach { mode ->
                FilterChip(
                    selected = theme == mode,
                    onClick = { vm.setThemeMode(mode) },
                    label = { Text(mode.name.lowercase().replaceFirstChar { it.uppercase() }) },
                )
            }
        }

        SectionLabel("About")
        ListItem(
            leadingContent = { Icon(Icons.Default.Info, null) },
            headlineContent = { Text("MeshTalk 0.2.0 (Phase 2)") },
            supportingContent = { Text("Bluetooth messaging with end-to-end encryption. Not yet tested on real devices.") },
        )
        Spacer(Modifier.height(24.dp))
    }
}
