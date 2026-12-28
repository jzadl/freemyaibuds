import Foundation

final class MediaClient {
    private let fileManager = FileManager.default

    private var rootDirectory: URL {
        let docs = fileManager.urls(for: .documentDirectory, in: .userDomainMask).first!
        let dir = docs.appendingPathComponent("Media/downloads", isDirectory: true)
        try? fileManager.createDirectory(at: dir, withIntermediateDirectories: true)
        return dir
    }

    func fetchCatalogue(baseUrl: String) async throws -> [String] {
        guard let base = EndpointNormalizer.httpBase(baseUrl),
              let url = URL(string: EndpointNormalizer.catalogueUrl(base: base)) else {
            throw AppError.wifi("The glasses did not provide a valid HTTP address.")
        }
        var request = URLRequest(url: url, timeoutInterval: 10)
        request.setValue("*/*", forHTTPHeaderField: "Accept")
        request.setValue("close", forHTTPHeaderField: "Connection")

        let (data, response) = try await URLSession.shared.data(for: request)
        if let http = response as? HTTPURLResponse, !(200...299).contains(http.statusCode) {
            throw AppError.http(http.statusCode)
        }
        return MediaCatalogParser.parse(String(data: data.prefix(512 * 1024), encoding: .utf8) ?? "")
    }

    func download(baseUrl: String, fileName: String, onProgress: @escaping @MainActor (Int64, Int64) -> Void) async throws -> String {
        guard let base = EndpointNormalizer.httpBase(baseUrl) else {
            throw AppError.wifi("The glasses did not provide a valid HTTP address.")
        }
        let tail = fileName.split(whereSeparator: { $0 == "/" || $0 == "\\" }).last.map(String.init) ?? ""
        let clean = sanitize(tail)
        guard !clean.isEmpty else { throw AppError.proto("The catalogue contains an invalid file name.") }

        let folder = rootDirectory.appendingPathComponent(sanitize(URL(string: base)?.host ?? "glasses"), isDirectory: true)
        try fileManager.createDirectory(at: folder, withIntermediateDirectories: true)
        let target = uniqueTarget(in: folder, name: clean)

        let encoded = clean.addingPercentEncoding(withAllowedCharacters: .urlPathAllowed) ?? clean
        guard let url = URL(string: "\(base.hasSuffix("/") ? String(base.dropLast()) : base)/\(encoded)") else {
            throw AppError.wifi("Invalid download URL.")
        }

        var request = URLRequest(url: url, timeoutInterval: 120)
        request.setValue("*/*", forHTTPHeaderField: "Accept")
        request.setValue("close", forHTTPHeaderField: "Connection")

        do {
            let (asyncBytes, response) = try await URLSession.shared.bytes(for: request)
            if let http = response as? HTTPURLResponse, !(200...299).contains(http.statusCode) {
                throw AppError.http(http.statusCode)
            }
            let total = response.expectedContentLength > 0 ? response.expectedContentLength : -1
            fileManager.createFile(atPath: target.path, contents: nil)
            let handle = try FileHandle(forWritingTo: target)
            defer { try? handle.close() }

            var buffer = Data(); buffer.reserveCapacity(64 * 1024)
            var written: Int64 = 0; var lastReported: Int64 = 0
            for try await byte in asyncBytes {
                try Task.checkCancellation()
                buffer.append(byte)
                if buffer.count >= 64 * 1024 {
                    try handle.write(contentsOf: buffer)
                    written += Int64(buffer.count)
                    buffer.removeAll(keepingCapacity: true)
                    if written - lastReported >= 256 * 1024 {
                        lastReported = written
                        await onProgress(written, total)
                    }
                }
            }
            if !buffer.isEmpty { try handle.write(contentsOf: buffer); written += Int64(buffer.count) }
            await onProgress(written, total)
            return target.path
        } catch {
            try? fileManager.removeItem(at: target)
            if error is CancellationError { throw error }
            if let appErr = error as? AppError { throw appErr }
            throw AppError.io(error.localizedDescription)
        }
    }

    func library() -> [MediaEntry] {
        let root = rootDirectory
        guard let enumerator = fileManager.enumerator(
            at: root,
            includingPropertiesForKeys: [.isRegularFileKey, .fileSizeKey, .contentModificationDateKey],
            options: [.skipsHiddenFiles]
        ) else { return [] }

        var entries: [(MediaEntry, Date)] = []
        for case let fileURL as URL in enumerator {
            guard let vals = try? fileURL.resourceValues(forKeys: [.isRegularFileKey, .fileSizeKey, .contentModificationDateKey]),
                  vals.isRegularFile == true, let size = vals.fileSize, size > 0 else { continue }
            let relative = fileURL.path.replacingOccurrences(of: root.path + "/", with: "")
            entries.append((MediaEntry(name: relative, localPath: fileURL.path, sizeBytes: Int64(size)), vals.contentModificationDate ?? .distantPast))
        }
        return entries.sorted { $0.1 > $1.1 }.map(\.0)
    }

    func delete(localPath: String) -> Bool {
        let root = rootDirectory.standardizedFileURL.path
        let target = URL(fileURLWithPath: localPath).standardizedFileURL
        guard target.path.hasPrefix(root + "/") else { return false }
        return (try? fileManager.removeItem(at: target)) != nil
    }

    private func sanitize(_ value: String) -> String {
        let allowed = CharacterSet(charactersIn: "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789._ -")
        return String(String(value.unicodeScalars.map { allowed.contains($0) ? Character($0) : "_" }).trimmingCharacters(in: .whitespaces).prefix(120))
    }

    private func uniqueTarget(in dir: URL, name: String) -> URL {
        var candidate = dir.appendingPathComponent(name)
        if !fileManager.fileExists(atPath: candidate.path) { return candidate }
        let ext = candidate.pathExtension; let stem = candidate.deletingPathExtension().lastPathComponent
        var idx = 1
        while fileManager.fileExists(atPath: candidate.path) {
            candidate = dir.appendingPathComponent(ext.isEmpty ? "\(stem)-\(idx)" : "\(stem)-\(idx).\(ext)")
            idx += 1
        }
        return candidate
    }
}
