package xyz.flux3tor.loom.networking

import xyz.flux3tor.loom.models.Device

/**
 * Sends notification mirroring messages to a paired peer.
 *
 * Notifications posted on this Android device are forwarded to connected peers
 * over the mutual-TLS channel. An app filter can suppress notifications from
 * sensitive apps (e.g. banking, password managers) so they never leave the
 * device.
 *
 * Thread-safe: all mutable state is guarded by [stateLock].
 */
class NotificationSyncManager(private val sender: ClipboardSender) {

    private val stateLock = java.util.concurrent.locks.ReentrantLock()

    private var connectedDevice: Device? = null

    /// Package names whose notifications must never be mirrored.
    private val blockedPackages = mutableSetOf<String>()

    /// Last notification IDs we have forwarded, used to dedupe removal echoes.
    private var forwardedIds = mutableSetOf<String>()

    /// Set the currently connected peer device.
    fun setConnectedDevice(device: Device?) {
        stateLock.lock()
        try {
            connectedDevice = device
        } finally {
            stateLock.unlock()
        }
    }

    /// Clear the connected peer (disconnect). Stops notification delivery to it.
    fun clearConnectedDevice() {
        stateLock.lock()
        try {
            connectedDevice = null
        } finally {
            stateLock.unlock()
        }
    }

    /// Add a package to the blocklist. Notifications from this app are dropped.
    fun addBlockedPackage(packageName: String) {
        stateLock.lock()
        try {
            blockedPackages.add(packageName)
        } finally {
            stateLock.unlock()
        }
    }

    /// Remove a package from the blocklist.
    fun removeBlockedPackage(packageName: String) {
        stateLock.lock()
        try {
            blockedPackages.remove(packageName)
        } finally {
            stateLock.unlock()
        }
    }

    /// Returns true if notifications from [packageName] are blocked.
    fun isBlocked(packageName: String): Boolean {
        stateLock.lock()
        try {
            return blockedPackages.contains(packageName)
        } finally {
            stateLock.unlock()
        }
    }

    /// Returns the current set of blocked package names (copy).
    fun blockedPackages(): Set<String> {
        stateLock.lock()
        try {
            return blockedPackages.toSet()
        } finally {
            stateLock.unlock()
        }
    }

    /// Forward a posted notification to the connected peer, if not blocked.
    suspend fun sendPostedNotification(
        id: String,
        packageName: String,
        appName: String,
        title: String?,
        body: String?,
        timestamp: Long
    ) {
        stateLock.lock()
        val device = connectedDevice
        val shouldSend =
            device != null &&
                !blockedPackages.contains(packageName) &&
                forwardedIds.add(id)
        stateLock.unlock()

        if (!shouldSend) return

        val message = ProtocolMessage.Notification(
            id = id,
            app = appName,
            title = title ?: "",
            body = body ?: "",
            timestamp = timestamp
        )
        sender.sendMessage(device, message)
    }

    /// Forward a removed notification to the connected peer, if we previously forwarded it.
    suspend fun sendRemovedNotification(id: String) {
        stateLock.lock()
        val device = connectedDevice
        val shouldSend = device != null && forwardedIds.remove(id)
        stateLock.unlock()

        if (!shouldSend) return

        val message = ProtocolMessage.NotificationRemoved(id = id)
        sender.sendMessage(device, message)
    }
}
