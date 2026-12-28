package io.github.jzadl.betterglasses.ui

import android.os.Build
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import io.github.jzadl.betterglasses.AppContainer
import io.github.jzadl.betterglasses.BuildConfig
import io.github.jzadl.betterglasses.core.AppError
import io.github.jzadl.betterglasses.core.AppResult
import io.github.jzadl.betterglasses.domain.AppSettings
import io.github.jzadl.betterglasses.domain.AudioOutput
import io.github.jzadl.betterglasses.domain.BondedDevice
import io.github.jzadl.betterglasses.domain.ConnectionState
import io.github.jzadl.betterglasses.domain.DeviceSnapshot
import io.github.jzadl.betterglasses.domain.LiveState
import io.github.jzadl.betterglasses.domain.MediaEntry
import io.github.jzadl.betterglasses.domain.P2pStatus
import io.github.jzadl.betterglasses.domain.PairingState
import io.github.jzadl.betterglasses.domain.ScanState
import io.github.jzadl.betterglasses.domain.StreamQuality
import io.github.jzadl.betterglasses.domain.ThemeMode
import io.github.jzadl.betterglasses.domain.TransferState
import io.github.jzadl.betterglasses.service.GlassesConnectionService
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class UiMessage(
    val text: String,
    val isError: Boolean = false,
)

data class MediaUiState(
    val startingSession: Boolean = false,
    val sessionStage: String? = null,
    val baseUrl: String? = null,
    val catalogue: List<String> = emptyList(),
    val library: List<MediaEntry> = emptyList(),
    val transfer: TransferState = TransferState(),
    val error: AppError? = null,
)

data class CaptureUiState(
    val busy: Boolean = false,
    val recording: Boolean = false,
)

data class TextPushUiState(
    val busy: Boolean = false,
    val lastText: String? = null,
)

data class MainUiState(
    val settings: AppSettings = AppSettings(),
    val connection: ConnectionState = ConnectionState.Disconnected,
    val snapshot: DeviceSnapshot = DeviceSnapshot(),
    val scan: ScanState = ScanState(),
    val bonded: List<BondedDevice> = emptyList(),
    val pairing: PairingState = PairingState.Idle,
    val outputs: List<AudioOutput> = emptyList(),
    val p2p: P2pStatus = P2pStatus(),
    val live: LiveState = LiveState.Idle,
    val media: MediaUiState = MediaUiState(),
    val capture: CaptureUiState = CaptureUiState(),
    /** True while a settings/audio command is in flight; drives spinners + disabling. */
    val commandBusy: Boolean = false,
    val textPush: TextPushUiState = TextPushUiState(),
    val nowPlaying: MediaEntry? = null,
)

/** Wi-Fi session kinds, mirroring stock AbMateWifiConnector.Mode start commands. */
private enum class WifiSessionMode { FILE, RTSP }

class MainViewModel(private val container: AppContainer) : ViewModel() {
    private val _state = MutableStateFlow(
        MainUiState(
            media = MediaUiState(library = container.media.library()),
            live = LiveState.Idle,
        ),
    )
    val state: StateFlow<MainUiState> = _state.asStateFlow()

    private val _messages = MutableSharedFlow<UiMessage>(extraBufferCapacity = 16)
    val messages: SharedFlow<UiMessage> = _messages.asSharedFlow()

    private val _shareRequests = MutableSharedFlow<File>(extraBufferCapacity = 2)
    val shareRequests: SharedFlow<File> = _shareRequests.asSharedFlow()

    private var liveJob: Job? = null
    private var mediaJob: Job? = null
    private var transferJob: Job? = null

    /** When true, the next loaded catalogue triggers a sync of missing files. */
    private var pendingSync = false

