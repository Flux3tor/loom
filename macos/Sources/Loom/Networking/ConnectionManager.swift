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
