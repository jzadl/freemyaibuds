import CoreBluetooth
import Foundation

@MainActor
final class AbMateTransport: NSObject, ObservableObject {
    @Published private(set) var scanState = ScanState()
    @Published private(set) var isConnected = false

    let notifications: AsyncStream<FrameMessage>
    private let notificationContinuation: AsyncStream<FrameMessage>.Continuation

    private var central: CBCentralManager!
    private var peripherals: [UUID: CBPeripheral] = [:]
    private var activePeripheral: CBPeripheral?
    private var writeChar: CBCharacteristic?
    private var notifyChar: CBCharacteristic?
    private var writeType: CBCharacteristicWriteType = .withResponse

    private var sequence = 0
    private var fragmentPayloadSize = FrameCodec.defaultFragmentSize
    private let assembler = FrameAssembler()
    private var writeChainTask: Task<Void, Never>?

    private var connectWaiter: CheckedContinuation<Void, Error>?
    private var discoveryWaiter: CheckedContinuation<Void, Error>?
    private var notifyWaiter: CheckedContinuation<Void, Error>?
    private var writeWaiter: CheckedContinuation<Void, Error>?
    private var pendingReplies: [UInt8: CheckedContinuation<FrameMessage, Error>] = [:]

    private var logLines: [String] = []
    private let maxLogLines = 300
    private var scanStopTask: Task<Void, Never>?

    override init() {
        var cont: AsyncStream<FrameMessage>.Continuation!
        self.notifications = AsyncStream { cont = $0 }
        self.notificationContinuation = cont
        super.init()
        self.central = CBCentralManager(delegate: self, queue: .main, options: [
            CBCentralManagerOptionRestoreIdentifierKey: "io.github.jzadl.betterglasses.ble",
        ])
    }

    func setMaxPacketSize(_ totalPacketSize: Int) {
        let payload = min(240, max(10, totalPacketSize - FrameCodec.headerSize))
        fragmentPayloadSize = payload
        log("setMaxPacketSize total=\(totalPacketSize) fragmentPayload=\(payload)")
    }

    func userLog(_ message: String) { log(message) }
    func diagnostics() -> [String] { logLines }

    private func log(_ message: String) {
        let f = DateFormatter(); f.dateFormat = "HH:mm:ss"
        logLines.append("[\(f.string(from: Date()))] \(message)")
        if logLines.count > maxLogLines { logLines.removeFirst(logLines.count - maxLogLines) }
    }

    func startScan() {
        guard central.state == .poweredOn else {
            scanState.error = (central.state == .unauthorized) ? .permissionDenied : .bluetoothUnavailable
            scanState.scanning = false
            return
        }
        scanState.results = []
        scanState.error = nil
        scanState.scanning = true
        central.scanForPeripherals(withServices: nil, options: [CBCentralManagerScanOptionAllowDuplicatesKey: true])
        scanStopTask?.cancel()
        scanStopTask = Task { [weak self] in
            try? await Task.sleep(nanoseconds: 30_000_000_000)
            self?.stopScan()
        }
    }

    func stopScan() {
        scanStopTask?.cancel()
        scanStopTask = nil
        if scanState.scanning {
            central.stopScan()
            scanState.scanning = false
        }
    }

