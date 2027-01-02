import Foundation
import Security
import Network
import CryptoKit

public enum DeviceIdentityError: LocalizedError, Sendable {
    case keyGenerationFailed(OSStatus)
    case certificateCreationFailed(String)
    case identityCreationFailed(OSStatus)
    case identityNotFound(OSStatus)
    case keychainSaveFailed(OSStatus)
    case keychainDeleteFailed(OSStatus)
    case invalidFingerprint(String)
    case peerNotTrusted(String)

    public var errorDescription: String? {
        switch self {
        case .keyGenerationFailed(let status):
            return "Key generation failed (\(status))"
        case .certificateCreationFailed(let message):
            return "Certificate creation failed: \(message)"
        case .identityCreationFailed(let status):
            return "Identity creation failed (\(status))"
        case .identityNotFound(let status):
            return "Identity not found (\(status))"
        case .keychainSaveFailed(let status):
            return "Keychain save failed (\(status))"
        case .keychainDeleteFailed(let status):
            return "Keychain delete failed (\(status))"
        case .invalidFingerprint(let fingerprint):
            return "Invalid fingerprint: \(fingerprint)"
        case .peerNotTrusted(let fingerprint):
            return "Peer not trusted: \(fingerprint)"
        }
    }
}

public final class DeviceIdentity: @unchecked Sendable {

    public static let shared: DeviceIdentity = {
        do {
            return try DeviceIdentity()
        } catch {
            preconditionFailure("Failed to initialize device identity: \(error)")
        }
    }()

    private let queue = DispatchQueue(
        label: "xyz.flux3tor.loom.identity",
        attributes: .concurrent
    )

    private let keyTag = "xyz.flux3tor.loom.identity.key"
    private let certTag = "xyz.flux3tor.loom.identity.cert"
    private let peerPinsKey = "xyz.flux3tor.loom.trustedPeers"
    private var accessGroup: String {
        Bundle.main.bundleIdentifier ?? "xyz.flux3tor.loom"
    }

    private var _fingerprint: String = ""
    private var _trustedPeers: Set<String> = []

    private init() throws {
        try ensureIdentity()
        loadTrustedPeers()
    }

    func ensureIdentity() throws {
        try queue.sync(flags: .barrier) {
            if let existing = try loadExistingIdentity() {
                self._fingerprint = existing
                return
            }
            try generateIdentity()
        }
    }

    func reset() throws {
        try queue.sync(flags: .barrier) {
            deleteIdentityFromKeychain()
            self._fingerprint = ""
            try generateIdentity()
        }
    }

    func addTrustedPeer(_ fingerprint: String) throws {
        let normalized = try DeviceIdentity.normalizeFingerprint(fingerprint)
        queue.sync(flags: .barrier) {
            self._trustedPeers.insert(normalized)
            self.persistTrustedPeers()
        }
    }

    func removeTrustedPeer(_ fingerprint: String) throws {
        let normalized = try DeviceIdentity.normalizeFingerprint(fingerprint)
        queue.sync(flags: .barrier) {
            self._trustedPeers.remove(normalized)
            self.persistTrustedPeers()
        }
    }

    func isTrusted(_ fingerprint: String) -> Bool {
        let normalized = (try? DeviceIdentity.normalizeFingerprint(fingerprint)) ?? fingerprint
        return queue.sync { _trustedPeers.contains(normalized) }
    }

    public var localFingerprint: String {
        queue.sync { _fingerprint }
    }

    public var trustedPeerFingerprints: Set<String> {
        queue.sync { _trustedPeers }
    }

