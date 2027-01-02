import Foundation
import AppKit
import os

/// Abstraction over `NSPasteboard` so the sync logic is unit-testable without
/// touching the user's real system pasteboard.
public protocol Pasteboard {
    var changeCount: Int { get }
    func string(forType: NSPasteboard.PasteboardType) -> String?
    @discardableResult
    func clearContents() -> Int
    @discardableResult
    func setString(_ value: String, forType: NSPasteboard.PasteboardType) -> Bool
}

extension NSPasteboard: Pasteboard {}

/**
 * Synchronizes clipboard content between this Mac and paired peers.
 *
 * Polls the pasteboard for local changes and pushes them to the connected peer.
 * When a clipboard message arrives from a peer, writes it to the local pasteboard
 * — but only if it differs from what's already there, preventing echo loops.
 *
 * Loop prevention: outgoing changes are remembered in `lastSentText`, and incoming
 * changes that match the current pasteboard contents are ignored.
 *
 * All mutable state is guarded by `stateLock`, making the class safe for
 * concurrent use from the main actor (UI callbacks), timer callbacks, and
 * networking callbacks without requiring `@unchecked Sendable`.
 */
public final class ClipboardSyncManager: @unchecked Sendable {

    private let pasteboard: Pasteboard
    private let sender: ClipboardSending
    private let recordHistory: @Sendable (String) -> Void

    /// Guards all mutable state below.
    private let stateLock = OSAllocatedUnfairLock(initialState: ())

    /// Last text we sent outbound — avoids re-sending our own changes.
    private var lastSentText: String? = nil

    /// Last text we received inbound — avoids re-sending peer changes.
    private var lastReceivedText: String? = nil

    /// Currently connected peer device (set when a pairing session is confirmed).
    private var connectedDevice: Device? = nil
    private var enabled = true

    public func setEnabled(_ value: Bool) {
        stateLock.withLock {
            enabled = value
            lastChangeCount = pasteboard.changeCount
        }
    }

    private var pollTimer: Timer? = nil
    private let pollInterval: TimeInterval = 1.0

    /// Last observed pasteboard change count, used to detect changes.
    private var lastChangeCount: Int = 0

    public init(sender: ClipboardSending, pasteboard: Pasteboard = NSPasteboard.general, recordHistory: @escaping @Sendable (String) -> Void = { _ in }) {
        self.sender = sender
        self.pasteboard = pasteboard
        self.recordHistory = recordHistory
    }

    /// Start polling the pasteboard for local changes.
    public func start() {
        stateLock.withLock {
            stopLocked()
            pollTimer = Timer.scheduledTimer(
                withTimeInterval: pollInterval,
                repeats: true
            ) { [weak self] _ in
                self?.checkForLocalChanges()
            }
        }
    }

    /// Stop polling the pasteboard.
    public func stop() {
        stateLock.withLock {
            stopLocked()
        }
    }

    private func stopLocked() {
        pollTimer?.invalidate()
        pollTimer = nil
    }

    /// Call when a pairing connection is confirmed with a peer.
    public func setConnectedDevice(_ device: Device?) {
        stateLock.withLock {
            connectedDevice = device
            lastChangeCount = pasteboard.changeCount
            lastSentText = nil
            lastReceivedText = nil
        }
    }

    /// Call when a clipboard message is received from a peer.
    public func onIncomingClipboard(text: String) {
        let normalized = text
        guard !normalized.isEmpty else { return }

        stateLock.withLock {
            guard enabled else { return }
            let current = currentPasteboardTextLocked()
            if normalized == current {
                return // Already matches — skip, prevents echo loops
            }

            lastReceivedText = normalized
            setPasteboardTextLocked(normalized)
            recordHistory(normalized)
        }
    }

    /// Check whether the pasteboard has changed since the last poll.
    public func checkForLocalChanges() {
        stateLock.withLock {
            guard pasteboard.changeCount != lastChangeCount else { return }
            lastChangeCount = pasteboard.changeCount

            guard enabled, let text = currentPasteboardTextLocked(), !text.isEmpty else { return }
            if text == lastReceivedText {
                lastReceivedText = nil
                lastSentText = text
                return
            }
            lastReceivedText = nil
            if text == lastSentText { return }
            recordHistory(text)

            guard let device = connectedDevice else { return }

            lastSentText = text

            let outgoingText = text
            Task {
                await sender.send(
                    to: device,
                    message: .clipboard(
                        id: UUID().uuidString,
                        text: outgoingText,
                        timestamp: Int64(Date().timeIntervalSince1970 * 1000)
                    )
                )
            }
        }
    }

    private func currentPasteboardTextLocked() -> String? {
        pasteboard.string(forType: .string)
    }

    private func setPasteboardTextLocked(_ text: String) {
        pasteboard.clearContents()
        pasteboard.setString(text, forType: .string)
    }
}
