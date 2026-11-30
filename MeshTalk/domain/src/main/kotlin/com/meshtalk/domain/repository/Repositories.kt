package com.meshtalk.domain.repository

import com.meshtalk.domain.model.AdapterState
import com.meshtalk.domain.model.Contact
import com.meshtalk.domain.model.ConversationSummary
import com.meshtalk.domain.model.DeliveryEvent
import com.meshtalk.domain.model.DeliveryStatus
import com.meshtalk.domain.model.DiscoveredDevice
import com.meshtalk.domain.model.Message
import com.meshtalk.domain.model.Packet
import com.meshtalk.domain.model.ThemeMode
import com.meshtalk.domain.model.UserProfile
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow

interface ProfileRepository {
    val profile: Flow<UserProfile?>
    suspend fun save(profile: UserProfile)

    /** Wipes profile, keys, contacts and settings from this device. */
    suspend fun deleteAllLocalData()
}

interface SettingsRepository {
    /** Mesh relay. Must default to false; only the user may enable it. */
    val relayEnabled: Flow<Boolean>

    /** Whether the app listens for / delivers messages over Bluetooth while it is open. Default true. */
    val messagingEnabled: Flow<Boolean>
    val themeMode: Flow<ThemeMode>
    suspend fun setRelayEnabled(enabled: Boolean)
    suspend fun setMessagingEnabled(enabled: Boolean)
    suspend fun setThemeMode(mode: ThemeMode)
}

interface ContactRepository {
    val contacts: Flow<List<Contact>>
    fun observe(id: String): Flow<Contact?>
    suspend fun add(contact: Contact)
}

interface MessageRepository {
    fun messages(contactId: String): Flow<List<Message>>
    fun summaries(): Flow<List<ConversationSummary>>

    /** Returns false when a message with the same id already exists (duplicate delivery). */
    suspend fun insert(message: Message, unread: Boolean): Boolean

    /** Never downgrades DELIVERED. */
    suspend fun updateStatus(id: String, status: DeliveryStatus)

    /** Our own messages that no device has accepted yet. */
    suspend fun pendingOutgoing(): List<Message>
    suspend fun markRead(contactId: String)
    suspend fun deleteAll()
}

/** Moves encrypted [Packet]s between phones. The BLE implementation lives in the :bluetooth module. */
interface MessageTransport {
    val isRunning: StateFlow<Boolean>
    val incoming: Flow<Packet>
    val deliveries: Flow<DeliveryEvent>

    /** Starts the GATT server, advertising and the delivery loop. Fails if Bluetooth or permissions are unavailable. */
    fun start(): Result<Unit>
    fun stop()

    /** Queues a packet; it is delivered when the destination (or, if enabled, a relay) is nearby. */
    fun enqueue(packet: Packet)
}

interface BluetoothRepository {
    val adapterState: Flow<AdapterState>
    val permissionsGranted: StateFlow<Boolean>
    val isScanning: StateFlow<Boolean>
    val isAdvertising: StateFlow<Boolean>

    /** Re-read runtime permission state (call after the permission dialog and on resume). */
    fun refreshPermissions()

    /**
     * Cold flow of real BLE scan results filtered by the MeshTalk service UUID.
     * Scanning starts on collection and stops on cancellation. Fails with an exception when
     * Bluetooth is off, permissions are missing, or the platform reports a scan failure.
     */
    fun scanForPeers(): Flow<DiscoveredDevice>

    /** Starts real, connectable BLE advertising of the MeshTalk service UUID. */
    suspend fun startAdvertising(): Result<Unit>
    fun stopAdvertising()
}