    func makeTLSParameters() throws -> NWParameters {
        let identityRef = try queue.sync { try loadSecIdentity() }

        guard let localIdentity = sec_identity_create(identityRef) else {
            throw DeviceIdentityError.identityCreationFailed(-1)
        }

        let tlsOptions = NWProtocolTLS.Options()
        let securityOptions = tlsOptions.securityProtocolOptions

        sec_protocol_options_set_local_identity(securityOptions, localIdentity)
        sec_protocol_options_set_min_tls_protocol_version(securityOptions, .TLSv12)
        sec_protocol_options_set_peer_authentication_required(securityOptions, true)

        // Use a dedicated queue for the verify callback so it never runs on
        // `queue` itself — calling `isTrusted()` (which does `queue.sync`) from
        // within a block already executing on `queue` would deadlock.
        let verifyQueue = DispatchQueue(
            label: "xyz.flux3tor.loom.identity.verify"
        )

        sec_protocol_options_set_verify_block(
            securityOptions,
            { _, trust, completion in
                let secTrust = sec_trust_copy_ref(trust).takeRetainedValue()
                guard SecTrustGetCertificateCount(secTrust) > 0,
                      let peerCert = SecTrustGetCertificateAtIndex(secTrust, 0) else {
                    completion(false)
                    return
                }

                let peerFingerprint = self.certificateFingerprint(peerCert)
                let isTrusted = DeviceIdentity.shared.isTrusted(peerFingerprint)

                completion(isTrusted)
            },
            verifyQueue
        )

        let tcpOptions = NWProtocolTCP.Options()
        tcpOptions.noDelay = true

        return NWParameters(tls: tlsOptions, tcp: tcpOptions)
    }

    /// Returns `NWParameters` for bootstrapping a new pairing from the initiator
    /// side. Presents the local identity (mutual TLS) and accepts any peer
    /// certificate, reporting its fingerprint via `onPeerFingerprint`. Used when
    /// the peer's fingerprint is not known in advance; the application layer
    /// confirms the fingerprint out of band before pinning trust.
    func makePairingInitiatorTLSParameters(
        onPeerFingerprint: @escaping @Sendable (String) -> Void
    ) throws -> NWParameters {
        let identityRef = try queue.sync { try loadSecIdentity() }

        guard let localIdentity = sec_identity_create(identityRef) else {
            throw DeviceIdentityError.identityCreationFailed(-1)
        }

        let tlsOptions = NWProtocolTLS.Options()
        let securityOptions = tlsOptions.securityProtocolOptions

        sec_protocol_options_set_local_identity(securityOptions, localIdentity)
        sec_protocol_options_set_min_tls_protocol_version(securityOptions, .TLSv12)
        sec_protocol_options_set_peer_authentication_required(securityOptions, true)

        let verifyQueue = DispatchQueue(
            label: "xyz.flux3tor.loom.identity.pairingInitiatorVerify"
        )

        sec_protocol_options_set_verify_block(
            securityOptions,
            { _, trust, completion in
                let secTrust = sec_trust_copy_ref(trust).takeRetainedValue()
                guard SecTrustGetCertificateCount(secTrust) > 0,
                      let peerCert = SecTrustGetCertificateAtIndex(secTrust, 0) else {
                    completion(false)
                    return
                }

                let peerFingerprint = self.certificateFingerprint(peerCert)
                onPeerFingerprint(peerFingerprint)
                // Accept any peer during pairing initiation; the application layer
                // verifies the fingerprint before pinning trust.
                completion(true)
            },
            verifyQueue
        )

        let tcpOptions = NWProtocolTCP.Options()
        tcpOptions.noDelay = true

        return NWParameters(tls: tlsOptions, tcp: tcpOptions)
    }

