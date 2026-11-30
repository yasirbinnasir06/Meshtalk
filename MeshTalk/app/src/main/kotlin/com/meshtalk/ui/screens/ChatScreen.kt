package com.meshtalk.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.meshtalk.domain.model.DeliveryStatus
import com.meshtalk.ui.components.Avatar
import com.meshtalk.ui.components.EmptyState
import com.meshtalk.ui.viewmodel.ChatViewModel
import com.meshtalk.ui.viewmodel.appViewModel
import java.text.DateFormat
import java.util.Date

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChatScreen(contactId: String, onBack: () -> Unit) {
    val vm = appViewModel {
        ChatViewModel(contactId, it.contactRepository, it.messageRepository, it.messagingEngine, it.messageTransport)
    }
    val contact by vm.contact.collectAsStateWithLifecycle()
    val messages by vm.messages.collectAsStateWithLifecycle()
    val running by vm.messagingRunning.collectAsStateWithLifecycle()
    val error by vm.error.collectAsStateWithLifecycle()
    var draft by rememberSaveable { mutableStateOf("") }
    val listState = rememberLazyListState()

    LaunchedEffect(messages.size) {
        if (messages.isNotEmpty()) listState.animateScrollToItem(messages.lastIndex)
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Avatar(contact?.displayName.orEmpty(), size = 36)
                        Text(contact?.displayName ?: "Unknown contact")
                    }
                },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } },
            )
        },
        bottomBar = {
            Column(Modifier.imePadding().navigationBarsPadding()) {
                Surface(
                    color = if (running) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.tertiaryContainer,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        if (running) {
                            "Bluetooth messaging is on. Messages go out when ${contact?.displayName ?: "your contact"} is nearby with MeshTalk open."
                        } else {
                            "Bluetooth messaging is paused (check Bluetooth, permissions and Settings). Messages will wait."
                        },
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                error?.let {
                    Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp), style = MaterialTheme.typography.bodySmall)
                }
                Row(Modifier.padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = draft,
                        onValueChange = { draft = it },
                        placeholder = { Text("Message") },
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(28.dp),
                        maxLines = 4,
                    )
                    IconButton(
                        onClick = { vm.send(draft) { draft = "" } },
                        enabled = draft.isNotBlank() && contact != null,
                    ) { Icon(Icons.AutoMirrored.Filled.Send, "Send") }
                }
            }
        },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            if (messages.isEmpty()) {
                EmptyState(
                    icon = Icons.AutoMirrored.Filled.Chat,
                    title = "No messages yet",
                    message = "Messages with ${contact?.displayName ?: "this contact"} are end-to-end encrypted and travel over Bluetooth only.",
                )
            } else {
                LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize().padding(horizontal = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    items(messages, key = { it.id }) { m ->
                        val mine = m.senderId != contactId
                        Column(Modifier.fillMaxWidth(), horizontalAlignment = if (mine) Alignment.End else Alignment.Start) {
                            Surface(
                                shape = RoundedCornerShape(16.dp),
                                color = if (mine) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant,
                            ) { Text(m.text, Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) }
                            val time = DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(m.timestampMillis))
                            Text(
                                if (mine) "$time · ${statusLabel(m.status)}" else time,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }
    }
}

private fun statusLabel(status: DeliveryStatus) = when (status) {
    DeliveryStatus.PENDING -> "Waiting for contact to be nearby"
    DeliveryStatus.SENT -> "Handed to a relay"
    DeliveryStatus.DELIVERED -> "Delivered to their phone"
    DeliveryStatus.FAILED -> "Failed"
}
