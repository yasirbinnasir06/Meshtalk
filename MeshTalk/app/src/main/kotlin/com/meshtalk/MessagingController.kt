package com.meshtalk

import com.meshtalk.domain.model.AdapterState
import com.meshtalk.domain.repository.BluetoothRepository
import com.meshtalk.domain.repository.SettingsRepository
import com.meshtalk.domain.usecase.MessagingEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch

/**
 * Decides when Bluetooth messaging runs: only while the app is in the foreground, a profile exists,
 * the user has messaging switched on, permissions are granted and Bluetooth is on.
 * (A foreground service for background delivery is a later step.)
 */
class MessagingController(
    scope: CoroutineScope,
    private val engine: MessagingEngine,
    localUserId: StateFlow<String?>,
    settings: SettingsRepository,
    private val bluetooth: BluetoothRepository,
) {
    private val foreground = MutableStateFlow(false)
    private val _lastError = MutableStateFlow<String?>(null)
    val lastError: StateFlow<String?> = _lastError.asStateFlow()

    fun setForeground(value: Boolean) {
        if (value) bluetooth.refreshPermissions()
        foreground.value = value
    }

    init {
        scope.launch {
            combine(
                foreground,
                localUserId,
                settings.messagingEnabled,
                bluetooth.permissionsGranted,
                bluetooth.adapterState,
            ) { inForeground, userId, enabled, permissions, adapter ->
                inForeground && userId != null && enabled && permissions && adapter == AdapterState.ON
            }
                .distinctUntilChanged()
                .collect { shouldRun ->
                    if (shouldRun) {
                        _lastError.value = null
                        engine.startMessaging().onFailure { _lastError.value = it.message }
                    } else {
                        engine.stopMessaging()
                    }
                }
        }
    }
}
