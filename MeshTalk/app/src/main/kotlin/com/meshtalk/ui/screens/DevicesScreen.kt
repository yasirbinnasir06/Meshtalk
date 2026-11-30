package com.meshtalk.ui.screens

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Bluetooth
import androidx.compose.material.icons.filled.BluetoothDisabled
import androidx.compose.material.icons.filled.BluetoothSearching
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.meshtalk.bluetooth.BluetoothPermissions
import com.meshtalk.domain.model.ConnectionStatus
import com.meshtalk.ui.components.BluetoothStatusChip
import com.meshtalk.ui.components.EmptyState
import com.meshtalk.ui.components.PermissionRationale
import com.meshtalk.ui.viewmodel.DevicesViewModel
import com.meshtalk.ui.viewmodel.appViewModel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DevicesScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val vm = appViewModel { DevicesViewModel(it.bluetoothRepository, it.observeConnectionStatus) }
    val status by vm.status.collectAsStateWithLifecycle()
    val devices by vm.devices.collectAsStateWithLifecycle()
    val scanning by vm.isScanning.collectAsStateWithLifecycle()
    val error by vm.error.collectAsStateWithLifecycle()

    var askedOnce by rememberSaveable { mutableStateOf(false) }
    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        askedOnce = true
        vm.refreshPermissions()
    }

    // Bluetooth lifecycle: re-check state when returning from system settings; never scan in the background.
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { vm.refreshPermissions() }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { vm.stopAll() }
    DisposableEffect(Unit) { onDispose { vm.stopAll() } }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Bluetooth devices") },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } },
                actions = { BluetoothStatusChip(status, Modifier.padding(end = 12.dp)) },
            )
        },
    ) { padding ->
        LazyColumn(Modifier.fillMaxSize().padding(padding), contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            when (status) {
                ConnectionStatus.UNSUPPORTED -> item {
                    EmptyState(
                        Icons.Default.BluetoothDisabled, "Bluetooth LE not available",
                        "This device does not support Bluetooth Low Energy, which MeshTalk requires.",
                        Modifier.fillMaxWidth(),
                    )
                }
                ConnectionStatus.BLUETOOTH_OFF -> item {
                    EmptyState(
                        Icons.Default.BluetoothDisabled, "Bluetooth is off",
                        "Turn on Bluetooth to find people nearby. MeshTalk never uses the internet.",
                        Modifier.fillMaxWidth(),
                    ) {
                        Button(onClick = { context.startActivity(Intent(Settings.ACTION_BLUETOOTH_SETTINGS)) }) { Text("Open Bluetooth settings") }
                    }
                }
                ConnectionStatus.PERMISSION_NEEDED -> item {
                    PermissionRationale(
                        onGrant = { permissionLauncher.launch(BluetoothPermissions.required()) },
                        showOpenSettings = askedOnce,
                        onOpenSettings = {
                            context.startActivity(
                                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null)),
                            )
                        },
                    )
                }
                ConnectionStatus.READY, ConnectionStatus.ACTIVE -> {
                    item {
                        Button(onClick = vm::toggleScan, modifier = Modifier.fillMaxWidth()) {
                            if (scanning) {
                                CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onPrimary)
                                Text("  Stop searching")
                            } else {
                                Text("Search for nearby devices")
                            }
                        }
                    }
                    error?.let { msg ->
                        item { Text(msg, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium) }
                    }
                    if (devices.isEmpty()) {
                        item {
                            EmptyState(
                                Icons.Default.BluetoothSearching,
                                if (scanning) "Searching…" else "No devices found",
                                if (scanning) "Looking for phones running MeshTalk. Search stops after 30 seconds."
                                else "Phones running MeshTalk with Bluetooth messaging on (and the app open) appear here. Delivery to your contacts happens automatically.",
                                Modifier.fillMaxWidth(),
                            )
                        }
                    } else {
                        items(devices, key = { it.address }) { d ->
                            Column {
                                ListItem(
                                    leadingContent = { Icon(Icons.Default.Bluetooth, null) },
                                    headlineContent = { Text(d.name ?: "MeshTalk device") },
                                    supportingContent = { Text("${d.address} · signal ${d.rssi} dBm") },
                                )
                                HorizontalDivider()
                            }
                        }
                    }
                }
            }
        }
    }
}