    /// Returns `NWParameters` for a listener that accepts pairing connections
    /// from any peer during pairing mode. The verify block accepts any peer
    /// certificate and reports its fingerprint via `onPeerFingerprint`; the
    /// application layer verifies the pairing token and fingerprint before
    /// pinning trust. Normal sync connections continue to use the fail-closed
    /// `makeTLSParameters()`.
    func makePairingListenerTLSParameters(
        onPeerFingerprint: @escaping @Sendable (String) -> Void
    ) throws -> NWParameters {
        let identityRef = try queue.sync { try loadSecIdentity() }

        guard let localIdentity = sec_identity_create(identityRef) else {
            throw DeviceIdentityError.identityCreationFailed(-1)
        }

        let tlsOptions = NWProtocolTLS.Options()
        let securityOptions = tlsOptions.securityProtocolOptions

        sec_protocol_options_set_local_identity(securityOptions, localIdentity)
        sec_protocol_options_set_min_tls_protocol_version(securityOptions, .TLSv12)
        sec_protocol_options_set_peer_authentication_required(securityOptions, true)

        let verifyQueue = DispatchQueue(
            label: "xyz.flux3tor.loom.identity.pairingListenerVerify"
        )

        sec_protocol_options_set_verify_block(
            securityOptions,
            { _, trust, completion in
                let secTrust = sec_trust_copy_ref(trust).takeRetainedValue()
                guard SecTrustGetCertificateCount(secTrust) > 0,
                      let peerCert = SecTrustGetCertificateAtIndex(secTrust, 0) else {
                    completion(false)
                    return
                }

                let peerFingerprint = self.certificateFingerprint(peerCert)
                onPeerFingerprint(peerFingerprint)
                // Accept any peer during pairing mode; the application layer
                // verifies the pairing token and fingerprint before pinning.
                completion(true)
            },
            verifyQueue
        )

        let tcpOptions = NWProtocolTCP.Options()
        tcpOptions.noDelay = true

        return NWParameters(tls: tlsOptions, tcp: tcpOptions)
    }

    /// Returns `NWParameters` for bootstrapping a new pairing. Presents the local
    /// identity (mutual TLS) and trusts only the single `expectedFingerprint` —
    /// no other peer is accepted. This is narrow, time-bounded trust for the
    /// pairing handshake; it is deliberately NOT permissive.
    func makePairingTLSParameters(expectedFingerprint: String) throws -> NWParameters {
        let identityRef = try queue.sync { try loadSecIdentity() }

        guard let localIdentity = sec_identity_create(identityRef) else {
            throw DeviceIdentityError.identityCreationFailed(-1)
        }

        let expected = try DeviceIdentity.normalizeFingerprint(expectedFingerprint)

        let tlsOptions = NWProtocolTLS.Options()
        let securityOptions = tlsOptions.securityProtocolOptions

        sec_protocol_options_set_local_identity(securityOptions, localIdentity)
        sec_protocol_options_set_min_tls_protocol_version(securityOptions, .TLSv12)
        sec_protocol_options_set_peer_authentication_required(securityOptions, true)

        let verifyQueue = DispatchQueue(
            label: "xyz.flux3tor.loom.identity.pairingVerify"
        )

        sec_protocol_options_set_verify_block(
            securityOptions,
            { _, trust, completion in
                let secTrust = sec_trust_copy_ref(trust).takeRetainedValue()
                guard SecTrustGetCertificateCount(secTrust) > 0,
                      let peerCert = SecTrustGetCertificateAtIndex(secTrust, 0) else {
                    completion(false)
                    return
                }

                let peerFingerprint = DeviceIdentity.shared.certificateFingerprint(peerCert)
                completion(peerFingerprint == expected)
            },
            verifyQueue
        )

        let tcpOptions = NWProtocolTCP.Options()
        tcpOptions.noDelay = true

        return NWParameters(tls: tlsOptions, tcp: tcpOptions)
    }

    // MARK: - Private

    private func loadExistingIdentity() throws -> String? {
        guard let identity = try findIdentity() else { return nil }
        var certificate: SecCertificate?
        let status = SecIdentityCopyCertificate(identity, &certificate)
        guard status == errSecSuccess, let certificate else {
            throw DeviceIdentityError.identityNotFound(status)
        }
        return certificateFingerprint(certificate)
    }

