package xyz.flux3tor.loom.networking

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Binder
import android.os.Build
import android.os.IBinder
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import xyz.flux3tor.loom.MainActivity
import xyz.flux3tor.loom.R

class LoomSyncService : Service() {
    private val current = MutableStateFlow<SyncRuntime?>(null)
    internal val runtime = current.asStateFlow()
    private val localBinder = LocalBinder()

    inner class LocalBinder : Binder() {
        val service: LoomSyncService
            get() = this@LoomSyncService
    }

    override fun onCreate() {
        super.onCreate()
        (getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager).createNotificationChannel(
            NotificationChannel(CHANNEL_ID, "Device connection", NotificationManager.IMPORTANCE_LOW)
        )
    }

    override fun onBind(intent: Intent?): IBinder = localBinder

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopRuntime()
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return START_NOT_STICKY
        }

        ServiceCompat.startForeground(
            this,
            NOTIFICATION_ID,
            notification(current.value?.connectionManager?.connectionStatus?.value ?: ConnectionStatus.Disconnected),
            if (Build.VERSION.SDK_INT >= 29) ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE else 0
        )

        if (current.value == null) {
            val instance = SyncRuntime(applicationContext, ::publishStatus)
            current.value = instance
            instance.start()
        }
        return START_STICKY
    }

    private fun notification(status: ConnectionStatus): Notification {
        val openIntent = Intent(this, MainActivity::class.java).addFlags(
            Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        )
        val open = PendingIntent.getActivity(
            this, 0, openIntent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val stop = PendingIntent.getService(
            this, 1, Intent(this, LoomSyncService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val message = when (status) {
            is ConnectionStatus.Connected -> "Connected · sync is running"
            is ConnectionStatus.Connecting -> "Connecting to your Mac"
            is ConnectionStatus.AwaitingApproval -> "Waiting for pairing approval"
            ConnectionStatus.Disconnected -> "Waiting for your Mac"
        }

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_pair)
            .setContentTitle("loom.")
            .setContentText(message)
            .setContentIntent(open)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .addAction(android.R.drawable.ic_menu_close_clear_cancel, "Stop sync", stop)
            .build()
    }

    private fun publishStatus(status: ConnectionStatus) {
        if (current.value == null) return
        if (Build.VERSION.SDK_INT < 33 ||
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED
        ) {
            (getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager).notify(NOTIFICATION_ID, notification(status))
        }
    }

    private fun stopRuntime() {
        val instance = current.value
        current.value = null
        instance?.stop()
    }

    override fun onDestroy() {
        stopRuntime()
        super.onDestroy()
    }

    companion object {
        private const val CHANNEL_ID = "loom.connection"
        private const val NOTIFICATION_ID = 1042
        private const val ACTION_STOP = "xyz.flux3tor.loom.STOP_SYNC"
    }
}

internal class SyncRuntime(
    private val context: Context,
    private val onStatus: (ConnectionStatus) -> Unit
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val prefs = context.getSharedPreferences("xyz.flux3tor.loom.settings", Context.MODE_PRIVATE)
    val connectionManager = ConnectionManager(context)
    val clipboardSync = ClipboardSyncManager(
        clipboard = ClipboardSyncManager.RealClipboard(context),
        sender = connectionManager,
        context = context
    )
    val notificationSync = NotificationSyncManager(connectionManager, context)
    val discovery = DiscoveryService(context)

    private var manualPairing = false
    private var stopped = false
    private var started = false
    private var failedRounds = 0

    fun start() {
        if (started || stopped) return
        started = true

        connectionManager.start { message ->
            if (message is ProtocolMessage.Clipboard) clipboardSync.onIncomingClipboard(message)
        }

        clipboardSync.setEnabled(prefs.getBoolean("clipboardEnabled", true))
        clipboardSync.start()
        refreshNotificationAccess()
        NotificationSyncHolder.instance = notificationSync
        discovery.start()

        scope.launch {
            connectionManager.connectionStatus.collect { status ->
                val device = (status as? ConnectionStatus.Connected)?.device
                clipboardSync.setConnectedDevice(device)
                notificationSync.setConnectedDevice(device)
                onStatus(status)
            }
        }

        scope.launch {
            while (isActive) {
                if (!manualPairing && connectionManager.connectionStatus.value == ConnectionStatus.Disconnected) {
                    val paired = PairingManager.get(context).pairedDevices
                    if (paired.isNotEmpty()) {
                        discovery.start()
                        val candidates = discovery.devices.value.filter { it.isResolved }
                        for (device in candidates) {
                            if (manualPairing || !isActive) break
                            if (connectionManager.reconnect(device).isSuccess) break
                        }

                        if (!manualPairing && connectionManager.connectionStatus.value == ConnectionStatus.Disconnected) {
                            failedRounds++
                            if (failedRounds >= 6) {
                                failedRounds = 0
                                discovery.restart()
                            }
                        } else {
                            failedRounds = 0
                        }
                    }
                } else if (connectionManager.connectionStatus.value is ConnectionStatus.Connected) {
                    failedRounds = 0
                }

                delay(4_000)
            }
        }
        Log.i("loom.connection", "Background sync started")
    }

    fun refreshNotificationAccess(): Boolean {
        val granted = context.packageName in NotificationManagerCompat.getEnabledListenerPackages(context)
        notificationSync.setEnabled(prefs.getBoolean("notificationEnabled", false) && granted)
        return granted
    }

    fun beginManualPairing() {
        if (stopped || manualPairing) return
        manualPairing = true
        connectionManager.cancelPending()
        if (Build.VERSION.SDK_INT >= 37) discovery.restart(manual = true) else discovery.start()
    }

    fun endManualPairing() {
        if (stopped || !manualPairing) return
        manualPairing = false
        connectionManager.cancelPending()
        failedRounds = 0
        if (Build.VERSION.SDK_INT >= 37) discovery.restart()
    }

    fun stop() {
        if (stopped) return
        stopped = true
        clipboardSync.setFocused(false)
        if (NotificationSyncHolder.instance === notificationSync) NotificationSyncHolder.instance = null
        connectionManager.stop()
        discovery.stop()
        clipboardSync.stop()
        notificationSync.setEnabled(false)
        notificationSync.setConnectedDevice(null)
        scope.cancel()
        Log.i("loom.connection", "Background sync stopped")
    }
}
