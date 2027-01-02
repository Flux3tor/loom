import Foundation
import Testing
@testable import loom

struct DeviceIdentityTests {

    // MARK: - normalizeFingerprint

    @Test func normalizeFingerprintAcceptsColonSeparatedHex() throws {
        let hex64 = (0..<32).map { String(format: "%02x", $0) }.joined()
        let withColons = DeviceIdentity.formatFingerprint(hex64)
        let fingerprint = try DeviceIdentity.normalizeFingerprint(withColons.uppercased())
        #expect(fingerprint == hex64)
        #expect(fingerprint.count == 64)
    }

    @Test func normalizeFingerprintStripsHyphensAndSpaces() throws {
        let hex64 = (0..<32).map { String(format: "%02x", $0) }.joined()
        var spaced = ""
        for (i, c) in hex64.enumerated() {
            if i > 0 && i % 2 == 0 { spaced += " " }
            spaced.append(c)
        }
        let hyphenated = spaced.replacingOccurrences(of: " ", with: "-")
        let fingerprint = try DeviceIdentity.normalizeFingerprint(hyphenated)
        #expect(fingerprint == hex64)
        #expect(fingerprint.count == 64)
    }

    @Test func normalizeFingerprintRejectsNonHex() {
        do {
            try DeviceIdentity.normalizeFingerprint(
                "zz:zz:zz:zz:zz:zz:zz:zz:zz:zz:zz:zz:zz:zz:zz:zz:zz:zz:zz:zz:zz:zz:zz:zz:zz:zz:zz:zz:zz:zz:zz:zz:zz"
            )
            Issue.record("Expected invalidFingerprint error for non-hex input")
        } catch let error as DeviceIdentityError {
            guard case .invalidFingerprint = error else {
                Issue.record("Expected invalidFingerprint, got \(error)")
                return
            }
        } catch {
            Issue.record("Expected DeviceIdentityError, got \(error)")
        }
    }

    @Test func normalizeFingerprintRejectsWrongLength() {
        do {
            try DeviceIdentity.normalizeFingerprint("deadbeef")
            Issue.record("Expected invalidFingerprint error for short input")
        } catch let error as DeviceIdentityError {
            guard case .invalidFingerprint = error else {
                Issue.record("Expected invalidFingerprint, got \(error)")
                return
            }
        } catch {
            Issue.record("Expected DeviceIdentityError, got \(error)")
        }
    }

    // MARK: - formatFingerprint

    @Test func formatFingerprintInsertsColons() {
        let input = String(repeating: "ab", count: 32)
        let formatted = DeviceIdentity.formatFingerprint(input)
        #expect(formatted.split(separator: ":").count == 32)
        #expect(formatted.allSatisfy { $0.isHexDigit || $0 == ":" })
    }

    @Test func formatFingerprintHandlesExistingColons() {
        let input = "AB:CD:EF:01" + String(repeating: "23", count: 28)
        let formatted = DeviceIdentity.formatFingerprint(input)
        #expect(formatted.split(separator: ":").count == 32)
        #expect(formatted == formatted.lowercased())
    }

    @Test func formatFingerprintShortInputPassesThrough() {
        let input = "deadbeef"
        #expect(DeviceIdentity.formatFingerprint(input) == input)
    }

    // MARK: - Shared instance (touches Keychain / UserDefaults; run locally)

    @Test func sharedIdentityInitializesWithValidFingerprint() {
        let fingerprint = DeviceIdentity.shared.localFingerprint
        #expect(!fingerprint.isEmpty)
        #expect(fingerprint.count == 64)
        #expect(fingerprint.allSatisfy { $0.isHexDigit })
    }

    @Test func trustedPeerRoundTrip() async throws {
        let hex64 = (0..<32).map { String(format: "%02x", $0) }.joined()
        let fingerprint = DeviceIdentity.formatFingerprint(hex64)

        try DeviceIdentity.shared.addTrustedPeer(fingerprint)
        // addTrustedPeer persists asynchronously on a barrier queue; let it flush.
        try await Task.sleep(nanoseconds: 150_000_000)
        #expect(DeviceIdentity.shared.isTrusted(fingerprint))

        try DeviceIdentity.shared.removeTrustedPeer(fingerprint)
        try await Task.sleep(nanoseconds: 150_000_000)
        #expect(!DeviceIdentity.shared.isTrusted(fingerprint))
    }

    @Test func isTrustedRejectsUnpairedPeer() {
        let unknown = String(repeating: "00", count: 32)
        #expect(!DeviceIdentity.shared.isTrusted(unknown))
    }
}


@Test func derEncodesNestedSequenceAndSetLengths() {
    let der = DERBuilder()
    der.beginSequence()
    der.beginSet()
    der.writeInteger(1)
    der.endSequence()
    der.endSequence()
    #expect(Array(der.data()) == [0x30, 0x05, 0x31, 0x03, 0x02, 0x01, 0x01])
}

@Test func derEncodesLongSequenceLength() {
    let der = DERBuilder()
    der.beginSequence()
    der.writeRaw(Data(repeating: 0, count: 128))
    der.endSequence()
    #expect(Array(der.data().prefix(3)) == [0x30, 0x81, 0x80])
    #expect(der.data().count == 131)
}
