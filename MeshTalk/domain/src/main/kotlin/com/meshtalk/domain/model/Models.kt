package com.meshtalk.domain.model

/**
 * The local user. [privateKey] never leaves the device (the data layer wraps it with the Android Keystore);
 * only [publicKey] is shared, inside the pairing QR code.
 */
data class UserProfile(val id: String, val username: String, val publicKey: String, val privateKey: String)

/** A person paired in real life. [publicKey] came from their QR code and is what messages to them are encrypted for. */
data class Contact(val id: String, val displayName: String, val publicKey: String)

enum class DeliveryStatus { PENDING, SENT, DELIVERED, FAILED }

data class Message(
    val id: String,
    val conversationId: String,
    val senderId: String,
    val text: String,
    val timestampMillis: Long,
    val status: DeliveryStatus,
)

data class Conversation(val contact: Contact, val lastMessage: Message?, val unreadCount: Int)

data class ConversationSummary(val contactId: String, val lastMessage: Message, val unreadCount: Int)

/** A nearby BLE peripheral that advertises the MeshTalk service UUID. */
data class DiscoveredDevice(
    val address: String,
    val name: String?,
    val rssi: Int,
    val lastSeenMillis: Long,
)

enum class AdapterState { UNSUPPORTED, OFF, ON }

/** Status shown by the indicator. There is no per-peer "connected": links are short-lived write sessions. */
enum class ConnectionStatus { UNSUPPORTED, BLUETOOTH_OFF, PERMISSION_NEEDED, READY, ACTIVE }

enum class ThemeMode { SYSTEM, LIGHT, DARK }

enum class AddContactResult { ADDED, INVALID_CODE, OWN_CODE }

/**
 * What actually travels over BLE. [payload] is already end-to-end encrypted, so relays can read only
 * the routing fields (ids, ttl, timestamp), never the message text.
 */
data class Packet(
    val messageId: String,
    val sourceId: String,
    val destinationId: String,
    val ttl: Int,
    val timestampMillis: Long,
    val payload: ByteArray,
)

/** [reachedDestination] is true when the destination phone itself accepted the packet, false when a relay took it. */
data class DeliveryEvent(val messageId: String, val reachedDestination: Boolean)