    func connect(identifier: UUID) async throws {
        guard central.state == .poweredOn else {
            throw central.state == .unauthorized ? AppError.permissionDenied : AppError.bluetoothUnavailable
        }
        close()
        stopScan()

        let target: CBPeripheral
        if let cached = peripherals[identifier] {
            target = cached
        } else if let retrieved = central.retrievePeripherals(withIdentifiers: [identifier]).first {
            target = retrieved
            peripherals[identifier] = retrieved
        } else {
            throw AppError.deviceNotFound
        }

        activePeripheral = target
        target.delegate = self
        log("connect \(identifier.uuidString)")

        try await withTimeout(seconds: 15) {
            try await withCheckedThrowingContinuation { (cont: CheckedContinuation<Void, Error>) in
                self.connectWaiter = cont
                self.central.connect(target, options: nil)
            }
        } onTimeout: {
            if let cont = self.connectWaiter {
                self.connectWaiter = nil
                cont.resume(throwing: AppError.timeout)
            }
            self.close()
        }

        var discovered = false
        for attempt in 1...2 {
            do {
                try await withTimeout(seconds: 10) {
                    try await withCheckedThrowingContinuation { (cont: CheckedContinuation<Void, Error>) in
                        self.discoveryWaiter = cont
                        target.discoverServices([TransportSpec.serviceUUID])
                    }
                } onTimeout: {
                    if let cont = self.discoveryWaiter {
                        self.discoveryWaiter = nil
                        cont.resume(throwing: AppError.timeout)
                    }
                }
                if writeChar != nil && notifyChar != nil { discovered = true; break }
            } catch {
                log("discover attempt=\(attempt) err=\(error.localizedDescription)")
            }
            try? await Task.sleep(nanoseconds: 800_000_000)
        }

        guard discovered, let notify = notifyChar else {
            close()
            throw AppError.proto("The glasses did not expose the fdb3 control service.")
        }

        try await withTimeout(seconds: 5) {
            try await withCheckedThrowingContinuation { (cont: CheckedContinuation<Void, Error>) in
                self.notifyWaiter = cont
                target.setNotifyValue(true, for: notify)
            }
        } onTimeout: {
            if let cont = self.notifyWaiter {
                self.notifyWaiter = nil
                cont.resume(throwing: AppError.timeout)
            }
            self.close()
        }

        log("notifications enabled maxWriteLen=\(target.maximumWriteValueLength(for: writeType))")
        assembler.reset()
        sequence = 0
        fragmentPayloadSize = FrameCodec.defaultFragmentSize
        isConnected = true
        log("connected")
    }

    func send(
        command: UInt8,
        payload: Data,
        timeoutSeconds: Double = 6.0,
        expectResponse: Bool = true
    ) async throws -> FrameMessage {
        if CommandId.blocked.contains(command) {
            throw AppError.proto("Command 0x\(String(format: "%02X", command)) is blocked by safety policy.")
        }
        guard let peripheral = activePeripheral, let char = writeChar, isConnected else {
            throw AppError.proto("The glasses are not connected.")
        }

        let encoded = try FrameCodec.encode(
            command: command,
            payload: payload,
            startSequence: sequence,
            fragmentSize: fragmentPayloadSize
        )
        sequence = encoded.nextSequence
        log("send cmd=0x\(String(format: "%02X", command)) payload=\(payload.count)B frames=\(encoded.frames.count)")

        let replyTask: Task<FrameMessage, Error>? = expectResponse ? Task {
            try await withTimeout(seconds: timeoutSeconds) {
                try await withCheckedThrowingContinuation { (cont: CheckedContinuation<FrameMessage, Error>) in
                    if let prev = self.pendingReplies.removeValue(forKey: command) {
                        prev.resume(throwing: AppError.proto("Superseded request"))
                    }
                    self.pendingReplies[command] = cont
                }
            } onTimeout: {
                if let cont = self.pendingReplies.removeValue(forKey: command) {
                    cont.resume(throwing: AppError.timeout)
                }
                self.log("timeout cmd=0x\(String(format: "%02X", command))")
            }
        } : nil

        do {
            try await enqueueWrite {
                for frame in encoded.frames {
                    try await self.writeFrame(frame, peripheral: peripheral, characteristic: char)
                    try await Task.sleep(nanoseconds: 8_000_000)
                }
            }
        } catch {
            if let cont = pendingReplies.removeValue(forKey: command) { cont.resume(throwing: error) }
            replyTask?.cancel()
            throw error
        }

        if let replyTask { return try await replyTask.value }
        return FrameMessage(sequence: 0, command: command, type: CommandId.typeRequest, payload: Data())
    }

    func close() {
        isConnected = false
        assembler.reset()
        failAllWaiters(with: AppError.proto("Bluetooth connection closed."))
        if let peripheral = activePeripheral { central.cancelPeripheralConnection(peripheral) }
        activePeripheral = nil
        writeChar = nil
        notifyChar = nil
    }

    private func enqueueWrite(_ op: @escaping @MainActor () async throws -> Void) async throws {
        let previous = writeChainTask
        let current = Task<Result<Void, Error>, Never> {
            _ = await previous?.value
            do { try await op(); return .success(()) }
            catch { return .failure(error) }
        }
        writeChainTask = Task { _ = await current.value }
        try await current.value.get()
    }

