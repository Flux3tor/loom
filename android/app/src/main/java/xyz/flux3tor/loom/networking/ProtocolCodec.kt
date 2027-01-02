package xyz.flux3tor.loom.networking

import java.io.EOFException
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import java.nio.charset.StandardCharsets

internal const val PROTOCOL_VERSION = 1
internal const val MAX_FRAME_SIZE = 1_048_576

sealed interface ProtocolMessage {
    data class Hello(
        val name: String,
        val capabilities: List<String>,
        val pairingToken: String? = null
    ) : ProtocolMessage
    object PairingAccepted : ProtocolMessage
    object PairingDeclined : ProtocolMessage
    object PairingCommit : ProtocolMessage
    object PairingReady : ProtocolMessage
    object Ping : ProtocolMessage
    object Pong : ProtocolMessage
    data class Clipboard(
        val id: String,
        val text: String,
        val timestamp: Long
    ) : ProtocolMessage
    data class Notification(
        val id: String,
        val app: String,
        val title: String,
        val body: String,
        val timestamp: Long
    ) : ProtocolMessage
    data class NotificationRemoved(val id: String) : ProtocolMessage
}

sealed class ProtocolError(message: String) : Exception(message) {
    object InvalidFrameLength : ProtocolError("invalid frame length")
    object FrameTooLarge : ProtocolError("frame too large")
    object InvalidJSON : ProtocolError("invalid JSON")
    object UnsupportedVersion : ProtocolError("unsupported version")
    data class MissingField(val field: String) : ProtocolError("missing field: $field")
    data class InvalidField(val field: String) : ProtocolError("invalid field: $field")
    object IncompleteFrame : ProtocolError("incomplete frame")
}

object ProtocolCodec {

    fun encode(message: ProtocolMessage): ByteArray {
        val payload = mutableMapOf<String, Any>()

        when (message) {
            is ProtocolMessage.Hello -> {
                payload["name"] = message.name
                payload["capabilities"] = message.capabilities
                message.pairingToken?.let { payload["pairingToken"] = it }
            }
            ProtocolMessage.PairingAccepted, ProtocolMessage.PairingDeclined, ProtocolMessage.PairingCommit, ProtocolMessage.PairingReady -> {}
            is ProtocolMessage.Ping -> {}
            is ProtocolMessage.Pong -> {}
            is ProtocolMessage.Clipboard -> {
                payload["id"] = message.id
                payload["text"] = message.text
                payload["timestamp"] = message.timestamp
            }
            is ProtocolMessage.Notification -> {
                payload["id"] = message.id
                payload["app"] = message.app
                payload["title"] = message.title
                payload["body"] = message.body
                payload["timestamp"] = message.timestamp
            }
            is ProtocolMessage.NotificationRemoved -> {
                payload["id"] = message.id
            }
        }

        val map = mapOf(
            "version" to PROTOCOL_VERSION,
            "type" to messageType(message),
            "payload" to payload
        )

        val body = encodeJson(map).toByteArray(StandardCharsets.UTF_8)
        validateBody(body)

        val length = FrameLength.bigEndianBytes(body.size)
        return length + body
    }

    fun write(output: OutputStream, message: ProtocolMessage) {
        val frame = encode(message)
        output.write(frame)
    }

    fun read(input: InputStream): ProtocolMessage? {
        val lengthBytes = readExact(input, 4) ?: return null
        val length = ByteBuffer.wrap(lengthBytes).getInt()

        if (length <= 0 || length > MAX_FRAME_SIZE) {
            throw ProtocolError.InvalidFrameLength
        }

        val body = readExact(input, length) ?: throw EOFException("Unexpected end of stream")
        val frame = parseFrame(body)

        return messageFromFrame(frame)
    }

