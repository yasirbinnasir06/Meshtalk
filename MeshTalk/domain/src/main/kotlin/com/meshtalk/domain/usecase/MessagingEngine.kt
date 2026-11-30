package com.meshtalk.domain.usecase

import com.meshtalk.domain.crypto.E2eCrypto
import com.meshtalk.domain.model.Contact
import com.meshtalk.domain.model.DeliveryEvent
import com.meshtalk.domain.model.DeliveryStatus
import com.meshtalk.domain.model.Message
import com.meshtalk.domain.model.Packet
import com.meshtalk.domain.model.UserProfile
import com.meshtalk.domain.repository.ContactRepository
import com.meshtalk.domain.repository.MessageRepository
import com.meshtalk.domain.repository.MessageTransport
import com.meshtalk.domain.repository.ProfileRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.util.UUID

/**
 * Glue between storage, encryption and the BLE transport.
 * Sending = encrypt + store as PENDING + queue; incoming packets are decrypted and stored;
 * delivery events upgrade the status. Nothing is marked sent unless a device really accepted it.
 */
class MessagingEngine(
    private val profiles: ProfileRepository,
    private val contacts: ContactRepository,
    private val messages: MessageRepository,
    private val transport: MessageTransport,
    scope: CoroutineScope,
) {
    init {
        scope.launch { transport.incoming.collect { runCatching { handleIncoming(it) } } }
        scope.launch { transport.deliveries.collect { runCatching { handleDelivery(it) } } }
    }

    suspend fun send(contactId: String, rawText: String): Result<Unit> {
        val text = rawText.trim()
        if (text.isEmpty()) return Result.failure(IllegalArgumentException("Type a message first."))
        if (text.toByteArray(Charsets.UTF_8).size > MAX_TEXT_BYTES) {
            return Result.failure(IllegalArgumentException("Message is too long."))
        }
        val me = profiles.profile.first() ?: return Result.failure(IllegalStateException("No profile."))
        val contact = contacts.observe(contactId).first()
            ?: return Result.failure(IllegalStateException("Contact not found."))
        val message = Message(
            id = UUID.randomUUID().toString(),
            conversationId = contact.id,
            senderId = me.id,
            text = text,
            timestampMillis = System.currentTimeMillis(),
            status = DeliveryStatus.PENDING,
        )
        messages.insert(message, unread = false)
        enqueue(me, contact, message)
        return Result.success(Unit)
    }

    suspend fun startMessaging(): Result<Unit> {
        val started = transport.start()
        if (started.isFailure) return started
        val me = profiles.profile.first() ?: return Result.success(Unit)
        for (pending in messages.pendingOutgoing()) {
            val contact = contacts.observe(pending.conversationId).first() ?: continue
            enqueue(me, contact, pending)
        }
        return Result.success(Unit)
    }

    fun stopMessaging() = transport.stop()

    private fun enqueue(me: UserProfile, contact: Contact, message: Message) {
        val encrypted = E2eCrypto.encrypt(
            myPrivateKey = me.privateKey,
            theirPublicKey = contact.publicKey,
            myId = me.id,
            theirId = contact.id,
            messageId = message.id,
            plaintext = message.text.toByteArray(Charsets.UTF_8),
        )
        transport.enqueue(
            Packet(
                messageId = message.id,
                sourceId = me.id,
                destinationId = contact.id,
                ttl = DEFAULT_TTL,
                timestampMillis = message.timestampMillis,
                payload = encrypted,
            ),
        )
    }

    private suspend fun handleIncoming(packet: Packet) {
        val me = profiles.profile.first() ?: return
        if (packet.destinationId != me.id) return
        // Only people we paired with in person can message us; their key comes from their QR code.
        val sender = contacts.observe(packet.sourceId).first() ?: return
        val plain = E2eCrypto.decrypt(
            myPrivateKey = me.privateKey,
            theirPublicKey = sender.publicKey,
            myId = me.id,
            senderId = sender.id,
            messageId = packet.messageId,
            data = packet.payload,
        ) ?: return
        val now = System.currentTimeMillis()
        messages.insert(
            Message(
                id = packet.messageId,
                conversationId = sender.id,
                senderId = sender.id,
                text = String(plain, Charsets.UTF_8),
                timestampMillis = minOf(packet.timestampMillis, now),
                status = DeliveryStatus.DELIVERED,
            ),
            unread = true,
        )
    }

    private suspend fun handleDelivery(event: DeliveryEvent) {
        messages.updateStatus(
            event.messageId,
            if (event.reachedDestination) DeliveryStatus.DELIVERED else DeliveryStatus.SENT,
        )
    }

    companion object {
        /** UTF-8 bytes; keeps the encrypted payload under PacketCodec.MAX_PAYLOAD. */
        const val MAX_TEXT_BYTES = 900
        const val DEFAULT_TTL = 3
    }
}
