import Foundation

/// A discovered or paired peer device.
struct Device: Sendable, Equatable {
    let name: String
    let addresses: [String]
    let port: UInt16

    var isResolved: Bool {
        !addresses.isEmpty && port > 0
    }
}
