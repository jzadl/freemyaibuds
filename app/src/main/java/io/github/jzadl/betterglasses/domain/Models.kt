package io.github.jzadl.betterglasses.domain

import io.github.jzadl.betterglasses.core.AppError

data class DiscoveredDevice(
    val name: String?,
    val address: String,
    val rssi: Int,
    val likelyGlasses: Boolean,
    val bonded: Boolean,
)

data class ScanState(
    val scanning: Boolean = false,
    val results: List<DiscoveredDevice> = emptyList(),
    val error: AppError? = null,
)

data class VolumeState(
    val media: Int,
    val call: Int,
    val system: Int,
) {
    val display: String get() = "$media / $call / $system"
}

data class DeviceSnapshot(
    val batteryPercent: Int? = null,
    val firmware: String? = null,
    val model: String? = null,
    val serial: String? = null,
    val volume: VolumeState? = null,
    val brightness: Int? = null,
    val screenOn: Boolean? = null,
    val resolution: Int? = null,
    val videoLimitMinutes: Int? = null,
    val audioLimitMinutes: Int? = null,
    val wifiSupported: Boolean? = null,
    val authorizationState: String? = null,
    /** Coprocessor type code from `0xE0` (0=none, 1=QZ V821, 2=TX W81X, 3=Realtek, 4=BlueX, 5=USB UVC). */
    val coprocessorType: Int? = null,
    val lastUpdated: Long = 0L,
) {
    val hasData: Boolean
        get() = batteryPercent != null ||
            firmware != null ||
            model != null ||
            volume != null
}

sealed interface ConnectionState {
    data object Disconnected : ConnectionState
    data object Connecting : ConnectionState
    data object Discovering : ConnectionState
    data class Ready(
        val name: String?,
        val address: String,
    ) : ConnectionState
    data object Reconnecting : ConnectionState
    data class Failed(val error: AppError) : ConnectionState
}

data class BondedDevice(
    val name: String,
    val address: String,
    val typeLabel: String,
    val a2dpConnected: Boolean,
    val hfpConnected: Boolean,
    val isGlassesCandidate: Boolean,
)

sealed interface PairingState {
    data object Idle : PairingState
    data class Pairing(val name: String, val address: String) : PairingState
    data class Paired(val name: String, val address: String) : PairingState
    data class Failed(val address: String, val error: AppError) : PairingState
}

data class AudioOutput(
    val id: Int,
    val name: String,
    val typeLabel: String,
    val isCommunication: Boolean,
)

data class P2pPeer(
    val name: String,
    val address: String,
    val status: String,
)

data class P2pStatus(
    val supported: Boolean = true,
    val enabled: Boolean = false,
    val discovering: Boolean = false,
    val connected: Boolean = false,
    val groupOwnerAddress: String? = null,
    val peers: List<P2pPeer> = emptyList(),
    val error: AppError? = null,
)

data class MediaEntry(
    val name: String,
    val localPath: String? = null,
    val sizeBytes: Long = 0L,
)

data class TransferState(
    val running: Boolean = false,
    val fileIndex: Int = 0,
    val fileCount: Int = 0,
    val fileName: String = "",
    val bytes: Long = 0L,
    val totalBytes: Long = 0L,
    val message: String? = null,
    val error: AppError? = null,
) {
    val fraction: Float
        get() = if (totalBytes > 0) (bytes.toFloat() / totalBytes).coerceIn(0f, 1f) else 0f
}

enum class StreamQuality(
    val label: String,
    val wire: ByteArray,
) {
    LOW("Low", byteArrayOf(0x01, 0x1E, 0x3C)),
    MEDIUM("Medium", byteArrayOf(0x02, 0x14, 0x1E)),
    BALANCED("Balanced", byteArrayOf(0x04, 0x0A, 0x0F)),
    HIGH("High", byteArrayOf(0x06, 0x05, 0x0A)),
    MAX("Maximum", byteArrayOf(0x08, 0x00, 0x05)),
}

sealed interface LiveState {
    data object Idle : LiveState
    data class Preparing(val stage: String) : LiveState
    data class Playing(val url: String) : LiveState
    data class Failed(val error: AppError) : LiveState
}

enum class ThemeMode {
    SYSTEM,
    LIGHT,
    DARK,
}

data class AppSettings(
    val lastAddress: String? = null,
    val lastName: String? = null,
    val quality: StreamQuality = StreamQuality.BALANCED,
    val onboardingDone: Boolean = false,
    val acceptedExperimental: Boolean = false,
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val dynamicColor: Boolean = true,
    /** Media auto-sync interval in minutes; 0 = off. */
    val mediaSyncIntervalMinutes: Int = 0,
    /** Delete synced files from the glasses storage after download. */
    val deleteAfterSync: Boolean = true,
    /** Epoch millis of the last completed media sync; 0 = never. */
    val lastSyncAt: Long = 0L,
)
