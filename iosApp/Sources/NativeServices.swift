import Foundation
import UIKit
import FM1Compose

final class NativeStorage: NSObject, IosStorage {
    private let root: URL
    override init() {
        root = FileManager.default.urls(for: .applicationSupportDirectory, in: .userDomainMask)[0].appendingPathComponent("FM1Flasher", isDirectory: true)
        super.init()
        try? FileManager.default.createDirectory(at: root, withIntermediateDirectories: true)
        var url = root
        var values = URLResourceValues(); values.isExcludedFromBackup = true
        try? url.setResourceValues(values)
    }
    private func url(_ path: String) throws -> URL {
        let target = root.appendingPathComponent(path).standardizedFileURL
        guard target.path.hasPrefix(root.standardizedFileURL.path + "/") else { throw nativeError("Invalid storage path") }
        return target
    }
    func readFile(path: String, limit: Int32) throws -> IosBytes {
        let file = try url(path)
        if !FileManager.default.fileExists(atPath: file.path) { return IosBytes(value: nil) }
        let size = try file.resourceValues(forKeys: [.fileSizeKey]).fileSize ?? Int.max
        guard limit > 0, size <= Int(limit) else { throw nativeError("Stored file exceeds size limit") }
        let bytes = try Data(contentsOf: file)
        guard bytes.count <= Int(limit) else { throw nativeError("Stored file changed while reading") }
        return IosBytes(value: kotlinBytes(Array(bytes)))
    }
    func write(path: String, bytes: KotlinByteArray) throws {
        let file = try url(path)
        try FileManager.default.createDirectory(at: file.deletingLastPathComponent(), withIntermediateDirectories: true)
        try nativeData(bytes).write(to: file, options: [.atomic, .completeFileProtectionUntilFirstUserAuthentication])
    }
    func remove(path: String) throws {
        let file = try url(path)
        if FileManager.default.fileExists(atPath: file.path) { try FileManager.default.removeItem(at: file) }
    }
    func fileSize(path: String) throws -> IosSize {
        let file = try url(path)
        if !FileManager.default.fileExists(atPath: file.path) { return IosSize(value: nil) }
        return IosSize(value: KotlinLong(value: Int64(try file.resourceValues(forKeys: [.fileSizeKey]).fileSize ?? 0)))
    }
    func list(path: String) throws -> [String] {
        let directory = try url(path)
        if !FileManager.default.fileExists(atPath: directory.path) { return [] }
        return try FileManager.default.contentsOfDirectory(atPath: directory.path)
    }
}

func nativeError(_ text: String) -> NSError { NSError(domain: "FM1", code: 1, userInfo: [NSLocalizedDescriptionKey: text]) }
func nativeData(_ bytes: KotlinByteArray) -> Data { Data((0..<Int(bytes.size)).map { UInt8(bitPattern: bytes.get(index: Int32($0))) }) }

/// Download delegates bound every redirect and streamed chunk, including responses without Content-Length.
final class NativeHttp: NSObject, DiscoveryHttpClient {
    func getPublic(url: String, limit: Int32) throws -> CatalogResponse {
        let asset = url.hasPrefix("https://github.com/") && url.contains("/releases/download/")
        let download = BoundedDownload(limit: Int(limit), artworkOnly: false, exact: asset ? nil : url, discovery: true)
        do {
            let bytes = try download.fetch(url)
            return CatalogResponse(code: 200, bytes: bytes, etag: nil, modified: nil, retryAfter: nil)
        } catch {
            guard download.notFound else { throw error }
            return CatalogResponse(code: 404, bytes: KotlinByteArray(size: 0), etag: nil, modified: nil, retryAfter: nil)
        }
    }
    func fetchExact(url: String, limit: Int32) throws -> KotlinByteArray {
        try BoundedDownload(limit: Int(limit), artworkOnly: false, exact: url).fetch(url)
    }
    func get(url: String, limit: Int32, artworkOnly: Bool) throws -> KotlinByteArray {
        let download = BoundedDownload(limit: Int(limit), artworkOnly: artworkOnly)
        return try download.fetch(url)
    }
}
private final class BoundedDownload: NSObject, URLSessionDataDelegate, URLSessionTaskDelegate {
    private let limit: Int
    private let artworkOnly: Bool
    private let exact: String?
    private let discovery: Bool
    private(set) var notFound = false
    private let done = DispatchSemaphore(value: 0)
    private var bytes = Data()
    private var failure: Error?
    private var redirects = 0
    init(limit: Int, artworkOnly: Bool, exact: String? = nil, discovery: Bool = false) {
        self.discovery = discovery
        self.limit = limit
        self.artworkOnly = artworkOnly
        self.exact = exact
    }
    private func permitted(_ url: URL?) -> Bool {
        guard let url, url.scheme == "https", url.user == nil, url.password == nil, url.fragment == nil,
              url.port == nil || url.port == 443, let host = url.host?.lowercased() else { return false }
        if let exact {
            return url == URL(string: exact) && (discovery || url.query == nil) && host != "localhost" &&
                !host.hasSuffix(".localhost") && !host.hasSuffix(".local") &&
                !host.contains(":") && host.contains(".") &&
                host.split(separator: ".").contains { Int($0) == nil }
        }
        let allowed = artworkOnly ? ["thefirmwarehub.com"] : ["thefirmwarehub.com", "api.github.com", "github.com", "raw.githubusercontent.com", "release-assets.githubusercontent.com", "objects.githubusercontent.com"]
        return allowed.contains(host) ||
            (!artworkOnly && host == "open.m-vave.com" && url.path.hasPrefix("/releases/smk37/"))
    }
    func fetch(_ address: String) throws -> KotlinByteArray {
        guard limit > 0, let url = URL(string: address), permitted(url) else { throw nativeError("Download address blocked") }
        let configuration = URLSessionConfiguration.ephemeral
        configuration.timeoutIntervalForRequest = 20; configuration.timeoutIntervalForResource = 60
        configuration.httpCookieStorage = nil; configuration.urlCache = nil
        configuration.urlCredentialStorage = nil
        let queue = OperationQueue(); queue.maxConcurrentOperationCount = 1
        let session = URLSession(configuration: configuration, delegate: self, delegateQueue: queue)
        defer { session.invalidateAndCancel() }
        var request = URLRequest(url: url)
        let version = Bundle.main.object(forInfoDictionaryKey: "CFBundleShortVersionString") as? String ?? "unknown"
        request.setValue("FM1Flasher/\(version) (+iOS)", forHTTPHeaderField: "User-Agent")
        let task = session.dataTask(with: request); task.resume()
        guard done.wait(timeout: .now() + 60) == .success else { task.cancel(); throw nativeError("Download timed out") }
        if let failure { throw failure }
        return kotlinBytes(Array(bytes))
    }
    func urlSession(_ session: URLSession, task: URLSessionTask, willPerformHTTPRedirection response: HTTPURLResponse, newRequest request: URLRequest, completionHandler: @escaping (URLRequest?) -> Void) {
        redirects += 1
        guard exact == nil, redirects <= 5, permitted(request.url),
              task.originalRequest?.url?.host?.lowercased() == "github.com",
              task.originalRequest?.url?.path.contains("/releases/download/") == true,
              let target = request.url?.host?.lowercased(),
              ["release-assets.githubusercontent.com", "objects.githubusercontent.com"].contains(target) else {
            failure = nativeError("Redirect blocked"); completionHandler(nil); task.cancel(); return
        }
        completionHandler(request)
    }
    func urlSession(_ session: URLSession, dataTask: URLSessionDataTask, didReceive response: URLResponse, completionHandler: @escaping (URLSession.ResponseDisposition) -> Void) {
        notFound = discovery && (response as? HTTPURLResponse)?.statusCode == 404
        guard let response = response as? HTTPURLResponse, response.statusCode == 200, permitted(response.url), response.expectedContentLength <= Int64(limit) else {
            failure = nativeError("Invalid or oversized HTTP response"); completionHandler(.cancel); return
        }
        completionHandler(.allow)
    }
    func urlSession(_ session: URLSession, dataTask: URLSessionDataTask, didReceive data: Data) {
        guard bytes.count <= limit - data.count else { failure = nativeError("Download exceeds size limit"); dataTask.cancel(); return }
        bytes.append(data)
    }
    func urlSession(_ session: URLSession, task: URLSessionTask, didCompleteWithError error: Error?) {
        if failure == nil { failure = error }; done.signal()
    }
}

