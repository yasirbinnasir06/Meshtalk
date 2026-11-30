package com.meshtalk.bluetooth

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattServer
import android.bluetooth.BluetoothGattServerCallback
import android.bluetooth.BluetoothGattService
import android.bluetooth.BluetoothManager
import android.content.Context
import com.meshtalk.domain.model.DeliveryEvent
import com.meshtalk.domain.model.DiscoveredDevice
import com.meshtalk.domain.model.Packet
import com.meshtalk.domain.model.PacketCodec
import com.meshtalk.domain.model.bytesToUuid
import com.meshtalk.domain.model.uuidToBytes
import com.meshtalk.domain.repository.BluetoothRepository
import com.meshtalk.domain.repository.MessageTransport
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.io.ByteArrayOutputStream
import java.util.concurrent.ConcurrentHashMap

/**
 * Real BLE message transport. Every phone is both:
 *  - a GATT *server* (peripheral): advertises the MeshTalk service; peers write packets to it.
 *  - a GATT *client* (central): when it has something to send, it scans, connects to nearby MeshTalk phones,
 *    reads their identity and writes the packets that are for them (or hands them to a relay).
 *
 * Relay: a phone with Relay Mode ON sets the relay flag in its identity and accepts packets addressed to others,
 * then forwards them (ttl - 1) to whoever it meets next. Relays only ever see encrypted payloads.
 *
 * Runs while the app is open. There is no background service yet.
 * NOT TESTED ON REAL HARDWARE in this build; see the project notes.
 */
