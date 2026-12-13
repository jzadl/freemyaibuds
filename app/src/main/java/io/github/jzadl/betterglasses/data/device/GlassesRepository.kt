package io.github.jzadl.betterglasses.data.device

import android.content.Context
import io.github.jzadl.betterglasses.core.AppError
import io.github.jzadl.betterglasses.core.AppResult
import io.github.jzadl.betterglasses.core.uint16LeAt
import io.github.jzadl.betterglasses.core.uint32LeAt
import io.github.jzadl.betterglasses.core.uint8At
import io.github.jzadl.betterglasses.core.utf8Trimmed
import io.github.jzadl.betterglasses.data.ble.AbMateTransport
import io.github.jzadl.betterglasses.data.media.EndpointNormalizer
import io.github.jzadl.betterglasses.data.protocol.CommandId
import io.github.jzadl.betterglasses.data.protocol.ConfigKey
import io.github.jzadl.betterglasses.data.protocol.Payloads
import io.github.jzadl.betterglasses.data.protocol.Tlv
import io.github.jzadl.betterglasses.data.settings.SettingsStore
import io.github.jzadl.betterglasses.domain.ConnectionState
import io.github.jzadl.betterglasses.domain.DeviceSnapshot
import io.github.jzadl.betterglasses.domain.StreamQuality
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

