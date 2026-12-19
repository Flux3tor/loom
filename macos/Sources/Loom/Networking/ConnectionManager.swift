import Foundation
import Network

final class ConnectionManager: Sendable {

    private let queue = DispatchQueue(
        label: "xyz.flux3tor.loom.connection"
    )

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

        receive(connection, buffer: Data())

        queue.asyncAfter(deadline: .now() + 5) {
            connection.cancel()
        }
    }

    private func receive(
        _ connection: NWConnection,
        buffer: Data
    ) {
        connection.receive(
            minimumIncompleteLength: 1,
            maximumLength: 1024
        ) { data, _, isComplete, error in

            if let error {
                print("[loom] Receive error: \(error)")
                connection.cancel()
                return
            }

            var received = buffer

            if let data {
                received.append(data)
            }

            guard received.count <= 1024 else {
                connection.cancel()
                return
            }

            if let newline = received.firstIndex(of: 10) {
                let messageData = received.prefix(upTo: newline)

                guard let message = String(
                    data: messageData,
                    encoding: .utf8
                ) else {
                    connection.cancel()
                    return
                }

                print("[loom] Received: \(message)")

                if message == "PING" {
                    self.send(
                        "PONG\n",
                        to: connection
                    )
                } else {
                    self.send(
                        "ERROR\n",
                        to: connection
                    )
                }

            } else if isComplete {
                connection.cancel()
            } else {
                self.receive(
                    connection,
                    buffer: received
                )
            }
        }
    }

    private func send(
        _ message: String,
        to connection: NWConnection
    ) {
        connection.send(
            content: Data(message.utf8),
            completion: .contentProcessed { error in

                if let error {
                    print("[loom] Send error: \(error)")
                } else {
                    print("[loom] Response sent")
                }

                connection.cancel()
            }
        )
    }
}
