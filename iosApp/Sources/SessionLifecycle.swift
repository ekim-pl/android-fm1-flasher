import Foundation

/// Confined to the main queue. A grant buys receive time only. Kotlin owns the
/// final identity check, progress and journal, including after an interruption.
final class SessionLifecycle {
    typealias Begin = (@escaping () -> Void) -> (() -> Void)?
    private let begin: Begin
    private let idle: (Bool) -> Void
    private let visibility: (Bool) -> Void
    private let expired: () -> Void
    private var visible = true
    private var session: UUID?
    private var end: (() -> Void)?

    init(begin: @escaping Begin, idle: @escaping (Bool) -> Void,
         foreground: @escaping (Bool) -> Void, expired: @escaping () -> Void) {
        self.begin = begin
        self.idle = idle
        self.visibility = foreground
        self.expired = expired
    }

    func foreground(_ visible: Bool) {
        self.visible = visible
        visibility(visible)
        if !visible, end == nil, let session { expire(session) }
    }

    func setFlashing(_ active: Bool) {
        guard active else { finish(); return }
        guard session == nil else { return }
        let token = UUID()
        session = token
        idle(true)
        let grant = begin { [weak self] in self?.expire(token) }
        guard session == token else { grant?(); return }
        end = grant
        if !visible && end == nil { expire(token) }
    }

    private func expire(_ token: UUID) {
        guard session == token else { return }
        expired()
        finish()
    }

    private func finish() {
        guard session != nil else { return }
        session = nil
        idle(false)
        let release = end
        end = nil
        release?()
    }
}

/// Serializes registration on the flash worker with expiration on the main queue.
/// A reconnect racing expiration must never hand a usable port back to Kotlin.
final class SessionPorts {
    enum Failure: Error { case expired, alreadyOpen }
    private let lock = NSLock()
    private var active: (id: UUID, close: () -> Void)?
    private var expired = false

    func register(close: @escaping () -> Void) throws -> UUID {
        lock.lock(); defer { lock.unlock() }
        guard !expired else { throw Failure.expired }
        guard active == nil else { throw Failure.alreadyOpen }
        let id = UUID()
        active = (id, close)
        return id
    }

    func remove(_ id: UUID) {
        lock.lock(); defer { lock.unlock() }
        if active?.id == id { active = nil }
    }

    func expire() {
        lock.lock()
        expired = true
        let current = active
        active = nil
        lock.unlock()
        current?.close()
    }

    func sessionEnded() {
        lock.lock(); defer { lock.unlock() }
        expired = false
    }
}
