import Foundation

enum Tlv {
    static func encode(_ entries: [(UInt8, Data)]) -> Data {
        var out = Data()
        for (key, value) in entries {
            precondition(value.count <= 0xFF, "TLV value too long: \(value.count)")
            out.append(key)
            out.append(UInt8(value.count))
            out.append(value)
        }
        return out
    }

    static func decode(_ data: Data) -> [UInt8: Data] {
        var result: [UInt8: Data] = [:]
        var pos = 0
        while pos + 1 < data.count {
            let key = data[pos]
            let length = Int(data[pos + 1])
            let start = pos + 2
            let end = start + length
            if end > data.count { break }
            result[key] = Data(data[start..<end])
            pos = end
        }
        return result
    }
}
