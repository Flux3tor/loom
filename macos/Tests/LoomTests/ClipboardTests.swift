import Testing
import AppKit
@testable import loom

/// A fake pasteboard so tests don't touch the user's real system pasteboard.
private final class FakePasteboard: loom.Pasteboard {
    var text: String? = nil
    var changeCountValue = 0
    var setStringCalls = 0
    var clearContentsCalls = 0

    var changeCount: Int { changeCountValue }

    func string(forType: NSPasteboard.PasteboardType) -> String? { text }

    func clearContents() -> Int {
        clearContentsCalls += 1
        text = nil
        return 0
    }

    func setString(_ value: String, forType: NSPasteboard.PasteboardType) -> Bool {
        setStringCalls += 1
        text = value
        return true
    }
}

/// A fake sender that records outgoing clipboard messages.
private final class FakeSender: ClipboardSending {
    var sent: [LoomMessage] = []
    func send(to device: Device, message: LoomMessage) async -> Bool {
        if case .clipboard = message { sent.append(message) }
        return true
    }
}

private func device() -> Device {
    Device(name: "Peer", addresses: ["127.0.0.1"], port: 8080)
}

struct ClipboardTests {

    @Test func incomingClipboardMatchingLocalIsIgnored() {
        let pasteboard = FakePasteboard()
        pasteboard.text = "hello"
        let sender = FakeSender()
        let manager = ClipboardSyncManager(sender: sender, pasteboard: pasteboard)

        manager.onIncomingClipboard(text: "hello")

        #expect(pasteboard.text == "hello")
        #expect(pasteboard.setStringCalls == 0)
        #expect(sender.sent.isEmpty)
    }

    @Test func incomingClipboardDifferentFromLocalIsWritten() {
        let pasteboard = FakePasteboard()
        pasteboard.text = "old"
        let sender = FakeSender()
        let manager = ClipboardSyncManager(sender: sender, pasteboard: pasteboard)

        manager.onIncomingClipboard(text: "new")

        #expect(pasteboard.text == "new")
        #expect(pasteboard.setStringCalls == 1)
        #expect(sender.sent.isEmpty)
    }

    @Test func incomingClipboardTrailingWhitespaceIsPreserved() {
        let pasteboard = FakePasteboard()
        pasteboard.text = "new"
        let sender = FakeSender()
        let manager = ClipboardSyncManager(sender: sender, pasteboard: pasteboard)

        manager.onIncomingClipboard(text: "new \n")

        #expect(pasteboard.text == "new \n")
        #expect(pasteboard.setStringCalls == 1)
        #expect(sender.sent.isEmpty)
    }

    @Test func setConnectedDeviceStoresPeer() {
        let pasteboard = FakePasteboard()
        let sender = FakeSender()
        let manager = ClipboardSyncManager(sender: sender, pasteboard: pasteboard)

        manager.setConnectedDevice(device())
        manager.setConnectedDevice(nil)
    }
}
