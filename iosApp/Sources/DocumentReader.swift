import Foundation

enum DocumentReader {
    enum Failure: Error { case invalidName, invalidFile, tooLarge }

    static func exportURL(folder: URL, name: String) throws -> URL {
        guard !name.isEmpty, name != ".", name != "..", !name.contains("/"), !name.contains("\u{0}") else {
            throw Failure.invalidName
        }
        return folder.appendingPathComponent(name)
    }

    static func read(_ url: URL, extensions: [String], limit: Int) throws -> Data {
        guard limit > 0, extensions.contains(url.pathExtension.lowercased()),
              try url.resourceValues(forKeys: [.isRegularFileKey]).isRegularFile == true else {
            throw Failure.invalidFile
        }
        let handle = try FileHandle(forReadingFrom: url)
        defer { try? handle.close() }
        var data = Data()
        while let chunk = try handle.read(upToCount: min(65535, limit - data.count) + 1), !chunk.isEmpty {
            guard chunk.count <= limit - data.count else { throw Failure.tooLarge }
            data.append(chunk)
        }
        return data
    }
}
