package com.meshtalk.bluetooth

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothProfile
import android.bluetooth.BluetoothStatusCodes
import android.content.Context
import android.os.Build
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull

/**
 * One short-lived GATT client connection to a peer: connect, discover, read identity, write packets, close.
 * Every step has a timeout so a misbehaving peer can never hang the delivery loop.
 */
@SuppressLint("MissingPermission") // BleMessageTransport verifies permissions before creating a session.
internal class GattClientSession(
    private val context: Context,
    private val device: BluetoothDevice,
) {
    private var gatt: BluetoothGatt? = null
    private var identityCharacteristic: BluetoothGattCharacteristic? = null
    private var writeCharacteristic: BluetoothGattCharacteristic? = null

    @Volatile private var connected: CompletableDeferred<Boolean>? = null
    @Volatile private var discovered: CompletableDeferred<Boolean>? = null
    @Volatile private var mtuResult: CompletableDeferred<Int>? = null
    @Volatile private var readResult: CompletableDeferred<ByteArray?>? = null
    @Volatile private var writeResult: CompletableDeferred<Boolean>? = null

    @Volatile private var mtu: Int = DEFAULT_MTU

    private val callback = object : BluetoothGattCallback() {
        override fun onConnectionStateChange(g: BluetoothGatt, status: Int, newState: Int) {
            if (newState == BluetoothProfile.STATE_CONNECTED && status == BluetoothGatt.GATT_SUCCESS) {
                connected?.complete(true)
            } else {
                // Disconnected (or failed): release anything still waiting.
                connected?.complete(false)
                discovered?.complete(false)
                mtuResult?.complete(mtu)
                readResult?.complete(null)
                writeResult?.complete(false)
            }
        }

        override fun onServicesDiscovered(g: BluetoothGatt, status: Int) {
            discovered?.complete(status == BluetoothGatt.GATT_SUCCESS)
        }

        override fun onMtuChanged(g: BluetoothGatt, newMtu: Int, status: Int) {
            if (status == BluetoothGatt.GATT_SUCCESS) mtu = newMtu
            mtuResult?.complete(mtu)
        }

        @Deprecated("Used on Android 12 and lower")
        @Suppress("DEPRECATION")
        override fun onCharacteristicRead(g: BluetoothGatt, c: BluetoothGattCharacteristic, status: Int) {
            readResult?.complete(if (status == BluetoothGatt.GATT_SUCCESS) c.value else null)
        }

        override fun onCharacteristicRead(g: BluetoothGatt, c: BluetoothGattCharacteristic, value: ByteArray, status: Int) {
            readResult?.complete(if (status == BluetoothGatt.GATT_SUCCESS) value else null)
        }

        override fun onCharacteristicWrite(g: BluetoothGatt, c: BluetoothGattCharacteristic, status: Int) {
            writeResult?.complete(status == BluetoothGatt.GATT_SUCCESS)
        }
    }

    suspend fun connect(): Boolean {
        val result = CompletableDeferred<Boolean>()
        connected = result
        gatt = device.connectGatt(context, false, callback, BluetoothDevice.TRANSPORT_LE)
        return withTimeoutOrNull(CONNECT_TIMEOUT_MS) { result.await() } == true
    }

    suspend fun discoverMeshTalkService(): Boolean {
        val g = gatt ?: return false
        val result = CompletableDeferred<Boolean>()
        discovered = result
        if (!g.discoverServices()) return false
        if (withTimeoutOrNull(STEP_TIMEOUT_MS) { result.await() } != true) return false
        val service = g.getService(MeshTalkBle.SERVICE_UUID) ?: return false
        identityCharacteristic = service.getCharacteristic(MeshTalkBle.IDENTITY_CHARACTERISTIC_UUID)
        writeCharacteristic = service.getCharacteristic(MeshTalkBle.MESSAGE_WRITE_CHARACTERISTIC_UUID)
        return identityCharacteristic != null && writeCharacteristic != null
    }

    /** Best effort: a larger MTU means fewer chunks. Falls back to the default 23 bytes. */
    suspend fun requestMtu() {
        val g = gatt ?: return
        val result = CompletableDeferred<Int>()
        mtuResult = result
        if (g.requestMtu(REQUESTED_MTU)) withTimeoutOrNull(STEP_TIMEOUT_MS) { result.await() }
    }

    suspend fun readIdentity(): ByteArray? {
        val g = gatt ?: return null
        val characteristic = identityCharacteristic ?: return null
        val result = CompletableDeferred<ByteArray?>()
        readResult = result
        if (!g.readCharacteristic(characteristic)) return null
        return withTimeoutOrNull(STEP_TIMEOUT_MS) { result.await() }
    }

    /** Writes one packet as ordered chunks. Returns true only if the peer accepted the whole packet. */
    suspend fun writePacket(packet: ByteArray): Boolean {
        val maxData = (mtu - ATT_OVERHEAD - 1).coerceAtLeast(16)
        var offset = 0
        while (offset < packet.size) {
            val end = minOf(offset + maxData, packet.size)
            var flags = 0
            if (offset == 0) flags = flags or MeshTalkBle.CHUNK_FIRST
            if (end == packet.size) flags = flags or MeshTalkBle.CHUNK_LAST
            val chunk = ByteArray(1 + end - offset)
            chunk[0] = flags.toByte()
            System.arraycopy(packet, offset, chunk, 1, end - offset)
            if (!writeChunk(chunk)) return false
            offset = end
        }
        return true
    }

    private suspend fun writeChunk(chunk: ByteArray): Boolean {
        val g = gatt ?: return false
        val characteristic = writeCharacteristic ?: return false
        val result = CompletableDeferred<Boolean>()
        writeResult = result
        if (!startWrite(g, characteristic, chunk)) return false
        return withTimeoutOrNull(STEP_TIMEOUT_MS) { result.await() } == true
    }

    @Suppress("DEPRECATION")
    private fun startWrite(g: BluetoothGatt, c: BluetoothGattCharacteristic, value: ByteArray): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            g.writeCharacteristic(c, value, BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT) == BluetoothStatusCodes.SUCCESS
        } else {
            c.writeType = BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
            c.value = value
            g.writeCharacteristic(c)
        }

    fun close() {
        try {
            gatt?.disconnect()
            gatt?.close()
        } catch (_: Exception) {
            // Already closed or Bluetooth switched off.
        }
        gatt = null
    }

    private companion object {
        const val DEFAULT_MTU = 23
        const val REQUESTED_MTU = 185
        const val ATT_OVERHEAD = 3
        const val CONNECT_TIMEOUT_MS = 10_000L
        const val STEP_TIMEOUT_MS = 8_000L
    }
}
