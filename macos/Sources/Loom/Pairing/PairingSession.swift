import Foundation

/// Represents the lifecycle of a single out-of-band pairing attempt.
///
/// A pairing session is short-lived and expires if not confirmed. Cancellation
/// or expiry discards all transient state — no partial trust is ever persisted.
public final class PairingSession: @unchecked Sendable {

    enum Status: String, Codable, Sendable {
        case initiated      // session created, awaiting peer contact
        case awaitingConfirm // fingerprints exchanged, awaiting OOB user confirmation
        case confirmed      // user confirmed; peer fingerprint pinned
        case cancelled      // user cancelled before confirmation
        case expired        // session lifetime elapsed without confirmation
        case failed         // fingerprint mismatch or other error
    }

    public let id: UUID
    let peerName: String
    let peerAddress: String?
    let createdAt: Date

    /// How long a session lives before expiring.
    static let defaultLifetime: TimeInterval = 5 * 60 // 5 minutes

    private(set) var status: Status = .initiated
    private(set) var peerFingerprint: String?   // fingerprint observed from peer cert
    private(set) var localFingerprint: String   // our fingerprint shown to the user
    private(set) var confirmedAt: Date?

    var isExpired: Bool {
        let aged = Date().timeIntervalSince(createdAt) > Self.defaultLifetime
        return aged && (status == .initiated || status == .awaitingConfirm)
    }

    init(id: UUID = UUID(),
         peerName: String,
         peerAddress: String?,
         localFingerprint: String) {
        self.id = id
        self.peerName = peerName
        self.peerAddress = peerAddress
        self.localFingerprint = localFingerprint
        self.createdAt = Date()
    }

    func observedPeerFingerprint(_ fingerprint: String) {
        guard status == .initiated else { return }
        peerFingerprint = fingerprint
        status = .awaitingConfirm
    }

    func confirm() throws {
        guard status == .awaitingConfirm,
              let peerFingerprint, !peerFingerprint.isEmpty else {
            throw PairingError.invalidState
        }
        status = .confirmed
        confirmedAt = Date()
    }

    func cancel() {
        guard status == .initiated || status == .awaitingConfirm else { return }
        status = .cancelled
    }

    func markFailed() {
        status = .failed
    }
}

public enum PairingError: LocalizedError, Sendable {
    case invalidState
    case invalidFingerprint
    case alreadyPaired
    case notPaired
    case sessionNotFound
    case sessionExpired
    case fingerprintMismatch

    public var errorDescription: String? {
        switch self {
        case .invalidState: return "Pairing session is not in a confirmable state"
        case .invalidFingerprint: return "Invalid peer fingerprint"
        case .alreadyPaired: return "Device is already paired"
        case .notPaired: return "Device is not paired"
        case .sessionNotFound: return "Pairing session not found"
        case .sessionExpired: return "Pairing session has expired"
        case .fingerprintMismatch: return "Peer fingerprint did not match expected value"
        }
    }
}