    init {
        viewModelScope.launch {
            container.settings.settings.collect { settings ->
                _state.update { it.copy(settings = settings) }
            }
        }
        viewModelScope.launch {
            container.glasses.connection.collect { connection ->
                _state.update { it.copy(connection = connection) }
                if (connection is ConnectionState.Ready) maybeAutoSync()
            }
        }
        viewModelScope.launch {
            container.glasses.snapshot.collect { snapshot ->
                _state.update { it.copy(snapshot = snapshot) }
            }
        }
        viewModelScope.launch {
            container.glasses.events.collect { message -> notify(message, isError = false) }
        }
        viewModelScope.launch {
            container.scanner.state.collect { scan -> _state.update { it.copy(scan = scan) } }
        }
        viewModelScope.launch {
            container.classic.bonded.collect { bonded -> _state.update { it.copy(bonded = bonded) } }
        }
        viewModelScope.launch {
            container.classic.pairing.collect { pairing -> _state.update { it.copy(pairing = pairing) } }
        }
        viewModelScope.launch {
            container.classic.outputs.collect { outputs -> _state.update { it.copy(outputs = outputs) } }
        }
        viewModelScope.launch {
            container.wifi.status.collect { p2p -> _state.update { it.copy(p2p = p2p) } }
        }
    }

    // ---------------------------------------------------------------- scanning

    fun startScan() {
        container.scanner.clear()
        container.scanner.start()
    }

    fun stopScan() = container.scanner.stop()

    fun pair(address: String) {
        when (val result = container.classic.pair(address)) {
            is AppResult.Failure -> notify(result.error.userMessage, isError = true)
            is AppResult.Success -> notify("Pairing request sent. Confirm it on the glasses.")
        }
    }

    fun cancelPairing() {
        container.classic.cancelPairing()
        _state.update { it.copy(pairing = PairingState.Idle) }
    }

    fun clearPairingState() {
        container.classic.clearPairingState()
        container.classic.clearError()
    }

    // -------------------------------------------------------------- connection

    fun connect(address: String, name: String?) {
        viewModelScope.launch {
            when (val result = container.glasses.connect(address, name)) {
                is AppResult.Success -> {
                    GlassesConnectionService.start(container.appContext)
                    notify("Connected to ${name ?: "the glasses"}.")
                }

                is AppResult.Failure -> notify(result.error.userMessage, isError = true)
            }
        }
    }

    fun connectLast() {
        val settings = state.value.settings
        val address = settings.lastAddress ?: return notify("No previous glasses to reconnect to.", true)
        connect(address, settings.lastName)
    }

    fun disconnect() {
        liveJob?.cancel()
        mediaJob?.cancel()
        transferJob?.cancel()
        _state.update {
            it.copy(
                live = LiveState.Idle,
                media = it.media.copy(
                    startingSession = false,
                    sessionStage = null,
                    baseUrl = null,
                    catalogue = emptyList(),
                    transfer = TransferState(),
                ),
            )
        }
        container.wifi.removeGroup()
        container.glasses.disconnect()
        GlassesConnectionService.stop(container.appContext)
        notify("Disconnected.")
    }

    fun refreshInfo() {
        viewModelScope.launch {
            _state.update { it.copy(commandBusy = true) }
            try {
                when (val result = container.glasses.refresh()) {
                    is AppResult.Failure -> notify(result.error.userMessage, isError = true)
                    is AppResult.Success -> Unit
                }
            } finally {
                _state.update { it.copy(commandBusy = false) }
            }
        }
    }

    fun forgetDevice() {
        viewModelScope.launch {
            container.settings.forgetDevice()
            disconnect()
            notify("Forgotten the saved glasses.")
        }
    }

    // ----------------------------------------------------------------- controls

    fun setBrightness(value: Int) = runCommand("Brightness applied.") {
        container.glasses.setBrightness(value)
    }

    fun setVolume(value: Int) = runCommand("Volume applied.") {
        container.glasses.setVolume(value)
    }

    fun setScreenOn(on: Boolean) = runCommand(if (on) "Display turned on." else "Display turned off.") {
        container.glasses.setScreenOn(on)
    }

    fun setResolution(value: Int) = runCommand("Resolution applied.") {
        container.glasses.setResolution(value)
    }

    fun setVideoLimit(minutes: Int) = runCommand("Video limit applied.") {
        container.glasses.setVideoLimit(minutes)
    }

    fun setAudioLimit(minutes: Int) = runCommand("Audio limit applied.") {
        container.glasses.setAudioLimit(minutes)
    }

    fun takePhoto() {
        if (state.value.capture.busy) return
        _state.update { it.copy(capture = it.capture.copy(busy = true)) }
        viewModelScope.launch {
            try {
                when (val result = container.glasses.takePhoto()) {
                    is AppResult.Success -> notify("Photo captured.")
                    is AppResult.Failure -> notify(result.error.userMessage, isError = true)
                }
            } finally {
                _state.update { it.copy(capture = it.capture.copy(busy = false)) }
            }
        }
    }

