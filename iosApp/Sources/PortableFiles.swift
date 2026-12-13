import Foundation
import UIKit
import UniformTypeIdentifiers
import FM1Compose

extension NativeAppHost {
    func pickFile(extensions: [String], limit: Int32) throws -> IosSelection {
        guard !Thread.isMainThread, limit > 0 else { throw nativeError("Invalid file request") }
        let request = DocumentRequest()
        guard let url = try request.choose(in: self) else { return IosSelection(value: nil) }
        let access = url.startAccessingSecurityScopedResource()
        defer { if access { url.stopAccessingSecurityScopedResource() } }
        var error: NSError?
        var contents: Result<Data, Error>?
        NSFileCoordinator().coordinate(readingItemAt: url, options: [], error: &error) { selected in
            contents = Result { try DocumentReader.read(selected, extensions: extensions, limit: Int(limit)) }
        }
        if let error { throw error }
        guard let data = try contents?.get() else { throw nativeError("File unavailable") }
        return IosSelection(value: PickedFile(name: url.lastPathComponent, data: kotlinBytes(Array(data))))
    }

    func exportFile(name: String, data: KotlinByteArray) throws {
        let files = FileManager.default
        let folder = files.temporaryDirectory.appendingPathComponent(UUID().uuidString, isDirectory: true)
        let url = try DocumentReader.exportURL(folder: folder, name: name)
        try files.createDirectory(at: folder, withIntermediateDirectories: false)
        do { try nativeData(data).write(to: url, options: [.atomic, .completeFileProtection]) }
        catch { try? files.removeItem(at: folder); throw error }
        DispatchQueue.main.async {
            guard let presenter = self.presenter() else { try? files.removeItem(at: folder); return }
            let share = UIActivityViewController(activityItems: [url], applicationActivities: nil)
            share.completionWithItemsHandler = { _, _, _, _ in try? files.removeItem(at: folder) }
            share.popoverPresentationController?.sourceView = presenter.view
            share.popoverPresentationController?.sourceRect = CGRect(x: presenter.view.bounds.midX, y: presenter.view.bounds.midY, width: 1, height: 1)
            presenter.present(share, animated: true)
        }
    }
}

private final class DocumentRequest: NSObject, UIDocumentPickerDelegate, UIAdaptivePresentationControllerDelegate {
    private let done = DispatchSemaphore(value: 0)
    private var result: Result<URL?, Error>?
    private weak var picker: UIDocumentPickerViewController?

    // Run on a Kotlin worker. Only UIKit presentation and delegate callbacks touch the main queue.
    func choose(in host: NativeAppHost) throws -> URL? {
        DispatchQueue.main.async {
            guard let presenter = host.presenter(), presenter.view.window != nil,
                  !presenter.isBeingDismissed, !(presenter is UIDocumentPickerViewController)
            else { self.complete(.failure(nativeError("Document picker unavailable"))); return }
            // Third-party file providers may report FWSC and SysEx files as generic binary data.
            let picker = UIDocumentPickerViewController(forOpeningContentTypes: [.data], asCopy: false)
            self.picker = picker
            picker.delegate = self
            picker.presentationController?.delegate = self
            presenter.present(picker, animated: true)
        }
        guard done.wait(timeout: .now() + 300) == .success else {
            DispatchQueue.main.async { self.picker?.dismiss(animated: true) }
            throw nativeError("Document selection timed out")
        }
        return try result?.get()
    }

    private func complete(_ value: Result<URL?, Error>) {
        guard result == nil else { return }
        result = value
        done.signal()
    }

    func documentPicker(_ controller: UIDocumentPickerViewController, didPickDocumentsAt urls: [URL]) {
        complete(.success(urls.first))
    }
    func documentPickerWasCancelled(_ controller: UIDocumentPickerViewController) { complete(.success(nil)) }
    func presentationControllerDidDismiss(_ presentationController: UIPresentationController) { complete(.success(nil)) }
}
