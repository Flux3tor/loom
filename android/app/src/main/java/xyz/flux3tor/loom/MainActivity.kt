package xyz.flux3tor.loom

import android.Manifest
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.Build
import android.os.IBinder
import android.content.SharedPreferences
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.lifecycleScope
import androidx.core.content.ContextCompat
import kotlinx.coroutines.launch
import xyz.flux3tor.loom.networking.DiscoveryService
import xyz.flux3tor.loom.networking.ClipboardSyncManager
import xyz.flux3tor.loom.networking.ConnectionManager
import xyz.flux3tor.loom.networking.ConnectionStatus
import xyz.flux3tor.loom.networking.LoomSyncService
import xyz.flux3tor.loom.networking.SyncRuntime
import xyz.flux3tor.loom.networking.NotificationSyncManager
import xyz.flux3tor.loom.networking.PairingManager
import xyz.flux3tor.loom.ui.components.*
import xyz.flux3tor.loom.ui.theme.Border
import xyz.flux3tor.loom.ui.theme.Background
import xyz.flux3tor.loom.ui.theme.ElevatedSurface
import xyz.flux3tor.loom.ui.theme.Foreground
import xyz.flux3tor.loom.ui.theme.LoomTheme
import xyz.flux3tor.loom.ui.theme.Muted
import xyz.flux3tor.loom.ui.theme.Surface

class MainActivity : ComponentActivity() {
    private var service by mutableStateOf<LoomSyncService?>(null)
    private var serviceRequested = false
    private var bound = false

    private val prefs: SharedPreferences by lazy {
        getSharedPreferences("xyz.flux3tor.loom.settings", Context.MODE_PRIVATE)
    }

    private var showPairing by mutableStateOf(false)
    private var showClipboardHistory by mutableStateOf(false)
    private var sharedText by mutableStateOf<String?>(null)
    private var clipboardEnabled by mutableStateOf(true)
    private var notificationEnabled by mutableStateOf(false)
    private var notificationPermission by mutableStateOf(false)