    fun pushText(text: String) {
        if (state.value.textPush.busy) return
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return notify("Type some text to send to the glasses.", isError = true)
        _state.update { it.copy(textPush = it.textPush.copy(busy = true)) }
        viewModelScope.launch {
            try {
                when (val result = container.glasses.pushText(trimmed)) {
                    is AppResult.Success -> _state.update {
                        it.copy(textPush = TextPushUiState(lastText = trimmed))
                    }

                    is AppResult.Failure -> {
                        _state.update { it.copy(textPush = it.textPush.copy(busy = false)) }
                        notify(result.error.userMessage, isError = true)
                    }
                }
            } finally {
                _state.update { it.copy(textPush = it.textPush.copy(busy = false)) }
            }
        }
    }

    fun toggleVideoRecording() {
        if (state.value.capture.busy) return
        val recording = state.value.capture.recording
        _state.update { it.copy(capture = it.capture.copy(busy = true)) }
        viewModelScope.launch {
            try {
                val result = if (recording) {
                    container.glasses.stopVideoRecording()
                } else {
                    container.glasses.startVideoRecording()
                }
                when (result) {
                    is AppResult.Success -> {
                        _state.update { it.copy(capture = it.capture.copy(recording = !recording)) }
                        notify(if (recording) "Video recording stopped." else "Video recording started.")
                    }

                    is AppResult.Failure -> notify(result.error.userMessage, isError = true)
                }
            } finally {
                _state.update { it.copy(capture = it.capture.copy(busy = false)) }
            }
        }
    }

    // --------------------------------------------------------- classic audio hub

    fun selectAudioOutput(id: Int) = runCommand("Call audio routed to the selected device.") {
        container.classic.selectCommunicationOutput(id)
    }

    fun clearAudioOutput() = runCommand("Call audio returned to the phone.") {
        container.classic.clearCommunicationOutput()
        AppResult.Success(Unit)
    }

    // ------------------------------------------------------------- Wi-Fi Direct

    fun discoverP2p() = container.wifi.discover()

    fun connectP2p(address: String) {
        container.wifi.connect(address)
        notify("Joining the Wi-Fi Direct group…")
    }

    fun removeP2pGroup() {
        container.wifi.removeGroup()
        notify("Wi-Fi Direct group removed.")
    }

    // ---------------------------------------------------------------- live view

    fun startLive(quality: StreamQuality) {
        if (liveJob?.isActive == true) return
        if (state.value.connection !is ConnectionState.Ready) {
            return notify("Connect to the glasses before starting the live view.", true)
        }
        liveJob = viewModelScope.launch {
            viewModelScope.launch { container.settings.setQuality(quality) }
            _state.update { it.copy(live = LiveState.Preparing("Preparing Wi-Fi Direct")) }
            var session = ensureWifiSession(WifiSessionMode.RTSP, quality) { stage ->
                _state.update { it.copy(live = LiveState.Preparing(stage)) }
            }
            if (session is AppResult.Failure) {
                logDiagnostic("live session failed: ${session.error}; retrying whole session after 6s")
                _state.update { it.copy(live = LiveState.Preparing("Retrying Wi-Fi session")) }
                kotlinx.coroutines.delay(6_000)
                container.glasses.clearWifiSessionState()
                container.wifi.removeGroup()
                session = ensureWifiSession(WifiSessionMode.RTSP, quality) { stage ->
                    _state.update { it.copy(live = LiveState.Preparing(stage)) }
                }
            }
            if (session is AppResult.Failure) {
                failLive(session.error)
                return@launch
            }
            _state.update { it.copy(live = LiveState.Preparing("Starting the glasses camera")) }
            when (val result = container.glasses.awaitRtspUrl()) {
                is AppResult.Success -> _state.update { it.copy(live = LiveState.Playing(result.value)) }
                is AppResult.Failure -> failLive(result.error)
            }
        }
    }

    fun stopLive() {
        liveJob?.cancel()
        liveJob = null
        _state.update { it.copy(live = LiveState.Idle) }
        endWifiSession()
    }

    // ------------------------------------------------------------------- media

