import Foundation
import AppKit

/// Manages a persisted clipboard history with explicit opt-in retention.
///
/// Items are stored in UserDefaults and capped at `maxItems`. When retention
/// is disabled, no new items are recorded. Items can be copied back to the
/// pasteboard, deleted individually, or cleared all at once.
public final class ClipboardHistoryManager: @unchecked Sendable {

    public static let shared = ClipboardHistoryManager()
    public static let changed = Notification.Name("xyz.flux3tor.loom.clipboardHistoryChanged")

    private let defaults = UserDefaults.standard
    private let queue = DispatchQueue(
        label: "xyz.flux3tor.loom.clipboardHistory",
        attributes: .concurrent
    )

    private let maxItems = 50
    private let itemsKey = "xyz.flux3tor.loom.clipboardHistoryItems"
    private let enabledKey = "xyz.flux3tor.loom.clipboardHistoryEnabled"

    private var _items: [ClipboardItem] = []
    private var _enabled: Bool = false

    public init() {
        loadLocked()
        _enabled = defaults.bool(forKey: enabledKey)
    }

    /// Whether clipboard history retention is opted in.
    public var isEnabled: Bool {
        get { queue.sync { _enabled } }
        set {
            queue.sync(flags: .barrier) {
                self._enabled = newValue
                self.defaults.set(newValue, forKey: self.enabledKey)
            }
            NotificationCenter.default.post(name: Self.changed, object: nil)
        }
    }

    /// All history items, most recent first.
    public var items: [ClipboardItem] {
        queue.sync { _items }
    }

    /// Add a new clipboard text item to the history.
    public func add(_ text: String) {
        guard !text.isEmpty else { return }

        let item = ClipboardItem(text: text, timestamp: Date())

        queue.sync(flags: .barrier) {
            guard self._enabled else { return }
            // Remove any duplicate of the same text.
            self._items.removeAll { $0.text == text }
            self._items.insert(item, at: 0)
            if self._items.count > self.maxItems {
                self._items = Array(self._items.prefix(self.maxItems))
            }
            self.persistLocked()
        }
        NotificationCenter.default.post(name: Self.changed, object: nil)
    }

    /// Copy [item] back to the general pasteboard.
    public func copy(_ item: ClipboardItem) {
        NSPasteboard.general.clearContents()
        NSPasteboard.general.setString(item.text, forType: .string)
    }

    /// Delete a single item from the history.
    public func delete(_ item: ClipboardItem) {
        queue.sync(flags: .barrier) {
            self._items.removeAll { $0.id == item.id }
            self.persistLocked()
        }
        NotificationCenter.default.post(name: Self.changed, object: nil)
    }

    /// Remove all items from the history.
    public func clearAll() {
        queue.sync(flags: .barrier) {
            self._items.removeAll()
            self.persistLocked()
        }
        NotificationCenter.default.post(name: Self.changed, object: nil)
    }

    // MARK: - Private

    private func loadLocked() {
        guard let data = defaults.data(forKey: itemsKey),
              let items = try? JSONDecoder().decode([ClipboardItem].self, from: data) else {
            return
        }
        self._items = items
    }

    private func persistLocked() {
        if let data = try? JSONEncoder().encode(_items) {
            defaults.set(data, forKey: itemsKey)
        }
    }
}

/// A single clipboard history entry.
public struct ClipboardItem: Identifiable, Codable, Equatable, Sendable {
    public let id: UUID
    public let text: String
    public let timestamp: Date

    public init(id: UUID = UUID(), text: String, timestamp: Date = Date()) {
        self.id = id
        self.text = text
        self.timestamp = timestamp
    }
}
