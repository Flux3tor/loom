import Testing
import Foundation
@testable import loom

struct PairingTests {

    // MARK: - Helpers

    /// A valid 64-hex-char fingerprint (raw lowercase hex), derived deterministically
    /// from `prefix` so different prefixes yield different fingerprints.
    private func fp(_ prefix: String) -> String {
        let bytes = Array(prefix.utf8)
        return (0..<32).map { i in
            String(format: "%02x", bytes[i % bytes.count])
        }.joined()
    }

    // MARK: - Session lifecycle

    @Test func sessionStartsInitiated() {
        let session = PairingSession(
            peerName: "Android",
            peerAddress: "192.168.1.42",
            localFingerprint: "aa"
        )
        #expect(session.status == .initiated)
        #expect(session.peerName == "Android")
        #expect(session.peerAddress == "192.168.1.42")
        #expect(session.peerFingerprint == nil)
        #expect(session.confirmedAt == nil)
        #expect(!session.isExpired)
    }

    @Test func observingPeerFingerprintMovesToAwaitingConfirm() throws {
        var session = PairingSession(
            peerName: "Android",
            peerAddress: nil,
            localFingerprint: "aa"
        )
        session.observedPeerFingerprint(fp("aa"))
        #expect(session.status == .awaitingConfirm)
        #expect(session.peerFingerprint != nil)
        #expect(session.peerFingerprint!.count == 64)
    }

    @Test func observingAfterConfirmIsNoOp() throws {
        var session = PairingSession(
            peerName: "Android",
            peerAddress: nil,
            localFingerprint: "aa"
        )
        session.observedPeerFingerprint(fp("aa"))
        try session.confirm()
        #expect(session.status == .confirmed)

        session.observedPeerFingerprint(fp("ff"))
        #expect(session.status == .confirmed)
    }

    @Test func cancelMovesToCancelled() {
        var session = PairingSession(
            peerName: "Android",
            peerAddress: nil,
            localFingerprint: "aa"
        )
        session.cancel()
        #expect(session.status == .cancelled)
    }

    // MARK: - PairingManager

    @Test func localFingerprintIsValid() {
        let fingerprint = PairingManager.shared.localFingerprint
        #expect(!fingerprint.isEmpty)
        #expect(fingerprint.count == 64)
    }

    @Test func beginPairingCreatesSession() {
        let session = PairingManager.shared.beginPairing(
            peerName: "Test Peer",
            peerAddress: "10.0.0.1"
        )
        #expect(session.peerName == "Test Peer")
        #expect(session.peerAddress == "10.0.0.1")
        #expect(session.status == .initiated)
        #expect(session.localFingerprint.count == 64)
    }

    @Test func observeUnknownSessionThrows() {
        do {
            try PairingManager.shared.observePeerFingerprint(
                sessionId: UUID(),
                fingerprint: fp("aa")
            )
            Issue.record("Expected sessionNotFound error")
        } catch let error as PairingError {
            guard case .sessionNotFound = error else {
                Issue.record("Expected sessionNotFound, got \(error)")
                return
            }
        } catch {
            Issue.record("Expected PairingError, got \(error)")
        }
    }

    @Test func confirmWithoutObservingThrows() throws {
        let session = PairingManager.shared.beginPairing(
            peerName: "Peer",
            peerAddress: nil
        )
        do {
            try PairingManager.shared.confirm(
                sessionId: session.id,
                peerFingerprint: fp("aa")
            )
            Issue.record("Expected invalidState error (nothing observed yet)")
        } catch let error as PairingError {
            guard case .invalidState = error else {
                Issue.record("Expected invalidState, got \(error)")
                return
            }
        } catch {
            Issue.record("Expected PairingError, got \(error)")
        }
    }

