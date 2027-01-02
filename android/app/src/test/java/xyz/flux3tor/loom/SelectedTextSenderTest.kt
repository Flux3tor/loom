package xyz.flux3tor.loom

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import xyz.flux3tor.loom.models.Device
import xyz.flux3tor.loom.networking.ClipboardSender
import xyz.flux3tor.loom.networking.ConnectionStatus
import xyz.flux3tor.loom.networking.ProtocolMessage
import xyz.flux3tor.loom.networking.SelectedTextResult
import xyz.flux3tor.loom.networking.sendSelectedText

class SelectedTextSenderTest {
    private val fingerprint = "a".repeat(64)
    private val mac = Device(
        name = "Mac",
        serviceType = "_loom._tcp",
        peerFingerprint = fingerprint
    )
    private val connected = ConnectionStatus.Connected("Mac", fingerprint, mac)

    private class FakeSender(private val succeeds: Boolean = true) : ClipboardSender {
        val sends = mutableListOf<Pair<Device, ProtocolMessage>>()

        override suspend fun sendMessage(device: Device, message: ProtocolMessage): Result<Unit> {
            sends.add(device to message)
            return if (succeeds) Result.success(Unit) else Result.failure(IllegalStateException())
        }
    }

    @Test
    fun exactTextIsSentToConnectedMac() = runBlocking {
        val sender = FakeSender()
        val selected = "  hello\n বাংলা ☕  "
        assertEquals(SelectedTextResult.SENT, sendSelectedText(selected, true, connected, sender))
        assertEquals(1, sender.sends.size)
        assertEquals(mac, sender.sends.single().first)
        assertEquals(selected, (sender.sends.single().second as ProtocolMessage.Clipboard).text)
    }

    @Test
    fun noDeliveryWhenDisabledEmptyOrOffline() = runBlocking {
        val sender = FakeSender()
        assertEquals(SelectedTextResult.DISABLED, sendSelectedText("hello", false, connected, sender))
        assertEquals(SelectedTextResult.EMPTY, sendSelectedText("", true, connected, sender))
        assertEquals(SelectedTextResult.OFFLINE, sendSelectedText("hello", true, ConnectionStatus.Disconnected, sender))
        assertEquals(SelectedTextResult.OFFLINE, sendSelectedText("hello", true, ConnectionStatus.AwaitingApproval("Mac"), sender))
        assertTrue(sender.sends.isEmpty())
    }

    @Test
    fun oversizedFrameIsRejectedBeforeSending() = runBlocking {
        val sender = FakeSender()
        assertEquals(SelectedTextResult.TOO_LARGE, sendSelectedText("a".repeat(1_048_576), true, connected, sender))
        assertTrue(sender.sends.isEmpty())
    }

    @Test
    fun failedWriteIsReported() = runBlocking {
        val sender = FakeSender(succeeds = false)
        assertEquals(SelectedTextResult.FAILED, sendSelectedText("hello", true, connected, sender))
        assertEquals(1, sender.sends.size)
    }
}