    private func findIdentity() throws -> SecIdentity? {
        let certQuery: [String: Any] = [
            kSecClass as String: kSecClassCertificate,
            kSecAttrLabel as String: certTag,
            kSecReturnRef as String: true,
            kSecMatchLimit as String: kSecMatchLimitOne
        ]
        var result: CFTypeRef?
        let status = SecItemCopyMatching(certQuery as CFDictionary, &result)
        if status == errSecSuccess, let result {
            guard CFGetTypeID(result) == SecCertificateGetTypeID() else {
                throw DeviceIdentityError.identityNotFound(errSecParam)
            }
            let certificate = unsafeDowncast(result, to: SecCertificate.self)
            var identity: SecIdentity?
            let identityStatus = SecIdentityCreateWithCertificate(nil, certificate, &identity)
            guard identityStatus == errSecSuccess, let identity else {
                throw DeviceIdentityError.identityNotFound(identityStatus)
            }
            return identity
        }
        guard status == errSecItemNotFound else {
            throw DeviceIdentityError.identityNotFound(status)
        }
        let legacyQuery: [String: Any] = [
            kSecClass as String: kSecClassIdentity,
            kSecAttrApplicationTag as String: certTag.data(using: .utf8)!,
            kSecAttrAccessGroup as String: accessGroup,
            kSecReturnRef as String: true,
            kSecMatchLimit as String: kSecMatchLimitOne
        ]
        result = nil
        let legacyStatus = SecItemCopyMatching(legacyQuery as CFDictionary, &result)
        if legacyStatus == errSecSuccess, let result {
            guard CFGetTypeID(result) == SecIdentityGetTypeID() else {
                throw DeviceIdentityError.identityNotFound(errSecParam)
            }
            return unsafeDowncast(result, to: SecIdentity.self)
        }
        if legacyStatus == errSecItemNotFound || legacyStatus == errSecParam || legacyStatus == errSecMissingEntitlement {
            return nil
        }
        throw DeviceIdentityError.identityNotFound(legacyStatus)
    }

    private func generateIdentity() throws {
        let keyQuery: [String: Any] = [
            kSecClass as String: kSecClassKey,
            kSecAttrApplicationTag as String: Data(keyTag.utf8),
            kSecAttrKeyClass as String: kSecAttrKeyClassPrivate,
            kSecReturnRef as String: true,
            kSecMatchLimit as String: kSecMatchLimitOne
        ]
        var existing: CFTypeRef?
        let status = SecItemCopyMatching(keyQuery as CFDictionary, &existing)
        let privateKey: SecKey
        if status == errSecSuccess, let existing {
            guard CFGetTypeID(existing) == SecKeyGetTypeID() else {
                throw DeviceIdentityError.keyGenerationFailed(errSecParam)
            }
            privateKey = unsafeDowncast(existing, to: SecKey.self)
        } else if status == errSecItemNotFound {
            let keyParams: [String: Any] = [
                kSecAttrKeyType as String: kSecAttrKeyTypeECSECPrimeRandom,
                kSecAttrKeySizeInBits as String: 256,
                kSecPrivateKeyAttrs as String: [
                    kSecAttrIsPermanent as String: true,
                    kSecAttrApplicationTag as String: Data(keyTag.utf8),
                    kSecAttrLabel as String: keyTag
                ]
            ]
            var error: Unmanaged<CFError>?
            guard let generated = SecKeyCreateRandomKey(keyParams as CFDictionary, &error) else {
                throw DeviceIdentityError.keyGenerationFailed(OSStatus(error.map { CFErrorGetCode($0.takeRetainedValue()) } ?? -1))
            }
            privateKey = generated
        } else {
            throw DeviceIdentityError.keyGenerationFailed(status)
        }
        guard let publicKey = SecKeyCopyPublicKey(privateKey) else {
            throw DeviceIdentityError.keyGenerationFailed(-1)
        }
        let certData = try createSelfSignedCertificate(privateKey: privateKey, publicKey: publicKey)
        guard let certificate = SecCertificateCreateWithData(nil, certData as CFData) else {
            throw DeviceIdentityError.certificateCreationFailed("Invalid certificate DER")
        }
        let certQuery: [String: Any] = [
            kSecClass as String: kSecClassCertificate,
            kSecAttrLabel as String: certTag,
            kSecValueRef as String: certificate
        ]
        let addStatus = SecItemAdd(certQuery as CFDictionary, nil)
        guard addStatus == errSecSuccess || addStatus == errSecDuplicateItem else {
            throw DeviceIdentityError.keychainSaveFailed(addStatus)
        }
        guard let fingerprint = try loadExistingIdentity() else {
            throw DeviceIdentityError.identityNotFound(errSecItemNotFound)
        }
        self._fingerprint = fingerprint
    }

