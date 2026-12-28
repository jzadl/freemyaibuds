import Foundation

extension Data {
    func toHex() -> String { map { String(format: "%02X", $0) }.joined(separator: " ") }

    func utf8Trimmed() -> String {
        let slice = prefix { $0 != 0 }
        return (String(data: slice, encoding: .utf8) ?? "").trimmingCharacters(in: .whitespacesAndNewlines)
    }

    func uint8(at index: Int, fallback: Int = 0) -> Int {
        indices.contains(index) ? Int(self[index]) : fallback
    }

    func uint16LE(at index: Int, fallback: Int = 0) -> Int {
        guard index >= 0, index + 1 < count else { return fallback }
        return Int(self[index]) | (Int(self[index + 1]) << 8)
    }

    func uint32LE(at index: Int, fallback: Int64 = 0) -> Int64 {
        guard index >= 0, index + 3 < count else { return fallback }
        return Int64(self[index]) | (Int64(self[index + 1]) << 8) | (Int64(self[index + 2]) << 16) | (Int64(self[index + 3]) << 24)
    }
}
