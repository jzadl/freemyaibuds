import Foundation

enum ErrorAction: Equatable {
    case retry, openSettings, rePair, none
}

enum AppError: LocalizedError, Equatable {
    case bluetoothUnavailable, permissionDenied, deviceNotFound, timeout
    case gatt(String), proto(String), wifi(String), http(Int), io(String), unknown(String)

    var userMessage: String {
        switch self {
        case .bluetoothUnavailable: return "Bluetooth is turned off or not available on this iPhone."
        case .permissionDenied: return "Bluetooth permission is required to find the glasses."
        case .deviceNotFound: return "The glasses could not be found. Keep them nearby and awake."
        case .gatt(let d): return "Bluetooth connection failed (\(d))."
        case .timeout: return "The glasses did not answer in time. Keep them awake and retry."
        case .proto(let d): return d.isEmpty ? "The glasses sent an unexpected response." : d
        case .wifi(let d): return d
        case .http(let c): return "The glasses media server returned HTTP \(c)."
        case .io(let d): return d
        case .unknown(let d): return d.isEmpty ? "An unexpected error occurred." : d
        }
    }

    var action: ErrorAction {
        switch self {
        case .bluetoothUnavailable, .permissionDenied: return .openSettings
        default: return .retry
        }
    }
    var errorDescription: String? { userMessage }
}
