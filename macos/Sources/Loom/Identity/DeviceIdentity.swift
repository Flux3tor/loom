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
        queue.async(flags: .barrier) {
            self._trustedPeers.insert(normalized)
            self.persistTrustedPeers()
        }
    }

    func removeTrustedPeer(_ fingerprint: String) throws {
        let normalized = try DeviceIdentity.normalizeFingerprint(fingerprint)
        queue.async(flags: .barrier) {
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

        sec_protocol_options_set_verify_block(
            securityOptions,
            { _, trust, completion in
                let secTrust = unsafeBitCast(trust, to: SecTrust.self)
                guard SecTrustGetCertificateCount(secTrust) > 0,
                      let peerCert = SecTrustGetCertificateAtIndex(secTrust, 0) else {
                    completion(false)
                    return
                }

                let peerFingerprint = self.certificateFingerprint(peerCert)
                let isTrusted = DeviceIdentity.shared.isTrusted(peerFingerprint)

                completion(isTrusted)
            },
            queue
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

        sec_protocol_options_set_verify_block(
            securityOptions,
            { _, trust, completion in
                let secTrust = unsafeBitCast(trust, to: SecTrust.self)
                guard SecTrustGetCertificateCount(secTrust) > 0,
                      let peerCert = SecTrustGetCertificateAtIndex(secTrust, 0) else {
                    completion(false)
                    return
                }

                let peerFingerprint = DeviceIdentity.shared.certificateFingerprint(peerCert)
                completion(peerFingerprint == expected)
            },
            queue
        )

        let tcpOptions = NWProtocolTCP.Options()
        tcpOptions.noDelay = true

        return NWParameters(tls: tlsOptions, tcp: tcpOptions)
    }

    // MARK: - Private

    private func loadExistingIdentity() throws -> String? {
        let query: [String: Any] = [
            kSecClass as String: kSecClassCertificate,
            kSecAttrApplicationTag as String: certTag.data(using: .utf8)!,
            kSecReturnRef as String: true,
            kSecMatchLimit as String: kSecMatchLimitOne
        ]

        var result: CFTypeRef?
        let status = SecItemCopyMatching(query as CFDictionary, &result)

        if status == errSecItemNotFound {
            return nil
        }
        guard status == errSecSuccess,
              let certificate = result.map({ unsafeDowncast($0, to: SecCertificate.self) }) else {
            throw DeviceIdentityError.identityNotFound(status)
        }

        self._fingerprint = certificateFingerprint(certificate)
        return self._fingerprint
    }

    private func generateIdentity() throws {
        let keyParams: [String: Any] = [
            kSecAttrKeyType as String: kSecAttrKeyTypeECSECPrimeRandom,
            kSecAttrKeySizeInBits as String: 256,
            kSecPrivateKeyAttrs as String: [
                kSecAttrIsPermanent as String: true,
                kSecAttrApplicationTag as String: keyTag.data(using: .utf8)!,
                kSecAttrAccessible as String: kSecAttrAccessibleWhenUnlockedThisDeviceOnly
            ]
        ]

        var error: Unmanaged<CFError>?
        guard let privateKey = SecKeyCreateRandomKey(keyParams as CFDictionary, &error) else {
            throw DeviceIdentityError.keyGenerationFailed(
                OSStatus(error.map { CFErrorGetCode($0.takeRetainedValue()) } ?? -1)
            )
        }

        guard let publicKey = SecKeyCopyPublicKey(privateKey) else {
            throw DeviceIdentityError.keyGenerationFailed(-1)
        }

        let certData = try createSelfSignedCertificate(
            privateKey: privateKey,
            publicKey: publicKey
        )

        guard let certificate = SecCertificateCreateWithData(nil, certData as CFData) else {
            throw DeviceIdentityError.certificateCreationFailed(
                "Could not create SecCertificate from DER"
            )
        }

        let certQuery: [String: Any] = [
            kSecClass as String: kSecClassCertificate,
            kSecAttrApplicationTag as String: certTag.data(using: .utf8)!,
            kSecValueData as String: certData,
            kSecAttrAccessible as String: kSecAttrAccessibleWhenUnlockedThisDeviceOnly
        ]

        let addStatus = SecItemAdd(certQuery as CFDictionary, nil)
        guard addStatus == errSecSuccess || addStatus == errSecDuplicateItem else {
            throw DeviceIdentityError.keychainSaveFailed(addStatus)
        }

        self._fingerprint = certificateFingerprint(certificate)
    }

    private func deleteIdentityFromKeychain() {
        let certQuery: [String: Any] = [
            kSecClass as String: kSecClassCertificate,
            kSecAttrApplicationTag as String: certTag.data(using: .utf8)!
        ]
        SecItemDelete(certQuery as CFDictionary)

        let keyQuery: [String: Any] = [
            kSecClass as String: kSecClassKey,
            kSecAttrApplicationTag as String: keyTag.data(using: .utf8)!
        ]
        SecItemDelete(keyQuery as CFDictionary)
    }

    private func loadSecIdentity() throws -> SecIdentity {
        let query: [String: Any] = [
            kSecClass as String: kSecClassCertificate,
            kSecAttrApplicationTag as String: certTag.data(using: .utf8)!,
            kSecReturnRef as String: true,
            kSecMatchLimit as String: kSecMatchLimitOne
        ]

        var result: CFTypeRef?
        let status = SecItemCopyMatching(query as CFDictionary, &result)

        guard status == errSecSuccess,
              let certificate = result.map({ unsafeDowncast($0, to: SecCertificate.self) }) else {
            throw DeviceIdentityError.identityNotFound(status)
        }

        var identity: SecIdentity?
        let identityStatus = SecIdentityCreateWithCertificate(
            nil,
            certificate,
            &identity
        )

        guard identityStatus == errSecSuccess, let identityRef = identity else {
            throw DeviceIdentityError.identityCreationFailed(identityStatus)
        }

        return identityRef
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
        let serialNumber = Self.randomSerialNumber()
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

    private static func randomSerialNumber() -> Data {
        var bytes = [UInt8](repeating: 0, count: 20)
        _ = SecRandomCopyBytes(kSecRandomDefault, bytes.count, &bytes)
        return Data(bytes)
    }

    private static func distinguishedName() -> Data {
        let der = DERBuilder()
        der.beginSequence() // Sequence
        der.beginSequence() // Set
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
        der.writeObjectIdentifier("1.2.840.10045.2.1") // EC public key
        der.beginSequence() // named curve prime256v1
        der.writeObjectIdentifier("1.2.840.10045.3.1.7")
        der.endSequence()

        let publicKeyData = publicKeyRepresentation(publicKey)
        der.writeBitString(publicKeyData)
        der.endSequence()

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

private final class DERBuilder {
    private var bytes = [UInt8]()

    func beginSequence() {
        writeByte(0x30)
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
        updateLastLength()
        return Data(bytes)
    }

    // MARK: - Private

    private func writePlaceholderLength() {
        bytes.append(0x00) // placeholder, fixed in updateLastLength
    }

    private func updateLastLength() {
        guard bytes.count > 1 else { return }
        let contentLength = bytes.count - 2
        if contentLength < 128 {
            bytes[bytes.count - 2] = UInt8(contentLength)
        } else {
            let lengthBytes = variableLengthInteger(contentLength)
            bytes[bytes.count - 2] = 0x80 | UInt8(lengthBytes.count)
            bytes.insert(contentsOf: lengthBytes, at: bytes.count - 1)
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