    internal fun messageFromFrame(frame: InternalFrame): ProtocolMessage? {
        if (frame.version != PROTOCOL_VERSION) {
            throw ProtocolError.UnsupportedVersion
        }

        return when (frame.type) {
            "hello" -> {
                val name = requireString(frame.payload["name"], "name")
                require(!name.isEmpty()) { "name must not be empty" }
                val capabilities = requireArray(frame.payload["capabilities"], "capabilities")
                    .map { requireString(it, "capabilities element") }

                val pairingToken: String? =
                    frame.payload["pairingToken"]?.let { requireString(it, "pairingToken") }

                ProtocolMessage.Hello(name, capabilities, pairingToken)
            }
            "pairing_accepted" -> ProtocolMessage.PairingAccepted
            "pairing_declined" -> ProtocolMessage.PairingDeclined
            "pairing_commit" -> ProtocolMessage.PairingCommit
            "pairing_ready" -> ProtocolMessage.PairingReady
            "ping" -> ProtocolMessage.Ping
            "pong" -> ProtocolMessage.Pong
            "clipboard" -> {
                val id = requireString(frame.payload["id"], "id")
                require(!id.isEmpty()) { "id must not be empty" }
                val text = requireString(frame.payload["text"], "text")
                val timestamp = requireLong(frame.payload["timestamp"], "timestamp")
                ProtocolMessage.Clipboard(id, text, timestamp)
            }
            "notification" -> {
                val id = requireString(frame.payload["id"], "id")
                require(!id.isEmpty()) { "id must not be empty" }
                val app = requireString(frame.payload["app"], "app")
                val title = requireString(frame.payload["title"], "title")
                val body = requireString(frame.payload["body"], "body")
                val timestamp = requireLong(frame.payload["timestamp"], "timestamp")
                ProtocolMessage.Notification(id, app, title, body, timestamp)
            }
            "notification_removed" -> {
                val id = requireString(frame.payload["id"], "id")
                require(!id.isEmpty()) { "id must not be empty" }
                ProtocolMessage.NotificationRemoved(id)
            }
            else -> null
        }
    }

    private fun messageType(message: ProtocolMessage): String {
        return when (message) {
            is ProtocolMessage.Hello -> "hello"
            ProtocolMessage.PairingAccepted -> "pairing_accepted"
            ProtocolMessage.PairingDeclined -> "pairing_declined"
            ProtocolMessage.PairingCommit -> "pairing_commit"
            ProtocolMessage.PairingReady -> "pairing_ready"
            is ProtocolMessage.Ping -> "ping"
            is ProtocolMessage.Pong -> "pong"
            is ProtocolMessage.Clipboard -> "clipboard"
            is ProtocolMessage.Notification -> "notification"
            is ProtocolMessage.NotificationRemoved -> "notification_removed"
        }
    }

    private fun encodeJson(map: Map<String, Any>): String {
        val builder = StringBuilder()
        writeJsonValue(builder, map)
        return builder.toString()
    }

    private fun writeJsonValue(builder: StringBuilder, value: Any?) {
        when (value) {
            is Map<*, *> -> {
                builder.append('{')
                val entries = value.entries
                for ((index, entry) in entries.withIndex()) {
                    if (index > 0) builder.append(',')
                    writeJsonString(builder, entry.key.toString())
                    builder.append(':')
                    writeJsonValue(builder, entry.value)
                }
                builder.append('}')
            }
            is List<*> -> {
                builder.append('[')
                for ((index, item) in value.withIndex()) {
                    if (index > 0) builder.append(',')
                    writeJsonValue(builder, item)
                }
                builder.append(']')
            }
            is String -> writeJsonString(builder, value)
            is Number -> builder.append(value.toString())
            is Boolean -> builder.append(if (value) "true" else "false")
            else -> builder.append("null")
        }
    }

