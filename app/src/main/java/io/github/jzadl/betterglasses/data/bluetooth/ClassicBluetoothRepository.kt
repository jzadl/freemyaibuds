package io.github.jzadl.betterglasses.data.bluetooth

import android.annotation.SuppressLint
import android.bluetooth.BluetoothA2dp
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothClass
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothHeadset
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build
import androidx.core.content.ContextCompat
import io.github.jzadl.betterglasses.core.AppError
import io.github.jzadl.betterglasses.core.AppResult
import io.github.jzadl.betterglasses.domain.AudioOutput
import io.github.jzadl.betterglasses.domain.BondedDevice
import io.github.jzadl.betterglasses.domain.PairingState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

@SuppressLint("MissingPermission")
class ClassicBluetoothRepository(
    private val context: Context,
    @Suppress("unused") private val scope: CoroutineScope,
) {
    private val adapter: BluetoothAdapter? =
        context.getSystemService(BluetoothManager::class.java)?.adapter
    private val audioManager: AudioManager =
        context.getSystemService(AudioManager::class.java)

    private val _bonded = MutableStateFlow<List<BondedDevice>>(emptyList())
    val bonded: StateFlow<List<BondedDevice>> = _bonded.asStateFlow()

    private val _pairing = MutableStateFlow<PairingState>(PairingState.Idle)
    val pairing: StateFlow<PairingState> = _pairing.asStateFlow()

    private val _outputs = MutableStateFlow<List<AudioOutput>>(emptyList())
    val outputs: StateFlow<List<AudioOutput>> = _outputs.asStateFlow()

    private val _error = MutableStateFlow<AppError?>(null)
    val error: StateFlow<AppError?> = _error.asStateFlow()

    private var a2dp: BluetoothA2dp? = null
    private var headset: BluetoothHeadset? = null
    private var receiverRegistered = false
    private var proxyRequested = false

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                BluetoothDevice.ACTION_BOND_STATE_CHANGED -> handleBond(intent)
                BluetoothDevice.ACTION_ACL_CONNECTED,
                BluetoothDevice.ACTION_ACL_DISCONNECTED,
                BluetoothA2dp.ACTION_CONNECTION_STATE_CHANGED,
                BluetoothHeadset.ACTION_CONNECTION_STATE_CHANGED,
                -> refresh()
            }
        }
    }

    init {
        register()
        requestProxies()
        refresh()
    }

    fun refresh() {
        updateBonded()
        updateOutputs()
    }

    fun pair(address: String): AppResult<Unit> {
        val adapter = adapter ?: return AppResult.Failure(AppError.BluetoothUnavailable)
        val enabled = runCatching { adapter.isEnabled }.getOrDefault(false)
        if (!enabled) return AppResult.Failure(AppError.BluetoothUnavailable)
        val device = runCatching { adapter.getRemoteDevice(address) }.getOrElse {
            return AppResult.Failure(AppError.DeviceNotFound)
        }
        val name = runCatching { device.name }.getOrNull() ?: address
        if (runCatching { device.bondState }.getOrDefault(BluetoothDevice.BOND_NONE) == BluetoothDevice.BOND_BONDED) {
            _pairing.value = PairingState.Paired(name, address)
            refresh()
            return AppResult.Success(Unit)
        }
        val started = runCatching { device.createBond() }.getOrDefault(false)
        return if (started) {
            _pairing.value = PairingState.Pairing(name, address)
            _error.value = null
            AppResult.Success(Unit)
        } else {
            val error = AppError.BondRejected
            _pairing.value = PairingState.Failed(address, error)
            AppResult.Failure(error)
        }
    }

    fun cancelPairing() {
        // The platform has no public cancel API. Leave the OS pairing attempt
        // alone and return the UI to idle; the bond-state broadcast remains the
        // source of truth.
        _pairing.value = PairingState.Idle
    }

    fun selectCommunicationOutput(id: Int): AppResult<Unit> {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
            return AppResult.Failure(
                AppError.Protocol("Call audio routing requires Android 12 or newer. Use the system Bluetooth settings."),
            )
        }
        val device = runCatching {
            audioManager.availableCommunicationDevices.firstOrNull { it.id == id }
        }.getOrNull() ?: return AppResult.Failure(AppError.Protocol("That audio output is no longer available."))
        val selected = runCatching { audioManager.setCommunicationDevice(device) }.getOrDefault(false)
        updateOutputs()
        return if (selected) AppResult.Success(Unit)
        else AppResult.Failure(AppError.Protocol("Android refused to switch the call audio route."))
    }

    fun clearCommunicationOutput() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            runCatching { audioManager.clearCommunicationDevice() }
            updateOutputs()
        }
    }

    fun clearPairingState() {
        _pairing.value = PairingState.Idle
    }

    fun clearError() {
        _error.value = null
    }

    fun forgetPairingError() {
        _pairing.value = PairingState.Idle
    }

    fun close() {
        unregister()
        val adapter = adapter ?: return
        runCatching { a2dp?.let { adapter.closeProfileProxy(BluetoothProfile.A2DP, it) } }
        runCatching { headset?.let { adapter.closeProfileProxy(BluetoothProfile.HEADSET, it) } }
        a2dp = null
        headset = null
    }

    private fun handleBond(intent: Intent) {
        val device = intent.getParcelableExtra<BluetoothDevice>(BluetoothDevice.EXTRA_DEVICE) ?: return
        val address = runCatching { device.address }.getOrNull() ?: return
        val name = runCatching { device.name }.getOrNull() ?: address
        when (intent.getIntExtra(BluetoothDevice.EXTRA_BOND_STATE, BluetoothDevice.ERROR)) {
            BluetoothDevice.BOND_BONDING -> {
                _pairing.value = PairingState.Pairing(name, address)
            }

            BluetoothDevice.BOND_BONDED -> {
                _pairing.value = PairingState.Paired(name, address)
                refresh()
            }

            BluetoothDevice.BOND_NONE -> {
                val current = _pairing.value
                if (current is PairingState.Pairing && current.address == address) {
                    _pairing.value = PairingState.Failed(address, AppError.BondRejected)
                }
                refresh()
            }
        }
    }

    private fun updateBonded() {
        val adapter = adapter ?: run {
            _bonded.value = emptyList()
            return
        }
        val devices = runCatching { adapter.bondedDevices }.getOrNull().orEmpty()
        _bonded.value = devices.map { device ->
            val address = runCatching { device.address }.getOrNull().orEmpty()
            val name = runCatching { device.name }.getOrNull()?.takeIf { it.isNotBlank() } ?: address
            val a2dpState = runCatching { a2dp?.getConnectionState(device) }.getOrNull()
            val hfpState = runCatching { headset?.getConnectionState(device) }.getOrNull()
            BondedDevice(
                name = name,
                address = address,
                typeLabel = deviceTypeLabel(device),
                a2dpConnected = a2dpState == BluetoothProfile.STATE_CONNECTED,
                hfpConnected = hfpState == BluetoothProfile.STATE_CONNECTED,
                isGlassesCandidate = isGlassesName(name),
            )
        }.sortedWith(
            compareByDescending<BondedDevice> { it.isGlassesCandidate }
                .thenByDescending { it.a2dpConnected }
                .thenBy { it.name.lowercase() },
        )
    }

    private fun updateOutputs() {
        val communicationId = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            runCatching { audioManager.communicationDevice?.id }.getOrNull()
        } else {
            null
        }
        val devices = runCatching {
            audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS).toList()
        }.getOrDefault(emptyList())
        _outputs.value = devices
            .filter { it.isSink }
            .map { device ->
                AudioOutput(
                    id = device.id,
                    name = device.productName?.toString().orEmpty().ifBlank { outputTypeLabel(device.type) },
                    typeLabel = outputTypeLabel(device.type),
                    isCommunication = device.id == communicationId,
                )
            }
            .sortedWith(
                compareByDescending<AudioOutput> { it.isCommunication }
                    .thenBy { outputRank(it.typeLabel) }
                    .thenBy { it.name.lowercase() },
            )
    }

    private fun outputRank(label: String): Int = when (label) {
        "Bluetooth A2DP" -> 0
        "Bluetooth SCO" -> 1
        "Wired headphones" -> 2
        "USB audio" -> 3
        "Speaker" -> 4
        else -> 5
    }

    private fun outputTypeLabel(type: Int): String = when (type) {
        AudioDeviceInfo.TYPE_BLUETOOTH_A2DP -> "Bluetooth A2DP"
        AudioDeviceInfo.TYPE_BLUETOOTH_SCO -> "Bluetooth SCO"
        AudioDeviceInfo.TYPE_BUILTIN_SPEAKER -> "Speaker"
        AudioDeviceInfo.TYPE_BUILTIN_EARPIECE -> "Earpiece"
        AudioDeviceInfo.TYPE_WIRED_HEADPHONES -> "Wired headphones"
        AudioDeviceInfo.TYPE_WIRED_HEADSET -> "Wired headset"
        AudioDeviceInfo.TYPE_USB_DEVICE,
        AudioDeviceInfo.TYPE_USB_HEADSET,
        -> "USB audio"
        AudioDeviceInfo.TYPE_HEARING_AID -> "Hearing aid"
        else -> "Audio output $type"
    }

    private fun deviceTypeLabel(device: BluetoothDevice): String = when (device.bluetoothClass?.majorDeviceClass) {
        BluetoothClass.Device.Major.AUDIO_VIDEO -> "Audio device"
        BluetoothClass.Device.Major.WEARABLE -> "Wearable"
        BluetoothClass.Device.Major.PHONE -> "Phone"
        BluetoothClass.Device.Major.COMPUTER -> "Computer"
        BluetoothClass.Device.Major.PERIPHERAL -> "Peripheral"
        else -> "Bluetooth device"
    }

    private fun isGlassesName(name: String): Boolean =
        name.contains("glass", ignoreCase = true) ||
            name.contains("aibuds", ignoreCase = true) ||
            name.contains("ai buds", ignoreCase = true) ||
            name.contains("abmate", ignoreCase = true)

    private fun requestProxies() {
        if (proxyRequested) return
        val adapter = adapter ?: return
        proxyRequested = true
        val listener = object : BluetoothProfile.ServiceListener {
            override fun onServiceConnected(profile: Int, proxy: BluetoothProfile) {
                when (profile) {
                    BluetoothProfile.A2DP -> a2dp = proxy as? BluetoothA2dp
                    BluetoothProfile.HEADSET -> headset = proxy as? BluetoothHeadset
                }
                refresh()
            }

            override fun onServiceDisconnected(profile: Int) {
                when (profile) {
                    BluetoothProfile.A2DP -> a2dp = null
                    BluetoothProfile.HEADSET -> headset = null
                }
                refresh()
            }
        }
        runCatching {
            adapter.getProfileProxy(context, listener, BluetoothProfile.A2DP)
            adapter.getProfileProxy(context, listener, BluetoothProfile.HEADSET)
        }
    }

    private fun register() {
        if (receiverRegistered) return
        val filter = IntentFilter().apply {
            addAction(BluetoothDevice.ACTION_BOND_STATE_CHANGED)
            addAction(BluetoothDevice.ACTION_ACL_CONNECTED)
            addAction(BluetoothDevice.ACTION_ACL_DISCONNECTED)
            addAction(BluetoothA2dp.ACTION_CONNECTION_STATE_CHANGED)
            addAction(BluetoothHeadset.ACTION_CONNECTION_STATE_CHANGED)
        }
        runCatching {
            ContextCompat.registerReceiver(context, receiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
            receiverRegistered = true
        }
    }

    private fun unregister() {
        if (!receiverRegistered) return
        runCatching { context.unregisterReceiver(receiver) }
        receiverRegistered = false
    }
}
