import Foundation
import NetworkExtension
import UIKit

enum WifiJoinOutcome {
    case joinedAutomatically
    case requiresManualJoin(ssid: String, password: String, reason: String)
}

final class WifiSessionController {
    func attemptJoin(ssid: String, password: String) async -> WifiJoinOutcome {
        await withCheckedContinuation { continuation in
            let config = password.isEmpty
                ? NEHotspotConfiguration(ssid: ssid)
                : NEHotspotConfiguration(ssid: ssid, passphrase: password, isWEP: false)
            config.joinOnce = true
            NEHotspotConfigurationManager.shared.apply(config) { error in
                if let error {
                    continuation.resume(returning: .requiresManualJoin(ssid: ssid, password: password, reason: error.localizedDescription))
                } else {
                    continuation.resume(returning: .joinedAutomatically)
                }
            }
        }
    }

    func removeConfiguration(ssid: String) {
        NEHotspotConfigurationManager.shared.removeConfiguration(forSSID: ssid)
    }

    @MainActor
    func openWifiSettings() {
        if let url = URL(string: UIApplication.openSettingsURLString) {
            UIApplication.shared.open(url)
        }
    }
}
