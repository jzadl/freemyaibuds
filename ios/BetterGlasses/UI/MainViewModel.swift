import Combine
import Foundation
import Photos
import UIKit

@MainActor
final class MainViewModel: ObservableObject {
    @Published var toastMessage: String?
    @Published var commandBusy = false
    @Published var captureBusy = false
    @Published var isRecording = false

    @Published var liveState: LiveState = .idle
    @Published var mediaStarting = false
    @Published var mediaStage: String?
    @Published var mediaBaseUrl: String?
    @Published var catalogue: [String] = []
    @Published var library: [MediaEntry] = []
    @Published var transfer = TransferState()
    @Published var mediaError: AppError?
    @Published var manualWifiPrompt: (ssid: String, password: String, reason: String)?

    let settingsStore: SettingsStore
    let glasses: GlassesRepository
    let mediaClient = MediaClient()
    let wifiController = WifiSessionController()

    private var cancellables = Set<AnyCancellable>()
    private var activeSsid: String?
    private var transferTask: Task<Void, Never>?
    private var mediaTask: Task<Void, Never>?
    private var liveTask: Task<Void, Never>?

    init() {
        let store = SettingsStore()
        self.settingsStore = store
        self.glasses = GlassesRepository(settings: store)
        self.library = mediaClient.library()

        glasses.objectWillChange.sink { [weak self] _ in self?.objectWillChange.send() }.store(in: &cancellables)
        glasses.transport.objectWillChange.sink { [weak self] _ in self?.objectWillChange.send() }.store(in: &cancellables)
        store.objectWillChange.sink { [weak self] _ in self?.objectWillChange.send() }.store(in: &cancellables)
    }

    var settings: AppSettings { settingsStore.settings }
    var connection: ConnectionState { glasses.connection }
    var snapshot: DeviceSnapshot { glasses.snapshot }
    var scan: ScanState { glasses.transport.scanState }

    func startScan() { glasses.transport.startScan() }
    func stopScan() { glasses.transport.stopScan() }

    func connect(identifier: UUID, name: String?) {
        Task {
            do {
                try await glasses.connect(identifier: identifier, name: name)
                toast("Connected to \(name ?? "the glasses").")
            } catch let err as AppError { toast(err.userMessage) }
            catch { toast(error.localizedDescription) }
        }
    }

    func connectLast() {
        guard let raw = settings.lastIdentifier, let uuid = UUID(uuidString: raw) else {
            toast("No previous glasses saved."); return
        }
        connect(identifier: uuid, name: settings.lastName)
    }

    func disconnect() {
        liveTask?.cancel(); mediaTask?.cancel(); transferTask?.cancel()
        endWifiSession()
        glasses.disconnect()
        toast("Disconnected.")
    }

    func refreshInfo() { runCommand { try await self.glasses.refresh() } }
    func setVolume(_ value: Int) { runCommand("Volume applied.") { try await self.glasses.setVolume(value) } }
    func setResolution(_ mode: Int) { runCommand("Resolution applied.") { try await self.glasses.setResolution(mode) } }
    func setVideoLimit(_ minutes: Int) { runCommand("Video limit applied.") { try await self.glasses.setVideoLimit(minutes) } }
    func setAudioLimit(_ minutes: Int) { runCommand("Audio limit applied.") { try await self.glasses.setAudioLimit(minutes) } }

    func takePhoto() {
        guard !captureBusy else { return }
        captureBusy = true
        Task {
            defer { captureBusy = false }
            do { try await glasses.takePhoto(); toast("Photo captured.") }
            catch let err as AppError { toast(err.userMessage) }
            catch { toast(error.localizedDescription) }
        }
    }

    func toggleVideoRecording() {
        guard !captureBusy else { return }
        captureBusy = true
        let wasRecording = isRecording
        Task {
            defer { captureBusy = false }
            do {
                if wasRecording { try await glasses.stopVideoRecording(); isRecording = false; toast("Video recording stopped.") }
                else { try await glasses.startVideoRecording(); isRecording = true; toast("Video recording started.") }
            } catch let err as AppError { toast(err.userMessage) }
            catch { toast(error.localizedDescription) }
        }
    }

    func startMediaSession() {
        guard case .ready = connection else { toast("Connect to the glasses before opening the media server."); return }
        mediaTask?.cancel()
        mediaTask = Task {
            mediaStarting = true; mediaError = nil; manualWifiPrompt = nil
            mediaStage = "Configuring glasses Wi-Fi"
            do {
                try await prepareWifiAndWait(mode: .file) { [weak self] in self?.mediaStage = $0 }
                mediaStage = "Waiting for the media server"
                let base = try await waitFor(timeout: 30) { self.glasses.wifiBaseUrl }
                let items = try await mediaClient.fetchCatalogue(baseUrl: base)
                mediaBaseUrl = base; catalogue = items; library = mediaClient.library()
                mediaStarting = false; mediaStage = nil
                toast("Media catalogue loaded: \(items.count) file(s).")
            } catch {
                let err = (error as? AppError) ?? .unknown(error.localizedDescription)
                mediaError = err; mediaStarting = false; mediaStage = nil
                toast(err.userMessage)
            }
        }
    }

