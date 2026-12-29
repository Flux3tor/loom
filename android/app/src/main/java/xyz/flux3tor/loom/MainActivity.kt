package xyz.flux3tor.loom

import android.os.Bundle
import android.util.Log
import xyz.flux3tor.loom.networking.ClipboardSyncManager
import xyz.flux3tor.loom.networking.ConnectionManager
import xyz.flux3tor.loom.networking.NotificationSyncHolder
import xyz.flux3tor.loom.networking.NotificationSyncManager
import xyz.flux3tor.loom.networking.PairingManager
import xyz.flux3tor.loom.ui.components.DeviceScreen
import xyz.flux3tor.loom.ui.components.PairingDialog
import xyz.flux3tor.loom.ui.components.SettingsScreen
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private val Background = Color(0xFF101010)
private val Surface = Color(0xFF1C1C1C)
private val Muted = Color(0xFF909090)
private val Foreground = Color(0xFFF5F5F5)

class MainActivity : ComponentActivity() {

    private val TAG = "loom.main"

    private lateinit var connectionManager: ConnectionManager
    private lateinit var clipboardSync: ClipboardSyncManager
    private lateinit var notificationSync: NotificationSyncManager
    private var showPairing by mutableStateOf(false)
    private var showDevices by mutableStateOf(false)
    private var showSettings by mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        connectionManager = ConnectionManager(this)
        clipboardSync = ClipboardSyncManager(
            clipboard = ClipboardSyncManager.RealClipboard(this),
            sender = connectionManager,
        )

        notificationSync = NotificationSyncManager(sender = connectionManager)
        NotificationSyncHolder.instance = notificationSync

        // Start accepting incoming peer connections.
        connectionManager.startServer { message ->
            handleIncomingMessage(message)
        }

        clipboardSync.start()

        setContent {
            MaterialTheme(
                colorScheme = darkColorScheme(
                    primary = Foreground,
                    background = Background,
                    surface = Surface,
                    onBackground = Foreground,
                    onSurface = Foreground
                )
            ) {
                LoomApp(
                    connectionManager = connectionManager,
                    clipboardSync = clipboardSync,
                    notificationSync = notificationSync,
                    showPairing = showPairing,
                    onShowPairingChange = { showPairing = it },
                    showDevices = showDevices,
                    onShowDevicesChange = { showDevices = it },
                    showSettings = showSettings,
                    onShowSettingsChange = { showSettings = it },
                    onPair = { showPairing = true }
                )
            }
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        clipboardSync.stop()
    }

    private fun handleIncomingMessage(message: xyz.flux3tor.loom.networking.ProtocolMessage) {
        when (message) {
            is xyz.flux3tor.loom.networking.ProtocolMessage.Clipboard ->
                clipboardSync.onIncomingClipboard(message)
            is xyz.flux3tor.loom.networking.ProtocolMessage.Notification ->
                // Incoming notification from a peer: surface it locally (display UI in a later phase).
                Log.d(TAG, "Incoming notification: ${message.app} — ${message.title}")
            is xyz.flux3tor.loom.networking.ProtocolMessage.NotificationRemoved ->
                Log.d(TAG, "Incoming notification removed: ${message.id}")
            else -> {
                // Other message types handled in later phases.
            }
        }
    }
}

@Composable
fun LoomApp(
    connectionManager: ConnectionManager,
    clipboardSync: ClipboardSyncManager,
    notificationSync: NotificationSyncManager,
    showPairing: Boolean,
    onShowPairingChange: (Boolean) -> Unit,
    showDevices: Boolean,
    onShowDevicesChange: (Boolean) -> Unit,
    showSettings: Boolean,
    onShowSettingsChange: (Boolean) -> Unit,
    onPair: () -> Unit
) {
    var selectedTab by remember { mutableIntStateOf(0) }

    val tabs = listOf("Home", "Devices", "Settings")

    Scaffold(
        containerColor = Background,
        bottomBar = {
            NavigationBar(
                containerColor = Background
            ) {
                tabs.forEachIndexed { index, tab ->
                    NavigationBarItem(
                        selected = selectedTab == index,
                        onClick = { selectedTab = index },
                        icon = {
                            Text(
                                text = listOf("⌂", "▣", "⚙️")[index],
                                fontSize = 24.sp
                            )
                        },
                        label = { Text(tab) },
                        colors = NavigationBarItemDefaults.colors(
                            selectedIconColor = Foreground,
                            selectedTextColor = Foreground,
                            unselectedIconColor = Muted,
                            unselectedTextColor = Muted,
                            indicatorColor = Surface
                        )
                    )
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
                    onPair = onPair
                )
                1 -> if (showDevices) {
                    DeviceScreen(
                        connectionManager = connectionManager,
                        clipboardSync = clipboardSync,
                        notificationSync = notificationSync,
                        onDismiss = { onShowDevicesChange(false) }
                    )
                } else {
                    EmptyScreen(
                        title = "Devices",
                        description = "No paired devices yet.",
                        buttonText = "Pair a device",
                        onClick = { onShowDevicesChange(true) }
                    )
                }
                2 -> if (showSettings) {
                    SettingsScreen(
                        notificationSync = notificationSync,
                        onDismiss = { onShowSettingsChange(false) }
                    )
                } else {
                    EmptyScreen(
                        title = "Settings",
                        description = "Configure clipboard, notifications, and the blocklist.",
                        buttonText = "Open settings",
                        onClick = { onShowSettingsChange(true) }
                    )
                }
            }
        }
    }

    if (showPairing) {
        PairingDialog(
            onDismiss = { onShowPairingChange(false) },
            connectionManager = connectionManager,
            clipboardSync = clipboardSync,
            notificationSync = notificationSync
        )
    }
}

