package com.meshtalk.ui.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.meshtalk.domain.model.ConnectionStatus
import com.meshtalk.domain.model.DiscoveredDevice
import com.meshtalk.domain.repository.BluetoothRepository
import com.meshtalk.domain.usecase.ObserveConnectionStatusUseCase
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Drives the Bluetooth devices screen with REAL BLE scanning.
 * The scan is foreground-only: it is stopped when the screen stops (see DevicesScreen).
 */
class DevicesViewModel(
    private val bluetooth: BluetoothRepository,
    observeStatus: ObserveConnectionStatusUseCase,
) : ViewModel() {

    private val _devices = MutableStateFlow<List<DiscoveredDevice>>(emptyList())
    val devices: StateFlow<List<DiscoveredDevice>> = _devices.asStateFlow()

    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error.asStateFlow()

    val status: StateFlow<ConnectionStatus> = observeStatus()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ConnectionStatus.BLUETOOTH_OFF)
    val isScanning: StateFlow<Boolean> = bluetooth.isScanning

    private var scanJob: Job? = null

    fun refreshPermissions() = bluetooth.refreshPermissions()

    fun toggleScan() {
        if (scanJob?.isActive == true) stopScan() else startScan()
    }

    private fun startScan() {
        _error.value = null
        _devices.value = emptyList()
        scanJob = viewModelScope.launch {
            try {
                withTimeoutOrNull(SCAN_TIMEOUT_MS) {
                    bluetooth.scanForPeers().collect { found ->
                        _devices.update { list ->
                            (list.filterNot { it.address == found.address } + found).sortedByDescending { it.rssi }
                        }
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _error.value = e.message ?: "Scan failed."
            }
        }
    }

    fun stopScan() {
        scanJob?.cancel()
        scanJob = null
    }

    /** Only the scan belongs to this screen; advertising is owned by the messaging transport. */
    fun stopAll() = stopScan()

    override fun onCleared() = stopAll()

    private companion object {
        const val SCAN_TIMEOUT_MS = 30_000L
    }
}