    private val requestNotificationPermission = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) {}

    private val serviceConnection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName, binder: IBinder) {
            service = (binder as LoomSyncService.LocalBinder).service
            updateFocus()
            refreshNotificationAccess()
        }

        override fun onServiceDisconnected(name: ComponentName) {
            service = null
        }
    }

    private fun startSync() {
        val intent = Intent(this, LoomSyncService::class.java)
        try {
            ContextCompat.startForegroundService(this, intent)
            if (!bound) {
                bound = bindService(intent, serviceConnection, BIND_AUTO_CREATE)
            }
        } catch (error: Exception) {
            Toast.makeText(this, "Could not start background sync", Toast.LENGTH_LONG).show()
        }
    }

    private fun updateClipboardEnabled(runtime: SyncRuntime, enabled: Boolean) {
        clipboardEnabled = enabled
        runtime.clipboardSync.setEnabled(enabled)
        prefs.edit().putBoolean("clipboardEnabled", enabled).apply()
    }

    private fun updateNotificationEnabled(runtime: SyncRuntime, enabled: Boolean) {
        notificationEnabled = enabled && notificationPermission
        prefs.edit().putBoolean("notificationEnabled", enabled).apply()
        runtime.notificationSync.setEnabled(notificationEnabled)
        if (enabled && !notificationPermission) {
            startActivity(Intent(android.provider.Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
        }
    }

    private fun refreshNotificationAccess() {
        notificationPermission = packageName in androidx.core.app.NotificationManagerCompat.getEnabledListenerPackages(this)
        notificationEnabled = prefs.getBoolean("notificationEnabled", false) && notificationPermission
        service?.runtime?.value?.refreshNotificationAccess()
    }

    private fun updateFocus() {
        service?.runtime?.value?.clipboardSync?.setFocused(hasWindowFocus())
    }

    override fun onStart() {
        super.onStart()
        if (!serviceRequested) {
            serviceRequested = true
            startSync()
        }
    }

    override fun onResume() {
        super.onResume()
        refreshNotificationAccess()
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED &&
            !prefs.getBoolean("askedConnectionNotification", false)
        ) {
            prefs.edit().putBoolean("askedConnectionNotification", true).apply()
            requestNotificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        service?.runtime?.value?.clipboardSync?.setFocused(hasFocus)
    }

    override fun onStop() {
        service?.runtime?.value?.clipboardSync?.setFocused(false)
        super.onStop()
    }

    private fun receiveShare(intent: android.content.Intent) {
        if (intent.action == android.content.Intent.ACTION_SEND && intent.type == "text/plain") {
            sharedText = intent.getCharSequenceExtra(android.content.Intent.EXTRA_TEXT)?.toString()
            intent.removeExtra(android.content.Intent.EXTRA_TEXT)
        }
    }

    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        receiveShare(intent)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        clipboardEnabled = prefs.getBoolean("clipboardEnabled", true)
        refreshNotificationAccess()

        receiveShare(intent)
        setContent {
            LoomTheme(darkTheme = true, dynamicColor = false) {
                val connectedService = service
                val runtime = if (connectedService != null) {
                    val instance by connectedService.runtime.collectAsState()
                    instance
                } else null

                LaunchedEffect(runtime) {
                    if (runtime != null) {
                        runtime.clipboardSync.setFocused(hasWindowFocus())
                        refreshNotificationAccess()
                    } else {
                        showPairing = false
                        showClipboardHistory = false
                    }
                }

                if (runtime == null) {
                    Box(
                        modifier = Modifier.fillMaxSize().background(Background).padding(24.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Text("loom.", fontSize = 40.sp, fontWeight = FontWeight.Bold, color = Foreground)
                            Text(
                                if (connectedService == null) "Starting sync…" else "Sync is paused",
                                color = Muted
                            )
                            Button(
                                onClick = ::startSync,
                                colors = ButtonDefaults.buttonColors(containerColor = Foreground, contentColor = Background)
                            ) { Text("Start sync") }
                        }
                    }
                    return@LoomTheme
                }

                val connectionManager = runtime.connectionManager
                val clipboardSync = runtime.clipboardSync
                val notificationSync = runtime.notificationSync
                val discovery = runtime.discovery
                LoomApp(
                    connectionManager = connectionManager,
                    clipboardSync = clipboardSync,
                    notificationSync = notificationSync,
                    showPairing = showPairing,
                    onShowPairingChange = {
                        showPairing = it
                        if (!it) runtime.endManualPairing()
                    },
                    showClipboardHistory = showClipboardHistory,
                    onShowClipboardHistoryChange = { showClipboardHistory = it },
                    onPair = {
                        runtime.beginManualPairing()
                        showPairing = true
                    },
                    discovery = discovery,
                    clipboardEnabled = clipboardEnabled,
                    onClipboardEnabledChange = { updateClipboardEnabled(runtime, it) },
                    notificationEnabled = notificationEnabled,
                    notificationPermission = notificationPermission,
                    onNotificationEnabledChange = { updateNotificationEnabled(runtime, it) }
                )
                sharedText?.let { text ->
                    val status by connectionManager.connectionStatus.collectAsState()
                    val connected = status as? ConnectionStatus.Connected
                    AlertDialog(
                        onDismissRequest = { sharedText = null },
                        containerColor = Surface,
                        title = { Text("Send to Mac") },
                        text = { Text(if (connected != null && clipboardEnabled) "Send the shared text to ${connected.deviceName}?" else "Connect your Mac and enable clip. first.", color = Muted) },
                        confirmButton = {
                            TextButton(
                                enabled = connected != null && clipboardEnabled,
                                onClick = {
                                    val device = connected?.device ?: return@TextButton
                                    sharedText = null
                                    lifecycleScope.launch {
                                        val message = xyz.flux3tor.loom.networking.ProtocolMessage.Clipboard(
                                            java.util.UUID.randomUUID().toString(), text, System.currentTimeMillis()
                                        )
                                        val result = connectionManager.sendMessage(device, message)
                                        android.widget.Toast.makeText(this@MainActivity, if (result.isSuccess) "Sent to Mac" else "Could not send", android.widget.Toast.LENGTH_SHORT).show()
                                    }
                                }
                            ) { Text("Send") }
                        },
                        dismissButton = { TextButton(onClick = { sharedText = null }) { Text("Cancel") } }
                    )
                }
            }
        }
    }

    override fun onDestroy() {
        service?.runtime?.value?.let { runtime ->
            runtime.clipboardSync.setFocused(false)
            if (showPairing) runtime.endManualPairing()
        }
        if (bound) {
            unbindService(serviceConnection)
            bound = false
        }
        service = null
        super.onDestroy()
    }

}

