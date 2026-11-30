package com.meshtalk.domain.usecase

import com.meshtalk.domain.crypto.E2eCrypto
import com.meshtalk.domain.model.AdapterState
import com.meshtalk.domain.model.AddContactResult
import com.meshtalk.domain.model.ConnectionStatus
import com.meshtalk.domain.model.Contact
import com.meshtalk.domain.model.Conversation
import com.meshtalk.domain.model.PairingCode
import com.meshtalk.domain.model.UserProfile
import com.meshtalk.domain.model.UsernameValidator
import com.meshtalk.domain.repository.BluetoothRepository
import com.meshtalk.domain.repository.ContactRepository
import com.meshtalk.domain.repository.MessageRepository
import com.meshtalk.domain.repository.MessageTransport
import com.meshtalk.domain.repository.ProfileRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import java.util.UUID

class CreateProfileUseCase(private val profiles: ProfileRepository) {
    suspend operator fun invoke(rawUsername: String): Result<UserProfile> {
        val error = UsernameValidator.validate(rawUsername)
        if (error != null) return Result.failure(IllegalArgumentException(error.name))
        val (publicKey, privateKey) = E2eCrypto.generateKeyPair()
        val profile = UserProfile(
            id = UUID.randomUUID().toString(),
            username = rawUsername.trim(),
            publicKey = publicKey,
            privateKey = privateKey,
        )
        profiles.save(profile)
        return Result.success(profile)
    }
}

class AddContactFromPairingCodeUseCase(
    private val contacts: ContactRepository,
    private val profiles: ProfileRepository,
) {
    suspend operator fun invoke(rawCode: String): AddContactResult {
        val info = PairingCode.decode(rawCode) ?: return AddContactResult.INVALID_CODE
        if (profiles.profile.first()?.id == info.userId) return AddContactResult.OWN_CODE
        contacts.add(Contact(id = info.userId, displayName = info.displayName, publicKey = info.publicKey))
        return AddContactResult.ADDED
    }
}

class ObserveConnectionStatusUseCase(private val bluetooth: BluetoothRepository) {
    operator fun invoke(): Flow<ConnectionStatus> = combine(
        bluetooth.adapterState,
        bluetooth.permissionsGranted,
        bluetooth.isScanning,
        bluetooth.isAdvertising,
    ) { adapter, permissions, scanning, advertising ->
        when {
            adapter == AdapterState.UNSUPPORTED -> ConnectionStatus.UNSUPPORTED
            adapter == AdapterState.OFF -> ConnectionStatus.BLUETOOTH_OFF
            !permissions -> ConnectionStatus.PERMISSION_NEEDED
            scanning || advertising -> ConnectionStatus.ACTIVE
            else -> ConnectionStatus.READY
        }
    }
}

/** Chats list: contacts that have at least one message, newest first. */
class ObserveConversationsUseCase(
    private val contacts: ContactRepository,
    private val messages: MessageRepository,
) {
    operator fun invoke(): Flow<List<Conversation>> = combine(contacts.contacts, messages.summaries()) { people, summaries ->
        val byContact = summaries.associateBy { it.contactId }
        people
            .mapNotNull { contact ->
                val summary = byContact[contact.id] ?: return@mapNotNull null
                Conversation(contact, summary.lastMessage, summary.unreadCount)
            }
            .sortedByDescending { it.lastMessage?.timestampMillis ?: 0L }
    }
}

class DeleteAllLocalDataUseCase(
    private val profiles: ProfileRepository,
    private val messages: MessageRepository,
    private val transport: MessageTransport,
) {
    suspend operator fun invoke() {
        transport.stop()
        messages.deleteAll()
        profiles.deleteAllLocalData()
    }
}
