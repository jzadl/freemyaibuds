import Foundation

@MainActor
final class GlassesRepository: ObservableObject {
    @Published private(set) var connection: ConnectionState = .disconnected
    @Published private(set) var snapshot = DeviceSnapshot()
    @Published private(set) var rtspUrl: String?
    @Published private(set) var wifiBaseUrl: String?
    @Published private(set) var wifiConfigState: Int?
    @Published private(set) var wifiDirectMac: String?
    @Published var lastEvent: String?

    let transport = AbMateTransport()
    private let settings: SettingsStore
    private var currentIdentifier: UUID?
    private var notificationTask: Task<Void, Never>?

    init(settings: SettingsStore) {
        self.settings = settings
        observeNotifications()
    }

    private func observeNotifications() {
        notificationTask = Task { [weak self] in
            guard let self else { return }
            for await message in transport.notifications {
                switch message.command {
                case CommandId.volume:
                    if let vol = Payloads.parseVolume(message.payload) {
                        self.snapshot.volume = vol
                        self.snapshot.lastUpdated = Date()
                    }
                case CommandId.wifiFileAddress:
                    if let url = EndpointNormalizer.httpBase(message.payload.utf8Trimmed()) { self.wifiBaseUrl = url }
                case CommandId.stream:
                    let raw = message.payload.utf8Trimmed()
                    if !raw.isEmpty, let url = EndpointNormalizer.rtspUrl(raw) { self.rtspUrl = url }
                case CommandId.rtspUrl:
                    let raw = message.payload.utf8Trimmed()
                    let parsed = EndpointNormalizer.rtspUrl(raw)
                    self.logDiagnostic("rtsp address notification raw=\(raw.prefix(64)) parsed=\(parsed ?? "nil")")
                    if let parsed { self.rtspUrl = parsed }
                case CommandId.wifiInfo:
                    if let first = message.payload.first { self.wifiConfigState = Int(first) }
                case CommandId.wifiDirectAddress:
                    if let mac = self.parseMac(message.payload) { self.wifiDirectMac = mac }
                case CommandId.bindSkNotify:
                    self.lastEvent = "Glasses service authorization status: \(message.payload.first.map(Int.init) ?? 0)"
                default: break
                }
            }
        }
    }

    func connect(identifier: UUID, name: String?) async throws {
        if case .ready(_, let active) = connection, active == identifier { return }
        connection = .connecting
        snapshot = DeviceSnapshot()
        clearWifiSessionState()

        do { try await transport.connect(identifier: identifier) }
        catch let appErr as AppError { connection = .failed(appErr); throw appErr }
        catch { let e = AppError.unknown(error.localizedDescription); connection = .failed(e); throw e }

        currentIdentifier = identifier
        connection = .discovering
        settings.rememberDevice(identifier: identifier, name: name)

        await probeMaxPacketSize()
        await probeCoprocessor()

        do { try await requestInfo() }
        catch let appErr as AppError { lastEvent = "Connected, but device details did not arrive: \(appErr.userMessage)" }
        catch { lastEvent = "Connected, but device details did not arrive." }

        connection = .ready(name: name, identifier: identifier)
    }

    func disconnect() {
        transport.close()
        currentIdentifier = nil
        connection = .disconnected
        clearWifiSessionState()
    }

    func refresh() async throws {
        guard case .ready = connection else { throw AppError.proto("Connect to the glasses first.") }
        try await requestInfo()
    }

    func setVolume(_ value: Int) async throws {
        _ = try await transport.send(command: CommandId.setConfig, payload: Payloads.config(key: ConfigKey.volumeLevel, value: Payloads.volume(value)))
        let cur = snapshot.volume ?? VolumeState(media: value, call: value, system: value)
        snapshot.volume = VolumeState(media: min(100, max(0, value)), call: cur.call, system: cur.system)
    }

    func setResolution(_ mode: Int) async throws {
        _ = try await transport.send(command: CommandId.setConfig, payload: Payloads.config(key: ConfigKey.resolution, value: Payloads.byte(mode)))
        snapshot.resolution = mode
    }

    func setVideoLimit(_ minutes: Int) async throws {
        _ = try await transport.send(command: CommandId.setConfig, payload: Payloads.config(key: ConfigKey.videoLimit, value: Payloads.byte(minutes)))
        snapshot.videoLimitMinutes = minutes
    }

    func setAudioLimit(_ minutes: Int) async throws {
        _ = try await transport.send(command: CommandId.setConfig, payload: Payloads.config(key: ConfigKey.audioLimit, value: Payloads.byte(minutes)))
        snapshot.audioLimitMinutes = minutes
    }

    func takePhoto() async throws { try await simpleCommand(command: CommandId.takePhoto, payload: Data([0]), timeoutSeconds: 10) }
    func startVideoRecording() async throws { try await simpleCommand(command: CommandId.startVideo, payload: Data(), timeoutSeconds: 8) }
    func stopVideoRecording() async throws { try await simpleCommand(command: CommandId.glassControl, payload: Tlv.encode([(0x03, Data())]), timeoutSeconds: 8) }
    func deleteGlassesFile(_ fileName: String) async throws { _ = try await transport.send(command: CommandId.deleteFile, payload: Payloads.deleteFile(fileName)) }

