import XCTest

// The target compiles the production lifecycle without launching the UI or opening USB.
final class SessionLifecycleTests: XCTestCase {
    private final class Host {
        var idleDisabled = false
        var visible = [Bool]()
        var expirations = [() -> Void]()
        var ended = 0
        var aborted = 0
        var grantsTime = true
        let ports = SessionPorts()
        lazy var session = SessionLifecycle(
            begin: { [unowned self] expire in
                guard self.grantsTime else { return nil }
                self.expirations.append(expire)
                return { self.ended += 1 }
            },
            idle: { [unowned self] in self.idleDisabled = $0 },
            foreground: { [unowned self] in self.visible.append($0) },
            expired: { [unowned self] in
                self.aborted += 1
                self.ports.expire()
            })
    }

    func testBackgroundWithoutFinalReply() throws {
        let host = Host()
        host.session.setFlashing(true)
        XCTAssertTrue(host.idleDisabled)
        var closed = 0
        let port = try host.ports.register { closed += 1 }
        host.session.foreground(false)
        XCTAssertEqual(closed, 0) // The OS still grants time to receive a reply.
        // Kotlin times out and releases the connection and the idle lock.
        host.ports.remove(port)
        host.session.setFlashing(false)
        host.session.foreground(true)
        host.expirations[0]() // A stale timer must never abort the next session.
        XCTAssertEqual(host.visible, [false, true])
        XCTAssertEqual(host.aborted, 0)
        XCTAssertEqual(host.ended, 1)
        XCTAssertFalse(host.idleDisabled)
        XCTAssertEqual(host.expirations.count, 1)
    }

    func testExpiredBackgroundTime() throws {
        let host = Host()
        host.session.setFlashing(true)
        var closed = 0
        _ = try host.ports.register { closed += 1 }
        host.session.foreground(false)
        host.expirations[0]()
        host.expirations[0]()
        host.session.foreground(true)
        XCTAssertThrowsError(try host.ports.register { XCTFail("reopened on return") })
        XCTAssertFalse(host.idleDisabled)
        XCTAssertEqual(host.aborted, 1)
        XCTAssertEqual(closed, 1)
        XCTAssertEqual(host.expirations.count, 1)
        host.session.setFlashing(false)
        XCTAssertEqual(host.ended, 1)
    }

    func testLateExpirationDoesNotInterruptNewSession() {
        let host = Host()
        host.session.setFlashing(true)
        host.session.setFlashing(false)
        host.session.setFlashing(true)
        host.expirations[0]()
        XCTAssertEqual(host.aborted, 0)
        XCTAssertTrue(host.idleDisabled)
        host.session.setFlashing(false)
        XCTAssertEqual(host.ended, 2)
    }

    func testDeniedBackgroundTimeStopsOnLeavingForeground() {
        let host = Host()
        host.grantsTime = false
        host.session.setFlashing(true)
        XCTAssertEqual(host.aborted, 0)
        host.session.foreground(false)
        XCTAssertEqual(host.aborted, 1)
        XCTAssertEqual(host.ended, 0)
        XCTAssertFalse(host.idleDisabled)
    }
}