    func endMediaSession() {
        mediaTask?.cancel()
        endWifiSession()
        mediaStarting = false; mediaStage = nil; mediaBaseUrl = nil; catalogue = []; transfer = TransferState()
        toast("Wi-Fi media session ended.")
    }

    func refreshCatalogue() {
        guard let base = mediaBaseUrl else { return }
        Task {
            do {
                catalogue = try await mediaClient.fetchCatalogue(baseUrl: base)
                mediaError = nil
                toast("Catalogue refreshed: \(catalogue.count) file(s).")
            } catch let err as AppError { mediaError = err; toast(err.userMessage) }
            catch { toast(error.localizedDescription) }
        }
    }

    func download(name: String) {
        guard !transfer.running, let base = mediaBaseUrl else { return }
        transferTask = Task { await runTransfer(base: base, files: [name]) }
    }

    func downloadAll() {
        guard !transfer.running, let base = mediaBaseUrl, !catalogue.isEmpty else { return }
        transferTask = Task { await runTransfer(base: base, files: catalogue) }
    }

    func cancelTransfer() {
        transferTask?.cancel(); transferTask = nil
        transfer.running = false; transfer.message = "Transfer cancelled."
    }

    func refreshLibrary() { library = mediaClient.library() }

    func deleteMedia(_ entry: MediaEntry) {
        guard let path = entry.localPath else { return }
        if mediaClient.delete(localPath: path) { refreshLibrary(); toast("Deleted \(entry.name).") }
        else { toast("Could not delete that file.") }
    }

    func startLive(quality: StreamQuality) {
        guard case .ready = connection else { toast("Connect to the glasses before starting live view."); return }
        settingsStore.update { $0.quality = quality }
        liveTask?.cancel()
        liveTask = Task {
            liveState = .preparing("Configuring glasses Wi-Fi")
            do {
                try await prepareWifiAndWait(mode: .rtsp(quality)) { [weak self] in self?.liveState = .preparing($0) }
                liveState = .preparing("Waiting for RTSP stream URL")
                let url = try await waitFor(timeout: 30) { self.glasses.rtspUrl }
                liveState = .playing(url)
            } catch {
                let err = (error as? AppError) ?? .unknown(error.localizedDescription)
                liveState = .failed(err); toast(err.userMessage)
            }
        }
    }

    func stopLive() { liveTask?.cancel(); liveTask = nil; liveState = .idle; endWifiSession() }

    func saveSnapshotToPhotos(image: UIImage) {
        PHPhotoLibrary.requestAuthorization(for: .addOnly) { status in
            guard status == .authorized || status == .limited else {
                Task { @MainActor in self.toast("Photos permission denied.") }; return
            }
            PHPhotoLibrary.shared().performChanges({
                PHAssetChangeRequest.creationRequestForAsset(from: image)
            }) { success, error in
                Task { @MainActor in
                    self.toast(success ? "Snapshot saved to Photos." : (error?.localizedDescription ?? "Could not save snapshot."))
                }
            }
        }
    }

    func buildDiagnosticsReport() -> URL? {
        let f = DateFormatter(); f.dateFormat = "yyyy-MM-dd HH:mm:ss"
        let sha = (Bundle.main.object(forInfoDictionaryKey: "GIT_SHA") as? String) ?? "dev"
        let version = (Bundle.main.object(forInfoDictionaryKey: "CFBundleShortVersionString") as? String) ?? "1.0.0"

        var lines: [String] = [
            "Better Glasses iOS diagnostics",
            "Generated: \(f.string(from: Date()))",
            "App: \(version) commit=\(sha.prefix(7))",
            "iOS: \(UIDevice.current.systemVersion) (\(UIDevice.current.model))",
            "", "Connection: \(connection.label)",
            "Saved name: \(settings.lastName ?? "none")",
            "Battery: \(snapshot.batteryPercent.map(String.init) ?? "unknown")",
            "Volume: \(snapshot.volume?.display ?? "unknown")",
            "Firmware: \(snapshot.firmware ?? "unknown")",
            "Model: \(snapshot.model ?? "unknown")",
            "Coprocessor: \(DeviceText.coprocessorLabel(snapshot.coprocessorType))",
            "Wi-Fi mode: \(settings.wifiMode.label)",
            "Catalogue size: \(catalogue.count)",
            "Library size: \(library.count)",
            "", "Transport log:"
        ]
        lines.append(contentsOf: glasses.transport.diagnostics())
        lines.append(""); lines.append("This file contains no vendor account, cloud token, or media content.")

        let stamp = DateFormatter(); stamp.dateFormat = "yyyyMMdd-HHmmss"
        let url = FileManager.default.temporaryDirectory.appendingPathComponent("better-glasses-ios-\(stamp.string(from: Date())).txt")
        do { try lines.joined(separator: "\n").write(to: url, atomically: true, encoding: .utf8); return url }
        catch { return nil }
    }