    fun startMediaSession() {
        if (mediaJob?.isActive == true) return
        if (state.value.connection !is ConnectionState.Ready) {
            return notify("Connect to the glasses before opening the media server.", true)
        }
        mediaJob = viewModelScope.launch {
            _state.update {
                it.copy(
                    media = it.media.copy(
                        startingSession = true,
                        sessionStage = "Preparing Wi-Fi Direct",
                        error = null,
                    ),
                )
            }
            var session = ensureWifiSession(WifiSessionMode.FILE) { stage ->
                _state.update { it.copy(media = it.media.copy(sessionStage = stage)) }
            }
            if (session is AppResult.Failure) {
                _state.update { it.copy(media = it.media.copy(sessionStage = "Retrying Wi-Fi session")) }
                logDiagnostic("media session failed: ${session.error}; retrying whole session after 6s")
                kotlinx.coroutines.delay(6_000)
                container.glasses.clearWifiSessionState()
                container.wifi.removeGroup()
                session = ensureWifiSession(WifiSessionMode.FILE) { stage ->
                    _state.update { it.copy(media = it.media.copy(sessionStage = stage)) }
                }
            }
            if (session is AppResult.Failure) {
                failMedia(session.error)
                return@launch
            }
            _state.update { it.copy(media = it.media.copy(sessionStage = "Waiting for the media server")) }
            when (val base = container.glasses.awaitWifiBaseUrl()) {
                is AppResult.Failure -> failMedia(base.error)
                is AppResult.Success -> {
                    when (val catalogue = container.media.fetchCatalogue(base.value)) {
                        is AppResult.Failure -> failMedia(catalogue.error)
                        is AppResult.Success -> {
                            _state.update {
                                it.copy(
                                    media = it.media.copy(
                                        startingSession = false,
                                        sessionStage = null,
                                        baseUrl = base.value,
                                        catalogue = catalogue.value,
                                        library = container.media.library(),
                                        error = null,
                                    ),
                                )
                            }
                            notify("Media catalogue loaded: ${catalogue.value.size} file(s).")
                            if (pendingSync) {
                                pendingSync = false
                                syncMissing(base.value)
                            }
                        }
                    }
                }
            }
        }
    }

    fun endMediaSession() {
        mediaJob?.cancel()
        mediaJob = null
        endWifiSession()
        _state.update {
            it.copy(
                media = it.media.copy(
                    startingSession = false,
                    sessionStage = null,
                    baseUrl = null,
                    catalogue = emptyList(),
                    transfer = TransferState(),
                    error = null,
                ),
            )
        }
        notify("Wi-Fi media session ended.")
    }

    fun refreshCatalogue() {
        val base = state.value.media.baseUrl
        if (base == null) {
            notify("Start the media session first.", true)
            return
        }
        viewModelScope.launch {
            when (val result = container.media.fetchCatalogue(base)) {
                is AppResult.Success -> {
                    _state.update {
                        it.copy(media = it.media.copy(catalogue = result.value, error = null))
                    }
                    notify("Catalogue refreshed: ${result.value.size} file(s).")
                }

                is AppResult.Failure -> {
                    _state.update { it.copy(media = it.media.copy(error = result.error)) }
                    notify(result.error.userMessage, true)
                }
            }
        }
    }

    fun download(name: String) {
        if (state.value.media.transfer.running) return notify("A transfer is already running.", true)
        val base = state.value.media.baseUrl ?: return notify("Start the media session first.", true)
        transferJob = viewModelScope.launch {
            runTransfer(base, listOf(name), deleteFromGlasses = state.value.settings.deleteAfterSync)
        }
    }

    fun downloadAll() {
        if (state.value.media.transfer.running) return notify("A transfer is already running.", true)
        val media = state.value.media
        val base = media.baseUrl ?: return notify("Start the media session first.", true)
        if (media.catalogue.isEmpty()) return notify("The catalogue is empty.", true)
        transferJob = viewModelScope.launch {
            runTransfer(base, media.catalogue, deleteFromGlasses = state.value.settings.deleteAfterSync)
        }
    }

    fun cancelTransfer() {
        transferJob?.cancel()
        transferJob = null
        _state.update {
            it.copy(
                media = it.media.copy(
                    transfer = it.media.transfer.copy(
                        running = false,
                        message = "Transfer cancelled.",
                    ),
                ),
            )
        }
        notify("Transfer cancelled.")
    }

    fun refreshLibrary() {
        _state.update { it.copy(media = it.media.copy(library = container.media.library())) }
    }

