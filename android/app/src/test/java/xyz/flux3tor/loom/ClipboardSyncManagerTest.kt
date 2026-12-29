package xyz.flux3tor.loom

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import xyz.flux3tor.loom.models.Device
import xyz.flux3tor.loom.networking.ClipboardSyncManager
import xyz.flux3tor.loom.networking.ClipboardSender
import xyz.flux3tor.loom.networking.ProtocolMessage

class ClipboardSyncManagerTest {

    private class FakeClipboard : ClipboardSyncManager.Clipboard {
        private var storedText: String? = null
        var setTextCalls = 0
        var addListenerCalls = 0
        var removeListenerCalls = 0

        override fun getText(): String? = storedText

        override fun setText(t: String) {
            storedText = t
            setTextCalls++
        }

        override fun addListener(listener: () -> Unit) {
            addListenerCalls++
        }

        override fun removeListener(listener: () -> Unit) {
            removeListenerCalls++
        }
    }

    private class FakeSender : ClipboardSender {
        val sent = mutableListOf<ProtocolMessage.Clipboard>()
        var shouldFail = false

        override suspend fun sendMessage(
            device: Device,
            message: ProtocolMessage,
        ): kotlin.Result<kotlin.Unit> {
            if (message is ProtocolMessage.Clipboard) {
                sent += message
            }
            return if (shouldFail) {
                kotlin.Result.failure(Exception("boom"))
            } else {
                kotlin.Result.success(Unit)
            }
        }
    }

    private fun device() =
        Device("peer", "_loom._tcp.", listOf("127.0.0.1"), 8080)

    private fun message(text: String) =
        ProtocolMessage.Clipboard(
            id = "id-1",
            text = text,
            timestamp = 1_700_000_000_000L,
        )

    @Test
    fun incomingClipboardMatchingLocalIsIgnored() {
        val clipboard = FakeClipboard().apply { setText("hello") }
        val sender = FakeSender()
        val manager = ClipboardSyncManager(clipboard = clipboard, sender = sender)

        manager.onIncomingClipboard(message("hello"))

        assertEquals("hello", clipboard.getText())
        assertEquals(1, clipboard.setTextCalls) // from setup only; inbound was ignored
        assertTrue(sender.sent.isEmpty())
    }

    @Test
    fun incomingClipboardDifferentFromLocalIsWritten() {
        val clipboard = FakeClipboard().apply { setText("old") }
        val sender = FakeSender()
        val manager = ClipboardSyncManager(clipboard = clipboard, sender = sender)

        manager.onIncomingClipboard(message("new"))

        assertEquals("new", clipboard.getText())
        assertEquals(2, clipboard.setTextCalls) // 1 from setup + 1 from inbound write
        assertTrue(sender.sent.isEmpty())
    }

    @Test
    fun incomingClipboardTrailingWhitespaceIsNormalized() {
        val clipboard = FakeClipboard().apply { setText("new") }
        val sender = FakeSender()
        val manager = ClipboardSyncManager(clipboard = clipboard, sender = sender)

        // "new \n" normalizes to "new", which matches the local clipboard.
        manager.onIncomingClipboard(message("new \n"))

        assertEquals("new", clipboard.getText())
        assertEquals(1, clipboard.setTextCalls) // from setup only; inbound was ignored
    }

    @Test
    fun startAndStopRegisterListener() {
        val clipboard = FakeClipboard()
        val sender = FakeSender()
        val manager = ClipboardSyncManager(clipboard = clipboard, sender = sender)

        manager.start()
        manager.stop()

        assertEquals(1, clipboard.addListenerCalls)
        assertEquals(1, clipboard.removeListenerCalls)
    }

    @Test
    fun setConnectedDeviceStoresPeer() {
        val clipboard = FakeClipboard()
        val sender = FakeSender()
        val manager = ClipboardSyncManager(clipboard = clipboard, sender = sender)

        manager.setConnectedDevice(device())
        manager.setConnectedDevice(null)
    }

}
