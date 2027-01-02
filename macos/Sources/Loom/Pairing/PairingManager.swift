import Foundation

public final class PairingManager: @unchecked Sendable {

    public static let shared = PairingManager()

    private let queue = DispatchQueue(
        label: "xyz.flux3tor.loom.pairing",
        attributes: .concurrent
    )

    private var sessions: [UUID: PairingSession] = [:]

    /// Persistent names for paired fingerprints (display only; trust is in
    /// DeviceIdentity's peer pin allowlist).
    private var pairedNames: [String: String] = [:] // fingerprint -> name

    private init() {
        loadPairedNames()
    }

    // MARK: - Local identity

    public var localFingerprint: String {
        queue.sync { DeviceIdentity.shared.localFingerprint }
    }

    // MARK: - Paired devices

    public var pairedDevices: [PairedDevice] {
        queue.sync {
            DeviceIdentity.shared.trustedPeerFingerprints.map { fingerprint in
                PairedDevice(
                    fingerprint: fingerprint,
                    name: pairedNames[fingerprint] ?? "Unknown device"
                )
            }.sorted { $0.name < $1.name }
        }
    }

    public func isPaired(_ fingerprint: String) -> Bool {
        let normalized = (try? DeviceIdentity.normalizeFingerprint(fingerprint)) ?? fingerprint
        return DeviceIdentity.shared.isTrusted(normalized)
    }

    func name(for fingerprint: String) -> String {
        queue.sync { pairedNames[fingerprint] ?? "Unknown device" }
    }

    /// Permanently forget / revoke a paired device, removing its trust pin.
    public func forget(_ fingerprint: String) throws {
        let normalized = try DeviceIdentity.normalizeFingerprint(fingerprint)

        // Remove trust outside the pairing queue lock to avoid nesting queue
        // locks (PairingManager queue → DeviceIdentity queue).
        try DeviceIdentity.shared.removeTrustedPeer(normalized)

        queue.sync(flags: .barrier) {
            pairedNames.removeValue(forKey: normalized)
            persistPairedNames()
        }
    }

    public func rename(_ fingerprint: String, name: String) throws {
        let normalized = try DeviceIdentity.normalizeFingerprint(fingerprint)
        guard isPaired(normalized) else { return }
        queue.sync(flags: .barrier) {
            pairedNames[normalized] = name.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty ? "Unknown device" : name
            persistPairedNames()
        }
    }

    // MARK: - Pairing sessions

    /// Begin a pairing attempt with a discovered peer. Returns the session;
    /// the caller displays `localFingerprint` to the user and collects the
    /// peer's fingerprint for confirmation.
    public func beginPairing(peerName: String, peerAddress: String?) -> PairingSession {
        let session = PairingSession(
            peerName: peerName,
            peerAddress: peerAddress,
            localFingerprint: localFingerprint
        )
        queue.async(flags: .barrier) {
            self.sessions[session.id] = session
            self.expireStaleSessionsLocked()
        }
        return session
    }

    /// Called during the TLS pairing handshake once the peer's certificate
    /// fingerprint has been observed.
    public func observePeerFingerprint(sessionId: UUID, fingerprint: String) throws {
        let normalized = try DeviceIdentity.normalizeFingerprint(fingerprint)
        try queue.sync(flags: .barrier) {
            guard let session = sessions[sessionId] else {
                throw PairingError.sessionNotFound
            }
            guard !session.isExpired else {
                session.markFailed()
                throw PairingError.sessionExpired
            }
            guard session.status == .initiated else {
                throw PairingError.invalidState
            }
            session.observedPeerFingerprint(normalized)
        }
    }

    /// User confirms out-of-band that the peer's displayed fingerprint matches
    /// what they see locally. Pins the peer's fingerprint persistently.
    public func confirm(sessionId: UUID, peerFingerprint: String) throws {
        let normalized = try DeviceIdentity.normalizeFingerprint(peerFingerprint)

        // Validate session state under the pairing queue lock.
        let confirmedSession: PairingSession = try queue.sync(flags: .barrier) {
            guard let session = sessions[sessionId] else {
                throw PairingError.sessionNotFound
            }
            guard !session.isExpired else {
                session.markFailed()
                throw PairingError.sessionExpired
            }
            guard session.status == .awaitingConfirm,
                  let observed = session.peerFingerprint else {
                throw PairingError.invalidState
            }

            // Fail-closed: the confirmed fingerprint must match what the peer
            // actually presented during the TLS handshake.
            guard observed == normalized else {
                session.markFailed()
                throw PairingError.fingerprintMismatch
            }

            guard !DeviceIdentity.shared.isTrusted(normalized) else {
                throw PairingError.alreadyPaired
            }

            try session.confirm()
            return session
        }

        // Pin trust outside the pairing queue lock to avoid nesting queue locks
        // (PairingManager queue → DeviceIdentity queue), which can deadlock
        // under parallel test execution.
        try DeviceIdentity.shared.addTrustedPeer(normalized)

        queue.sync(flags: .barrier) {
            self.pairedNames[normalized] = confirmedSession.peerName
            self.persistPairedNames()
        }
    }

    func cancel(sessionId: UUID) {
        queue.async(flags: .barrier) {
            self.sessions[sessionId]?.cancel()
        }
    }

    /// Drop any sessions whose lifetime has elapsed without confirmation.
    func expireStaleSessions() {
        queue.async(flags: .barrier) {
            self.expireStaleSessionsLocked()
        }
    }

    private func expireStaleSessionsLocked() {
        for (_, session) in sessions where session.isExpired &&
            (session.status == .initiated || session.status == .awaitingConfirm) {
            session.markFailed()
        }
    }
}

/// A paired (trusted) device.
public struct PairedDevice: Sendable, Equatable {
    public let fingerprint: String
    public let name: String
}

// MARK: - Persistence

private extension PairingManager {
    private static let namesKey = "xyz.flux3tor.loom.pairedNames"

    func loadPairedNames() {
        guard let data = UserDefaults.standard.data(forKey: Self.namesKey),
              let names = try? JSONDecoder().decode([String: String].self, from: data) else {
            return
        }
        pairedNames = names
    }

    func persistPairedNames() {
        if let data = try? JSONEncoder().encode(pairedNames) {
            UserDefaults.standard.set(data, forKey: Self.namesKey)
        }
    }
}