    private func deleteIdentityFromKeychain() {
        let certQuery: [String: Any] = [
            kSecClass as String: kSecClassCertificate,
            kSecAttrLabel as String: certTag
        ]
        SecItemDelete(certQuery as CFDictionary)
        let legacyCertQuery: [String: Any] = [
            kSecClass as String: kSecClassCertificate,
            kSecAttrApplicationTag as String: Data(certTag.utf8),
            kSecAttrAccessGroup as String: accessGroup
        ]
        SecItemDelete(legacyCertQuery as CFDictionary)
        let keyQuery: [String: Any] = [
            kSecClass as String: kSecClassKey,
            kSecAttrApplicationTag as String: Data(keyTag.utf8),
            kSecAttrKeyClass as String: kSecAttrKeyClassPrivate
        ]
        SecItemDelete(keyQuery as CFDictionary)
    }

    private func loadSecIdentity() throws -> SecIdentity {
        guard let identity = try findIdentity() else {
            throw DeviceIdentityError.identityNotFound(errSecItemNotFound)
        }
        return identity
    }

    private func loadTrustedPeers() {
        guard let data = UserDefaults.standard.data(forKey: peerPinsKey),
              let pins = try? JSONDecoder().decode([String].self, from: data) else {
            return
        }
        self._trustedPeers = Set(pins)
    }

    private func persistTrustedPeers() {
        if let data = try? JSONEncoder().encode(Array(_trustedPeers)) {
            UserDefaults.standard.set(data, forKey: peerPinsKey)
        }
    }

    // MARK: - Helpers

    public static func normalizeFingerprint(_ fingerprint: String) throws -> String {
        let cleaned = fingerprint
            .replacingOccurrences(of: ":", with: "")
            .replacingOccurrences(of: "-", with: "")
            .replacingOccurrences(of: " ", with: "")
            .lowercased()

        guard cleaned.count == 64 else {
            throw DeviceIdentityError.invalidFingerprint(fingerprint)
        }

        guard cleaned.allSatisfy({ $0.isHexDigit }) else {
            throw DeviceIdentityError.invalidFingerprint(fingerprint)
        }

        return cleaned
    }

    public static func formatFingerprint(_ hex: String) -> String {
        let cleaned = hex.replacingOccurrences(of: ":", with: "").lowercased()
        guard cleaned.count == 64 else { return cleaned }
        return stride(from: 0, to: cleaned.count, by: 2)
            .map { String(cleaned.dropFirst($0).prefix(2)) }
            .joined(separator: ":")
    }

    private func certificateFingerprint(_ certificate: SecCertificate) -> String {
        let certData = SecCertificateCopyData(certificate) as Data
        let hash = SHA256.hash(data: certData)
        return hash.compactMap { String(format: "%02x", $0) }.joined()
    }

