package com.meshtalk.domain.model

import java.nio.ByteBuffer
import java.util.UUID

fun uuidToBytes(uuid: String): ByteArray {
    val u = UUID.fromString(uuid)
    return ByteBuffer.allocate(16).putLong(u.mostSignificantBits).putLong(u.leastSignificantBits).array()
}

fun bytesToUuid(bytes: ByteArray): String {
    val b = ByteBuffer.wrap(bytes)
    return UUID(b.long, b.long).toString()
}

/**
 * Wire format (big-endian), identical on every platform:
 *   [0]      version (=1)
 *   [1]      ttl (remaining relay hops)
 *   [2..17]  message id (UUID)
 *   [18..33] source user id (UUID)
 *   [34..49] destination user id (UUID)
 *   [50..57] timestamp, millis since epoch
 *   [58..59] payload length (unsigned)
 *   [60..]   payload (nonce || AES-GCM ciphertext)
 */
object PacketCodec {
    const val VERSION = 1
    const val MAX_PAYLOAD = 1024
    private const val HEADER_SIZE = 60

    fun encode(packet: Packet): ByteArray {
        require(packet.payload.size <= MAX_PAYLOAD) { "payload too large" }
        return ByteBuffer.allocate(HEADER_SIZE + packet.payload.size)
            .put(VERSION.toByte())
            .put(packet.ttl.coerceIn(0, 255).toByte())
            .put(uuidToBytes(packet.messageId))
            .put(uuidToBytes(packet.sourceId))
            .put(uuidToBytes(packet.destinationId))
            .putLong(packet.timestampMillis)
            .putShort(packet.payload.size.toShort())
            .put(packet.payload)
            .array()
    }

    fun decode(bytes: ByteArray): Packet? {
        if (bytes.size < HEADER_SIZE) return null
        return try {
            val b = ByteBuffer.wrap(bytes)
            if (b.get().toInt() != VERSION) return null
            val ttl = b.get().toInt() and 0xFF
            val id = ByteArray(16).also { b.get(it) }
            val src = ByteArray(16).also { b.get(it) }
            val dst = ByteArray(16).also { b.get(it) }
            val ts = b.long
            val len = b.short.toInt() and 0xFFFF
            if (len > MAX_PAYLOAD || b.remaining() != len) return null
            val payload = ByteArray(len).also { b.get(it) }
            Packet(bytesToUuid(id), bytesToUuid(src), bytesToUuid(dst), ttl, ts, payload)
        } catch (_: RuntimeException) {
            null
        }
    }
}
