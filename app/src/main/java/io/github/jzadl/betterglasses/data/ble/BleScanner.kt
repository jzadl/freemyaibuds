package io.github.jzadl.betterglasses.data.ble

import android.annotation.SuppressLint
import android.bluetooth.BluetoothManager
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import io.github.jzadl.betterglasses.core.AppError
import io.github.jzadl.betterglasses.domain.DiscoveredDevice
import io.github.jzadl.betterglasses.domain.ScanState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

@SuppressLint("MissingPermission")
class BleScanner(
    context: Context,
    private val scope: CoroutineScope,
) {
    private val adapter = context.getSystemService(BluetoothManager::class.java)?.adapter
    private val _state = MutableStateFlow(ScanState())
    val state: StateFlow<ScanState> = _state.asStateFlow()

    private var stopJob: Job? = null
    private var scanning = false

    private val callback = object : ScanCallback() {
        override fun onScanResult(callbackType: Int, result: ScanResult) {
            val device = result.device ?: return
            val address = device.address ?: return
            // device.name is often null for a not-yet-bonded scan result;
            // the advertised name is in the scan record. (Confirmed: these
            // glasses advertise as "Ray-Ban Meta".)
            val name = result.scanRecord?.deviceName?.takeIf { it.isNotBlank() }
                ?: runCatching { device.name }.getOrNull()
            val services = result.scanRecord?.serviceUuids?.mapNotNull { it.uuid.toString() }.orEmpty()
            val likely = services.any { it.contains(TransportSpec.SERVICE_UUID_PREFIX) } ||
                TransportSpec.isLikelyGlassesName(name)
            val bonded = runCatching { device.bondState == android.bluetooth.BluetoothDevice.BOND_BONDED }
                .getOrDefault(false)
            val entry = DiscoveredDevice(
                name = name,
                address = address,
                rssi = result.rssi,
                likelyGlasses = likely,
                bonded = bonded,
            )
            _state.update { current ->
                val others = current.results.filterNot { it.address == address }
                current.copy(
                    results = (others + entry)
                        .sortedWith(compareByDescending<DiscoveredDevice> { it.likelyGlasses }.thenByDescending { it.rssi })
                        .take(80),
                )
            }
        }

        override fun onScanFailed(errorCode: Int) {
            scanning = false
            _state.update {
                it.copy(scanning = false, error = AppError.Protocol("Bluetooth scan failed (code $errorCode)."))
            }
        }
    }

    fun start() {
        if (scanning) return
        val manager = adapter ?: run {
            _state.update { it.copy(error = AppError.BluetoothUnavailable) }
            return
        }
        val enabled = runCatching { manager.isEnabled }.getOrDefault(false)
        if (!enabled) {
            _state.update { it.copy(error = AppError.BluetoothUnavailable) }
            return
        }
        val scanner = runCatching { manager.bluetoothLeScanner }.getOrNull() ?: run {
            _state.update { it.copy(error = AppError.BluetoothUnavailable) }
            return
        }
        val settings = ScanSettings.Builder()
            .setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY)
            .setReportDelay(0)
            .build()
        try {
            scanner.startScan(emptyList(), settings, callback)
        } catch (_: SecurityException) {
            _state.update { it.copy(error = AppError.PermissionDenied) }
            return
        }
        scanning = true
        _state.update { it.copy(scanning = true, error = null) }
        stopJob?.cancel()
        stopJob = scope.launch {
            delay(SCAN_DURATION_MS)
            stop()
        }
    }

    fun stop() {
        stopJob?.cancel()
        stopJob = null
        if (!scanning) return
        scanning = false
        runCatching { adapter?.bluetoothLeScanner?.stopScan(callback) }
        _state.update { it.copy(scanning = false) }
    }

    fun clear() {
        _state.update { it.copy(results = emptyList(), error = null) }
    }

    private companion object {
        const val SCAN_DURATION_MS = 30_000L
    }
}
