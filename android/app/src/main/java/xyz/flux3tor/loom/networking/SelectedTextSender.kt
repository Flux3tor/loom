package xyz.flux3tor.loom.networking

import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal enum class SelectedTextResult {
    SENT,
    EMPTY,
    DISABLED,
    OFFLINE,
    TOO_LARGE,
    FAILED
}

internal suspend fun sendSelectedText(
    text: String,
    enabled: Boolean,
    status: ConnectionStatus,
    sender: ClipboardSender
): SelectedTextResult {
    if (text.isEmpty()) return SelectedTextResult.EMPTY
    if (!enabled) return SelectedTextResult.DISABLED
    val device = (status as? ConnectionStatus.Connected)?.device
        ?: return SelectedTextResult.OFFLINE
    val message = ProtocolMessage.Clipboard(
        id = UUID.randomUUID().toString(),
        text = text,
        timestamp = System.currentTimeMillis()
    )
    return try {
        withContext(Dispatchers.IO) {
            ProtocolCodec.encode(message)
            if (sender.sendMessage(device, message).isSuccess) {
                SelectedTextResult.SENT
            } else {
                SelectedTextResult.FAILED
            }
        }
    } catch (error: CancellationException) {
        throw error
    } catch (_: ProtocolError.FrameTooLarge) {
        SelectedTextResult.TOO_LARGE
    } catch (_: Exception) {
        SelectedTextResult.FAILED
    }
}