    private enum WifiStartKind { case file, rtsp(StreamQuality) }

    private func prepareWifiAndWait(mode: WifiStartKind, stage: (String) -> Void) async throws {
        glasses.clearWifiSessionState()
        let selectedMode = settings.wifiMode
        let ssid: String
        let password: String

        switch selectedMode {
        case .station:
            guard !settings.stationSsid.trimmingCharacters(in: .whitespaces).isEmpty else {
                throw AppError.wifi("Set a Wi-Fi SSID under Settings -> Wi-Fi Mode first.")
            }
            ssid = settings.stationSsid; password = settings.stationPassword
        case .localHotspot:
            ssid = String(format: "AiGlassAP_%04d", Int.random(in: 0..<10_000))
            password = settings.hotspotPassword
        case .p2p:
            ssid = String(format: "AiGlassDb_%04d", Int.random(in: 0..<10_000))
            password = ""
        }

        activeSsid = ssid
        glasses.logDiagnostic("wifi session mode=\(selectedMode.rawValue) ssid=\(ssid)")
        stage("Sending Wi-Fi config (0xE6)")
        try await glasses.setWifiConfig(mode: selectedMode, ssid: ssid, password: password)

        switch mode {
        case .file:
            stage("Starting glasses file server (0xE7)")
            try await glasses.beginFileServer()
        case .rtsp(let quality):
            stage("Starting glasses camera (0xE8)")
            try await glasses.beginLiveStream(quality: quality)
        }

        if selectedMode != .station {
            stage("Joining glasses Wi-Fi (\(ssid))")
            let join = await wifiController.attemptJoin(ssid: ssid, password: password)
            if case .requiresManualJoin(let joinSsid, let joinPass, let reason) = join {
                glasses.logDiagnostic("NEHotspotConfigurationManager fallback: \(reason)")
                manualWifiPrompt = (joinSsid, joinPass, "Join \"\(joinSsid)\" in Settings -> Wi-Fi, then return here.")
                if case .rtsp = mode {
                    liveState = .preparing("Waiting for you to join Wi-Fi \"\(joinSsid)\" in iOS Settings")
                } else {
                    stage("Join \"\(joinSsid)\" in Settings -> Wi-Fi")
                }
            }
        }
    }

    private func waitFor<T>(timeout: Double, value: @escaping () -> T?) async throws -> T {
        let deadline = Date().addingTimeInterval(timeout)
        while Date() < deadline {
            try Task.checkCancellation()
            if let current = value() { return current }
            try await Task.sleep(nanoseconds: 250_000_000)
        }
        throw AppError.timeout
    }

    private func runTransfer(base: String, files: [String]) async {
        transfer = TransferState(running: true, fileIndex: 0, fileCount: files.count, fileName: files.first ?? "")
        defer {
            library = mediaClient.library()
            if transfer.running { transfer.running = false; transfer.message = "Transfer cancelled." }
        }
        for (index, name) in files.enumerated() {
            transfer.fileIndex = index + 1; transfer.fileName = name
            transfer.bytes = 0; transfer.totalBytes = 0; transfer.error = nil
            do {
                _ = try await mediaClient.download(baseUrl: base, fileName: name) { [weak self] b, t in
                    self?.transfer.bytes = b; self?.transfer.totalBytes = max(0, t)
                }
                if settings.deleteAfterSync { try? await glasses.deleteGlassesFile(name) }
            } catch {
                let err = (error as? AppError) ?? .unknown(error.localizedDescription)
                transfer.running = false; transfer.error = err; transfer.message = err.userMessage
                toast(err.userMessage); return
            }
        }
        transfer.running = false; transfer.message = "Downloaded \(files.count) file(s)."
        toast("Downloaded \(files.count) file(s).")
    }

    private func endWifiSession() {
        if let ssid = activeSsid { wifiController.removeConfiguration(ssid: ssid); activeSsid = nil }
        manualWifiPrompt = nil; glasses.clearWifiSessionState()
    }

    private func runCommand(_ successMessage: String? = nil, _ block: @escaping @MainActor () async throws -> Void) {
        Task {
            commandBusy = true; defer { commandBusy = false }
            do { try await block(); if let successMessage { toast(successMessage) } }
            catch let err as AppError { toast(err.userMessage) }
            catch { toast(error.localizedDescription) }
        }
    }

    func toast(_ message: String) { toastMessage = message }
}