    private func createSelfSignedCertificate(
        privateKey: SecKey,
        publicKey: SecKey
    ) throws -> Data {
        let serialNumber = try Self.randomSerialNumber()
        let subject = Self.distinguishedName()
        let now = Date()
        let calendar = Calendar.current
        guard let notAfter = calendar.date(byAdding: .year, value: 10, to: now) else {
            throw DeviceIdentityError.certificateCreationFailed("Invalid validity date")
        }

        let tbs = try Self.buildTBSCertificate(
            serialNumber: serialNumber,
            subject: subject,
            issuer: subject,
            notBefore: now,
            notAfter: notAfter,
            publicKey: publicKey
        )

        var error: Unmanaged<CFError>?
        guard let signature = SecKeyCreateSignature(
            privateKey,
            .ecdsaSignatureMessageX962SHA256,
            tbs as CFData,
            &error
        ) as Data? else {
            let signingError: OSStatus = OSStatus(
                error.map { CFErrorGetCode($0.takeRetainedValue()) } ?? -1
            )
            throw DeviceIdentityError.certificateCreationFailed(
                "Signing failed: \(signingError)"
            )
        }

        return Self.buildCertificate(tbs: tbs, signature: signature)
    }

    // MARK: - X.509 DER construction

    private static func randomSerialNumber() throws -> Data {
        var bytes = [UInt8](repeating: 0, count: 20)
        guard SecRandomCopyBytes(kSecRandomDefault, bytes.count, &bytes) == errSecSuccess else {
            throw DeviceIdentityError.certificateCreationFailed("Random serial generation failed")
        }
        bytes[0] = (bytes[0] & 0x7f) | 1
        return Data(bytes)
    }

    private static func distinguishedName() -> Data {
        let der = DERBuilder()
        der.beginSequence() // Sequence
        der.beginSet()
        der.beginSequence() // Sequence (AttributeTypeAndValue)
        der.writeObjectIdentifier("2.5.4.3") // CN
        der.writePrintableString("loom")
        der.endSequence()
        der.endSequence()
        der.endSequence()
        return der.data()
    }

    private static func buildTBSCertificate(
        serialNumber: Data,
        subject: Data,
        issuer: Data,
        notBefore: Date,
        notAfter: Date,
        publicKey: SecKey
    ) throws -> Data {
        let der = DERBuilder()
        der.beginSequence()

        // version [0] EXPLICIT v3
        der.beginContextConstructed(tag: 0)
        der.writeInteger(2)
        der.endConstructed()

        // serialNumber
        der.writeInteger(serialNumber)

        // signature AlgorithmIdentifier (ecdsa-with-SHA256)
        der.beginSequence()
        der.writeObjectIdentifier("1.2.840.10045.4.3.2")
        der.endSequence()

        // issuer
        der.writeRaw(subject)

        // validity
        der.beginSequence()
        der.writeUTCTime(notBefore)
        der.writeUTCTime(notAfter)
        der.endSequence()

        // subject
        der.writeRaw(subject)

        // subjectPublicKeyInfo
        der.beginSequence()
        der.beginSequence() // AlgorithmIdentifier
        der.writeObjectIdentifier("1.2.840.10045.2.1") // EC public key algorithm (id-ecPublicKey)
        der.writeObjectIdentifier("1.2.840.10045.3.1.7") // named curve prime256v1 (parameters)
        der.endSequence() // AlgorithmIdentifier

        let publicKeyData = publicKeyRepresentation(publicKey)
        der.writeBitString(publicKeyData)
        der.endSequence() // SubjectPublicKeyInfo

        der.endSequence()
        return der.data()
    }

    private static func publicKeyRepresentation(_ publicKey: SecKey) -> Data {
        var error: Unmanaged<CFError>?
        guard let data = SecKeyCopyExternalRepresentation(publicKey, &error) as Data? else {
            return Data()
        }
        return data
    }

    private static func buildCertificate(tbs: Data, signature: Data) -> Data {
        let der = DERBuilder()
        der.beginSequence()
        der.writeRaw(tbs)

        der.beginSequence()
        der.writeObjectIdentifier("1.2.840.10045.4.3.2")
        der.endSequence()

        der.writeBitString(signature)
        der.endSequence()
        return der.data()
    }
}

final class DERBuilder {
    private var bytes = [UInt8]()
    private var lengthOffsets = [Int]()

    func beginSequence() {
        writeByte(0x30)
        writePlaceholderLength()
    }

    func beginSet() {
        writeByte(0x31)
        writePlaceholderLength()
    }

