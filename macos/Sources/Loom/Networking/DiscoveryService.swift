import Foundation
import Network
import Combine

@MainActor
public final class DiscoveryService: ObservableObject {
    @Published private(set) var isAdvertising = false
    @Published public private(set) var status = "Stopped"
    @Published private(set) var port: UInt16?

    private let connectionManager: ConnectionManager
    private var listener: NWListener?

    public init(connectionManager: ConnectionManager) {
        self.connectionManager = connectionManager
    }
    private let queue = DispatchQueue(
        label: "xyz.flux3tor.loom.discovery"
    )

    public func start() {
        guard listener == nil else { return }

        do {
            let parameters = try DeviceIdentity.shared.makePairingListenerTLSParameters { _ in }

            let listener = try NWListener(
                using: parameters,
                on: .any
            )

            let deviceName = Host.current().localizedName
                ?? "Mac"

            listener.service = NWListener.Service(
                name: deviceName,
                type: "_loom._tcp"
            )

            listener.stateUpdateHandler = { [weak self] state in
                Task { @MainActor in
                    guard let self else { return }

                    switch state {
                    case .setup:
                        self.status = "Setting up"

                    case .ready:
                        self.isAdvertising = true
                        self.port = self.listener?.port?.rawValue
                        self.status = "Discoverable"

                        print("[loom] Advertising _loom._tcp")
                        print("[loom] Port: \(self.port ?? 0)")

                    case .waiting(let error):
                        self.isAdvertising = false
                        self.status = "Waiting"
                        print("[loom] Waiting: \(error)")

                    case .failed(let error):
                        self.status = "Failed"
                        self.isAdvertising = false
                        self.port = nil
                        self.listener?.cancel()
                        self.listener = nil
                        print("[loom] Discovery failed: \(error)")

                    case .cancelled:
                        self.isAdvertising = false
                        self.port = nil
                        self.status = "Stopped"

                    @unknown default:
                        self.status = "Unknown"
                    }
                }
            }

            let manager = connectionManager

            listener.newConnectionHandler = { connection in
                manager.accept(connection)
            }

            self.listener = listener
            listener.start(queue: queue)

        } catch {
            status = "Failed"
            print("[loom] Listener error: \(error)")
        }
    }

    func stop() {
        listener?.cancel()
        listener = nil
        isAdvertising = false
        port = nil
        status = "Stopped"
    }
}
