import Foundation

/// A discovered or paired peer device.
public struct Device: Sendable, Equatable {
    public let name: String
    public let addresses: [String]
    public let port: UInt16
    public let peerFingerprint: String?

    public init(name: String, addresses: [String], port: UInt16, peerFingerprint: String? = nil) {
        self.name = name
        self.addresses = addresses
        self.port = port
        self.peerFingerprint = peerFingerprint
    }

    public var isResolved: Bool {
        !addresses.isEmpty && port > 0
    }
}