    func beginContextConstructed(tag: UInt8) {
        writeByte(0xA0 | tag)
        writePlaceholderLength()
    }

    func endConstructed() {
        updateLastLength()
    }

    func endSequence() {
        updateLastLength()
    }

    func writeRaw(_ data: Data) {
        bytes.append(contentsOf: data)
    }

    func writeInteger(_ value: Int) {
        writeByte(0x02)
        var magnitude = value
        var byteCount = 1
        while magnitude > 0xFF {
            magnitude >>= 8
            byteCount += 1
        }
        writeByte(UInt8(byteCount))
        for i in stride(from: byteCount - 1, through: 0, by: -1) {
            bytes.append(UInt8((value >> (i * 8)) & 0xFF))
        }
    }

    func writeInteger(_ data: Data) {
        writeByte(0x02)
        var trimmed = data
        while trimmed.first == 0, trimmed.count > 1 {
            trimmed.removeFirst()
        }
        if (trimmed.first ?? 0) & 0x80 != 0 {
            trimmed = Data([0x00]) + trimmed
        }
        writeByte(UInt8(trimmed.count))
        bytes.append(contentsOf: trimmed)
    }

    func writeObjectIdentifier(_ oid: String) {
        let parts = oid.split(separator: ".").compactMap { Int($0) }
        guard parts.count >= 2 else { return }

        var encoded = [UInt8]()
        encoded.append(UInt8(parts[0] * 40 + parts[1]))
        for part in parts.dropFirst(2) {
            encoded.append(contentsOf: encodeOIDPart(part))
        }

        writeByte(0x06)
        writeByte(UInt8(encoded.count))
        bytes.append(contentsOf: encoded)
    }

    func writePrintableString(_ value: String) {
        guard let data = value.data(using: .ascii) else { return }
        writeByte(0x13)
        writeByte(UInt8(data.count))
        bytes.append(contentsOf: data)
    }

    func writeUTCTime(_ date: Date) {
        let formatter = DateFormatter()
        formatter.dateFormat = "yyMMddHHmmssZ"
        formatter.timeZone = TimeZone(secondsFromGMT: 0)
        let string = formatter.string(from: date)
        guard let data = string.data(using: .ascii) else { return }
        writeByte(0x17)
        writeByte(UInt8(data.count))
        bytes.append(contentsOf: data)
    }

    func writeBitString(_ data: Data) {
        writeByte(0x03)
        writeByte(UInt8(1 + data.count))
        writeByte(0x00)
        bytes.append(contentsOf: data)
    }

    func data() -> Data {
        precondition(lengthOffsets.isEmpty)
        return Data(bytes)
    }

    // MARK: - Private

    private func writePlaceholderLength() {
        lengthOffsets.append(bytes.count)
        bytes.append(0)
    }

    private func updateLastLength() {
        guard let offset = lengthOffsets.popLast() else { return }
        let count = bytes.count - offset - 1
        if count < 128 {
            bytes[offset] = UInt8(count)
        } else {
            let lengthBytes = variableLengthInteger(count)
            bytes[offset] = 0x80 | UInt8(lengthBytes.count)
            bytes.insert(contentsOf: lengthBytes, at: offset + 1)
        }
    }

    private func writeByte(_ value: UInt8) {
        bytes.append(value)
    }

    private func variableLengthInteger(_ value: Int) -> [UInt8] {
        var result = [UInt8]()
        var temp = value
        while temp > 0 {
            result.insert(UInt8(temp & 0xFF), at: 0)
            temp >>= 8
        }
        return result
    }

    private func encodeOIDPart(_ value: Int) -> [UInt8] {
        if value < 128 {
            return [UInt8(value)]
        }
        var result = [UInt8]()
        var temp = value
        while temp > 0 {
            result.insert(UInt8((temp & 0x7F) | 0x80), at: 0)
            temp >>= 7
        }
        result[result.count - 1] &= 0x7F
        return result
    }
}
