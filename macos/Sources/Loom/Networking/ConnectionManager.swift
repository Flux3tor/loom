import Foundation
import Network
import os

/// Abstraction over sending a single protocol message to a peer. Implemented by
/// `ConnectionManager` in production and by fakes in tests.
public protocol ClipboardSending {
    func send(to device: Device, message: LoomMessage) async -> Bool
}

public final class ConnectionManager: Sendable, ClipboardSending {

    private let queue = DispatchQueue(
        label: "xyz.flux3tor.loom.connection"
    )

    /// Local device name advertised in `hello` frames.
    private let localName = Host.current().localizedName ?? "Mac"

    /// Capabilities this device advertises during pairing/hello.
    private let capabilities = ["clipboard", "notification"]

    /// Timeout for connection attempts (seconds).
    private let connectTimeout: TimeInterval = 5

    public init() {}

    /// Callback for incoming clipboard messages from peers.
    ///
    /// Set once during setup (before any connections are active). Access is
    /// serialized through `clipboardReceivedLock` so the `Sendable` conformance
    /// is sound without `unsafe` annotations.
    private let clipboardReceivedLock = OSAllocatedUnfairLock<(@Sendable (String) -> Void)?>(
        initialState: nil
    )

    public var onClipboardReceived: (@Sendable (String) -> Void)? {
        get { clipboardReceivedLock.withLock { $0 } }
        set { clipboardReceivedLock.withLock { $0 = newValue } }
    }

    /// Callback for incoming notification messages from peers.
    ///
    /// Set once during setup. Access is serialized through `notificationReceivedLock`
    /// so the `Sendable` conformance is sound without `unsafe` annotations.
    private let notificationReceivedLock = OSAllocatedUnfairLock<(@Sendable (LoomMessage) -> Void)?>(
        initialState: nil
    )

    public var onNotificationReceived: (@Sendable (LoomMessage) -> Void)? {
        get { notificationReceivedLock.withLock { $0 } }
        set { notificationReceivedLock.withLock { $0 = newValue } }
    }

    /// Sends a single protocol message to a peer over a fresh mutual-TLS connection.
    /// Used for clipboard, notification, and other one-way data messages after pairing.
    ///
    /// - Parameters:
    ///   - device: The resolved peer device (addresses + port).
    ///   - message: The message to send.
    /// - Returns: `true` if the message was sent successfully.
    public func send(to device: Device, message: LoomMessage) async -> Bool {
        guard device.isResolved else {
            print("[loom] Cannot send to unresolved device: \(device.name)")
            return false
        }

        let params: NWParameters
        do {
            params = try DeviceIdentity.shared.makeTLSParameters()
        } catch {
            print("[loom] Failed to create TLS parameters: \(error)")
            return false
        }

        return await withCheckedContinuation { continuation in
            let completed = OSAllocatedUnfairLock(initialState: false)

            let connection = NWConnection(
                host: NWEndpoint.Host(device.addresses.first ?? ""),
                port: NWEndpoint.Port(rawValue: device.port)!,
                using: params
            )

            connection.stateUpdateHandler = { state in
                switch state {
                case .ready:
                    if !completed.withLock({ $0 }) {
                        completed.withLock { $0 = true }
                        do {
                            let frame = try LoomFrameEncoder.encode(message)
                            connection.send(
                                content: frame,
                                completion: .contentProcessed { error in
                                    connection.cancel()
                                    continuation.resume(returning: error == nil)
                                }
                            )
                        } catch {
                            connection.cancel()
                            continuation.resume(returning: false)
                        }
                    }

                case .failed(let error):
                    if !completed.withLock({ $0 }) {
                        completed.withLock { $0 = true }
                        print("[loom] Send connection failed: \(error)")
                        continuation.resume(returning: false)
                    }

                case .cancelled:
                    if !completed.withLock({ $0 }) {
                        completed.withLock { $0 = true }
                        continuation.resume(returning: false)
                    }

                default:
                    break
                }
            }

            connection.start(queue: queue)

            // Timeout
            queue.asyncAfter(deadline: .now() + connectTimeout) {
                if !completed.withLock({ $0 }) {
                    completed.withLock { $0 = true }
                    connection.cancel()
                    continuation.resume(returning: false)
                }
            }
        }
    }

    func accept(_ connection: NWConnection) {
        connection.stateUpdateHandler = { state in
            switch state {
            case .ready:
                print("[loom] Client connected")

            case .failed(let error):
                print("[loom] Connection failed: \(error)")
                connection.cancel()

            case .cancelled:
                print("[loom] Client disconnected")

            default:
                break
            }
        }

        connection.start(queue: queue)

        let decoder = LoomFrameDecoder()
        pump(connection: connection, decoder: decoder)
    }

