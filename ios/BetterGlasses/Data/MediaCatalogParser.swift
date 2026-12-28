import Foundation

enum MediaCatalogParser {
    private static let arrayKeys = ["files", "fileList", "list", "media", "items"]
    private static let nameKeys = ["name", "fileName", "filename", "path"]
    private static let maxFiles = 500
    private static let maxNameLength = 255

    static func parse(_ raw: String) -> [String] {
        var trimmed = raw
        if trimmed.hasPrefix("\u{FEFF}") { trimmed.removeFirst() }
        trimmed = trimmed.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty else { return [] }
        if let first = trimmed.first, first == "[" || first == "{", let json = parseJson(trimmed) { return json }
        return parseLines(trimmed)
    }

    private static func parseJson(_ raw: String) -> [String]? {
        guard let data = raw.data(using: .utf8),
              let obj = try? JSONSerialization.jsonObject(with: data, options: []) else { return nil }
        var names: [String] = []
        collect(obj, out: &names, depth: 0)
        var seen = Set<String>()
        var result: [String] = []
        for rawName in names {
            let clean = rawName.trimmingCharacters(in: .whitespacesAndNewlines)
                .split(whereSeparator: { $0 == "/" || $0 == "\\" }).last.map(String.init) ?? ""
            guard !clean.isEmpty, clean.count <= maxNameLength,
                  clean.caseInsensitiveCompare("media.config") != .orderedSame,
                  !seen.contains(clean) else { continue }
            seen.insert(clean); result.append(clean)
            if result.count >= maxFiles { break }
        }
        return result
    }

    private static func collect(_ value: Any, out: inout [String], depth: Int) {
        guard depth <= 4 else { return }
        if let array = value as? [Any] {
            for item in array { collect(item, out: &out, depth: depth + 1) }
        } else if let dict = value as? [String: Any] {
            for key in arrayKeys { if let m = dict[key] as? [Any] { collect(m, out: &out, depth: depth + 1); return } }
            for key in nameKeys {
                if let n = dict[key] as? String, !n.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
                    out.append(n); return
                }
            }
            for (_, v) in dict { collect(v, out: &out, depth: depth + 1) }
        } else if let str = value as? String, !str.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
            out.append(str)
        }
    }

    private static func parseLines(_ raw: String) -> [String] {
        var seen = Set<String>()
        var result: [String] = []
        for line in raw.components(separatedBy: .newlines) {
            var s = line.trimmingCharacters(in: .whitespacesAndNewlines)
            if s.isEmpty || s.hasPrefix("#") || s.hasPrefix("//") { continue }
            if s.hasPrefix("\"") && s.hasSuffix("\"") && s.count >= 2 { s = String(s.dropFirst().dropLast()) }
            if let tab = s.firstIndex(of: "\t") { s = String(s[..<tab]) }
            if let pipe = s.firstIndex(of: "|") { s = String(s[..<pipe]) }
            s = s.trimmingCharacters(in: .whitespacesAndNewlines)
            guard !s.isEmpty, s.count <= maxNameLength,
                  s.caseInsensitiveCompare("media.config") != .orderedSame,
                  !seen.contains(s) else { continue }
            seen.insert(s); result.append(s)
            if result.count >= maxFiles { break }
        }
        return result
    }
}
