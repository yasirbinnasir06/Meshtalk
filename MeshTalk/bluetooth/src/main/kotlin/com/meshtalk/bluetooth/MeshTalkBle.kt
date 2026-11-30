package com.meshtalk.bluetooth

import java.util.UUID

/**
 * BLE contract shared by every MeshTalk client (Android now, iOS later). iOS CoreBluetooth must use
 * exactly these UUIDs and byte layouts.
 *
 * GATT service [SERVICE_UUID]:
 *  - IDENTITY (read):  [version=1][flags][16-byte user id]    flags bit0 = this phone relays for others
 *  - MESSAGE_WRITE (write with response): chunks of one packet (see PacketCodec in :domain).
 *      chunk = [chunkFlags] + data, chunkFlags bit0 = first chunk, bit1 = last chunk.
 *      Chunks are written in order; the response to the LAST chunk reports whether the packet was accepted.
 */
object MeshTalkBle {
    const val PROTOCOL_VERSION = 1
    const val IDENTITY_FLAG_RELAY = 1
    const val CHUNK_FIRST = 1
    const val CHUNK_LAST = 2

    val SERVICE_UUID: UUID = UUID.fromString("6e5d1f10-8a3c-4c5e-9b1d-2f7a4d6c8e01")
    val MESSAGE_WRITE_CHARACTERISTIC_UUID: UUID = UUID.fromString("6e5d1f10-8a3c-4c5e-9b1d-2f7a4d6c8e02")
    val IDENTITY_CHARACTERISTIC_UUID: UUID = UUID.fromString("6e5d1f10-8a3c-4c5e-9b1d-2f7a4d6c8e04")
}
