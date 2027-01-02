import Foundation
import Network
import Security
import CryptoKit
import os

public protocol ClipboardSending {
    func send(to device: Device, message: LoomMessage) async -> Bool
}

private let logger = Logger(subsystem: "xyz.flux3tor.loom", category: "connection")

public final class ConnectionManager: Sendable, ClipboardSending {
    private enum Phase {
        case hello, approval, commit, ready, rejecting, closed
    }

    private final class Peer: @unchecked Sendable {
        let connection: NWConnection
        let decoder = LoomFrameDecoder()
        var fingerprint: String?
        var device: Device?
        var phase: Phase = .hello
        var mayPin = false
        var lastMessage = DispatchTime.now()

        init(_ connection: NWConnection) {
            self.connection = connection
        }
    }

    private let queue = DispatchQueue(label: "xyz.flux3tor.loom.connection")
    private let localName = Host.current().localizedName ?? "Mac"
    private let active = OSAllocatedUnfairLock<Peer?>(initialState: nil)
    private let prompting = OSAllocatedUnfairLock(initialState: false)
    private let clipboard = OSAllocatedUnfairLock<(@Sendable (String) -> Void)?>(initialState: nil)
    private let notification = OSAllocatedUnfairLock<(@Sendable (LoomMessage) -> Void)?>(initialState: nil)
    private let established = OSAllocatedUnfairLock<(@Sendable (Device) -> Void)?>(initialState: nil)
    private let lost = OSAllocatedUnfairLock<(@Sendable (String) -> Void)?>(initialState: nil)
    private let approval = OSAllocatedUnfairLock<(@Sendable (String, String) async -> Bool)?>(initialState: nil)

    public init() {}

    public var onClipboardReceived: (@Sendable (String) -> Void)? {
        get { clipboard.withLock { $0 } }
        set { clipboard.withLock { $0 = newValue } }
    }

    public var onNotificationReceived: (@Sendable (LoomMessage) -> Void)? {
        get { notification.withLock { $0 } }
        set { notification.withLock { $0 = newValue } }
    }

    public var onConnectionEstablished: (@Sendable (Device) -> Void)? {
        get { established.withLock { $0 } }
        set { established.withLock { $0 = newValue } }
    }

    public var onConnectionLost: (@Sendable (String) -> Void)? {
        get { lost.withLock { $0 } }
        set { lost.withLock { $0 = newValue } }
    }

    public var onPairingHello: (@Sendable (String, String) async -> Bool)? {
        get { approval.withLock { $0 } }
        set { approval.withLock { $0 = newValue } }
    }

    private func peerFingerprint(_ connection: NWConnection) -> String? {
        guard let metadata = connection.metadata(definition: NWProtocolTLS.definition) as? NWProtocolTLS.Metadata else {
            return nil
        }
        let result = OSAllocatedUnfairLock<String?>(initialState: nil)
        let found = sec_protocol_metadata_access_peer_certificate_chain(metadata.securityProtocolMetadata) { certificate in
            result.withLock {
                if $0 == nil {
                    let ref = sec_certificate_copy_ref(certificate).takeRetainedValue()
                    let der = SecCertificateCopyData(ref) as Data
                    $0 = SHA256.hash(data: der).map { String(format: "%02x", $0) }.joined()
                }
            }
        }
        return found ? result.withLock { $0 } : nil
    }

    func accept(_ connection: NWConnection) {
        let peer = Peer(connection)
        connection.stateUpdateHandler = { [weak self] state in
            guard let self else { return }
            switch state {
            case .ready:
                guard peer.phase == .hello, let fingerprint = self.peerFingerprint(connection) else {
                    self.close(peer)
                    return
                }
                peer.fingerprint = fingerprint
                self.send(.hello(name: self.localName, capabilities: ["clipboard", "notification", "approval-v2"]), to: peer)
                self.pump(peer)
            case .failed, .cancelled:
                self.close(peer)
            default:
                break
            }
        }
        connection.start(queue: queue)
        queue.asyncAfter(deadline: .now() + 100) { [weak self] in
            guard peer.phase != .ready else { return }
            self?.close(peer)
        }
    }

    private func pump(_ peer: Peer) {
        peer.connection.receive(minimumIncompleteLength: 1, maximumLength: 65536) { [weak self] data, _, complete, error in
            guard let self, peer.phase != .closed else { return }
            if let data, !data.isEmpty {
                do {
                    try peer.decoder.receive(data) { message in
                        self.handle(message, peer: peer)
                    }
                } catch {
                    self.close(peer)
                    return
                }
            }
            if error != nil || complete {
                self.close(peer)
            } else if peer.phase != .closed {
                self.pump(peer)
            }
        }
    }

