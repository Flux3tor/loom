import Testing
import Foundation
@testable import loom

/// Security tests for the simple fingerprint-based pairing flow.
///
/// Covers:
/// - Device identity fail-closed trust store
/// - PairingManager fingerprint confirmation and rejection
struct SecurityTests {

    // MARK: - Helpers

    private func fp(_ prefix: String) -> String {
        let bytes = Array(prefix.utf8)
        return (0..<32).map { i in
            String(format: "%02x", bytes[i % bytes.count])
        }.joined()
    }

    // MARK: - DeviceIdentity: fail-closed trust store (unpaired connections rejected)

    @Test func unpairedPeerIsNotTrusted() {
        let unknown = String(repeating: "00", count: 32)
        #expect(!DeviceIdentity.shared.isTrusted(unknown))
    }

    @Test func onlyExplicitlyPairedPeerIsTrusted() throws {
        let fingerprint = fp("dd")
        try? DeviceIdentity.shared.removeTrustedPeer(fingerprint)
        #expect(!DeviceIdentity.shared.isTrusted(fingerprint))

        // After pairing (adding trust), the peer is trusted.
        try DeviceIdentity.shared.addTrustedPeer(fingerprint)
        #expect(DeviceIdentity.shared.isTrusted(fingerprint))

        // Clean up.
        try DeviceIdentity.shared.removeTrustedPeer(fingerprint)
        #expect(!DeviceIdentity.shared.isTrusted(fingerprint))
    }

    // MARK: - PairingManager: rejected pairing request (cancel before confirm)

    @Test func cancelledPairingCannotBeConfirmed() throws {
        let fingerprint = fp("ee")
        let session = PairingManager.shared.beginPairing(
            peerName: "Rejected Peer",
            peerAddress: nil
        )
        try PairingManager.shared.observePeerFingerprint(
            sessionId: session.id,
            fingerprint: fingerprint
        )

        // User rejects the pairing: cancel the session.
        PairingManager.shared.cancel(sessionId: session.id)

        do {
            try PairingManager.shared.confirm(
                sessionId: session.id,
                peerFingerprint: fingerprint
            )
            Issue.record("Expected invalidState error after cancelled pairing")
        } catch let error as PairingError {
            guard case .invalidState = error else {
                Issue.record("Expected invalidState, got \(error)")
                return
            }
        } catch {
            Issue.record("Expected PairingError, got \(error)")
        }

        // The cancelled peer must not be persisted as trusted.
        #expect(!PairingManager.shared.isPaired(fingerprint))
    }

    // MARK: - PairingManager: mismatched fingerprint on confirm is rejected

    @Test func confirmWithWrongFingerprintIsRejected() throws {
        let observed = fp("ff")
        let wrong = fp("gg")
        let session = PairingManager.shared.beginPairing(
            peerName: "Mismatch Peer",
            peerAddress: nil
        )
        try PairingManager.shared.observePeerFingerprint(
            sessionId: session.id,
            fingerprint: observed
        )

        do {
            try PairingManager.shared.confirm(
                sessionId: session.id,
                peerFingerprint: wrong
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

        #expect(!PairingManager.shared.isPaired(wrong))
        #expect(!PairingManager.shared.isPaired(observed))
    }

    // MARK: - PairingManager: already-paired peer cannot reconfirm

    @Test func alreadyPairedPeerCannotReconfirm() throws {
        let fingerprint = fp("hh")
        try? PairingManager.shared.forget(fingerprint)

        let session = PairingManager.shared.beginPairing(
            peerName: "Paired Peer",
            peerAddress: nil
        )
        try PairingManager.shared.observePeerFingerprint(
            sessionId: session.id,
            fingerprint: fingerprint
        )
        try PairingManager.shared.confirm(
            sessionId: session.id,
            peerFingerprint: fingerprint
        )

        // Confirming again with the same fingerprint must throw alreadyPaired.
        let session2 = PairingManager.shared.beginPairing(
            peerName: "Paired Peer again",
            peerAddress: nil
        )
        try PairingManager.shared.observePeerFingerprint(
            sessionId: session2.id,
            fingerprint: fingerprint
        )
        do {
            try PairingManager.shared.confirm(
                sessionId: session2.id,
                peerFingerprint: fingerprint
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
        try PairingManager.shared.forget(fingerprint)
    }

    // MARK: - PairingManager: successful confirm pins fingerprint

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
}