    /// Initiates an outgoing pairing connection to a discovered peer.
    ///
    /// Establishes a mutual-TLS connection whose trust manager accepts only the
    /// single `expectedPeerFingerprint` — narrow, non-permissive trust for the
    /// pairing handshake. Performs a `hello` exchange so both sides complete
    /// capability negotiation.
    ///
    /// - Parameters:
    ///   - host: The peer's hostname or IP address.
    ///   - port: The peer's port.
    ///   - expectedPeerFingerprint: The peer's expected certificate fingerprint.
    /// - Returns: `true` if the pairing handshake completed successfully.
    public func pair(
        host: String,
        port: UInt16,
        expectedPeerFingerprint: String
    ) async -> Bool {
        let params: NWParameters
        do {
            params = try DeviceIdentity.shared.makePairingTLSParameters(
                expectedFingerprint: expectedPeerFingerprint
            )
        } catch {
            print("[loom] Failed to create pairing TLS parameters: \(error)")
            return false
        }

        let connection = NWConnection(
            host: NWEndpoint.Host(host),
            port: NWEndpoint.Port(rawValue: port)!,
            using: params
        )

        return await withCheckedContinuation { continuation in
            let completed = OSAllocatedUnfairLock(initialState: false)

            connection.stateUpdateHandler = { state in
                switch state {
                case .ready:
                    if !completed.withLock({ $0 }) {
                        completed.withLock { $0 = true }
                        self.sendHello(on: connection) { success in
                            continuation.resume(returning: success)
                        }
                    }

                case .failed(let error):
                    if !completed.withLock({ $0 }) {
                        completed.withLock { $0 = true }
                        print("[loom] Pairing connection failed: \(error)")
                        continuation.resume(returning: false)
                    }

                case .cancelled:
                    if !completed.withLock({ $0 }) {
                        completed.withLock { $0 = true }
                        continuation.resume(returning: false)
                    }

                default:
                    break
                }
            }

            connection.start(queue: queue)

            // Timeout
            queue.asyncAfter(deadline: .now() + connectTimeout) {
                if !completed.withLock({ $0 }) {
                    completed.withLock { $0 = true }
                    connection.cancel()
                    continuation.resume(returning: false)
                }
            }
        }
    }

    private func sendHello(
        on connection: NWConnection,
        completion: @escaping @Sendable (Bool) -> Void
    ) {
        do {
            let frame = try LoomFrameEncoder.encode(
                LoomMessage.hello(name: localName, capabilities: capabilities)
            )
            connection.send(
                content: frame,
                completion: .contentProcessed { error in
                    if let error {
                        print("[loom] Send hello error: \(error)")
                        completion(false)
                    } else {
                        completion(true)
                    }
                }
            )
        } catch {
            print("[loom] Encode hello error: \(error)")
            completion(false)
        }
    }

    private func pump(connection: NWConnection, decoder: LoomFrameDecoder) {
        connection.receive(
            minimumIncompleteLength: 1,
            maximumLength: 65536
        ) { [weak self] data, _, isComplete, error in
            guard let self else { return }

            if let error {
                print("[loom] Receive error: \(error)")
                connection.cancel()
                return
            }

            if let data, !data.isEmpty {
                do {
                    try decoder.receive(data) { [weak self] message in
                        self?.handle(message, on: connection)
                    }
                } catch {
                    print("[loom] Decode error: \(error)")
                    connection.cancel()
                    return
                }
            }

            if isComplete {
                connection.cancel()
                return
            }

            self.pump(connection: connection, decoder: decoder)
        }
    }

    private func handle(_ message: LoomMessage, on connection: NWConnection) {
        print("[loom] Received \(message.type)")

        switch message {
        case .hello:
            // Echo our own hello so both sides complete capability negotiation.
            send(.hello(name: localName, capabilities: capabilities), to: connection)

        case .ping:
            send(.pong, to: connection)

        case .pong:
            break

        case let .clipboard(_, text, _):
            // Inbound clipboard content from a paired peer — route to the UI layer.
            onClipboardReceived?(text)

        case let .notification(id, app, title, body, timestamp):
            // Inbound notification from a paired peer — route to the UI layer for display.
            onNotificationReceived?(.notification(id: id, app: app, title: title, body: body, timestamp: timestamp))

        case let .notificationRemoved(id):
            // Inbound dismissal from a paired peer — route to the UI layer.
            onNotificationReceived?(.notificationRemoved(id: id))
        }
    }

    private func send(_ message: LoomMessage, to connection: NWConnection) {
        do {
            let frame = try LoomFrameEncoder.encode(message)
            connection.send(
                content: frame,
                completion: .contentProcessed { error in
                    if let error {
                        print("[loom] Send error: \(error)")
                    } else {
                        print("[loom] Sent \(message.type)")
                    }
                }
            )
        } catch {
            print("[loom] Encode error: \(error)")
        }
    }
}