    private func handle(_ message: LoomMessage, peer: Peer) {
        guard let fingerprint = peer.fingerprint else { close(peer); return }
        peer.lastMessage = .now()
        switch peer.phase {
        case .hello:
            guard case let .hello(name, capabilities) = message, capabilities.contains("approval-v2") else {
                close(peer)
                return
            }
            let trusted = PairingManager.shared.isPaired(fingerprint)
            if active.withLock({ $0?.fingerprint != nil && $0?.fingerprint != fingerprint }) {
                reject(peer)
                return
            }
            peer.device = Device(name: name, addresses: [], port: 0, peerFingerprint: fingerprint)
            if trusted {
                peer.phase = .commit
                send(.pairingAccepted, to: peer)
            } else if capabilities.contains("pairing-request") && prompting.withLock({ busy in
                if busy { return false }
                busy = true
                return true
            }) {
                peer.phase = .approval
                Task {
                    let accepted = await self.onPairingHello?(name, fingerprint) ?? false
                    self.queue.async {
                        self.prompting.withLock { $0 = false }
                        guard peer.phase == .approval else { return }
                        if accepted {
                            peer.mayPin = true
                            peer.phase = .commit
                            self.send(.pairingAccepted, to: peer)
                        } else {
                            self.reject(peer)
                        }
                    }
                }
            } else {
                reject(peer)
            }

        case .approval:
            close(peer)

        case .commit:
            guard message == .pairingCommit, let device = peer.device else { close(peer); return }
            guard !active.withLock({ $0?.fingerprint != nil && $0?.fingerprint != fingerprint }) else { reject(peer); return }
            if !PairingManager.shared.isPaired(fingerprint) {
                guard peer.mayPin else { reject(peer); return }
                do {
                    let session = PairingManager.shared.beginPairing(peerName: device.name, peerAddress: nil)
                    try PairingManager.shared.observePeerFingerprint(sessionId: session.id, fingerprint: fingerprint)
                    try PairingManager.shared.confirm(sessionId: session.id, peerFingerprint: fingerprint)
                } catch {
                    reject(peer)
                    return
                }
            }
            guard PairingManager.shared.isPaired(fingerprint) else { close(peer); return }
            let previous = active.withLock { current in
                let previous = current
                current = peer
                return previous
            }
            if let previous, previous !== peer { close(previous) }
            peer.phase = .ready
            send(.pairingReady, to: peer)
            onConnectionEstablished?(device)
            logger.info("Authenticated connection established")
            checkIdle(peer)

        case .ready:
            guard active.withLock({ $0 === peer }), PairingManager.shared.isPaired(fingerprint) else {
                close(peer)
                return
            }
            switch message {
            case .ping: send(.pong, to: peer)
            case .pong: break
            case let .clipboard(_, text, _): onClipboardReceived?(text)
            case .notification, .notificationRemoved: onNotificationReceived?(message)
            default: close(peer)
            }

        case .rejecting, .closed:
            break
        }
    }

    private func checkIdle(_ peer: Peer) {
        queue.asyncAfter(deadline: .now() + 15) { [weak self] in
            guard let self, peer.phase == .ready else { return }
            let age = DispatchTime.now().uptimeNanoseconds - peer.lastMessage.uptimeNanoseconds
            if age > 45_000_000_000 {
                self.close(peer)
            } else {
                self.checkIdle(peer)
            }
        }
    }

    private func reject(_ peer: Peer) {
        peer.phase = .rejecting
        if let frame = try? LoomFrameEncoder.encode(.pairingDeclined) {
            peer.connection.send(content: frame, completion: .contentProcessed { [weak self] _ in
                self?.close(peer)
            })
        } else {
            close(peer)
        }
    }

    private func close(_ peer: Peer) {
        guard peer.phase != .closed else { return }
        peer.phase = .closed
        peer.connection.stateUpdateHandler = nil
        peer.connection.cancel()
        let removed = active.withLock { current -> Bool in
            guard current === peer else { return false }
            current = nil
            return true
        }
        if removed, let fingerprint = peer.fingerprint {
            onConnectionLost?(fingerprint)
            logger.info("Connection closed")
        }
    }

    public func disconnect(fingerprint: String) {
        queue.async {
            if let peer = self.active.withLock({ $0 }), peer.fingerprint == fingerprint {
                self.close(peer)
            }
        }
    }

    public func send(to device: Device, message: LoomMessage) async -> Bool {
        guard let fingerprint = device.peerFingerprint else { return false }
        return await withCheckedContinuation { continuation in
            queue.async {
                guard let peer = self.active.withLock({ $0 }),
                      peer.phase == .ready,
                      peer.fingerprint == fingerprint,
                      PairingManager.shared.isPaired(fingerprint),
                      let frame = try? LoomFrameEncoder.encode(message) else {
                    continuation.resume(returning: false)
                    return
                }
                let completed = OSAllocatedUnfairLock(initialState: false)
                let finish: @Sendable (Bool) -> Void = { success in
                    let first = completed.withLock { value in
                        if value { return false }
                        value = true
                        return true
                    }
                    if first { continuation.resume(returning: success) }
                }
                peer.connection.send(content: frame, completion: .contentProcessed { error in
                    if error != nil { self.close(peer) }
                    finish(error == nil)
                })
                self.queue.asyncAfter(deadline: .now() + 10) {
                    if !completed.withLock({ $0 }) {
                        self.close(peer)
                        finish(false)
                    }
                }
            }
        }
    }

    private func send(_ message: LoomMessage, to peer: Peer) {
        guard let frame = try? LoomFrameEncoder.encode(message) else { close(peer); return }
        peer.connection.send(content: frame, completion: .contentProcessed { [weak self] error in
            if error != nil { self?.close(peer) }
        })
    }
}