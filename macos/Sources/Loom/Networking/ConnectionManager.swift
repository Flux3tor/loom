import Foundation
import Network

final class ConnectionManager: Sendable {

    private let queue = DispatchQueue(
        label: "xyz.flux3tor.loom.connection"
    )

    /// Local device name advertised in `hello` frames.
    private let localName = Host.current().localizedName ?? "Mac"

    /// Capabilities this device advertises during pairing/hello.
    private let capabilities = ["clipboard", "notification"]

    /// Timeout for connection attempts (seconds).
    private let connectTimeout: TimeInterval = 5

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
    func pair(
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
            var completed = false

            connection.stateUpdateHandler = { state in
                switch state {
                case .ready:
                    if !completed {
                        completed = true
                        self.sendHello(on: connection) { success in
                            continuation.resume(returning: success)
                        }
                    }

                case .failed(let error):
                    if !completed {
                        completed = true
                        print("[loom] Pairing connection failed: \(error)")
                        continuation.resume(returning: false)
                    }

                case .cancelled:
                    if !completed {
                        completed = true
                        continuation.resume(returning: false)
                    }

                default:
                    break
                }
            }

            connection.start(queue: queue)

            // Timeout
            queue.asyncAfter(deadline: .now() + connectTimeout) {
                if !completed {
                    completed = true
                    connection.cancel()
                    continuation.resume(returning: false)
                }
            }
        }
    }

    private func sendHello(
        on connection: NWConnection,
        completion: @escaping (Bool) -> Void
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
        ) { data, _, isComplete, error in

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

        case .clipboard, .notification, .notificationRemoved:
            // Application data is routed to higher layers once pairing exists.
            break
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