@Composable
fun HomeScreen(onPair: () -> Unit) {
    val context = LocalContext.current
    val pairingManager = remember { PairingManager.get(context) }
    val pairedDevices by remember { mutableStateOf(pairingManager.pairedDevices) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(top = 24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Column {
            Text(
                text = "loom.",
                fontSize = 44.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = (-2).sp,
                color = Foreground
            )

            Text(
                text = "your devices, in sync.",
                fontSize = 14.sp,
                color = Muted
            )
        }

        Spacer(modifier = Modifier.height(12.dp))

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(Surface, RoundedCornerShape(20.dp))
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            if (pairedDevices.isEmpty()) {
                Text(
                    text = "No paired devices",
                    fontSize = 18.sp,
                    fontWeight = FontWeight.SemiBold
                )

                Text(
                    text = "Pair your Mac to get started.",
                    color = Muted,
                    fontSize = 14.sp
                )
            } else {
                Text(
                    text = "Paired devices",
                    fontSize = 18.sp,
                    fontWeight = FontWeight.SemiBold
                )

                Text(
                    text = pairedDevices.joinToString { it.name },
                    color = Muted,
                    fontSize = 14.sp
                )
            }

            Button(
                onClick = onPair,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp),
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = Foreground,
                    contentColor = Background
                )
            ) {
                Text(
                    text = if (pairedDevices.isEmpty()) "+  Pair a device" else "+  Pair another",
                    fontWeight = FontWeight.Medium
                )
            }
        }

        Spacer(modifier = Modifier.height(8.dp))

        Text(
            text = "FEATURES",
            color = Muted,
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold,
            letterSpacing = 2.sp
        )

        FeatureCard(
            title = "Clip",
            description = "Clipboard synchronization",
            symbol = "▤"
        )

        FeatureCard(
            title = "Notify",
            description = "Notification mirroring",
            symbol = "◉"
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(7.dp)
                    .background(Muted, RoundedCornerShape(50))
            )

            Spacer(modifier = Modifier.width(8.dp))

            Text(
                text = if (pairedDevices.isEmpty()) "Waiting for connection" else "Ready to sync",
                color = Muted,
                fontSize = 12.sp
            )
        }
    }
}

@Composable
fun FeatureCard(
    title: String,
    description: String,
    symbol: String
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(Surface, RoundedCornerShape(16.dp))
            .padding(16.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(46.dp)
                .background(
                    Color(0xFF292929),
                    RoundedCornerShape(12.dp)
                ),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = symbol,
                fontSize = 24.sp,
                color = Foreground
            )
        }

        Spacer(modifier = Modifier.width(14.dp))

        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                fontSize = 17.sp,
                fontWeight = FontWeight.SemiBold
            )

            Text(
                text = description,
                fontSize = 12.sp,
                color = Muted
            )
        }

        Switch(
            checked = false,
            onCheckedChange = null,
            enabled = false
        )
    }
}

@Composable
fun EmptyScreen(
    title: String,
    description: String,
    buttonText: String? = null,
    onClick: () -> Unit = {}
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(top = 24.dp)
    ) {
        Text(
            text = title,
            fontSize = 36.sp,
            fontWeight = FontWeight.Bold
        )

        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Text(
                text = description,
                color = Muted,
                fontSize = 14.sp
            )

            if (buttonText != null) {
                Spacer(modifier = Modifier.height(16.dp))

                Button(onClick = onClick) {
                    Text(buttonText)
                }
            }
        }
    }
}