    @Test func confirmWithMismatchedFingerprintThrows() throws {
        let observed = fp("aa")
        let mismatched = fp("ff")
        let session = PairingManager.shared.beginPairing(
            peerName: "Peer",
            peerAddress: nil
        )
        try PairingManager.shared.observePeerFingerprint(
            sessionId: session.id,
            fingerprint: observed
        )
        do {
            try PairingManager.shared.confirm(
                sessionId: session.id,
                peerFingerprint: mismatched
            )
            Issue.record("Expected fingerprintMismatch error")
        } catch let error as PairingError {
            guard case .fingerprintMismatch = error else {
                Issue.record("Expected fingerprintMismatch, got \(error)")
                return
            }
        } catch {
            Issue.record("Expected PairingError, got \(error)")
        }
    }

    @Test func cancelPreventsConfirmation() throws {
        let fp = fp("aa")
        let session = PairingManager.shared.beginPairing(
            peerName: "Peer",
            peerAddress: nil
        )
        try PairingManager.shared.observePeerFingerprint(
            sessionId: session.id,
            fingerprint: fp
        )
        PairingManager.shared.cancel(sessionId: session.id)
        do {
            try PairingManager.shared.confirm(
                sessionId: session.id,
                peerFingerprint: fp
            )
            Issue.record("Expected invalidState error after cancel")
        } catch let error as PairingError {
            guard case .invalidState = error else {
                Issue.record("Expected invalidState, got \(error)")
                return
            }
        } catch {
            Issue.record("Expected PairingError, got \(error)")
        }
    }

    @Test func successfulConfirmPinsFingerprint() throws {
        let fp = fp("de")
        try? PairingManager.shared.forget(fp)
        #expect(!PairingManager.shared.isPaired(fp))

        let session = PairingManager.shared.beginPairing(
            peerName: "New Peer",
            peerAddress: nil
        )
        try PairingManager.shared.observePeerFingerprint(
            sessionId: session.id,
            fingerprint: fp
        )
        try PairingManager.shared.confirm(
            sessionId: session.id,
            peerFingerprint: fp
        )

        #expect(PairingManager.shared.isPaired(fp))
        #expect(PairingManager.shared.pairedDevices.contains { $0.fingerprint == fp })
        #expect(PairingManager.shared.name(for: fp) == "New Peer")

        // Clean up.
        try PairingManager.shared.forget(fp)
        #expect(!PairingManager.shared.isPaired(fp))
    }

    @Test func alreadyPairedCannotReconfirm() throws {
        let fp = fp("ca")
        try? PairingManager.shared.forget(fp)

        let session = PairingManager.shared.beginPairing(
            peerName: "Peer",
            peerAddress: nil
        )
        try PairingManager.shared.observePeerFingerprint(sessionId: session.id, fingerprint: fp)
        try PairingManager.shared.confirm(sessionId: session.id, peerFingerprint: fp)

        // Confirming again should throw alreadyPaired.
        let session2 = PairingManager.shared.beginPairing(
            peerName: "Peer again",
            peerAddress: nil
        )
        try PairingManager.shared.observePeerFingerprint(sessionId: session2.id, fingerprint: fp)
        do {
            try PairingManager.shared.confirm(
                sessionId: session2.id,
                peerFingerprint: fp
            )
            Issue.record("Expected alreadyPaired error")
        } catch let error as PairingError {
            guard case .alreadyPaired = error else {
                Issue.record("Expected alreadyPaired, got \(error)")
                return
            }
        } catch {
            Issue.record("Expected PairingError, got \(error)")
        }

        // Clean up.
        try PairingManager.shared.forget(fp)
    }

    @Test func forgetRemovesTrust() throws {
        let fp = fp("ed")
        try? PairingManager.shared.forget(fp)
        #expect(!PairingManager.shared.isPaired(fp))

        let session = PairingManager.shared.beginPairing(peerName: "Peer", peerAddress: nil)
        try PairingManager.shared.observePeerFingerprint(sessionId: session.id, fingerprint: fp)
        try PairingManager.shared.confirm(sessionId: session.id, peerFingerprint: fp)
        #expect(PairingManager.shared.isPaired(fp))

        try PairingManager.shared.forget(fp)
        #expect(!PairingManager.shared.isPaired(fp))
    }
}