@Composable
fun LoomApp(
    connectionManager: ConnectionManager,
    clipboardSync: ClipboardSyncManager,
    notificationSync: NotificationSyncManager,
    showPairing: Boolean,
    onShowPairingChange: (Boolean) -> Unit,
    showClipboardHistory: Boolean,
    onShowClipboardHistoryChange: (Boolean) -> Unit,
    onPair: () -> Unit,
    discovery: DiscoveryService,
    clipboardEnabled: Boolean,
    onClipboardEnabledChange: (Boolean) -> Unit,
    notificationEnabled: Boolean,
    notificationPermission: Boolean,
    onNotificationEnabledChange: (Boolean) -> Unit
) {
    var selectedTab by rememberSaveable { mutableIntStateOf(0) }

    val tabs = listOf("Home", "Devices", "Settings")

    if (showClipboardHistory) {
        androidx.activity.compose.BackHandler { onShowClipboardHistoryChange(false) }
        ClipboardHistoryScreen(
            onDismiss = { onShowClipboardHistoryChange(false) },
            connectionManager = connectionManager,
            clipboardSync = clipboardSync
        )
        return
    }

    Scaffold(
        containerColor = Background,
        bottomBar = {
            Column {
                HorizontalDivider(color = Border)
                NavigationBar(containerColor = Background, tonalElevation = 0.dp) {
                    val icons = listOf(R.drawable.ic_home, R.drawable.ic_devices, R.drawable.ic_settings)
                    tabs.forEachIndexed { index, tab ->
                        NavigationBarItem(
                            selected = selectedTab == index,
                            onClick = { selectedTab = index },
                            icon = { Icon(painterResource(icons[index]), contentDescription = null, modifier = Modifier.size(22.dp)) },
                            label = { Text(tab, style = MaterialTheme.typography.labelMedium) },
                            colors = NavigationBarItemDefaults.colors(
                                selectedIconColor = Foreground, selectedTextColor = Foreground,
                                unselectedIconColor = Muted, unselectedTextColor = Muted,
                                indicatorColor = ElevatedSurface
                            )
                        )
                    }
                }
            }
        }
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(horizontal = 24.dp)
        ) {
            when (selectedTab) {
                0 -> HomeScreen(
                    onPair = onPair,
                    onOpenDevices = { selectedTab = 1 },
                    onOpenHistory = { onShowClipboardHistoryChange(true) },
                    clipboardEnabled = clipboardEnabled,
                    onClipboardEnabledChange = onClipboardEnabledChange,
                    notificationEnabled = notificationEnabled,
                    onNotificationEnabledChange = onNotificationEnabledChange,
                    connectionManager = connectionManager,
                    clipboardSync = clipboardSync,
                    notificationSync = notificationSync
                )
                1 -> DeviceScreen(
                    onPair = onPair,
                    connectionManager = connectionManager,
                    clipboardSync = clipboardSync,
                    notificationSync = notificationSync
                )
                2 -> SettingsScreen(
                    notificationSync = notificationSync,
                    clipboardEnabled = clipboardEnabled,
                    onClipboardEnabledChange = onClipboardEnabledChange,
                    notificationEnabled = notificationEnabled,
                    notificationPermissionGranted = notificationPermission,
                    onNotificationEnabledChange = onNotificationEnabledChange,
                    onOpenHistory = { onShowClipboardHistoryChange(true) }
                )
            }
        }
    }

    if (showPairing) {
        PairingView(
            onDismiss = { onShowPairingChange(false) },
            connectionManager = connectionManager,
            discovery = discovery
        )
    }

}