    private fun writeJsonString(builder: StringBuilder, value: String) {
        builder.append('"')
        for (char in value) {
            when (char) {
                '"' -> builder.append("\\\"")
                '\\' -> builder.append("\\\\")
                '\b' -> builder.append("\\b")
                '\n' -> builder.append("\\n")
                '\r' -> builder.append("\\r")
                '\t' -> builder.append("\\t")
                else -> if (char.code <= 0x1F) {
                    builder.append("\\u%04x".format(char.code.toInt()))
                } else {
                    builder.append(char)
                }
            }
        }
        builder.append('"')
    }

    internal data class InternalFrame(
        val version: Int,
        val type: String,
        val payload: Map<String, Any?>
    )

    private fun parseFrame(body: ByteArray): InternalFrame {
        val text = String(body, StandardCharsets.UTF_8)
        val parsed = parseJson(text) ?: throw ProtocolError.InvalidJSON

        if (parsed !is Map<*, *>) {
            throw ProtocolError.InvalidJSON
        }

        val map = parsed as Map<String, Any>

        val version = map["version"] ?: throw ProtocolError.MissingField("version")
        if (version !is Number) {
            throw ProtocolError.InvalidField("version")
        }
        val versionInt = version.toInt()

        val type = map["type"] ?: throw ProtocolError.MissingField("type")
        if (type !is String) {
            throw ProtocolError.InvalidField("type")
        }

        val rawPayload = map["payload"]
        val payload = if (rawPayload is Map<*, *>) {
            rawPayload as Map<String, Any?>
        } else if (rawPayload == null) {
            emptyMap()
        } else {
            throw ProtocolError.InvalidField("payload")
        }

        return InternalFrame(versionInt, type, payload)
    }

    private fun parseJson(text: String): Any? {
        val parser = JsonParser(text)
        val result = parser.parseValue()
        parser.skipWhitespace()
        if (parser.index < text.length) {
            throw ProtocolError.InvalidJSON
        }
        return result
    }

    private fun requireString(value: Any?, field: String): String {
        if (value == null || value !is String) {
            throw ProtocolError.MissingField(field)
        }
        return value
    }

    private fun requireArray(value: Any?, field: String): List<Any> {
        if (value == null || value !is List<*>) {
            throw ProtocolError.MissingField(field)
        }
        return (value as List<*>).map { it as Any }
    }

    private fun requireLong(value: Any?, field: String): Long {
        if (value == null || value !is Number) {
            throw ProtocolError.MissingField(field)
        }
        return value.toLong()
    }

    private fun readExact(input: InputStream, byteCount: Int): ByteArray? {
        val buffer = ByteArray(byteCount)
        var offset = 0

        while (offset < byteCount) {
            val read = input.read(buffer, offset, byteCount - offset)
            if (read == -1) {
                return if (offset == 0) null else throw EOFException("Unexpected end of stream")
            }
            offset += read
        }

        return buffer
    }

    private fun validateBody(body: ByteArray) {
        if (body.size <= 0) {
            throw ProtocolError.InvalidFrameLength
        }
        if (body.size > MAX_FRAME_SIZE) {
            throw ProtocolError.FrameTooLarge
        }
    }

    internal object FrameLength {
        fun bigEndianBytes(value: Int): ByteArray {
            return byteArrayOf(
                ((value shr 24) and 0xFF).toByte(),
                ((value shr 16) and 0xFF).toByte(),
                ((value shr 8) and 0xFF).toByte(),
                (value and 0xFF).toByte()
            )
        }
    }

    private class JsonParser(private val text: String) {
        var index = 0

        private fun currentChar(): Char {
            return text[index]
        }

        private fun hasMore(): Boolean {
            return index < text.length
        }

        private fun advance() {
            index++
        }

        fun skipWhitespace() {
            while (hasMore() && currentChar().isWhitespace()) {
                advance()
            }
        }

