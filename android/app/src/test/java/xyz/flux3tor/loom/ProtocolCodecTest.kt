package xyz.flux3tor.loom

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import xyz.flux3tor.loom.networking.MAX_FRAME_SIZE
import xyz.flux3tor.loom.networking.ProtocolCodec
import xyz.flux3tor.loom.networking.ProtocolError
import xyz.flux3tor.loom.networking.ProtocolMessage

class ProtocolCodecTest {

    private val hello = ProtocolMessage.Hello("Mac", listOf("clip", "notify"))
    private val ping = ProtocolMessage.Ping
    private val pong = ProtocolMessage.Pong
    private val clipboard = ProtocolMessage.Clipboard("abc-123", "Hello 👋 世界", 1_700_000_000_000L)
    private val notification = ProtocolMessage.Notification("n-1", "Messages", "Hi", "Hello", 1_700_000_000_000L)
    private val notificationRemoved = ProtocolMessage.NotificationRemoved("n-1")

    @Test
    fun helloRoundTrip() {
        val encoded = ProtocolCodec.encode(hello)
        val input = java.io.ByteArrayInputStream(encoded)
        assertEquals(hello, ProtocolCodec.read(input))
    }

    @Test
    fun approvalFramesRoundTrip() {
        val messages = listOf(
            ProtocolMessage.PairingAccepted,
            ProtocolMessage.PairingDeclined,
            ProtocolMessage.PairingCommit,
            ProtocolMessage.PairingReady
        )
        for (message in messages) {
            val encoded = ProtocolCodec.encode(message)
            assertEquals(message, ProtocolCodec.read(java.io.ByteArrayInputStream(encoded)))
        }
    }

    @Test
    fun acceptsMacApprovalWireFrame() {
        val body = """{"version":1,"type":"pairing_accepted","payload":{}}""".toByteArray()
        assertEquals(ProtocolMessage.PairingAccepted,
            ProtocolCodec.read(java.io.ByteArrayInputStream(intToBigEndian(body.size) + body)))
    }

    @Test
    fun pingAndPongRoundTrip() {
        val encoded = ProtocolCodec.encode(ping) + ProtocolCodec.encode(pong)
        val input = java.io.ByteArrayInputStream(encoded)
        assertEquals(ping, ProtocolCodec.read(input))
        assertEquals(pong, ProtocolCodec.read(input))
        assertNull(ProtocolCodec.read(input))
    }

    @Test
    fun clipboardUnicodeRoundTrip() {
        val encoded = ProtocolCodec.encode(clipboard)
        val input = java.io.ByteArrayInputStream(encoded)
        assertEquals(clipboard, ProtocolCodec.read(input))
    }

    @Test
    fun notificationRoundTrip() {
        val encoded = ProtocolCodec.encode(notification)
        val input = java.io.ByteArrayInputStream(encoded)
        assertEquals(notification, ProtocolCodec.read(input))
    }

    @Test
    fun notificationRemovedRoundTrip() {
        val encoded = ProtocolCodec.encode(notificationRemoved)
        val input = java.io.ByteArrayInputStream(encoded)
        assertEquals(notificationRemoved, ProtocolCodec.read(input))
    }

    @Test
    fun oversizedFrameThrows() {
        val padding = "a".repeat(MAX_FRAME_SIZE + 1)
        val body = """{"version":1,"type":"ping","payload":{"padding":"$padding"}}""".toByteArray()
        val length = intToBigEndian(body.size)
        val frame = length + body
        val input = java.io.ByteArrayInputStream(frame)
        assertThrows(ProtocolError.InvalidFrameLength::class.java) { ProtocolCodec.read(input) }
    }

    @Test
    fun unknownTypeIsSkipped() {
        val body = """{"version":1,"type":"not_a_real_type","payload":{"foo":"bar"}}""".toByteArray()
        val length = intToBigEndian(body.size)
        val frame = length + body
        val input = java.io.ByteArrayInputStream(frame)
        assertNull(ProtocolCodec.read(input))
    }

    @Test
    fun invalidJsonThrows() {
        val body = "{bad".toByteArray()
        val length = intToBigEndian(body.size)
        val frame = length + body
        val input = java.io.ByteArrayInputStream(frame)
        assertThrows(ProtocolError.InvalidJSON::class.java) { ProtocolCodec.read(input) }
    }

    @Test
    fun unsupportedVersionThrows() {
        val body = """{"version":2,"type":"ping","payload":{}}""".toByteArray()
        val length = intToBigEndian(body.size)
        val frame = length + body
        val input = java.io.ByteArrayInputStream(frame)
        assertThrows(ProtocolError.UnsupportedVersion::class.java) { ProtocolCodec.read(input) }
    }

    @Test
    fun missingRequiredFieldThrows() {
        val body = """{"version":1,"type":"hello","payload":{"capabilities":[]}}""".toByteArray()
        val length = intToBigEndian(body.size)
        val frame = length + body
        val input = java.io.ByteArrayInputStream(frame)
        assertThrows(ProtocolError.MissingField::class.java) { ProtocolCodec.read(input) }
    }

    @Test
    fun cleanEofReturnsNull() {
        val input = java.io.ByteArrayInputStream(byteArrayOf())
        assertNull(ProtocolCodec.read(input))
    }

    @Test
    fun writeSendsBytes() {
        val output = java.io.ByteArrayOutputStream()
        ProtocolCodec.write(output, ping)
        val input = java.io.ByteArrayInputStream(output.toByteArray())
        assertEquals(ping, ProtocolCodec.read(input))
    }

    private fun assertThrows(expected: Class<out Throwable>, block: () -> Unit) {
        try {
            block()
            throw AssertionError("Expected ${expected.simpleName} but no exception was thrown")
        } catch (e: Throwable) {
            if (!expected.isInstance(e)) {
                throw AssertionError("Expected ${expected.simpleName} but got ${e.javaClass.simpleName}", e)
            }
        }
    }

    private fun intToBigEndian(value: Int): ByteArray {
        return byteArrayOf(
            ((value shr 24) and 0xFF).toByte(),
            ((value shr 16) and 0xFF).toByte(),
            ((value shr 8) and 0xFF).toByte(),
            (value and 0xFF).toByte()
        )
    }
}
