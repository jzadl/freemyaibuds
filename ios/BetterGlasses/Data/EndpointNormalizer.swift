import Foundation

enum EndpointNormalizer {
    static func rtspUrl(_ raw: String) -> String? {
        let cleaned = raw.prefix { $0 != "\0" }
            .trimmingCharacters(in: .whitespacesAndNewlines)
            .replacingOccurrences(of: "\r", with: "")
            .replacingOccurrences(of: "\n", with: "")
            .trimmingCharacters(in: CharacterSet(charactersIn: "\"'"))
        guard !cleaned.isEmpty else { return nil }

        let withScheme: String
        if cleaned.lowercased().hasPrefix("rtsp://") { withScheme = cleaned }
        else if cleaned.hasPrefix("//") { withScheme = "rtsp:\(cleaned)" }
        else if cleaned.contains("://") { return nil }
        else { withScheme = "rtsp://\(cleaned)" }

        guard let comps = URLComponents(string: withScheme),
              comps.scheme?.lowercased() == "rtsp",
              let host = comps.host, !host.isEmpty else { return nil }
        return withScheme
    }

    static func httpBase(_ raw: String) -> String? {
        let cleaned = raw.prefix { $0 != "\0" }
            .trimmingCharacters(in: .whitespacesAndNewlines)
            .replacingOccurrences(of: "\r", with: "")
            .replacingOccurrences(of: "\n", with: "")
            .trimmingCharacters(in: CharacterSet(charactersIn: "\"'"))
        guard !cleaned.isEmpty else { return nil }

        let withScheme = cleaned.contains("://") ? cleaned : "http://\(cleaned)"
        guard var comps = URLComponents(string: withScheme),
              comps.scheme?.lowercased() == "http",
              let host = comps.host, !host.isEmpty else { return nil }

        if comps.port == nil || (comps.port ?? 0) <= 0 { comps.port = 8080 }
        while comps.path.hasSuffix("/") { comps.path.removeLast() }
        return comps.string
    }

    static func catalogueUrl(base: String) -> String {
        "\(base.hasSuffix("/") ? String(base.dropLast()) : base)/media.config"
    }
}
