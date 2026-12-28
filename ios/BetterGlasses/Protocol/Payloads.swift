import Foundation

enum Payloads {
    private static let glassInfoKeyList: [UInt8] = [
        0x01, 0x02, 0x05, 0x06, 0x09, 0x0A, 0x0D, 0x0E, 0x16, 0x1C, 0xFE,
        0x26, 0x80, 0x81, 0x84, 0x85, 0x86, 0x8B, 0x8D, 0x8E, 0x89, 0x8F,
        0x82, 0x83, 0x96, 0x98, 0x9B, 0x9A, 0x93, 0x9F, 0x9C, 0x8A, 0xA3,
        0xA5, 0xFE,
    ]

    static let glassInfoKeys: Data = {
        var out = Data(capacity: glassInfoKeyList.count * 2)
        for key in glassInfoKeyList { out.append(key); out.append(0x00) }
        return out
    }()

    static let maxPushTextBytes = 16 * FrameCodec.defaultFragmentSize

    static func byte(_ value: Int) -> Data { Data([UInt8(clamping: value)]) }
    static func config(key: UInt8, value: Data) -> Data { Tlv.encode([(key, value)]) }
    static func volume(_ value: Int, type: Int = 0) -> Data { Data([UInt8(clamping: type), UInt8(clamping: value)]) }
    static func deleteFile(_ fileName: String) -> Data { Data(fileName.utf8) }

    static func wifiConfig(mode: UInt8, ssid: String, password: String = "", channel: Int = 0) -> Data {
        Tlv.encode([
            (0x01, Data([mode])),
            (0x02, Data(ssid.utf8.prefix(32))),
            (0x03, Data(password.utf8.prefix(64))),
            (0x04, Data([UInt8(clamping: channel)])),
        ])
    }

    static func pushText(_ text: String, maxBytes: Int = maxPushTextBytes) -> Data? {
        let trimmed = text.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty else { return nil }
        let data = Data(trimmed.utf8)
        return data.count <= maxBytes ? data : nil
    }

    static func parseVolume(_ payload: Data) -> VolumeState? {
        guard !payload.isEmpty else { return nil }
        if payload.count >= 3 {
            return VolumeState(media: payload.uint8(at: 0), call: payload.uint8(at: 1), system: payload.uint8(at: 2))
        }
        let v = payload.uint8(at: 0)
        return VolumeState(media: v, call: v, system: v)
    }

    static func parseDeviceInfo(_ payload: Data, previous: DeviceSnapshot) -> DeviceSnapshot {
        let tlv = Tlv.decode(payload)
        guard !tlv.isEmpty else { return previous }

        func intVal(_ key: UInt8) -> Int? { guard let d = tlv[key], !d.isEmpty else { return nil }; return d.uint8(at: 0) }
        func boolVal(_ key: UInt8) -> Bool? { intVal(key).map { $0 != 0 } }
        func textVal(_ key: UInt8) -> String? {
            guard let d = tlv[key], !d.isEmpty else { return nil }
            let s = d.utf8Trimmed()
            return s.isEmpty ? nil : s
        }

        func firmwareText() -> String? {
            guard let raw = tlv[ConfigKey.firmware], !raw.isEmpty else { return previous.firmware }
            if raw.allSatisfy({ (0x20...0x7E).contains($0) }) { return textVal(ConfigKey.firmware) ?? previous.firmware }
            var parts = raw.map { Int($0) }
            while parts.count > 1 && parts.last == 0 { parts.removeLast() }
            return parts.map(String.init).joined(separator: ".")
        }

        let resolvedVolume: VolumeState? = {
            if let v = tlv[ConfigKey.volume].flatMap(parseVolume) { return v }
            if let level = tlv[ConfigKey.volumeLevel], !level.isEmpty {
                let v = min(100, max(0, level.uint8(at: 0)))
                return VolumeState(media: v, call: v, system: v)
            }
            return previous.volume
        }()

        let authHex = tlv[ConfigKey.authorization].flatMap { d -> String? in
            d.isEmpty ? nil : d.map { String(format: "%02x", $0) }.joined(separator: " ")
        }

        return DeviceSnapshot(
            batteryPercent: intVal(ConfigKey.battery).map { min(100, max(0, $0)) } ?? previous.batteryPercent,
            firmware: firmwareText(),
            model: textVal(ConfigKey.model) ?? previous.model,
            serial: textVal(ConfigKey.serial) ?? previous.serial,
            volume: resolvedVolume,
            brightness: intVal(ConfigKey.brightness) ?? previous.brightness,
            screenOn: boolVal(ConfigKey.screenSwitch) ?? previous.screenOn,
            resolution: intVal(ConfigKey.resolution) ?? previous.resolution,
            videoLimitMinutes: intVal(ConfigKey.videoLimit) ?? previous.videoLimitMinutes,
            audioLimitMinutes: intVal(ConfigKey.audioLimit) ?? previous.audioLimitMinutes,
            wifiSupported: boolVal(ConfigKey.wifiSupported) ?? previous.wifiSupported,
            authorizationState: authHex ?? previous.authorizationState,
            coprocessorType: previous.coprocessorType,
            lastUpdated: Date()
        )
    }
}

enum DeviceText {
    static func coprocessorLabel(_ value: Int?) -> String {
        switch value {
        case nil: return "Unknown"
        case 0: return "None"
        case 1: return "QZ V821"
        case 2: return "TX W81X"
        case 3: return "Realtek"
        case 4: return "BlueX"
        case 5: return "USB UVC"
        case let v?: return "Type \(v)"
        }
    }

    static func resolutionLabel(_ value: Int?) -> String {
        switch value {
        case nil: return "Unknown"
        case 0: return "640 x 480"
        case 1: return "1280 x 720"
        case 2: return "1920 x 1080"
        case let v?: return "Mode \(v)"
        }
    }
}
