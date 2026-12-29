package xyz.flux3tor.loom.networking

import xyz.flux3tor.loom.models.Device

/**
 * Holds the shared [NotificationSyncManager] instance so it can be accessed from
 * both [MainActivity] (which owns the [ConnectionManager] sender) and
 * [NotificationListenerService] (which is instantiated by the system).
 */
object NotificationSyncHolder {
    @Volatile
    var instance: NotificationSyncManager? = null
}