    fun deleteMedia(entry: MediaEntry) {
        val path = entry.localPath ?: return
        viewModelScope.launch {
            if (container.media.delete(path)) {
                refreshLibrary()
                notify("Deleted ${entry.name}.")
            } else {
                notify("Could not delete that file.", true)
            }
        }
    }

    fun playMedia(entry: MediaEntry) {
        _state.update { it.copy(nowPlaying = entry) }
    }

    fun stopPlayback() {
        _state.update { it.copy(nowPlaying = null) }
    }

    // ----------------------------------------------------------------- settings

    fun setStreamQuality(quality: StreamQuality) {
        viewModelScope.launch { container.settings.setQuality(quality) }
    }

    fun setMediaSyncInterval(minutes: Int) {
        viewModelScope.launch { container.settings.setMediaSyncInterval(minutes) }
    }

    fun setDeleteAfterSync(enabled: Boolean) {
        viewModelScope.launch { container.settings.setDeleteAfterSync(enabled) }
    }

    /** Starts a sync now: opens the session if needed, else syncs the open catalogue. */
    fun syncNow() {
        if (state.value.media.transfer.running) return notify("A transfer is already running.", true)
        val base = state.value.media.baseUrl
        if (base != null) {
            viewModelScope.launch { syncMissing(base) }
        } else {
            pendingSync = true
            startMediaSession()
        }
    }

    /** Starts an automatic sync when the configured interval has elapsed. */
    fun maybeAutoSync() {
        val current = state.value
        val interval = current.settings.mediaSyncIntervalMinutes
        if (interval <= 0) return
        if (current.connection !is ConnectionState.Ready) return
        if (mediaJob?.isActive == true || transferJob?.isActive == true) return
        if (current.media.baseUrl != null || current.media.startingSession) return
        val last = current.settings.lastSyncAt
        val due = last == 0L || System.currentTimeMillis() - last >= interval * 60_000L
        if (!due) return
        pendingSync = true
        startMediaSession()
    }

    fun setThemeMode(mode: ThemeMode) {
        viewModelScope.launch { container.settings.setThemeMode(mode) }
    }

    fun setDynamicColor(enabled: Boolean) {
        viewModelScope.launch { container.settings.setDynamicColor(enabled) }
    }

    fun finishOnboarding() {
        viewModelScope.launch {
            container.settings.setExperimentalAccepted()
            container.settings.setOnboardingDone()
        }
    }

    fun resetOnboarding() {
        viewModelScope.launch {
            container.settings.resetOnboarding()
            notify("Onboarding will be shown again.")
        }
    }

    fun reportMessage(text: String, isError: Boolean = false) {
        notify(text, isError)
    }

    fun exportDiagnostics() {
        viewModelScope.launch {
            val file = withContext(Dispatchers.IO) { writeDiagnostics() }
            if (file == null) {
                notify("Could not write the diagnostics file.", true)
            } else {
                _shareRequests.emit(file)
                notify("Diagnostics exported. Choose where to send them.")
            }
        }
    }

    // ------------------------------------------------------------------ helpers