    private func writeFrame(_ frame: Data, peripheral: CBPeripheral, characteristic: CBCharacteristic) async throws {
        if writeType == .withoutResponse {
            peripheral.writeValue(frame, for: characteristic, type: .withoutResponse)
            return
        }
        try await withTimeout(seconds: 2.0) {
            try await withCheckedThrowingContinuation { (cont: CheckedContinuation<Void, Error>) in
                self.writeWaiter = cont
                peripheral.writeValue(frame, for: characteristic, type: .withResponse)
            }
        } onTimeout: {
            if let cont = self.writeWaiter {
                self.writeWaiter = nil
                cont.resume(throwing: AppError.timeout)
            }
        }
    }

    private func failAllWaiters(with error: Error) {
        if let c = connectWaiter { connectWaiter = nil; c.resume(throwing: error) }
        if let c = discoveryWaiter { discoveryWaiter = nil; c.resume(throwing: error) }
        if let c = notifyWaiter { notifyWaiter = nil; c.resume(throwing: error) }
        if let c = writeWaiter { writeWaiter = nil; c.resume(throwing: error) }
        let pending = pendingReplies
        pendingReplies.removeAll()
        for (_, cont) in pending { cont.resume(throwing: error) }
    }

    private func withTimeout<T>(
        seconds: Double,
        operation: @escaping @MainActor () async throws -> T,
        onTimeout: @escaping @MainActor () -> Void
    ) async throws -> T {
        try await withThrowingTaskGroup(of: T.self) { group in
            group.addTask { @MainActor in try await operation() }
            group.addTask {
                try await Task.sleep(nanoseconds: UInt64(seconds * 1_000_000_000))
                await onTimeout()
                throw AppError.timeout
            }
            guard let first = try await group.next() else { throw AppError.timeout }
            group.cancelAll()
            return first
        }
    }
}

extension AbMateTransport: CBCentralManagerDelegate {
    nonisolated func centralManagerDidUpdateState(_ central: CBCentralManager) {
        Task { @MainActor in
            if central.state != .poweredOn {
                if self.isConnected { self.close() }
                self.stopScan()
            }
        }
    }

    nonisolated func centralManager(_ central: CBCentralManager, willRestoreState dict: [String: Any]) {}

    nonisolated func centralManager(_ central: CBCentralManager, didDiscover peripheral: CBPeripheral, advertisementData: [String: Any], rssi RSSI: NSNumber) {
        let localName = (advertisementData[CBAdvertisementDataLocalNameKey] as? String)?.trimmingCharacters(in: .whitespacesAndNewlines)
        let name = (localName?.isEmpty == false ? localName : nil) ?? peripheral.name
        let uuids = (advertisementData[CBAdvertisementDataServiceUUIDsKey] as? [CBUUID]) ?? []
        let likely = uuids.contains(TransportSpec.serviceUUID) || TransportSpec.isLikelyGlassesName(name)
        let rssiValue = RSSI.intValue == 127 ? -99 : RSSI.intValue

        Task { @MainActor in
            self.peripherals[peripheral.identifier] = peripheral
            let entry = DiscoveredDevice(identifier: peripheral.identifier, name: name, rssi: rssiValue, likelyGlasses: likely)
            var updated = self.scanState.results.filter { $0.identifier != peripheral.identifier }
            updated.append(entry)
            updated.sort { $0.likelyGlasses != $1.likelyGlasses ? $0.likelyGlasses : $0.rssi > $1.rssi }
            self.scanState.results = Array(updated.prefix(80))
        }
    }

    nonisolated func centralManager(_ central: CBCentralManager, didConnect peripheral: CBPeripheral) {
        Task { @MainActor in
            self.log("didConnect")
            if let cont = self.connectWaiter { self.connectWaiter = nil; cont.resume() }
        }
    }

    nonisolated func centralManager(_ central: CBCentralManager, didFailToConnect peripheral: CBPeripheral, error: Error?) {
        Task { @MainActor in
            let msg = error?.localizedDescription ?? "failed to connect"
            self.log("didFailToConnect \(msg)")
            if let cont = self.connectWaiter { self.connectWaiter = nil; cont.resume(throwing: AppError.gatt(msg)) }
        }
    }

