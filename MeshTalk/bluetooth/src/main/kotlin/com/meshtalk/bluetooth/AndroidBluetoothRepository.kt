package com.meshtalk.bluetooth

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothManager
import android.bluetooth.le.AdvertiseCallback
import android.bluetooth.le.AdvertiseData
import android.bluetooth.le.AdvertiseSettings
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanFilter
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.ParcelUuid
import androidx.core.content.ContextCompat
import com.meshtalk.domain.model.AdapterState
import com.meshtalk.domain.model.DiscoveredDevice
import com.meshtalk.domain.repository.BluetoothRepository
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.onCompletion
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.suspendCancellableCoroutine
import java.util.concurrent.atomic.AtomicInteger
import kotlin.coroutines.resume

/**
 * Real Android BLE implementation (BluetoothLeScanner / BluetoothLeAdvertiser).
 * Nothing here is simulated. Every call checks adapter + permission state first.
 *
 * Scope: adapter state, discovery (scan) and advertising of [MeshTalkBle.SERVICE_UUID].
 * The GATT message exchange built on top of it lives in [BleMessageTransport].
 */
@SuppressLint("MissingPermission") // Permissions are verified through BluetoothPermissions before every call.
class AndroidBluetoothRepository(context: Context) : BluetoothRepository {

    private val appContext = context.applicationContext
    private val adapter: BluetoothAdapter? =
        appContext.getSystemService(BluetoothManager::class.java)?.adapter

    private val _permissionsGranted = MutableStateFlow(BluetoothPermissions.allGranted(appContext))
    override val permissionsGranted: StateFlow<Boolean> = _permissionsGranted.asStateFlow()

    private val _isScanning = MutableStateFlow(false)
    override val isScanning: StateFlow<Boolean> = _isScanning.asStateFlow()

    private val _isAdvertising = MutableStateFlow(false)
    override val isAdvertising: StateFlow<Boolean> = _isAdvertising.asStateFlow()

    private var advertiseCallback: AdvertiseCallback? = null

    /** Number of active scan collectors (the Devices screen and the delivery loop can scan at the same time). */
    private val activeScans = AtomicInteger(0)

    override val adapterState: Flow<AdapterState> =
        if (adapter == null) {
            flowOf(AdapterState.UNSUPPORTED)
        } else {
            callbackFlow<AdapterState> {
                val receiver = object : BroadcastReceiver() {
                    override fun onReceive(context: Context, intent: Intent) {
                        trySend(currentAdapterState())
                    }
                }
                ContextCompat.registerReceiver(
                    appContext,
                    receiver,
                    IntentFilter(BluetoothAdapter.ACTION_STATE_CHANGED),
                    ContextCompat.RECEIVER_NOT_EXPORTED,
                )
                trySend(currentAdapterState())
                awaitClose { appContext.unregisterReceiver(receiver) }
            }.distinctUntilChanged()
        }

    private fun currentAdapterState(): AdapterState = when {
        adapter == null -> AdapterState.UNSUPPORTED
        adapter.isEnabled -> AdapterState.ON
        else -> AdapterState.OFF
    }

    override fun refreshPermissions() {
        _permissionsGranted.value = BluetoothPermissions.allGranted(appContext)
    }

    override fun scanForPeers(): Flow<DiscoveredDevice> = callbackFlow<DiscoveredDevice> {
        refreshPermissions()
        val scanner = adapter?.takeIf { it.isEnabled }?.bluetoothLeScanner
        when {
            scanner == null -> close(IllegalStateException("Bluetooth is turned off or unavailable."))
            !BluetoothPermissions.allGranted(appContext) ->
                close(SecurityException("Bluetooth permissions have not been granted."))
            else -> {
                val callback = object : ScanCallback() {
                    override fun onScanResult(callbackType: Int, result: ScanResult) {
                        trySend(result.toDevice())
                    }

                    override fun onBatchScanResults(results: MutableList<ScanResult>) {
                        results.forEach { trySend(it.toDevice()) }
                    }

                    override fun onScanFailed(errorCode: Int) {
                        close(IllegalStateException("Bluetooth scan failed (error $errorCode)."))
                    }
                }
                val filters = listOf(
                    ScanFilter.Builder().setServiceUuid(ParcelUuid(MeshTalkBle.SERVICE_UUID)).build(),
                )
                val settings = ScanSettings.Builder()
                    .setScanMode(ScanSettings.SCAN_MODE_BALANCED)
                    .build()
                scanner.startScan(filters, settings, callback)
                awaitClose {
                    try {
                        scanner.stopScan(callback)
                    } catch (_: IllegalStateException) {
                        // Adapter was switched off while scanning; nothing left to stop.
                    } catch (_: SecurityException) {
                        // Permission revoked while scanning.
                    }
                }
            }
        }
    }.onStart { _isScanning.value = activeScans.incrementAndGet() > 0 }
        .onCompletion { _isScanning.value = activeScans.decrementAndGet() > 0 }

    override suspend fun startAdvertising(): Result<Unit> {
        refreshPermissions()
        val advertiser = adapter?.takeIf { it.isEnabled }?.bluetoothLeAdvertiser
            ?: return Result.failure(IllegalStateException("Bluetooth is turned off or advertising is unsupported."))
        if (!BluetoothPermissions.allGranted(appContext)) {
            return Result.failure(SecurityException("Bluetooth permissions have not been granted."))
        }
        stopAdvertising()

        return suspendCancellableCoroutine { cont ->
            val callback = object : AdvertiseCallback() {
                override fun onStartSuccess(settingsInEffect: AdvertiseSettings) {
                    _isAdvertising.value = true
                    if (cont.isActive) cont.resume(Result.success(Unit))
                }

                override fun onStartFailure(errorCode: Int) {
                    advertiseCallback = null
                    _isAdvertising.value = false
                    if (cont.isActive) {
                        cont.resume(Result.failure(IllegalStateException("Advertising failed (error $errorCode).")))
                    }
                }
            }
            advertiseCallback = callback
            val settings = AdvertiseSettings.Builder()
                .setAdvertiseMode(AdvertiseSettings.ADVERTISE_MODE_BALANCED)
                .setTxPowerLevel(AdvertiseSettings.ADVERTISE_TX_POWER_MEDIUM)
                // Connectable: peers connect to our GATT server (see BleMessageTransport) to hand us messages.
                .setConnectable(true)
                .build()
            val data = AdvertiseData.Builder()
                .setIncludeDeviceName(false)
                .addServiceUuid(ParcelUuid(MeshTalkBle.SERVICE_UUID))
                .build()
            advertiser.startAdvertising(settings, data, callback)
            cont.invokeOnCancellation { stopAdvertising() }
        }
    }

    override fun stopAdvertising() {
        val callback = advertiseCallback
        advertiseCallback = null
        _isAdvertising.value = false
        if (callback != null) {
            try {
                adapter?.bluetoothLeAdvertiser?.stopAdvertising(callback)
            } catch (_: IllegalStateException) {
            } catch (_: SecurityException) {
            }
        }
    }

    private fun ScanResult.toDevice() = DiscoveredDevice(
        address = device.address,
        name = scanRecord?.deviceName,
        rssi = rssi,
        lastSeenMillis = System.currentTimeMillis(),
    )
}