    /**
     * Stock AbMateWifiP2pConnector order: Wi-Fi config (0xE6), then the
     * mode start command (0xE7 file server / 0xE8 RTSP), then wait for
     * config-open (0xEC == 2, advisory) and the Wi-Fi-Direct address
     * (0xF2), then join the P2P group. The endpoint URL notification
     * arrives after the group is up and is awaited by the caller.
     */
    private suspend fun ensureWifiSession(
        mode: WifiSessionMode,
        quality: StreamQuality? = null,
        stage: (String) -> Unit,
    ): AppResult<Unit> {
        suspend fun beginMode(): AppResult<Unit> = when (mode) {
            WifiSessionMode.FILE -> container.glasses.beginFileServer()
            WifiSessionMode.RTSP -> container.glasses.beginLiveStream(
                checkNotNull(quality) { "RTSP sessions need a quality" },
            )
        }

        if (container.wifi.status.value.connected) {
            // Group already up (previous session): just (re)start the mode.
            stage("Starting on the glasses")
            logDiagnostic("wifi session: group already up, restarting mode")
            return beginMode()
        }

        // Drop stale EC/F2/endpoint state from any earlier attempt so the
        // waits below only complete on THIS session's notifications.
        container.glasses.clearWifiSessionState()
        val ssid = newP2pSsid()
        logDiagnostic("wifi session start mode=$mode ssid=$ssid")

        stage("Asking the glasses to start Wi-Fi")
        when (val config = container.glasses.setWifiP2p(ssid)) {
            is AppResult.Failure -> {
                logDiagnostic("wifi config failed: ${config.error}")
                return config
            }
            is AppResult.Success -> Unit
        }

        stage(
            when (mode) {
                WifiSessionMode.FILE -> "Starting the glasses file server"
                WifiSessionMode.RTSP -> "Starting the glasses camera"
            },
        )
        when (val begun = beginMode()) {
            is AppResult.Failure -> {
                logDiagnostic("wifi begin-mode failed: ${begun.error}")
                return begun
            }
            is AppResult.Success -> Unit
        }

        stage("Waiting for the glasses radio")
        // Stock gates on 0xEC == 2 here; the wait is advisory (F2 arrival
        // proves the same), so keep it short and never fail on it.
        val ecResult = container.glasses.awaitWifiConfigOpen(WIFI_CONFIG_OPEN_WAIT_MS)
        logDiagnostic("wifi config-open wait finished: $ecResult (state=${container.glasses.wifiConfigState.value})")

        stage("Waiting for the Wi-Fi Direct address")
        val mac = when (val macResult = container.glasses.awaitWifiDirectMac(WAIT_FOR_MAC_MS)) {
            is AppResult.Success -> macResult.value
            is AppResult.Failure -> {
                stage("Searching for the glasses hotspot")
                awaitPeerAddress(ssid) ?: run {
                    logDiagnostic("wifi address not received and no peer found ssid=$ssid")
                    return AppResult.Failure(macResult.error)
                }
            }
        }
        logDiagnostic("wifi direct address=$mac")

        stage("Finding the glasses hotspot")
        // Stock P2pConnector discovers peers first and connects to the
        // discovered peer; connecting by bare MAC often never forms a
        // group on some phones (observed on OPPO/Android 16).
        val discoveredMac = awaitPeerByAddress(mac, ssid)
        val targetMac = discoveredMac ?: mac
        logDiagnostic("wifi join target=$targetMac discovered=${discoveredMac != null}")

        stage("Joining the glasses Wi-Fi group")
        container.wifi.connect(targetMac)
        val group = withTimeoutOrNull(GROUP_TIMEOUT_MS) {
            container.wifi.status
                .filter { it.connected && !it.groupOwnerAddress.isNullOrBlank() }
                .first()
        }
        return if (group != null) {
            logDiagnostic("wifi group formed owner=${group.groupOwnerAddress}")
            AppResult.Success(Unit)
        } else {
            logDiagnostic("wifi group did not form within ${GROUP_TIMEOUT_MS}ms")
            AppResult.Failure(AppError.Wifi("The Wi-Fi Direct group did not form. Move closer and retry."))
        }
    }

    /** Waits for peer discovery to surface [mac] (or the session SSID name). */
    private suspend fun awaitPeerByAddress(mac: String, ssid: String): String? {
        container.wifi.discover()
        val found = withTimeoutOrNull(PEER_DISCOVERY_TIMEOUT_MS) {
            container.wifi.status.filter { status ->
                status.peers.any { peer ->
                    peer.address.equals(mac, ignoreCase = true) ||
                        peer.name.equals(ssid, ignoreCase = true)
                }
            }.first()
        } ?: return null
        return found.peers.firstOrNull { peer ->
            peer.address.equals(mac, ignoreCase = true) ||
                peer.name.equals(ssid, ignoreCase = true)
        }?.address?.takeIf { it.isNotBlank() }
    }

    private fun logDiagnostic(message: String) = container.glasses.logDiagnostic(message)

    private suspend fun awaitPeerAddress(ssid: String): String? {
        container.wifi.discover()
        repeat(PEER_POLLS) {
            val peer = container.wifi.status.value.peers.firstOrNull { candidate ->
                candidate.name.equals(ssid, ignoreCase = true) ||
                    candidate.name.contains("aiglass", ignoreCase = true) ||
                    candidate.name.contains("glass", ignoreCase = true)
            }
            if (peer != null && peer.address.isNotBlank()) return peer.address
            delay(PEER_POLL_INTERVAL_MS)
        }
        return null
    }