class GlassesRepository(
    context: Context,
    private val scope: CoroutineScope,
    private val settings: SettingsStore,
) {
    private val transport = AbMateTransport(context, scope)

    private val _connection = MutableStateFlow<ConnectionState>(ConnectionState.Disconnected)
    val connection: StateFlow<ConnectionState> = _connection.asStateFlow()

    private val _snapshot = MutableStateFlow(DeviceSnapshot())
    val snapshot: StateFlow<DeviceSnapshot> = _snapshot.asStateFlow()

    private val _rtspUrl = MutableStateFlow<String?>(null)
    val rtspUrl: StateFlow<String?> = _rtspUrl.asStateFlow()

    private val _wifiBaseUrl = MutableStateFlow<String?>(null)
    val wifiBaseUrl: StateFlow<String?> = _wifiBaseUrl.asStateFlow()

    private val _wifiConfigState = MutableStateFlow<Int?>(null)
    val wifiConfigState: StateFlow<Int?> = _wifiConfigState.asStateFlow()

    private val _wifiDirectMac = MutableStateFlow<String?>(null)
    val wifiDirectMac: StateFlow<String?> = _wifiDirectMac.asStateFlow()

    private val _events = MutableSharedFlow<String>(extraBufferCapacity = 16)
    val events: SharedFlow<String> = _events.asSharedFlow()

    private var currentAddress: String? = null
    private var currentName: String? = null

    init {
        scope.launch {
            transport.notifications.collect { message ->
                when (message.command) {
                    CommandId.VOLUME -> {
                        Payloads.parseVolume(message.payload)?.let { volume ->
                            _snapshot.update { it.copy(volume = volume, lastUpdated = System.currentTimeMillis()) }
                        }
                    }

                    CommandId.WIFI_FILE_ADDRESS -> {
                        val raw = message.payload.utf8Trimmed()
                        val normalised = EndpointNormalizer.httpBase(raw)
                        if (normalised != null) _wifiBaseUrl.value = normalised
                    }

                    CommandId.STREAM -> {
                        val raw = message.payload.utf8Trimmed()
                        if (raw.isNotBlank()) {
                            val url = EndpointNormalizer.rtspUrl(raw)
                            if (url != null) _rtspUrl.value = url
                        }
                    }

                    CommandId.RTSP_URL -> {
                        // Stock registers 0xEF as the RTSP address
                        // notification (DefaultDeviceCommManager ->
                        // wifiRtspAddress); 0xE8 is only the start request.
                        val raw = message.payload.utf8Trimmed()
                        val url = EndpointNormalizer.rtspUrl(raw)
                        logDiagnostic("rtsp address notification raw=" + raw.take(64) + " parsed=" + url)
                        if (url != null) _rtspUrl.value = url
                    }

                    CommandId.WIFI_INFO -> {
                        // Stock ByteToIntegerPayloadHandler on 0xEC
                        // notifications publishes the Wi-Fi config state;
                        // state 2 means the radio is open (stock gate).
                        message.payload.firstOrNull()?.let { value ->
                            _wifiConfigState.value = value.toInt() and 0xFF
                        }
                    }

                    CommandId.WIFI_DIRECT_ADDRESS -> {
                        parseWifiDirectMac(message.payload)?.let { _wifiDirectMac.value = it }
                    }

                    CommandId.BIND_SK_NOTIFY -> {
                        val status = message.payload.firstOrNull()?.toInt()?.and(0xFF)
                        _events.tryEmit("Glasses service authorization status: ${status ?: 0}")
                    }
                }
            }
        }

        scope.launch {
            transport.connected.collect { connected ->
                if (!connected && _connection.value is ConnectionState.Ready) {
                    _connection.value = ConnectionState.Disconnected
                }
            }
        }
    }

    suspend fun connect(address: String, name: String?): AppResult<Unit> {
        val ready = _connection.value as? ConnectionState.Ready
        if (ready != null && currentAddress == address) return AppResult.Success(Unit)

        _connection.value = ConnectionState.Connecting
        _snapshot.value = DeviceSnapshot()
        clearWifiSessionState()

        val result = transport.connect(address)
        if (result is AppResult.Failure) {
            _connection.value = ConnectionState.Failed(result.error)
            return result
        }

        currentAddress = address
        currentName = name
        _connection.value = ConnectionState.Discovering
        settings.rememberDevice(address, name)

        // Stock pre-connected operations, in registration order
        // (InternalConnector): max-packet probe, coprocessor info, bond.
        // Each is best-effort here — failures are logged in diagnostics
        // and surface as events, but the full info read still runs.
        probeMaxPacketSize()
        probeCoprocessor()
        when (val bond = transport.ensureBond(address)) {
            is AppResult.Success -> Unit
            is AppResult.Failure -> _events.tryEmit(
                "Bluetooth bonding did not complete (${bond.error.userMessage}). Continuing unbonded.",
            )
        }

        val info = requestInfo()
        _connection.value = ConnectionState.Ready(name, address)
        if (info is AppResult.Failure) {
            val message = "Connected, but device details did not arrive: ${info.error.userMessage}"
            _events.tryEmit(message)
        }
        return AppResult.Success(Unit)
    }

    /**
     * Stock `MaxPacketSizeOperation`: device-info request for keys
     * `0xFF` (device-reported max packet size) and `0xA0`, then adopt
     * the reported packet size for fragmentation.
     */
    private suspend fun probeMaxPacketSize() {
        val payload = byteArrayOf(0xFF.toByte(), 0, 0xA0.toByte(), 0)
        val response = transport.send(CommandId.DEVICE_INFO, payload, timeoutMs = 10_000)
        if (response is AppResult.Success) {
            val reported = Tlv.decode(response.value.payload)[0xFF]
                ?.firstOrNull()?.toInt()?.and(0xFF)
            if (reported != null && reported > 0) {
                transport.setMaxPacketSize(reported)
            }
        }
    }

    /** Stock `DeviceCoprocessorOperation`: `0xE0`, empty payload, 1-byte type reply. */
    private suspend fun probeCoprocessor() {
        val response = transport.send(CommandId.COPROCESSOR_INFO, Payloads.empty(), timeoutMs = 10_000)
        if (response is AppResult.Success) {
            val code = response.value.payload.firstOrNull()?.toInt()?.and(0xFF)
            if (code != null) {
                _snapshot.update { it.copy(coprocessorType = code) }
            }
        }
    }

    suspend fun requestInfo(): AppResult<Unit> {
        if (_connection.value !is ConnectionState.Ready &&
            _connection.value !is ConnectionState.Discovering
        ) {
            return AppResult.Failure(AppError.Protocol("Connect to the glasses first."))
        }
        // One retry: the first request right after connecting can race MTU
        // negotiation / glasses wake-up on hardware. Read-only, so safe.
        val first = requestInfoOnce()
        if (first is AppResult.Success) return first
        kotlinx.coroutines.delay(800)
        return requestInfoOnce()
    }

    private suspend fun requestInfoOnce(): AppResult<Unit> {
        val response = transport.send(
            CommandId.DEVICE_INFO,
            Payloads.GLASS_INFO_KEYS,
            timeoutMs = 10_000,
        )
        return when (response) {
            is AppResult.Success -> {
                _snapshot.value = Payloads.parseDeviceInfo(response.value.payload, _snapshot.value)
                AppResult.Success(Unit)
            }

            is AppResult.Failure -> response
        }
    }

    suspend fun refresh(): AppResult<Unit> =
        if (_connection.value is ConnectionState.Ready) {
            requestInfo()
        } else {
            AppResult.Failure(AppError.Protocol("Connect to the glasses first."))
        }

    suspend fun setBrightness(value: Int): AppResult<Unit> =
        writeConfig(ConfigKey.BRIGHTNESS, Payloads.byte(value)) {
            it.copy(brightness = value.coerceIn(0, 100))
        }

    suspend fun setVolume(value: Int): AppResult<Unit> =
        writeConfig(ConfigKey.VOLUME_LEVEL, Payloads.volume(value)) {
            val volume = it.volume ?: io.github.jzadl.betterglasses.domain.VolumeState(value, value, value)
            it.copy(volume = volume.copy(media = value.coerceIn(0, 100)))
        }

    suspend fun setScreenOn(on: Boolean): AppResult<Unit> =
        writeConfig(ConfigKey.SCREEN_SWITCH, Payloads.byte(if (on) 1 else 0)) {
            it.copy(screenOn = on)
        }

    suspend fun setResolution(value: Int): AppResult<Unit> =
        writeConfig(ConfigKey.RESOLUTION, Payloads.byte(value)) {
            it.copy(resolution = value)
        }

    suspend fun setVideoLimit(minutes: Int): AppResult<Unit> =
        writeConfig(ConfigKey.VIDEO_LIMIT, Payloads.byte(minutes)) {
            it.copy(videoLimitMinutes = minutes)
        }

    suspend fun setAudioLimit(minutes: Int): AppResult<Unit> =
        writeConfig(ConfigKey.AUDIO_LIMIT, Payloads.byte(minutes)) {
            it.copy(audioLimitMinutes = minutes)
        }

    /**
     * Pushes [text] to the glasses display with `0xFA`. The stock mapping
     * documents no response for this opcode, so it is sent fire-and-forget:
     * a write failure is reported, but no status byte is interpreted.
     */
    suspend fun pushText(text: String): AppResult<Unit> {
        val payload = Payloads.pushText(text) ?: return AppResult.Failure(
            AppError.Protocol(
                "Text is empty or longer than ${Payloads.MAX_PUSH_TEXT_BYTES} UTF-8 bytes." +
                    " Shorten it and try again.",
            ),
        )
        val sent = transport.send(
            CommandId.PUSH_TEXT,
            payload,
            timeoutMs = 6_000,
            expectResponse = false,
        )
        return when (sent) {
            is AppResult.Success -> {
                _events.tryEmit("Text sent to the glasses.")
                AppResult.Success(Unit)
            }

            is AppResult.Failure -> sent
        }
    }

    suspend fun takePhoto(): AppResult<Unit> = simpleCommand(
        CommandId.TAKE_PHOTO,
        byteArrayOf(0),
        timeoutMs = 10_000,
        successMessage = "Photo captured.",
    )

    suspend fun startVideoRecording(): AppResult<Unit> = simpleCommand(
        CommandId.START_VIDEO,
        Payloads.empty(),
        timeoutMs = 8_000,
        successMessage = "Video recording started.",
    )

    suspend fun stopVideoRecording(): AppResult<Unit> = simpleCommand(
        CommandId.GLASS_CONTROL,
        Tlv.encode(listOf(0x03 to ByteArray(0))),
        timeoutMs = 8_000,
        successMessage = "Video recording stopped.",
    )

    /**
     * Deletes one file from the glasses storage (stock
     * `DeleteFileRequest`, `0xEB` + bare UTF-8 file name). Used after a
     * successful download when the delete-after-sync setting is on.
     */
    suspend fun deleteGlassesFile(fileName: String): AppResult<Unit> {
        val response = transport.send(
            CommandId.DELETE_FILE,
            Payloads.deleteFile(fileName),
            timeoutMs = 6_000,
        )
        return when (response) {
            is AppResult.Success -> AppResult.Success(Unit)
            is AppResult.Failure -> response
        }
    }

    suspend fun setWifiP2p(ssid: String): AppResult<Unit> {
        val response = transport.send(
            CommandId.SET_WIFI_CONFIG,
            Payloads.p2pWifiConfig(ssid),
            timeoutMs = 6_000,
        )
        return when (response) {
            is AppResult.Success -> AppResult.Success(Unit)
            is AppResult.Failure -> response
        }
    }

    /**
     * Sends the RTSP start request (`0xE8` + quality). Stock sends this
     * immediately after the Wi-Fi config, BEFORE waiting for the
     * Wi-Fi-Direct address; the RTSP URL itself arrives later as a
     * notification once the P2P link is up (see [awaitRtspUrl]).
     */
    suspend fun beginLiveStream(quality: StreamQuality): AppResult<Unit> {
        _rtspUrl.value = null
        val tier = sendStreamStart(Payloads.stream(quality.wire))
        when (tier) {
            is AppResult.Failure -> return tier
            is AppResult.Success -> {
                val status = tier.value
                if (status == null || status == 0) return AppResult.Success(Unit)
                // Stock's app live path (DeviceStartStreamingRequest
                // .Companion.live()) sends an EMPTY payload and lets the
                // firmware pick defaults; some firmware builds reject
                // tier parameters with a nonzero code (observed 0xFE).
                logDiagnostic("rtsp tier payload rejected status=$status; retrying with empty payload")
                return when (val empty = sendStreamStart(Payloads.empty())) {
                    is AppResult.Failure -> empty
                    is AppResult.Success -> {
                        val emptyStatus = empty.value
                        if (emptyStatus == null || emptyStatus == 0) {
                            AppResult.Success(Unit)
                        } else {
                            AppResult.Failure(
                                AppError.Protocol(
                                    "The glasses could not start the live stream (code ${emptyStatus and 0xFF}).",
                                ),
                            )
                        }
                    }
                }
            }
        }
    }

    /** Returns the numeric status code, or null for inline-URL/timeout replies. */
    private suspend fun sendStreamStart(payload: ByteArray): AppResult<Int?> {
        val sent = transport.send(
            CommandId.STREAM,
            payload,
            timeoutMs = 6_000,
        )
        if (sent is AppResult.Failure && sent.error != AppError.Timeout) return sent
        val bytes = (sent as? AppResult.Success)?.value?.payload ?: ByteArray(0)
        val text = bytes.utf8Trimmed()
        val inline = text
            .takeIf { it.contains('.') || it.contains(':') }
            ?.let { EndpointNormalizer.rtspUrl(it) }
        if (inline != null) {
            _rtspUrl.value = inline
            return AppResult.Success(null)
        }
        return AppResult.Success(statusCode(bytes))
    }

    suspend fun awaitRtspUrl(timeoutMs: Long = LIVE_URL_TIMEOUT_MS): AppResult<String> {
        _rtspUrl.value?.let { return AppResult.Success(it) }
        val url = withTimeoutOrNull(timeoutMs) { _rtspUrl.filterNotNull().first() }
        return if (url != null) AppResult.Success(url) else AppResult.Failure(AppError.Timeout)
    }

    /**
     * `0xE7` is the stock `GlassFileManageRequest`: an empty request that
     * starts the HTTP file server. Like the RTSP start, stock sends it
     * right after the Wi-Fi config; the base URL arrives as a
     * notification once the P2P link is up (see [awaitWifiBaseUrl]).
     */
    suspend fun beginFileServer(): AppResult<Unit> {
        _wifiBaseUrl.value = null
        val first = sendFileServerStart()
        when (first) {
            is AppResult.Failure -> return first
            is AppResult.Success -> {
                val status = first.value
                if (status == null || status == 0) return AppResult.Success(Unit)
                // Observed on hardware: after an interrupted session the
                // firmware answers 1 (busy/already running) while its
                // radio state settles. Pause and retry once (stock has
                // no radio-off command in this flow; the radio times out).
                logDiagnostic("file server start status=$status; pausing and retrying once")
                kotlinx.coroutines.delay(FILE_START_RETRY_DELAY_MS)
                return when (val second = sendFileServerStart()) {
                    is AppResult.Failure -> second
                    is AppResult.Success -> {
                        val retryStatus = second.value
                        if (retryStatus == null || retryStatus == 0) {
                            AppResult.Success(Unit)
                        } else {
                            AppResult.Failure(
                                AppError.Protocol(
                                    "The glasses rejected the file server request (code ${retryStatus and 0xFF}).",
                                ),
                            )
                        }
                    }
                }
            }
        }
    }

    /** Returns the numeric status code, or null for inline-URL/timeout replies. */
    private suspend fun sendFileServerStart(): AppResult<Int?> {
        val sent = transport.send(
            CommandId.WIFI_FILE_ADDRESS,
            Payloads.empty(),
            timeoutMs = 8_000,
        )
        if (sent is AppResult.Failure && sent.error != AppError.Timeout) return sent
        val bytes = (sent as? AppResult.Success)?.value?.payload ?: ByteArray(0)
        val text = bytes.utf8Trimmed()
        val inline = text
            .takeIf { it.contains('.') || it.contains(':') }
            ?.let { EndpointNormalizer.httpBase(it) }
        if (inline != null) {
            _wifiBaseUrl.value = inline
            return AppResult.Success(null)
        }
        return AppResult.Success(statusCode(bytes))
    }

    /** Waits for the `0xEC` config-state notification == 2 (stock's open gate). */
    suspend fun awaitWifiConfigOpen(timeoutMs: Long = 30_000): AppResult<Unit> {
        if (_wifiConfigState.value == 2) return AppResult.Success(Unit)
        val state = withTimeoutOrNull(timeoutMs) {
            _wifiConfigState.filter { it == 2 }.first()
        }
        return if (state != null) AppResult.Success(Unit) else AppResult.Failure(AppError.Timeout)
    }

    suspend fun awaitWifiBaseUrl(timeoutMs: Long = 20_000): AppResult<String> {
        _wifiBaseUrl.value?.let { return AppResult.Success(it) }
        val url = withTimeoutOrNull(timeoutMs) { _wifiBaseUrl.filterNotNull().first() }
        return if (url != null) AppResult.Success(url) else AppResult.Failure(AppError.Timeout)
    }

    suspend fun awaitWifiDirectMac(timeoutMs: Long = 30_000): AppResult<String> {
        _wifiDirectMac.value?.let { return AppResult.Success(it) }
        val mac = withTimeoutOrNull(timeoutMs) { _wifiDirectMac.filterNotNull().first() }
        return if (mac != null) AppResult.Success(mac) else AppResult.Failure(AppError.DeviceNotFound)
    }

    fun clearLiveEndpoint() {
        _rtspUrl.value = null
    }

    fun clearMediaEndpoint() {
        _wifiBaseUrl.value = null
    }

    /** Forget endpoints that belong to a finished Wi-Fi session. */
    fun clearWifiSessionState() {
        _rtspUrl.value = null
        _wifiBaseUrl.value = null
        _wifiDirectMac.value = null
        _wifiConfigState.value = null
    }

    /** Adds a session-stage line to the exported diagnostics log. */
    fun logDiagnostic(message: String) = transport.userLog(message)

    fun currentDeviceAddress(): String? = currentAddress

    fun currentDeviceName(): String? = currentName

    fun disconnect() {
        transport.close()
        currentAddress = null
        currentName = null
        _connection.value = ConnectionState.Disconnected
        _rtspUrl.value = null
        _wifiBaseUrl.value = null
        _wifiDirectMac.value = null
    }

    fun diagnostics(): List<String> = transport.diagnostics()

    fun report(message: String) {
        _events.tryEmit(message)
    }

    private suspend fun writeConfig(
        key: Int,
        value: ByteArray,
        update: (DeviceSnapshot) -> DeviceSnapshot,
    ): AppResult<Unit> {
        val response = transport.send(
            CommandId.SET_CONFIG,
            Payloads.config(key, value),
            timeoutMs = 6_000,
        )
        return when (response) {
            is AppResult.Success -> {
                _snapshot.update(update)
                AppResult.Success(Unit)
            }

            is AppResult.Failure -> response
        }
    }

    private suspend fun simpleCommand(
        command: Int,
        payload: ByteArray,
        timeoutMs: Long,
        successMessage: String,
    ): AppResult<Unit> {
        val response = transport.send(command, payload, timeoutMs = timeoutMs)
        return when (response) {
            is AppResult.Success -> {
                val code = response.value.payload.firstOrNull()?.toInt()?.and(0xFF)
                if (code != null && code != 0) {
                    AppResult.Failure(AppError.Protocol("The glasses rejected the command (code $code)."))
                } else {
                    _events.tryEmit(successMessage)
                    AppResult.Success(Unit)
                }
            }

            is AppResult.Failure -> response
        }
    }

    private fun parseWifiDirectMac(payload: ByteArray): String? {
        // 0xF2 carries the six raw MAC bytes. Some firmware revisions send the
        // same value as text, so accept that shape too.
        if (payload.size >= 6) {
            val raw = payload.copyOfRange(0, 6)
            val looksBinary = raw.any { (it.toInt() and 0xFF) > 0x7E }
            if (looksBinary || !payload.utf8Trimmed().contains(':')) {
                return raw.joinToString(":") { byte ->
                    (byte.toInt() and 0xFF).toString(16).padStart(2, '0').uppercase()
                }
            }
        }
        val text = payload.utf8Trimmed()
        return MAC_PATTERN.find(text)?.value?.uppercase()
    }

    /**
     * Status payloads are little-endian integers in the stock app. Text
     * endpoints are handled before this helper runs, so printable multi-byte
     * payloads are not treated as a status.
     */
    private fun statusCode(payload: ByteArray): Int? {
        if (payload.isEmpty()) return null
        val printable = payload.all { (it.toInt() and 0xFF) in 0x20..0x7E }
        if (printable && payload.size > 1) return null
        return when {
            payload.size >= 4 -> payload.uint32LeAt(0, -1).toInt()
            payload.size >= 2 -> payload.uint16LeAt(0, -1)
            else -> payload[0].toInt() and 0xFF
        }.takeIf { it >= 0 }
    }

    private companion object {
        const val LIVE_URL_TIMEOUT_MS = 30_000L
        const val MEDIA_BASE_TIMEOUT_MS = 30_000L
        const val FILE_START_RETRY_DELAY_MS = 3_000L
        val MAC_PATTERN = Regex("([0-9A-Fa-f]{2}:){5}[0-9A-Fa-f]{2}")
    }
}
