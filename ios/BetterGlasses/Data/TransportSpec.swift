import CoreBluetooth
import Foundation

enum TransportSpec {
    static let serviceUUID = CBUUID(string: "0000FDB3-0000-1000-8000-00805F9B34FB")
    static let writeUUID = CBUUID(string: "0000FF17-0000-1000-8000-00805F9B34FB")
    static let notifyUUID = CBUUID(string: "0000FF18-0000-1000-8000-00805F9B34FB")

    private static let hints = ["glass", "aibuds", "ai buds", "ai glass", "abmate", "ray-ban", "rayban"]

    static func isLikelyGlassesName(_ name: String?) -> Bool {
        guard let candidate = name?.lowercased(), !candidate.isEmpty else { return false }
        return hints.contains { candidate.contains($0) }
    }
}