    private suspend fun syncMissing(base: String) {
        val localNames = container.media.library()
            .map { it.name.substringAfterLast('/').substringAfterLast('\\') }
            .toSet()
        val missing = state.value.media.catalogue.filter { entry ->
            entry.substringAfterLast('/').substringAfterLast('\\') !in localNames
        }
        if (missing.isEmpty()) {
            recordSync()
            notify("Media already synced — nothing new on the glasses.")
            viewModelScope.launch { endMediaSession() }
            return
        }
        runTransfer(
            base = base,
            files = missing,
            deleteFromGlasses = state.value.settings.deleteAfterSync,
            onComplete = {
                recordSync()
                viewModelScope.launch { endMediaSession() }
            },
        )
    }

    private fun recordSync() {
        viewModelScope.launch { container.settings.setLastSyncAt(System.currentTimeMillis()) }
    }

    private suspend fun runTransfer(
        base: String,
        files: List<String>,
        deleteFromGlasses: Boolean = false,
        onComplete: (() -> Unit)? = null,
    ) {
        val total = files.size
        try {
            _state.update {
                it.copy(
                    media = it.media.copy(
                        transfer = TransferState(
                            running = true,
                            fileCount = total,
                            fileIndex = 0,
                            fileName = files.first(),
                        ),
                    ),
                )
            }
            files.forEachIndexed { index, name ->
                _state.update {
                    it.copy(
                        media = it.media.copy(
                            transfer = it.media.transfer.copy(
                                fileIndex = index + 1,
                                fileName = name,
                                bytes = 0,
                                totalBytes = 0,
                                error = null,
                            ),
                        ),
                    )
                }
                val result = container.media.download(base, name) { bytes, length ->
                    _state.update {
                        it.copy(
                            media = it.media.copy(
                                transfer = it.media.transfer.copy(
                                    bytes = bytes,
                                    totalBytes = if (length > 0) length else 0,
                                ),
                            ),
                        )
                    }
                }
                if (result is AppResult.Failure) {
                    _state.update {
                        it.copy(
                            media = it.media.copy(
                                transfer = it.media.transfer.copy(
                                    running = false,
                                    error = result.error,
                                    message = result.error.userMessage,
                                ),
                            ),
                        )
                    }
                    notify(result.error.userMessage, true)
                    return
                }
                if (deleteFromGlasses) {
                    when (val deleted = container.glasses.deleteGlassesFile(name)) {
                        is AppResult.Success -> Unit
                        is AppResult.Failure -> notify(
                            "Downloaded $name, but it could not be deleted from the glasses: ${deleted.error.userMessage}",
                            true,
                        )
                    }
                }
            }
            _state.update {
                it.copy(
                    media = it.media.copy(
                        transfer = it.media.transfer.copy(
                            running = false,
                            message = "Downloaded $total file(s).",
                        ),
                    ),
                )
            }
            notify("Downloaded $total file(s).")
            onComplete?.invoke()
        } finally {
            _state.update {
                it.copy(
                    media = it.media.copy(
                        library = container.media.library(),
                        transfer = if (it.media.transfer.running) {
                            it.media.transfer.copy(running = false, message = "Transfer cancelled.")
                        } else {
                            it.media.transfer
                        },
                    ),
                )
            }
        }
    }

    private fun failLive(error: AppError) {
        _state.update { it.copy(live = LiveState.Failed(error)) }
        notify(error.userMessage, isError = true)
        endWifiSession()
    }

    private fun failMedia(error: AppError) {
        _state.update {
            it.copy(
                media = it.media.copy(
                    startingSession = false,
                    sessionStage = null,
                    baseUrl = null,
                    catalogue = emptyList(),
                    error = error,
                ),
            )
        }
        notify(error.userMessage, isError = true)
        endWifiSession()
    }

    private fun endWifiSession() {
        container.wifi.removeGroup()
        container.glasses.clearWifiSessionState()
        _state.update {
            it.copy(
                media = it.media.copy(
                    startingSession = false,
                    sessionStage = null,
                    baseUrl = null,
                    catalogue = emptyList(),
                ),
            )
        }
    }

