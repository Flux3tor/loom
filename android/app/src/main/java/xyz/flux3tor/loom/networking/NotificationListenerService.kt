package xyz.flux3tor.loom.networking

import android.app.Notification
import android.content.Context
import android.service.notification.StatusBarNotification
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import xyz.flux3tor.loom.models.Device

/**
 * Listens for notifications posted by other apps and forwards them to the paired
 * peer via the shared [NotificationSyncManager].
 *
 * Requires the user to grant notification access in Settings → Apps → Special app
 * access → Notification access → loom.
 */
class NotificationListenerService : android.service.notification.NotificationListenerService() {

    override fun onCreate() {
        super.onCreate()
    }

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        super.onNotificationPosted(sbn)

        val packageName = sbn.packageName
        if (packageName == this.packageName) return
        val appName = getAppName(packageName)
        val notification = sbn.notification
        val title = notification.extras?.getCharSequence(Notification.EXTRA_TITLE)?.toString()
        val body = notification.extras?.getCharSequence(Notification.EXTRA_TEXT)?.toString()
        val timestamp = sbn.postTime

        CoroutineScope(Dispatchers.IO + Job()).launch {
            NotificationSyncHolder.instance?.sendPostedNotification(
                id = sbn.key,
                packageName = packageName,
                appName = appName,
                title = title,
                body = body,
                timestamp = timestamp
            )
        }
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification) {
        super.onNotificationRemoved(sbn)

        CoroutineScope(Dispatchers.IO + Job()).launch {
            NotificationSyncHolder.instance?.sendRemovedNotification(id = sbn.key)
        }
    }

    private fun getAppName(packageName: String): String {
        return try {
            packageManager.getApplicationInfo(packageName, 0).loadLabel(packageManager).toString()
        } catch (e: Exception) {
            packageName
        }
    }
}
