import Foundation
import AppKit

/// Abstraction over `NSPasteboard` so the sync logic is unit-testable without
/// touching the user's real system pasteboard.
protocol Pasteboard {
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
 */
final class ClipboardSyncManager: @unchecked Sendable {

    private let pasteboard: Pasteboard
    private let sender: ClipboardSending

    /// Last text we sent outbound — avoids re-sending our own changes.
    private var lastSentText: String? = nil

    /// Last text we received inbound — avoids re-sending peer changes.
    private var lastReceivedText: String? = nil

    /// Currently connected peer device (set when a pairing session is confirmed).
    private var connectedDevice: Device? = nil

    private var pollTimer: Timer? = nil
    private let pollInterval: TimeInterval = 1.0

    init(sender: ClipboardSending, pasteboard: Pasteboard = NSPasteboard.general) {
        self.sender = sender
        self.pasteboard = pasteboard
    }

    /// Start polling the pasteboard for local changes.
    func start() {
        stop()
        pollTimer = Timer.scheduledTimer(
            withTimeInterval: pollInterval,
            repeats: true
        ) { [weak self] _ in
            self?.checkForLocalChanges()
        }
    }

    /// Stop polling the pasteboard.
    func stop() {
        pollTimer?.invalidate()
        pollTimer = nil
    }

    /// Call when a pairing connection is confirmed with a peer.
    func setConnectedDevice(_ device: Device?) {
        connectedDevice = device
    }

    /// Call when a clipboard message is received from a peer.
    func onIncomingClipboard(text: String) {
        let normalized = text.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !normalized.isEmpty else { return }

        let current = currentPasteboardText()
        if normalized == current {
            return // Already matches — skip, prevents echo loops
        }

        lastReceivedText = normalized
        setPasteboardText(normalized)
    }

    /// Check whether the pasteboard has changed since the last poll.
    private func checkForLocalChanges() {
        guard pasteboard.changeCount != lastChangeCount else { return }
        lastChangeCount = pasteboard.changeCount

        guard let text = currentPasteboardText(), !text.isEmpty else { return }
        if text == lastSentText || text == lastReceivedText {
            return // Already synced — skip
        }

        guard let device = connectedDevice else { return }

        lastSentText = text

        Task {
            await sender.send(
                to: device,
                message: .clipboard(
                    id: UUID().uuidString,
                    text: text,
                    timestamp: Int64(Date().timeIntervalSince1970 * 1000)
                )
            )
        }
    }

    // MARK: - Private

    /// Last observed pasteboard change count, used to detect changes.
    private var lastChangeCount: Int = 0

    private func currentPasteboardText() -> String? {
        pasteboard.string(forType: .string)
    }

    private func setPasteboardText(_ text: String) {
        pasteboard.clearContents()
        pasteboard.setString(text, forType: .string)
    }
}
