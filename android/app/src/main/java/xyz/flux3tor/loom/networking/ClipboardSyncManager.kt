package xyz.flux3tor.loom.networking

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import xyz.flux3tor.loom.models.Device

/**
 * Synchronizes clipboard content between this Android device and paired peers.
 *
 * Listens for system clipboard changes and pushes them to connected peers.
 * When a clipboard message arrives from a peer, writes it to the local clipboard
 * — but only if it differs from what's already there, preventing echo loops.
 *
 * Loop prevention: every outgoing clipboard message is tagged with the local
 * device's fingerprint (via the pairing layer). Incoming messages whose text
 * matches the current local clipboard are ignored.
 *
 * Clipboard read/write are injected ([clipboard]) so the dedupe and loop-prevention
 * logic can be unit-tested without an Android [Context] or the framework
 * ClipboardManager. Production uses [RealClipboard].
 */
class ClipboardSyncManager(
    private val clipboard: Clipboard,
    private val sender: ClipboardSender,
) {

    /** Abstraction over the system clipboard so the sync logic is testable. */
    interface Clipboard {
        /** Current primary clipboard text, or null if empty/unavailable. */
        fun getText(): String?

        /** Replace the primary clipboard with [text]. */
        fun setText(text: String)

        /** Register a listener invoked when the primary clipboard changes. */
        fun addListener(listener: () -> Unit)

        /** Remove a previously registered listener. */
        fun removeListener(listener: () -> Unit)
    }

    /** Production implementation backed by Android's [ClipboardManager]. */
    internal class RealClipboard(
        private val context: Context,
    ) : Clipboard {
        private val manager =
            context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager

        override fun getText(): String? {
            return try {
                val clip = manager.primaryClip
                if (clip == null || clip.itemCount == 0) return null
                clip.getItemAt(0).text?.toString()
            } catch (e: Exception) {
                null
            }
        }

        override fun setText(text: String) {
            try {
                val clip = ClipData.newPlainText("loom", text)
                manager.setPrimaryClip(clip)
            } catch (e: Exception) {
                // Best-effort write; ignore failures.
            }
        }

        override fun addListener(listener: () -> Unit) {
            manager.addPrimaryClipChangedListener(listener)
        }

        override fun removeListener(listener: () -> Unit) {
            manager.removePrimaryClipChangedListener(listener)
        }
    }

    /** Last text we sent outbound — used to avoid re-sending our own changes. */
    private var lastSentText: String? = null

    /** Last text we received inbound — used to avoid re-sending peer changes. */
    private var lastReceivedText: String? = null

    /** Currently connected peer device (set when a pairing session is active). */
    private var connectedDevice: Device? = null

    private val scope = CoroutineScope(Dispatchers.IO + Job())

    private val primaryClipChangedListener: () -> Unit = {
        onLocalClipboardChanged()
    }

    fun start() {
        clipboard.addListener(primaryClipChangedListener)
    }

    fun stop() {
        clipboard.removeListener(primaryClipChangedListener)
    }

    /** Call when a pairing connection is established with a peer. */
    fun setConnectedDevice(device: Device?) {
        connectedDevice = device
    }

    /** Clear the connected peer (disconnect). Stops clipboard delivery to it. */
    fun clearConnectedDevice() {
        connectedDevice = null
    }

    /** Call when a clipboard message is received from a peer. */
    fun onIncomingClipboard(message: ProtocolMessage.Clipboard) {
        val normalized = message.text.trimEnd()
        val current = clipboard.getText()

        if (normalized == current) {
            return // Already matches — skip, prevents echo loops
        }

        lastReceivedText = normalized
        clipboard.setText(normalized)
    }

    private fun onLocalClipboardChanged() {
        val text = clipboard.getText() ?: return

        if (text == lastSentText || text == lastReceivedText) {
            return // Already synced — skip
        }

        val device = connectedDevice ?: return

        scope.launch {
            val result = sender.sendMessage(
                device = device,
                message = ProtocolMessage.Clipboard(
                    id = java.util.UUID.randomUUID().toString(),
                    text = text,
                    timestamp = System.currentTimeMillis()
                )
            )

            if (result.isSuccess) {
                lastSentText = text
            }
        }
    }
}