    private fun runCommand(successMessage: String, block: suspend () -> AppResult<Unit>) {
        viewModelScope.launch {
            _state.update { it.copy(commandBusy = true) }
            try {
                when (val result = block()) {
                    is AppResult.Success -> notify(successMessage)
                    is AppResult.Failure -> notify(result.error.userMessage, isError = true)
                }
            } finally {
                _state.update { it.copy(commandBusy = false) }
            }
        }
    }

    private fun notify(text: String, isError: Boolean = false) {
        _messages.tryEmit(UiMessage(text, isError))
    }

    private fun newP2pSsid(): String =
        String.format(Locale.US, "AiGlassDb_%04d", kotlin.random.Random.nextInt(10_000))

    private fun writeDiagnostics(): File? {
        val current = state.value
        val formatter = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US)
        val snapshot = current.snapshot
        val connection = when (val value = current.connection) {
            ConnectionState.Disconnected -> "disconnected"
            ConnectionState.Connecting -> "connecting"
            ConnectionState.Discovering -> "discovering"
            is ConnectionState.Ready -> "ready (${redact(value.address)})"
            ConnectionState.Reconnecting -> "reconnecting"
            is ConnectionState.Failed -> "failed: ${value.error.userMessage}"
        }
        val text = buildString {
            appendLine("Better Glasses diagnostics")
            appendLine("Generated: ${formatter.format(Date())}")
            appendLine("App: ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE}) ${BuildConfig.BUILD_TYPE} commit=${BuildConfig.GIT_SHA.take(7)}")
            appendLine("Android: ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})")
            appendLine("Phone: ${Build.MANUFACTURER} ${Build.MODEL}")
            appendLine()
            appendLine("Connection: $connection")
            appendLine("Saved device: ${redact(current.settings.lastAddress.orEmpty())}")
            appendLine("Glasses name: ${current.settings.lastName.orEmpty()}")
            appendLine("Battery: ${snapshot.batteryPercent ?: "unknown"}")
            appendLine("Volume: ${snapshot.volume?.display ?: "unknown"}")
            appendLine("Firmware: ${snapshot.firmware ?: "unknown"}")
            appendLine("Model: ${snapshot.model ?: "unknown"}")
            appendLine("Serial: ${snapshot.serial?.let(::redact) ?: "unknown"}")
            appendLine("Resolution: ${snapshot.resolution ?: "unknown"}")
            appendLine("Wi-Fi supported: ${snapshot.wifiSupported ?: "unknown"}")
            appendLine("Coprocessor type: ${snapshot.coprocessorType ?: "unknown"}")
            appendLine("Wi-Fi Direct: enabled=${current.p2p.enabled} connected=${current.p2p.connected}")
            appendLine("Media base: ${current.media.baseUrl?.let(::redactHost) ?: "none"}")
            appendLine("Catalogue size: ${current.media.catalogue.size}")
            appendLine("Library size: ${current.media.library.size}")
            appendLine("Recording: ${current.capture.recording}")
            appendLine()
            appendLine("Transport log (latest last; raw frame hex truncated):")
            container.glasses.diagnostics().takeLast(200).forEach { appendLine(it) }
            appendLine()
            appendLine("This file contains no vendor account, cloud token, or media content.")
        }
        val directory = File(container.appContext.cacheDir, "diagnostics").apply { mkdirs() }
        val stamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())
        val file = File(directory, "better-glasses-$stamp.txt")
        return runCatching { file.writeText(text); file }.getOrNull()
    }

    private fun redact(value: String): String {
        if (value.isBlank()) return "unknown"
        return if (value.length <= 4) "****" else "${value.take(3)}…${value.takeLast(2)}"
    }

    private fun redactHost(url: String): String {
        val host = runCatching { java.net.URI(url).host }.getOrNull() ?: return "present"
        val parts = host.split('.')
        return if (parts.size == 4) "${parts[0]}.${parts[1]}.x.x" else host
    }

    companion object {
        private const val WAIT_FOR_MAC_MS = 30_000L
        private const val GROUP_TIMEOUT_MS = 30_000L
        private const val WIFI_CONFIG_OPEN_WAIT_MS = 8_000L
        private const val PEER_DISCOVERY_TIMEOUT_MS = 25_000L
        private const val PEER_POLLS = 40
        private const val PEER_POLL_INTERVAL_MS = 500L

        fun factory(container: AppContainer): ViewModelProvider.Factory =
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T =
                    MainViewModel(container) as T
            }
    }
}
