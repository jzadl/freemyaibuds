package io.github.jzadl.betterglasses.data.wifi

import android.annotation.SuppressLint
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.wifi.WpsInfo
import android.net.wifi.p2p.WifiP2pConfig
import android.net.wifi.p2p.WifiP2pDevice
import android.net.wifi.p2p.WifiP2pManager
import android.os.Build
import androidx.core.content.ContextCompat
import io.github.jzadl.betterglasses.core.AppError
import io.github.jzadl.betterglasses.domain.P2pPeer
import io.github.jzadl.betterglasses.domain.P2pStatus
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

@SuppressLint("MissingPermission")
class WifiP2pController(
    private val context: Context,
    @Suppress("unused") private val scope: CoroutineScope,
    private val logger: ((String) -> Unit)? = null,
) {
    private fun log(message: String) {
        runCatching { logger?.invoke(message) }
    }
    private val manager: WifiP2pManager? = context.getSystemService(WifiP2pManager::class.java)
    private val channel: WifiP2pManager.Channel? = manager?.initialize(
        context,
        context.mainLooper,
        null,
    )

    private val _status = MutableStateFlow(
        P2pStatus(supported = manager != null, enabled = false),
    )
    val status: StateFlow<P2pStatus> = _status.asStateFlow()

    private var receiverRegistered = false

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                WifiP2pManager.WIFI_P2P_STATE_CHANGED_ACTION -> {
                    val enabled = intent.getIntExtra(
                        WifiP2pManager.EXTRA_WIFI_STATE,
                        WifiP2pManager.WIFI_P2P_STATE_DISABLED,
                    ) == WifiP2pManager.WIFI_P2P_STATE_ENABLED
                    _status.update { it.copy(enabled = enabled, error = if (enabled) null else AppError.Wifi("Wi-Fi Direct is off.")) }
                    if (enabled) refresh()
                }

                WifiP2pManager.WIFI_P2P_PEERS_CHANGED_ACTION -> requestPeers()
                WifiP2pManager.WIFI_P2P_CONNECTION_CHANGED_ACTION -> requestConnectionInfo()
                WifiP2pManager.WIFI_P2P_THIS_DEVICE_CHANGED_ACTION -> Unit
            }
        }
    }

    init {
        register()
        refresh()
    }

    fun refresh() {
        requestConnectionInfo()
        requestPeers()
    }

    fun discover() {
        val manager = manager
        val channel = channel
        if (manager == null || channel == null) {
            _status.update { it.copy(supported = false, error = AppError.Wifi("Wi-Fi Direct is not supported on this phone.")) }
            return
        }
        if (!_status.value.enabled) {
            _status.update { it.copy(error = AppError.Wifi("Turn on Wi-Fi to find the glasses hotspot.")) }
            return
        }
        _status.update { it.copy(discovering = true, error = null) }
        runCatching {
            manager.discoverPeers(channel, actionListener(
                onSuccess = {
                    log("p2p discoverPeers started")
                    _status.update { it.copy(discovering = false) }
                },
                onFailure = { reason ->
                    log("p2p discoverPeers failed reason=$reason")
                    _status.update {
                        it.copy(
                            discovering = false,
                            error = AppError.Wifi("Wi-Fi Direct discovery failed (${reasonName(reason)})."),
                        )
                    }
                },
            ))
        }.onFailure { failure ->
            _status.update {
                it.copy(
                    discovering = false,
                    error = AppError.Wifi(failure.message ?: "Wi-Fi Direct discovery failed."),
                )
            }
        }
    }

    fun connect(address: String) {
        val manager = manager
        val channel = channel
        if (manager == null || channel == null) {
            _status.update { it.copy(error = AppError.Wifi("Wi-Fi Direct is not supported on this phone.")) }
            return
        }
        if (!_status.value.enabled) {
            _status.update { it.copy(error = AppError.Wifi("Turn on Wi-Fi to connect to the glasses.")) }
            return
        }
        log("p2p connect requested address=$address")
        // Stock P2pConnector stops any running discovery, clears local
        // services and deletes persistent groups before connecting;
        // stale persistent groups make later joins fail on some phones.
        runCatching {
            manager.stopPeerDiscovery(channel, actionListener(
                onSuccess = { proceedToConnect(address) },
                onFailure = { proceedToConnect(address) },
            ))
        }.onFailure { proceedToConnect(address) }
    }

    private fun proceedToConnect(address: String) {
        val manager = manager ?: return
        val channel = channel ?: return
        runCatching {
            manager.clearLocalServices(channel, actionListener(onSuccess = { }, onFailure = { }))
        }
        deletePersistentGroups()
        val config = WifiP2pConfig().apply {
            deviceAddress = address
            wps.setup = WpsInfo.PBC
            // Stock asks to become group owner on Android 10+. The framework
            // still negotiates the final role, and both roles are accepted.
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                groupOwnerIntent = 15
            }
        }
        _status.update { it.copy(error = null, discovering = false) }
        runCatching {
            manager.connect(channel, config, actionListener(
                onSuccess = {
                    log("p2p connect accepted address=$address")
                    refresh()
                },
                onFailure = { reason ->
                    log("p2p connect failed address=$address reason=$reason (${reasonName(reason)})")
                    _status.update {
                        it.copy(error = AppError.Wifi("Could not join the glasses Wi-Fi group (${reasonName(reason)})."))
                    }
                },
            ))
        }.onFailure { failure ->
            log("p2p connect threw address=$address error=${failure.message}")
            _status.update {
                it.copy(
                    error = AppError.Wifi(failure.message ?: "Could not join the Wi-Fi group."),
                )
            }
        }
    }

    /** Best-effort reflective persistent-group cleanup (stock does netId 0..31). */
    private fun deletePersistentGroups() {
        val manager = manager ?: return
        val channel = channel ?: return
        val method = runCatching {
            WifiP2pManager::class.java.getMethod(
                "deletePersistentGroup",
                WifiP2pManager.Channel::class.java,
                Int::class.javaPrimitiveType,
            )
        }.getOrNull() ?: run {
            log("p2p deletePersistentGroup unavailable")
            return
        }
        var deleted = 0
        for (netId in 0..31) {
            runCatching {
                method.invoke(manager, channel, netId)
                deleted++
            }
        }
        log("p2p deletePersistentGroups attempted=$deleted")
    }

    fun stopDiscovery() {
        val manager = manager ?: return
        val channel = channel ?: return
        runCatching {
            manager.stopPeerDiscovery(channel, actionListener(onSuccess = { }, onFailure = { }))
        }
        _status.update { it.copy(discovering = false) }
    }

    fun removeGroup() {
        val manager = manager
        val channel = channel
        if (manager == null || channel == null) return
        runCatching {
            manager.removeGroup(channel, actionListener(
                onSuccess = {
                    _status.update {
                        it.copy(
                            connected = false,
                            groupOwnerAddress = null,
                            peers = emptyList(),
                        )
                    }
                },
                onFailure = { },
            ))
        }
    }

    fun cancelConnect() {
        val manager = manager
        val channel = channel
        if (manager == null || channel == null) return
        runCatching { manager.cancelConnect(channel, actionListener(onSuccess = { refresh() }, onFailure = { })) }
    }

    fun clearError() {
        _status.update { it.copy(error = null) }
    }

    fun close() {
        unregister()
    }

    private fun requestPeers() {
        val manager = manager
        val channel = channel
        if (manager == null || channel == null) return
        runCatching {
            manager.requestPeers(channel) { peers ->
                val list = peers.deviceList
                    .map { device ->
                        P2pPeer(
                            name = runCatching { device.deviceName }.getOrNull().orEmpty().ifBlank { "Wi-Fi device" },
                            address = runCatching { device.deviceAddress }.getOrNull().orEmpty(),
                            status = deviceStatus(device),
                        )
                    }
                    .filter { it.address.isNotBlank() }
                    .sortedBy { it.name.lowercase() }
                _status.update { it.copy(peers = list) }
            }
        }
    }

    private fun requestConnectionInfo() {
        val manager = manager
        val channel = channel
        if (manager == null || channel == null) return
        runCatching {
            manager.requestConnectionInfo(channel) { info ->
                log("p2p connectionInfo formed=${info.groupFormed} owner=${info.groupOwnerAddress?.hostAddress}")
                val address = if (info.groupFormed) info.groupOwnerAddress?.hostAddress else null
                _status.update {
                    it.copy(
                        connected = info.groupFormed,
                        groupOwnerAddress = address,
                    )
                }
            }
        }
    }

    private fun register() {
        if (receiverRegistered) return
        val filter = IntentFilter().apply {
            addAction(WifiP2pManager.WIFI_P2P_STATE_CHANGED_ACTION)
            addAction(WifiP2pManager.WIFI_P2P_PEERS_CHANGED_ACTION)
            addAction(WifiP2pManager.WIFI_P2P_CONNECTION_CHANGED_ACTION)
            addAction(WifiP2pManager.WIFI_P2P_THIS_DEVICE_CHANGED_ACTION)
        }
        runCatching {
            ContextCompat.registerReceiver(
                context,
                receiver,
                filter,
                ContextCompat.RECEIVER_NOT_EXPORTED,
            )
            receiverRegistered = true
        }
    }

    private fun unregister() {
        if (!receiverRegistered) return
        runCatching { context.unregisterReceiver(receiver) }
        receiverRegistered = false
    }

    private fun actionListener(
        onSuccess: () -> Unit,
        onFailure: (Int) -> Unit,
    ): WifiP2pManager.ActionListener = object : WifiP2pManager.ActionListener {
        override fun onSuccess() = onSuccess()
        override fun onFailure(reason: Int) = onFailure(reason)
    }

    private fun deviceStatus(device: WifiP2pDevice): String = when (device.status) {
        WifiP2pDevice.AVAILABLE -> "Available"
        WifiP2pDevice.INVITED -> "Invited"
        WifiP2pDevice.CONNECTED -> "Connected"
        WifiP2pDevice.FAILED -> "Failed"
        WifiP2pDevice.UNAVAILABLE -> "Unavailable"
        else -> "Unknown"
    }

    private fun reasonName(reason: Int): String = when (reason) {
        WifiP2pManager.BUSY -> "busy"
        WifiP2pManager.ERROR -> "internal error"
        WifiP2pManager.P2P_UNSUPPORTED -> "not supported"
        else -> "reason $reason"
    }
}