    func setWifiConfig(mode: WifiConfigMode, ssid: String, password: String) async throws {
        _ = try await transport.send(command: CommandId.setWifiConfig, payload: Payloads.wifiConfig(mode: mode.wireByte, ssid: ssid, password: password))
    }

    func beginFileServer() async throws {
        wifiBaseUrl = nil
        let first = try await sendFileServerStart()
        if first == nil || first == 0 { return }
        logDiagnostic("file server start status=\(first!); retrying after 3s")
        try await Task.sleep(nanoseconds: 3_000_000_000)
        if let second = try await sendFileServerStart(), second != 0 {
            throw AppError.proto("The glasses rejected the file server request (code \(second & 0xFF)).")
        }
    }

    func beginLiveStream(quality: StreamQuality) async throws {
        rtspUrl = nil
        let tier = try await sendStreamStart(payload: quality.wire)
        if tier == nil || tier == 0 { return }
        logDiagnostic("rtsp tier rejected status=\(tier!); retrying empty payload")
        if let empty = try await sendStreamStart(payload: Data()), empty != 0 {
            throw AppError.proto("The glasses could not start the live stream (code \(empty & 0xFF)).")
        }
    }

    func clearWifiSessionState() { rtspUrl = nil; wifiBaseUrl = nil; wifiDirectMac = nil; wifiConfigState = nil }
    func logDiagnostic(_ message: String) { transport.userLog(message) }

    private func probeMaxPacketSize() async {
        if let msg = try? await transport.send(command: CommandId.deviceInfo, payload: Data([0xFF, 0x00, 0xA0, 0x00]), timeoutSeconds: 10),
           let reported = Tlv.decode(msg.payload)[0xFF]?.first, reported > 0 {
            transport.setMaxPacketSize(Int(reported))
        }
    }

    private func probeCoprocessor() async {
        if let msg = try? await transport.send(command: CommandId.coprocessorInfo, payload: Data(), timeoutSeconds: 10),
           let code = msg.payload.first {
            snapshot.coprocessorType = Int(code)
        }
    }

    private func requestInfo() async throws {
        do { try await requestInfoOnce() }
        catch {
            try await Task.sleep(nanoseconds: 800_000_000)
            try await requestInfoOnce()
        }
    }

    private func requestInfoOnce() async throws {
        let msg = try await transport.send(command: CommandId.deviceInfo, payload: Payloads.glassInfoKeys, timeoutSeconds: 10)
        snapshot = Payloads.parseDeviceInfo(msg.payload, previous: snapshot)
    }

    private func simpleCommand(command: UInt8, payload: Data, timeoutSeconds: Double) async throws {
        let msg = try await transport.send(command: command, payload: payload, timeoutSeconds: timeoutSeconds)
        if let code = msg.payload.first, code != 0 { throw AppError.proto("The glasses rejected the command (code \(code)).") }
    }

    private func sendFileServerStart() async throws -> Int? {
        do {
            let msg = try await transport.send(command: CommandId.wifiFileAddress, payload: Data(), timeoutSeconds: 8)
            let text = msg.payload.utf8Trimmed()
            if text.contains(".") || text.contains(":"), let url = EndpointNormalizer.httpBase(text) { wifiBaseUrl = url; return nil }
            return statusCode(msg.payload)
        } catch AppError.timeout { return nil }
    }

    private func sendStreamStart(payload: Data) async throws -> Int? {
        do {
            let msg = try await transport.send(command: CommandId.stream, payload: payload, timeoutSeconds: 6)
            let text = msg.payload.utf8Trimmed()
            if text.contains(".") || text.contains(":"), let url = EndpointNormalizer.rtspUrl(text) { rtspUrl = url; return nil }
            return statusCode(msg.payload)
        } catch AppError.timeout { return nil }
    }

    private func statusCode(_ payload: Data) -> Int? {
        guard !payload.isEmpty else { return nil }
        if payload.allSatisfy({ (0x20...0x7E).contains($0) }) && payload.count > 1 { return nil }
        if payload.count >= 4 { return Int(payload.uint32LE(at: 0, fallback: -1)) }
        if payload.count >= 2 { return payload.uint16LE(at: 0, fallback: -1) }
        return Int(payload[0])
    }

    private func parseMac(_ payload: Data) -> String? {
        if payload.count >= 6 {
            let raw = payload.prefix(6)
            if raw.contains(where: { $0 > 0x7E }) || !payload.utf8Trimmed().contains(":") {
                return raw.map { String(format: "%02X", $0) }.joined(separator: ":")
            }
        }
        let text = payload.utf8Trimmed()
        let regex = try? NSRegularExpression(pattern: "([0-9A-Fa-f]{2}:){5}[0-9A-Fa-f]{2}")
        if let match = regex?.firstMatch(in: text, range: NSRange(text.startIndex..., in: text)),
           let r = Range(match.range, in: text) { return String(text[r]).uppercased() }
        return nil
    }
}
