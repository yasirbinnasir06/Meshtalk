package com.meshtalk.ui.viewmodel

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.meshtalk.domain.model.AddContactResult
import com.meshtalk.domain.model.ConnectionStatus
import com.meshtalk.domain.model.Contact
import com.meshtalk.domain.model.Conversation
import com.meshtalk.domain.model.Message
import com.meshtalk.domain.model.PairingCode
import com.meshtalk.domain.model.ThemeMode
import com.meshtalk.domain.model.UserProfile
import com.meshtalk.domain.model.UsernameError
import com.meshtalk.domain.model.UsernameValidator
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
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

sealed interface AppState {
    data object Loading : AppState
    data object NeedsOnboarding : AppState
    data object Ready : AppState
}

private val WhileUi = SharingStarted.WhileSubscribed(5_000)

class AppViewModel(profiles: ProfileRepository, settings: SettingsRepository) : ViewModel() {
    val state: StateFlow<AppState> = profiles.profile
        .map<UserProfile?, AppState> { if (it == null) AppState.NeedsOnboarding else AppState.Ready }
        .stateIn(viewModelScope, SharingStarted.Eagerly, AppState.Loading)

    val themeMode: StateFlow<ThemeMode> = settings.themeMode
        .stateIn(viewModelScope, SharingStarted.Eagerly, ThemeMode.SYSTEM)
}

class UsernameViewModel(private val createProfile: CreateProfileUseCase) : ViewModel() {
    var username by mutableStateOf("")
        private set
    var saving by mutableStateOf(false)
        private set

    val error: UsernameError?
        get() = if (username.isEmpty()) null else UsernameValidator.validate(username)
    val canContinue: Boolean
        get() = username.isNotBlank() && UsernameValidator.validate(username) == null

    fun onUsernameChange(value: String) {
        if (value.length <= 40) username = value
    }

    fun submit(onDone: () -> Unit) {
        if (!canContinue || saving) return
        saving = true
        viewModelScope.launch {
            createProfile(username).onSuccess { onDone() }
            saving = false
        }
    }
}

class BluetoothStatusViewModel(
    observeStatus: ObserveConnectionStatusUseCase,
    private val bluetooth: BluetoothRepository,
) : ViewModel() {
    val status: StateFlow<ConnectionStatus> = observeStatus()
        .stateIn(viewModelScope, WhileUi, ConnectionStatus.BLUETOOTH_OFF)

    fun refresh() = bluetooth.refreshPermissions()
}

class ChatsViewModel(
    observeConversations: ObserveConversationsUseCase,
    transport: MessageTransport,
    settings: SettingsRepository,
) : ViewModel() {
    val conversations: StateFlow<List<Conversation>> = observeConversations()
        .stateIn(viewModelScope, WhileUi, emptyList())
    val messagingRunning: StateFlow<Boolean> = transport.isRunning
    val messagingEnabled: StateFlow<Boolean> = settings.messagingEnabled.stateIn(viewModelScope, WhileUi, true)
}

class ContactsViewModel(contacts: ContactRepository) : ViewModel() {
    val contacts: StateFlow<List<Contact>> = contacts.contacts.stateIn(viewModelScope, WhileUi, emptyList())
}

class ChatViewModel(
    private val contactId: String,
    contacts: ContactRepository,
    private val messageRepository: MessageRepository,
    private val engine: MessagingEngine,
    transport: MessageTransport,
) : ViewModel() {
    val contact: StateFlow<Contact?> = contacts.observe(contactId).stateIn(viewModelScope, WhileUi, null)
    val messages: StateFlow<List<Message>> = messageRepository.messages(contactId).stateIn(viewModelScope, WhileUi, emptyList())
    val messagingRunning: StateFlow<Boolean> = transport.isRunning

    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error.asStateFlow()

    init {
        // Opening the chat (and any message arriving while it is open) marks messages as read.
        viewModelScope.launch {
            messageRepository.messages(contactId).collect { messageRepository.markRead(contactId) }
        }
    }

    fun send(text: String, onQueued: () -> Unit) {
        viewModelScope.launch {
            engine.send(contactId, text)
                .onSuccess {
                    _error.value = null
                    onQueued()
                }
                .onFailure { _error.value = it.message }
        }
    }
}

class SettingsViewModel(
    profiles: ProfileRepository,
    private val settings: SettingsRepository,
    private val deleteAll: DeleteAllLocalDataUseCase,
) : ViewModel() {
    val profile: StateFlow<UserProfile?> = profiles.profile.stateIn(viewModelScope, WhileUi, null)
    val relayEnabled: StateFlow<Boolean> = settings.relayEnabled.stateIn(viewModelScope, WhileUi, false)
    val messagingEnabled: StateFlow<Boolean> = settings.messagingEnabled.stateIn(viewModelScope, WhileUi, true)
    val themeMode: StateFlow<ThemeMode> = settings.themeMode.stateIn(viewModelScope, WhileUi, ThemeMode.SYSTEM)

    fun setRelayEnabled(enabled: Boolean) {
        viewModelScope.launch { settings.setRelayEnabled(enabled) }
    }

    fun setMessagingEnabled(enabled: Boolean) {
        viewModelScope.launch { settings.setMessagingEnabled(enabled) }
    }

    fun setThemeMode(mode: ThemeMode) {
        viewModelScope.launch { settings.setThemeMode(mode) }
    }

    fun deleteAllLocalData() {
        viewModelScope.launch { deleteAll() }
    }
}

class PairingViewModel(
    profiles: ProfileRepository,
    private val addContact: AddContactFromPairingCodeUseCase,
) : ViewModel() {
    val profile: StateFlow<UserProfile?> = profiles.profile.stateIn(viewModelScope, WhileUi, null)
    val myCode: StateFlow<String?> = profiles.profile
        .map { it?.let(PairingCode::encode) }
        .stateIn(viewModelScope, WhileUi, null)

    private val _result = MutableStateFlow<AddContactResult?>(null)
    val result: StateFlow<AddContactResult?> = _result.asStateFlow()

    fun add(rawCode: String) {
        viewModelScope.launch { _result.value = addContact(rawCode) }
    }

    fun clearResult() {
        _result.value = null
    }
}