        fun parseValue(): Any? {
            skipWhitespace()
            if (!hasMore()) {
                throw ProtocolError.InvalidJSON
            }

            return when (currentChar()) {
                '{' -> parseObject()
                '[' -> parseArray()
                '"' -> parseString()
                't', 'f' -> parseBoolean()
                'n' -> parseNull()
                '-' -> parseNumber()
                in '0'..'9' -> parseNumber()
                else -> throw ProtocolError.InvalidJSON
            }
        }

        private fun parseObject(): Map<String, Any?> {
            advance() // {
            skipWhitespace()
            val map = mutableMapOf<String, Any?>()

            if (hasMore() && currentChar() == '}') {
                advance()
                return map
            }

            while (true) {
                skipWhitespace()
                if (!hasMore() || currentChar() != '"') {
                    throw ProtocolError.InvalidJSON
                }
                val key = parseString() as String

                skipWhitespace()
                if (!hasMore() || currentChar() != ':') {
                    throw ProtocolError.InvalidJSON
                }
                advance() // :

                val value = parseValue()
                map[key] = value

                skipWhitespace()
                if (!hasMore()) {
                    throw ProtocolError.InvalidJSON
                }

                when (currentChar()) {
                    ',' -> {
                        advance()
                        continue
                    }
                    '}' -> {
                        advance()
                        return map
                    }
                    else -> throw ProtocolError.InvalidJSON
                }
            }
        }

        private fun parseArray(): List<Any?> {
            advance() // [
            skipWhitespace()
            val list = mutableListOf<Any?>()

            if (hasMore() && currentChar() == ']') {
                advance()
                return list
            }

            while (true) {
                val value = parseValue()
                list.add(value)

                skipWhitespace()
                if (!hasMore()) {
                    throw ProtocolError.InvalidJSON
                }

                when (currentChar()) {
                    ',' -> {
                        advance()
                        continue
                    }
                    ']' -> {
                        advance()
                        return list
                    }
                    else -> throw ProtocolError.InvalidJSON
                }
            }
        }

        private fun parseString(): String {
            advance() // opening quote
            val builder = StringBuilder()

            while (hasMore()) {
                val char = currentChar()
                advance()

                when (char) {
                    '"' -> return builder.toString()
                    '\\' -> {
                        if (!hasMore()) {
                            throw ProtocolError.InvalidJSON
                        }
                        val escaped = currentChar()
                        advance()
                        builder.append(when (escaped) {
                            '"' -> '"'
                            '\\' -> '\\'
                            '/' -> '/'
                            'b' -> '\b'
                            'f' -> Char(0x0C)
                            'n' -> '\n'
                            'r' -> '\r'
                            't' -> '\t'
                            'u' -> {
                                if (index + 4 > text.length) {
                                    throw ProtocolError.InvalidJSON
                                }
                                val hex = text.substring(index, index + 4)
                                index += 4
                                Char(Integer.parseInt(hex, 16))
                            }
                            else -> throw ProtocolError.InvalidJSON
                        })
                    }
                    else -> builder.append(char)
                }
            }

            throw ProtocolError.InvalidJSON
        }

        private fun parseBoolean(): Any {
            if (text.startsWith("true", index)) {
                index += 4
                return true
            }
            if (text.startsWith("false", index)) {
                index += 5
                return false
            }
            throw ProtocolError.InvalidJSON
        }

        private fun parseNull(): Any? {
            if (text.startsWith("null", index)) {
                index += 4
                return null
            }
            throw ProtocolError.InvalidJSON
        }

        private fun parseNumber(): Any {
            val start = index

            if (currentChar() == '-') {
                advance()
            }

            while (hasMore() && (currentChar().isDigit() || currentChar() == '.' || currentChar() == 'e' || currentChar() == 'E' || currentChar() == '+' || currentChar() == '-')) {
                advance()
            }

            val numberText = text.substring(start, index)

            if (numberText.contains('.') || numberText.contains('e') || numberText.contains('E')) {
                return numberText.toDouble()
            }

            return numberText.toLong()
        }
    }
}