final class NativeAppHost: NSObject, IosFileHost {
    var systemLanguage: String { Locale.preferredLanguages.first ?? "en" }
    weak var backend: PortableAppBackend?
    private let ports: SessionPorts

    init(ports: SessionPorts) {
        self.ports = ports
        super.init()
    }

    private lazy var session = SessionLifecycle(
        begin: { expire in
            let app = UIApplication.shared
            let task = app.beginBackgroundTask(withName: "FM1 flash", expirationHandler: expire)
            guard task != .invalid else { return nil }
            return { app.endBackgroundTask(task) }
        },
        idle: { UIApplication.shared.isIdleTimerDisabled = $0 },
        foreground: { [weak self] in self?.backend?.foreground(visible: $0) },
        expired: { [weak self] in
            self?.backend?.backgroundTimeExpired()
            self?.ports.expire()
        })

    func foreground(_ visible: Bool) { session.foreground(visible) }

    func document(name: String) -> String {
        guard !name.contains(".."), let root = Bundle.main.resourceURL else { return "" }
        return (try? String(contentsOf: root.appendingPathComponent(name), encoding: .utf8)) ?? ""
    }
    func openLink(url: String) {
        guard let target = URL(string: url), ["https", "mailto"].contains(target.scheme ?? "") else { return }
        DispatchQueue.main.async { UIApplication.shared.open(target) }
    }
    func exportText(name: String, text: String) throws {
        let file = FileManager.default.temporaryDirectory.appendingPathComponent(name)
        try text.write(to: file, atomically: true, encoding: .utf8)
        DispatchQueue.main.async {
            guard let presenter = self.presenter() else { return }
            let share = UIActivityViewController(activityItems: [file], applicationActivities: nil)
            share.popoverPresentationController?.sourceView = presenter.view
            share.popoverPresentationController?.sourceRect = CGRect(x: presenter.view.bounds.midX, y: presenter.view.bounds.midY, width: 1, height: 1)
            presenter.present(share, animated: true)
        }
    }
    func presenter() -> UIViewController? {
        let windows = UIApplication.shared.connectedScenes.compactMap { $0 as? UIWindowScene }.flatMap(\.windows)
        var controller = windows.first(where: { $0.isKeyWindow })?.rootViewController
        while let presented = controller?.presentedViewController { controller = presented }
        return controller
    }
    func setAppearance(theme: String) {
        DispatchQueue.main.async {
            let style: UIUserInterfaceStyle = theme == "DARK" ? .dark : theme == "LIGHT" ? .light : .unspecified
            UIApplication.shared.connectedScenes.compactMap { $0 as? UIWindowScene }.flatMap(\.windows).forEach { $0.overrideUserInterfaceStyle = style }
        }
    }
    func setFlashing(active: Bool) {
        DispatchQueue.main.async {
            self.session.setFlashing(active)
            if !active { self.ports.sessionEnded() }
        }
    }
}
