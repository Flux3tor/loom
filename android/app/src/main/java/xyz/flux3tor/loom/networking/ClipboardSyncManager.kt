package xyz.flux3tor.loom.networking

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.cancel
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
    private val context: Context? = null,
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

        private val listeners = mutableMapOf<() -> Unit, ClipboardManager.OnPrimaryClipChangedListener>()

        override fun addListener(listener: () -> Unit) {
            if (listeners.containsKey(listener)) return
            val callback = ClipboardManager.OnPrimaryClipChangedListener { listener() }
            listeners[listener] = callback
            manager.addPrimaryClipChangedListener(callback)
        }

        override fun removeListener(listener: () -> Unit) {
            listeners.remove(listener)?.let { manager.removePrimaryClipChangedListener(it) }
        }
    }

    /** Last text we sent outbound — used to avoid re-sending our own changes. */
    @Volatile private var lastSentText: String? = null

    /** Last text we received inbound — used to avoid re-sending peer changes. */
    @Volatile private var lastReceivedText: String? = null

    /** Currently connected peer device (set when a pairing session is active). */
    @Volatile private var connectedDevice: Device? = null
    @Volatile private var enabled = true
    private var focused = context == null

    fun setEnabled(value: Boolean) {
        enabled = value
    }

    fun setFocused(value: Boolean) {
        focused = value
        if (focused) onLocalClipboardChanged()
    }

    private val scope = CoroutineScope(Dispatchers.IO + Job())

    private val primaryClipChangedListener: () -> Unit = {
        onLocalClipboardChanged()
    }

    fun start() {
        clipboard.addListener(primaryClipChangedListener)
    }

    fun stop() {
        clipboard.removeListener(primaryClipChangedListener)
        scope.cancel()
    }

    /** Call when a pairing connection is established with a peer. */
    fun setConnectedDevice(device: Device?) {
        connectedDevice = device
        lastSentText = null
        lastReceivedText = null
    }

    /** Clear the connected peer (disconnect). Stops clipboard delivery to it. */
    fun clearConnectedDevice() {
        connectedDevice = null
    }

    /** Call when a clipboard message is received from a peer. */
    fun onIncomingClipboard(message: ProtocolMessage.Clipboard) {
        if (!enabled) return
        val normalized = message.text
        val current = if (focused) clipboard.getText() else null

        if (normalized == current) {
            return // Already matches — skip, prevents echo loops
        }

        lastReceivedText = normalized
        clipboard.setText(normalized)
        context?.let { ClipboardHistoryManager.get(it).add(normalized) }
    }

    private fun onLocalClipboardChanged() {
        if (!enabled || !focused) return
        val text = clipboard.getText() ?: return

        if (text == lastReceivedText) {
            lastReceivedText = null
            lastSentText = text
            return
        }
        lastReceivedText = null
        if (text == lastSentText) return

        context?.let { ctx ->
            ClipboardHistoryManager.get(ctx).add(text)
        }

        val device = connectedDevice ?: return

        scope.launch {
            if (!enabled || connectedDevice != device) return@launch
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
