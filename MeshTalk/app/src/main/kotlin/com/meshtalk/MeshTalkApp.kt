package com.meshtalk

import android.app.Application
import android.content.Context
import com.meshtalk.bluetooth.AndroidBluetoothRepository
import com.meshtalk.bluetooth.BleMessageTransport
import com.meshtalk.data.DataStoreContactRepository
import com.meshtalk.data.DataStoreProfileRepository
import com.meshtalk.data.DataStoreSettingsRepository
import com.meshtalk.data.SqliteMessageRepository
import com.meshtalk.data.meshTalkDataStore
import com.meshtalk.domain.repository.BluetoothRepository
import com.meshtalk.domain.repository.ContactRepository
import com.meshtalk.domain.repository.MessageRepository
import com.meshtalk.domain.repository.MessageTransport
import com.meshtalk.domain.repository.ProfileRepository
import com.meshtalk.domain.repository.SettingsRepository
import com.meshtalk.domain.usecase.AddContactFromPairingCodeUseCase
import com.meshtalk.domain.usecase.CreateProfileUseCase
import com.meshtalk.domain.usecase.DeleteAllLocalDataUseCase
import com.meshtalk.domain.usecase.MessagingEngine
import com.meshtalk.domain.usecase.ObserveConnectionStatusUseCase
import com.meshtalk.domain.usecase.ObserveConversationsUseCase
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

class MeshTalkApp : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
    }
}

/** Manual dependency graph: the only place that knows which data/bluetooth implementation is used. */
class AppContainer(context: Context) {
    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val store = context.meshTalkDataStore

    val profileRepository: ProfileRepository = DataStoreProfileRepository(store)
    val settingsRepository: SettingsRepository = DataStoreSettingsRepository(store)
    val contactRepository: ContactRepository = DataStoreContactRepository(store)
    val messageRepository: MessageRepository = SqliteMessageRepository(context)
    val bluetoothRepository: BluetoothRepository = AndroidBluetoothRepository(context)

    val localUserId: StateFlow<String?> = profileRepository.profile
        .map { it?.id }
        .stateIn(appScope, SharingStarted.Eagerly, null)
    private val relayEnabled: StateFlow<Boolean> = settingsRepository.relayEnabled
        .stateIn(appScope, SharingStarted.Eagerly, false)

    val messageTransport: MessageTransport =
        BleMessageTransport(context, bluetoothRepository, localUserId, relayEnabled)
    val messagingEngine = MessagingEngine(
        profileRepository, contactRepository, messageRepository, messageTransport, appScope,
    )
    val messagingController = MessagingController(
        appScope, messagingEngine, localUserId, settingsRepository, bluetoothRepository,
    )

    val createProfile = CreateProfileUseCase(profileRepository)
    val addContactFromPairingCode = AddContactFromPairingCodeUseCase(contactRepository, profileRepository)
    val observeConnectionStatus = ObserveConnectionStatusUseCase(bluetoothRepository)
    val observeConversations = ObserveConversationsUseCase(contactRepository, messageRepository)
    val deleteAllLocalData = DeleteAllLocalDataUseCase(profileRepository, messageRepository, messageTransport)
}
