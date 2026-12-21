import Foundation
import Security
import Network

enum TLSIdentityError: LocalizedError {
    case certificateNotFound(OSStatus)
    case identityNotFound(OSStatus)
    case conversionFailed

    var errorDescription: String? {
        switch self {
        case .certificateNotFound(let status):
            return "TLS certificate not found (\(status))"

        case .identityNotFound(let status):
            return "TLS identity not found (\(status))"

        case .conversionFailed:
            return "Could not create TLS identity"
        }
    }
}

enum TLSIdentity {

    static func makeParameters() throws -> NWParameters {

        let query: [String: Any] = [
            kSecClass as String: kSecClassCertificate,
            kSecAttrLabel as String: "loom-local-dev",
            kSecReturnRef as String: true,
            kSecMatchLimit as String: kSecMatchLimitOne
        ]

        var result: CFTypeRef?

        let status = SecItemCopyMatching(
            query as CFDictionary,
            &result
        )

        guard status == errSecSuccess,
              let result else {
            throw TLSIdentityError.certificateNotFound(
                status
            )
        }

        let certificate = result as! SecCertificate

        var identity: SecIdentity?

        let identityStatus = SecIdentityCreateWithCertificate(
            nil,
            certificate,
            &identity
        )

        guard identityStatus == errSecSuccess,
              let identity else {
            throw TLSIdentityError.identityNotFound(
                identityStatus
            )
        }

        guard let localIdentity = sec_identity_create(identity) else {
            throw TLSIdentityError.conversionFailed
        }

        let tlsOptions = NWProtocolTLS.Options()

        let options = tlsOptions.securityProtocolOptions

        sec_protocol_options_set_min_tls_protocol_version(
            options,
            .TLSv12
        )

        sec_protocol_options_set_local_identity(
            options,
            localIdentity
        )

        let tcpOptions = NWProtocolTCP.Options()
        tcpOptions.noDelay = true

        return NWParameters(
            tls: tlsOptions,
            tcp: tcpOptions
        )
    }
}