@SuppressLint("MissingPermission") // start() verifies permissions; later calls only happen while running.
class BleMessageTransport(
    context: Context,
    private val bluetooth: BluetoothRepository,
    private val localUserId: StateFlow<String?>,
    private val relayEnabled: StateFlow<Boolean>,
) : MessageTransport {

    private val appContext = context.applicationContext
    private val manager: BluetoothManager? = appContext.getSystemService(BluetoothManager::class.java)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private val _isRunning = MutableStateFlow(false)
    override val isRunning: StateFlow<Boolean> = _isRunning.asStateFlow()

    private val _incoming = MutableSharedFlow<Packet>(extraBufferCapacity = 64)
    override val incoming: Flow<Packet> = _incoming.asSharedFlow()

    private val _deliveries = MutableSharedFlow<DeliveryEvent>(extraBufferCapacity = 64)
    override val deliveries: Flow<DeliveryEvent> = _deliveries.asSharedFlow()

    private class OutboxEntry(
        val packet: Packet,
        val isOwn: Boolean,
        val addedAt: Long = System.currentTimeMillis(),
        val handedTo: MutableSet<String> = mutableSetOf(),
    )

    private val outbox = mutableListOf<OutboxEntry>() // guarded by synchronized(outbox)
    private val seen = LinkedHashSet<String>() // message ids already accepted; guarded by synchronized(seen)
    private val assemblers = ConcurrentHashMap<String, ByteArrayOutputStream>()
    private val wake = Channel<Unit>(Channel.CONFLATED)

    @Volatile private var server: BluetoothGattServer? = null
    private var loopJob: Job? = null

    // ---------------------------------------------------------------- lifecycle

    override fun start(): Result<Unit> {
        if (_isRunning.value) return Result.success(Unit)
        bluetooth.refreshPermissions()
        val mgr = manager ?: return Result.failure(IllegalStateException("Bluetooth is unavailable."))
        val adapter = mgr.adapter
        if (adapter == null || !adapter.isEnabled) {
            return Result.failure(IllegalStateException("Bluetooth is turned off."))
        }
        if (!BluetoothPermissions.allGranted(appContext)) {
            return Result.failure(SecurityException("Bluetooth permissions have not been granted."))
        }
        if (localUserId.value == null) return Result.failure(IllegalStateException("Create a profile first."))

        val gattServer = mgr.openGattServer(appContext, serverCallback)
            ?: return Result.failure(IllegalStateException("Could not open the Bluetooth GATT server."))
        val service = BluetoothGattService(MeshTalkBle.SERVICE_UUID, BluetoothGattService.SERVICE_TYPE_PRIMARY)
        service.addCharacteristic(
            BluetoothGattCharacteristic(
                MeshTalkBle.IDENTITY_CHARACTERISTIC_UUID,
                BluetoothGattCharacteristic.PROPERTY_READ,
                BluetoothGattCharacteristic.PERMISSION_READ,
            ),
        )
        service.addCharacteristic(
            BluetoothGattCharacteristic(
                MeshTalkBle.MESSAGE_WRITE_CHARACTERISTIC_UUID,
                BluetoothGattCharacteristic.PROPERTY_WRITE,
                BluetoothGattCharacteristic.PERMISSION_WRITE,
            ),
        )
        server = gattServer
        if (!gattServer.addService(service)) {
            gattServer.close()
            server = null
            return Result.failure(IllegalStateException("Could not register the MeshTalk Bluetooth service."))
        }
        _isRunning.value = true
        loopJob = scope.launch { deliveryLoop() }
        // Advertising starts in onServiceAdded, once the service is registered.
        return Result.success(Unit)
    }

    override fun stop() {
        loopJob?.cancel()
        loopJob = null
        bluetooth.stopAdvertising()
        try {
            server?.close()
        } catch (_: Exception) {
            // Bluetooth already off.
        }
        server = null
        assemblers.clear()
        _isRunning.value = false
    }

    override fun enqueue(packet: Packet) {
        addToOutbox(packet, isOwn = true)
        wake.trySend(Unit)
    }

    // ---------------------------------------------------------------- server side (receiving)

    private val serverCallback = object : BluetoothGattServerCallback() {
        override fun onServiceAdded(status: Int, service: BluetoothGattService) {
            if (status == BluetoothGatt.GATT_SUCCESS && _isRunning.value) {
                scope.launch { bluetooth.startAdvertising() }
            }
        }

        override fun onConnectionStateChange(device: BluetoothDevice, status: Int, newState: Int) {
            if (newState == android.bluetooth.BluetoothProfile.STATE_DISCONNECTED) assemblers.remove(device.address)
        }

        override fun onCharacteristicReadRequest(
            device: BluetoothDevice,
            requestId: Int,
            offset: Int,
            characteristic: BluetoothGattCharacteristic,
        ) {
            val srv = server ?: return
            if (characteristic.uuid == MeshTalkBle.IDENTITY_CHARACTERISTIC_UUID) {
                val value = identityBytes()
                val slice = if (offset <= value.size) value.copyOfRange(offset, value.size) else ByteArray(0)
                srv.sendResponse(device, requestId, BluetoothGatt.GATT_SUCCESS, offset, slice)
            } else {
                srv.sendResponse(device, requestId, BluetoothGatt.GATT_READ_NOT_PERMITTED, offset, null)
            }
        }

        override fun onCharacteristicWriteRequest(
            device: BluetoothDevice,
            requestId: Int,
            characteristic: BluetoothGattCharacteristic,
            preparedWrite: Boolean,
            responseNeeded: Boolean,
            offset: Int,
            value: ByteArray?,
        ) {
            val accepted = !preparedWrite &&
                characteristic.uuid == MeshTalkBle.MESSAGE_WRITE_CHARACTERISTIC_UUID &&
                value != null &&
                handleChunk(device.address, value)
            if (responseNeeded) {
                server?.sendResponse(
                    device,
                    requestId,
                    if (accepted) BluetoothGatt.GATT_SUCCESS else BluetoothGatt.GATT_FAILURE,
                    0,
                    null,
                )
            }
        }
    }

    private fun identityBytes(): ByteArray {
        val flags = if (relayEnabled.value) MeshTalkBle.IDENTITY_FLAG_RELAY else 0
        val id = localUserId.value?.let { uuidToBytes(it) } ?: ByteArray(16)
        return byteArrayOf(MeshTalkBle.PROTOCOL_VERSION.toByte(), flags.toByte()) + id
    }

    /** Returns false to make the peer's write fail (malformed, too big, or a packet we refuse). */
    private fun handleChunk(address: String, value: ByteArray): Boolean {
        if (value.isEmpty()) return false
        val flags = value[0].toInt()
        val buffer = if (flags and MeshTalkBle.CHUNK_FIRST != 0) {
            ByteArrayOutputStream().also { assemblers[address] = it }
        } else {
            assemblers[address] ?: return false
        }
        buffer.write(value, 1, value.size - 1)
        if (buffer.size() > MAX_PACKET_BYTES) {
            assemblers.remove(address)
            return false
        }
        if (flags and MeshTalkBle.CHUNK_LAST == 0) return true
        assemblers.remove(address)
        return acceptPacket(buffer.toByteArray())
    }

    private fun acceptPacket(bytes: ByteArray): Boolean {
        val packet = PacketCodec.decode(bytes) ?: return false
        val me = localUserId.value ?: return false

        val duplicate = synchronized(seen) {
            val added = seen.add(packet.messageId)
            if (seen.size > SEEN_LIMIT) seen.remove(seen.first())
            !added
        }
        if (duplicate) return true // already have it; tell the sender it is done

        if (packet.destinationId == me) {
            _incoming.tryEmit(packet)
            return true
        }
        if (relayEnabled.value && packet.ttl > 0 && packet.sourceId != me) {
            addToOutbox(packet.copy(ttl = packet.ttl - 1), isOwn = false)
            wake.trySend(Unit)
            return true
        }
        // Not for us and we are not a relay: refuse, and forget it so a later legitimate offer is not blocked.
        synchronized(seen) { seen.remove(packet.messageId) }
        return false
    }

    // ---------------------------------------------------------------- client side (delivering)

    private fun addToOutbox(packet: Packet, isOwn: Boolean) {
        synchronized(outbox) {
            if (outbox.any { it.packet.messageId == packet.messageId }) return
            outbox.add(OutboxEntry(packet, isOwn))
        }
    }

    private fun pruneOutbox() {
        val cutoff = System.currentTimeMillis() - RELAY_ENTRY_LIFETIME_MS
        synchronized(outbox) {
            outbox.removeAll { !it.isOwn && it.addedAt < cutoff }
            while (outbox.size > OUTBOX_LIMIT) {
                val oldestRelay = outbox.firstOrNull { !it.isOwn } ?: break
                outbox.remove(oldestRelay)
            }
        }
    }

    private fun hasWork(): Boolean = synchronized(outbox) { outbox.isNotEmpty() }

    private suspend fun deliveryLoop() {
        while (true) {
            try {
                if (hasWork()) deliveryPass()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // One bad pass must never stop messaging; try again next round.
            }
            delay(MIN_PASS_GAP_MS) // stays under Android's scan start rate limit
            withTimeoutOrNull(PASS_INTERVAL_MS) { wake.receive() }
        }
    }

    private suspend fun deliveryPass() {
        pruneOutbox()
        val found = LinkedHashMap<String, DiscoveredDevice>()
        try {
            withTimeoutOrNull(SCAN_WINDOW_MS) {
                bluetooth.scanForPeers().collect { found[it.address] = it }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            return
        }
        for (peer in found.values) {
            if (!hasWork()) break
            deliverTo(peer.address)
        }
    }

    private suspend fun deliverTo(address: String) {
        val adapter = manager?.adapter ?: return
        val device = try {
            adapter.getRemoteDevice(address)
        } catch (_: IllegalArgumentException) {
            return
        }
        val session = GattClientSession(appContext, device)
        try {
            if (!session.connect()) return
            if (!session.discoverMeshTalkService()) return
            session.requestMtu()
            val identity = session.readIdentity() ?: return
            if (identity.size < IDENTITY_SIZE || identity[0].toInt() != MeshTalkBle.PROTOCOL_VERSION) return
            val peerIsRelay = identity[1].toInt() and MeshTalkBle.IDENTITY_FLAG_RELAY != 0
            val peerId = bytesToUuid(identity.copyOfRange(2, IDENTITY_SIZE))
            if (peerId == localUserId.value) return

            val candidates = synchronized(outbox) {
                outbox.filter { entry ->
                    val p = entry.packet
                    p.destinationId == peerId ||
                        (peerIsRelay && p.ttl > 0 && p.sourceId != peerId && peerId !in entry.handedTo)
                }
            }
            for (entry in candidates) {
                if (!session.writePacket(PacketCodec.encode(entry.packet))) break
                onPacketAccepted(entry, peerId)
            }
        } finally {
            session.close()
        }
    }

    private fun onPacketAccepted(entry: OutboxEntry, peerId: String) {
        val reachedDestination = entry.packet.destinationId == peerId
        synchronized(outbox) {
            if (reachedDestination) outbox.remove(entry) else entry.handedTo.add(peerId)
        }
        if (entry.isOwn) _deliveries.tryEmit(DeliveryEvent(entry.packet.messageId, reachedDestination))
    }

    private companion object {
        const val IDENTITY_SIZE = 18
        const val MAX_PACKET_BYTES = 2048
        const val SEEN_LIMIT = 500
        const val OUTBOX_LIMIT = 200
        const val RELAY_ENTRY_LIFETIME_MS = 30 * 60 * 1000L
        const val SCAN_WINDOW_MS = 6_000L
        const val MIN_PASS_GAP_MS = 6_000L
        const val PASS_INTERVAL_MS = 15_000L
    }
}
