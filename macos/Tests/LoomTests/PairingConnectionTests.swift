import Testing
import Foundation
@testable import loom

/// Regression tests for the pairing handshake: fingerprint confirmation and
/// rejection in PairingManager.
struct PairingConnectionTests {

    @Test
    func pairingManagerRejectsMismatchedFingerprint() throws {
        let observed = fp("aa")
        let wrong = fp("ff")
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
    }

    @Test
    func pairingManagerCancelledSessionCannotBeConfirmed() throws {
        let fingerprint = fp("ee")
        let session = PairingManager.shared.beginPairing(
            peerName: "Peer",
            peerAddress: nil
        )
        try PairingManager.shared.observePeerFingerprint(
            sessionId: session.id,
            fingerprint: fingerprint
        )
        PairingManager.shared.cancel(sessionId: session.id)
        do {
            try PairingManager.shared.confirm(
                sessionId: session.id,
                peerFingerprint: fingerprint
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
        #expect(!PairingManager.shared.isPaired(fingerprint))
    }

    // MARK: - Accepted / declined / cancelled / timed-out pairing

    @Test
    func acceptedPairingPinsTrust() throws {
        let fingerprint = fp(UUID().uuidString)

        defer {
            do {
                try PairingManager.shared.forget(fingerprint)
            } catch {
                Issue.record("Failed to clean up test peer: \\(error)")
            }
        }
        let session = PairingManager.shared.beginPairing(
            peerName: "Peer",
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
        #expect(PairingManager.shared.isPaired(fingerprint))
        #expect(PairingManager.shared.pairedDevices.contains { $0.fingerprint == fingerprint })
    }

    @Test
    func declinedPairingCancelsSessionAndDoesNotPinTrust() throws {
        let fingerprint = fp("pp-declined")
        let session = PairingManager.shared.beginPairing(
            peerName: "Peer",
            peerAddress: nil
        )
        try PairingManager.shared.observePeerFingerprint(
            sessionId: session.id,
            fingerprint: fingerprint
        )
        PairingManager.shared.cancel(sessionId: session.id)

        do {
            try PairingManager.shared.confirm(
                sessionId: session.id,
                peerFingerprint: fingerprint
            )
            Issue.record("Expected invalidState error after decline/cancel")
        } catch let error as PairingError {
            guard case .invalidState = error else {
                Issue.record("Expected invalidState after decline/cancel, got \(error)")
                return
            }
        } catch {
            Issue.record("Expected PairingError after decline/cancel, got \(error)")
        }
        #expect(!PairingManager.shared.isPaired(fingerprint))
    }

    @Test
    func cancelledPairingCannotBeConfirmedTwice() throws {
        let fingerprint = fp("pp-cancelled")
        let session = PairingManager.shared.beginPairing(
            peerName: "Peer",
            peerAddress: nil
        )
        try PairingManager.shared.observePeerFingerprint(
            sessionId: session.id,
            fingerprint: fingerprint
        )
        PairingManager.shared.cancel(sessionId: session.id)

        // Re-confirming after cancel must still fail.
        do {
            try PairingManager.shared.confirm(
                sessionId: session.id,
                peerFingerprint: fingerprint
            )
            Issue.record("Expected invalidState error on re-confirm after cancel")
        } catch let error as PairingError {
            guard case .invalidState = error else {
                Issue.record("Expected invalidState on re-confirm after cancel, got \(error)")
                return
            }
        } catch {
            Issue.record("Expected PairingError on re-confirm after cancel, got \(error)")
        }
        #expect(!PairingManager.shared.isPaired(fingerprint))
    }

    @Test
    func unconfirmedSessionDoesNotPinTrust() throws {
        let fingerprint = fp("pp-unconfirmed")
        let session = PairingManager.shared.beginPairing(
            peerName: "Peer",
            peerAddress: nil
        )
        try PairingManager.shared.observePeerFingerprint(
            sessionId: session.id,
            fingerprint: fingerprint
        )

        // Session is awaiting confirmation; trust must not be pinned until
        // confirm() is called explicitly by the user.
        #expect(!PairingManager.shared.isPaired(fingerprint))
        #expect(!PairingManager.shared.pairedDevices.contains { $0.fingerprint == fingerprint })
    }

    // MARK: - Helpers

    private func fp(_ prefix: String) -> String {
        let bytes = Array(prefix.utf8)
        return (0..<32).map { i in
            String(format: "%02x", bytes[i % bytes.count])
        }.joined()
    }
}
