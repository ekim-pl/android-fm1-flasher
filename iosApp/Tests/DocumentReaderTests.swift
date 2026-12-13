import Foundation
import XCTest

final class DocumentReaderTests: XCTestCase {
    func testBoundedImport() throws {
        let root = FileManager.default.temporaryDirectory.appendingPathComponent(UUID().uuidString)
        try FileManager.default.createDirectory(at: root, withIntermediateDirectories: false)
        defer { try? FileManager.default.removeItem(at: root) }
        let url = root.appendingPathComponent("Instrument.FWSC")
        let bytes = Data(repeating: 7, count: 65537)
        try bytes.write(to: url)
        XCTAssertEqual(try DocumentReader.read(url, extensions: ["fwsc"], limit: bytes.count), bytes)
        XCTAssertThrowsError(try DocumentReader.read(url, extensions: ["fwsc"], limit: bytes.count - 1))
        XCTAssertThrowsError(try DocumentReader.read(url, extensions: ["syx", "zip"], limit: bytes.count))
        XCTAssertThrowsError(try DocumentReader.read(url, extensions: ["fwsc"], limit: 0))
        XCTAssertThrowsError(try DocumentReader.read(root, extensions: [""], limit: 10))
    }

    func testExportUsesOneFileInsidePrivateDirectory() throws {
        let root = FileManager.default.temporaryDirectory
        let valid = try DocumentReader.exportURL(folder: root, name: "Bank 1.syx")
        XCTAssertEqual(valid.lastPathComponent, "Bank 1.syx")
        for name in ["", ".", "..", "../secret", "/tmp/file", "a/b", "invalid\u{0}name"] {
            XCTAssertThrowsError(try DocumentReader.exportURL(folder: root, name: name))
        }
    }
}