@Composable
fun HomeScreen(
    onPair: () -> Unit,
    onOpenDevices: () -> Unit,
    onOpenHistory: () -> Unit,
    clipboardEnabled: Boolean,
    onClipboardEnabledChange: (Boolean) -> Unit,
    notificationEnabled: Boolean,
    onNotificationEnabledChange: (Boolean) -> Unit,
    connectionManager: ConnectionManager,
    clipboardSync: ClipboardSyncManager,
    notificationSync: NotificationSyncManager
) {
    val context = LocalContext.current
    val pairingManager = remember { PairingManager.get(context) }
    val pairedDevices by pairingManager.devices.collectAsState()
    val connectionStatus by connectionManager.connectionStatus.collectAsState()
    val connected = connectionStatus as? ConnectionStatus.Connected
    val status = when (connectionStatus) {
        is ConnectionStatus.Connected -> "Connected"
        is ConnectionStatus.Connecting -> "Connecting"
        is ConnectionStatus.AwaitingApproval -> "Awaiting approval"
        ConnectionStatus.Disconnected -> if (pairedDevices.isEmpty()) "Not paired" else "Offline"
    }
    val peerName = connected?.let { active ->
        pairedDevices.firstOrNull { it.fingerprint == active.peerFingerprint }?.name ?: active.deviceName
    } ?: when (val state = connectionStatus) {
        is ConnectionStatus.Connecting -> state.deviceName
        is ConnectionStatus.AwaitingApproval -> state.deviceName
        else -> pairedDevices.firstOrNull()?.name ?: "Mac"
    }
    val description = when (connectionStatus) {
        is ConnectionStatus.Connected -> "Your Mac is ready to sync."
        is ConnectionStatus.Connecting -> "Connecting to your Mac…"
        is ConnectionStatus.AwaitingApproval -> "Accept the request on your Mac."
        ConnectionStatus.Disconnected -> if (pairedDevices.isEmpty()) "Pair your Mac to get started." else "Make sure both devices are on the same network."
    }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(top = 24.dp, bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(22.dp)
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text("loom.", fontSize = 45.sp, lineHeight = 52.sp, fontWeight = FontWeight.Bold, letterSpacing = (-2.7).sp, color = Foreground)
            Text("your devices, in sync.", color = Muted, fontSize = 14.sp)
        }

        LoomCard {
            Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text("Connection", color = Muted, style = MaterialTheme.typography.labelMedium, modifier = Modifier.weight(1f))
                    StatusPill(status, connected != null)
                }
                Row(
                    Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        IconTile(R.drawable.ic_phone, size = 62)
                        Text("This phone", color = Muted, fontSize = 12.sp, maxLines = 1)
                    }
                    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.weight(0.75f),
                        verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            Box(Modifier.weight(1f).height(1.dp).background(Border))
                            Icon(painterResource(R.drawable.ic_link), null, tint = if (connected != null) Foreground else Muted, modifier = Modifier.size(22.dp))
                            Box(Modifier.weight(1f).height(1.dp).background(Border))
                        }
                        Spacer(Modifier.height(14.dp))
                    }
                    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        IconTile(R.drawable.ic_devices, size = 62)
                        Text(peerName, color = if (connected != null) Foreground else Muted, fontSize = 12.sp,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
                Text(description, style = MaterialTheme.typography.bodyMedium, color = Muted)
                PrimaryAction(
                    if (connected != null) "Manage devices" else "Pair a device",
                    onClick = if (connected != null) onOpenDevices else onPair,
                    modifier = Modifier.fillMaxWidth(),
                    enabled = connectionStatus !is ConnectionStatus.Connecting && connectionStatus !is ConnectionStatus.AwaitingApproval,
                    icon = if (connected != null) R.drawable.ic_devices else R.drawable.ic_pair
                )
            }
        }

        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            SectionLabel("Features")
            LoomCard {
                SettingRow(R.drawable.ic_content_paste, "clip.", "Clipboard synchronization",
                    trailing = { LoomSwitch(clipboardEnabled, onClipboardEnabledChange, "Clipboard synchronization") })
                LoomDivider()
                SettingRow(R.drawable.ic_notifications, "notify.", "Notification mirroring",
                    trailing = { LoomSwitch(notificationEnabled, onNotificationEnabledChange, "Notification mirroring") })
            }
        }
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            SectionLabel("Clipboard")
            LoomCard {
                SettingRow(R.drawable.ic_history, "Clipboard history", "View and reuse saved text", onClick = onOpenHistory)
            }
            Text("On Android, copy in loom or use Send to Mac from the text selection menu.",
                color = Muted, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(horizontal = 2.dp))
        }
    }
}
