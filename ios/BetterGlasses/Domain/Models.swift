import Foundation

struct DiscoveredDevice: Identifiable, Equatable {
    var id: UUID { identifier }
    let identifier: UUID
    let name: String?
    let rssi: Int
    let likelyGlasses: Bool
}

struct ScanState: Equatable {
    var scanning: Bool = false
    var results: [DiscoveredDevice] = []
    var error: AppError? = nil
}

struct VolumeState: Equatable {
    let media: Int; let call: Int; let system: Int
    var display: String { "\(media) / \(call) / \(system)" }
}

struct DeviceSnapshot: Equatable {
    var batteryPercent: Int? = nil
    var firmware: String? = nil
    var model: String? = nil
    var serial: String? = nil
    var volume: VolumeState? = nil
    var brightness: Int? = nil
    var screenOn: Bool? = nil
    var resolution: Int? = nil
    var videoLimitMinutes: Int? = nil
    var audioLimitMinutes: Int? = nil
    var wifiSupported: Bool? = nil
    var authorizationState: String? = nil
    var coprocessorType: Int? = nil
    var lastUpdated: Date? = nil
}

enum ConnectionState: Equatable {
    case disconnected, connecting, discovering
    case ready(name: String?, identifier: UUID)
    case failed(AppError)

    var label: String {
        switch self {
        case .disconnected: return "Disconnected"
        case .connecting: return "Connecting"
        case .discovering: return "Reading details"
        case .ready: return "Connected"
        case .failed: return "Connection failed"
        }
    }
}

struct MediaEntry: Identifiable, Equatable {
    var id: String { localPath ?? name }
    let name: String
    let localPath: String?
    let sizeBytes: Int64
}

struct TransferState: Equatable {
    var running: Bool = false
    var fileIndex: Int = 0
    var fileCount: Int = 0
    var fileName: String = ""
    var bytes: Int64 = 0
    var totalBytes: Int64 = 0
    var message: String? = nil
    var error: AppError? = nil

    var fraction: Double {
        guard totalBytes > 0 else { return 0 }
        return min(1.0, max(0.0, Double(bytes) / Double(totalBytes)))
    }
}

enum StreamQuality: String, CaseIterable, Codable, Identifiable {
    case low, medium, balanced, high, max
    var id: String { rawValue }

    var label: String {
        switch self {
        case .low: return "Low"
        case .medium: return "Medium"
        case .balanced: return "Balanced"
        case .high: return "High"
        case .max: return "Maximum"
        }
    }

    var wire: Data {
        switch self {
        case .low: return Data([0x01, 0x1E, 0x3C])
        case .medium: return Data([0x02, 0x14, 0x1E])
        case .balanced: return Data([0x04, 0x0A, 0x0F])
        case .high: return Data([0x06, 0x05, 0x0A])
        case .max: return Data([0x08, 0x00, 0x05])
        }
    }
}

enum WifiConfigMode: String, CaseIterable, Codable, Identifiable {
    case localHotspot, station, p2p
    var id: String { rawValue }

    var wireByte: UInt8 {
        switch self {
        case .localHotspot: return 0x00
        case .station: return 0x01
        case .p2p: return 0x02
        }
    }

    var label: String {
        switch self {
        case .localHotspot: return "Glasses Hotspot (0x00)"
        case .station: return "Join Existing Wi-Fi (0x01)"
        case .p2p: return "P2P Diagnostic (0x02)"
        }
    }
}

enum LiveState: Equatable {
    case idle
    case preparing(String)
    case waitingWifiJoin(ssid: String, password: String)
    case playing(String)
    case failed(AppError)
}

enum ThemePreference: String, CaseIterable, Codable, Identifiable {
    case system, light, dark
    var id: String { rawValue }
    var label: String { rawValue.capitalized }
}

struct AppSettings: Codable, Equatable {
    var lastIdentifier: String? = nil
    var lastName: String? = nil
    var quality: StreamQuality = .balanced
    var onboardingDone: Bool = false
    var theme: ThemePreference = .system
    var mediaSyncIntervalMinutes: Int = 0
    var deleteAfterSync: Bool = true
    var lastSyncAt: TimeInterval = 0
    var wifiMode: WifiConfigMode = .localHotspot
    var stationSsid: String = ""
    var stationPassword: String = ""
    var hotspotPassword: String = "12345678"
}