    nonisolated func centralManager(_ central: CBCentralManager, didDisconnectPeripheral peripheral: CBPeripheral, error: Error?) {
        Task { @MainActor in
            self.log("didDisconnect err=\(error?.localizedDescription ?? "none")")
            self.isConnected = false
            self.writeChar = nil
            self.notifyChar = nil
            self.failAllWaiters(with: AppError.gatt(error?.localizedDescription ?? "disconnected"))
        }
    }
}

extension AbMateTransport: CBPeripheralDelegate {
    nonisolated func peripheral(_ peripheral: CBPeripheral, didDiscoverServices error: Error?) {
        Task { @MainActor in
            if let error {
                if let cont = self.discoveryWaiter { self.discoveryWaiter = nil; cont.resume(throwing: AppError.gatt(error.localizedDescription)) }
                return
            }
            guard let service = peripheral.services?.first(where: { $0.uuid == TransportSpec.serviceUUID }) else {
                if let cont = self.discoveryWaiter { self.discoveryWaiter = nil; cont.resume(throwing: AppError.proto("fdb3 service missing")) }
                return
            }
            peripheral.discoverCharacteristics([TransportSpec.writeUUID, TransportSpec.notifyUUID], for: service)
        }
    }

    nonisolated func peripheral(_ peripheral: CBPeripheral, didDiscoverCharacteristicsFor service: CBService, error: Error?) {
        Task { @MainActor in
            if let error {
                if let cont = self.discoveryWaiter { self.discoveryWaiter = nil; cont.resume(throwing: AppError.gatt(error.localizedDescription)) }
                return
            }
            let chars = service.characteristics ?? []
            self.writeChar = chars.first { $0.uuid == TransportSpec.writeUUID }
            self.notifyChar = chars.first { $0.uuid == TransportSpec.notifyUUID }
            if let write = self.writeChar {
                self.writeType = write.properties.contains(.write) ? .withResponse : .withoutResponse
            }
            if let cont = self.discoveryWaiter {
                self.discoveryWaiter = nil
                if self.writeChar != nil && self.notifyChar != nil { cont.resume() }
                else { cont.resume(throwing: AppError.proto("ff17/ff18 characteristics missing")) }
            }
        }
    }

    nonisolated func peripheral(_ peripheral: CBPeripheral, didUpdateNotificationStateFor characteristic: CBCharacteristic, error: Error?) {
        Task { @MainActor in
            guard characteristic.uuid == TransportSpec.notifyUUID else { return }
            if let cont = self.notifyWaiter {
                self.notifyWaiter = nil
                if let error { cont.resume(throwing: AppError.gatt(error.localizedDescription)) }
                else if !characteristic.isNotifying { cont.resume(throwing: AppError.proto("Could not enable ff18 notifications")) }
                else { cont.resume() }
            }
        }
    }

    nonisolated func peripheral(_ peripheral: CBPeripheral, didWriteValueFor characteristic: CBCharacteristic, error: Error?) {
        Task { @MainActor in
            guard characteristic.uuid == TransportSpec.writeUUID else { return }
            if let cont = self.writeWaiter {
                self.writeWaiter = nil
                if let error { cont.resume(throwing: AppError.gatt(error.localizedDescription)) }
                else { cont.resume() }
            }
        }
    }

    nonisolated func peripheral(_ peripheral: CBPeripheral, didUpdateValueFor characteristic: CBCharacteristic, error: Error?) {
        guard characteristic.uuid == TransportSpec.notifyUUID, let data = characteristic.value else { return }
        Task { @MainActor in
            self.log("notify \(data.count)B: \(data.prefix(48).toHex())")
            for message in self.assembler.offer(data) {
                self.log("assembled cmd=0x\(String(format: "%02X", message.command)) type=\(message.type) payload=\(message.payload.count)B")
                if message.type == CommandId.typeResponse || message.type == CommandId.typeNotification,
                   let cont = self.pendingReplies.removeValue(forKey: message.command) {
                    cont.resume(returning: message)
                }
                self.notificationContinuation.yield(message)
            }
        }
    }
}
