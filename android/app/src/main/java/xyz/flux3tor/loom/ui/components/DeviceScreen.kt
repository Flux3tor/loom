package xyz.flux3tor.loom.ui.components

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import xyz.flux3tor.loom.R
import xyz.flux3tor.loom.networking.ClipboardSyncManager
import xyz.flux3tor.loom.networking.ConnectionManager
import xyz.flux3tor.loom.networking.ConnectionStatus
import xyz.flux3tor.loom.networking.NotificationSyncManager
import xyz.flux3tor.loom.networking.PairingManager
import xyz.flux3tor.loom.ui.theme.*

@Composable
fun DeviceScreen(
    onPair: () -> Unit,
    connectionManager: ConnectionManager,
    clipboardSync: ClipboardSyncManager?,
    notificationSync: NotificationSyncManager?
) {
    val context = LocalContext.current
    val pairingManager = remember { PairingManager.get(context) }
    val pairedDevices by pairingManager.devices.collectAsState()
    val connectionStatus by connectionManager.connectionStatus.collectAsState()
    val connected = connectionStatus as? ConnectionStatus.Connected
    val canPair = connectionStatus is ConnectionStatus.Disconnected
    var renameFingerprint by remember { mutableStateOf<String?>(null) }
    var renameInput by remember { mutableStateOf("") }
    var forgetFingerprint by remember { mutableStateOf<String?>(null) }
    var message by remember { mutableStateOf<String?>(null) }

    renameFingerprint?.let { fingerprint ->
        AlertDialog(
            onDismissRequest = { renameFingerprint = null },
            containerColor = Surface,
            title = { Text("Rename device") },
            text = {
                OutlinedTextField(renameInput, { renameInput = it }, label = { Text("Device name") },
                    singleLine = true, modifier = Modifier.fillMaxWidth())
            },
            confirmButton = {
                TextButton(enabled = renameInput.isNotBlank(), onClick = {
                    message = runCatching { pairingManager.rename(fingerprint, renameInput.trim()) }
                        .fold({ "Device renamed." }, { "Could not rename device." })
                    renameFingerprint = null
                }) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { renameFingerprint = null }) { Text("Cancel") } }
        )
    }
    forgetFingerprint?.let { fingerprint ->
        val name = pairedDevices.firstOrNull { it.fingerprint == fingerprint }?.name.orEmpty()
        AlertDialog(
            onDismissRequest = { forgetFingerprint = null },
            containerColor = Surface,
            title = { Text("Forget device?") },
            text = { Text("Remove trust for \"$name\"? You will need to pair again to sync.", color = Muted) },
            confirmButton = {
                TextButton(onClick = {
                    message = runCatching {
                        pairingManager.forget(fingerprint)
                        connectionManager.disconnect(fingerprint)
                    }.fold({ "Device forgotten." }, { "Could not forget device." })
                    forgetFingerprint = null
                }) { Text("Forget") }
            },
            dismissButton = { TextButton(onClick = { forgetFingerprint = null }) { Text("Cancel") } }
        )
    }

    LazyColumn(
        Modifier.fillMaxSize(), contentPadding = PaddingValues(top = 24.dp, bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            PageHeading("Devices", "Manage your trusted Macs.")
        }
        if (pairedDevices.isEmpty()) {
            item {
                LoomCard {
                    EmptyState(R.drawable.ic_devices, "No paired devices", "Connect your Mac to begin syncing.",
                        action = { PrimaryAction("Pair a device", onPair, enabled = canPair, icon = R.drawable.ic_pair) })
                }
            }
        } else {
            item { SectionLabel("Paired devices") }
            items(pairedDevices, key = { it.fingerprint }) { device ->
                var menuOpen by remember { mutableStateOf(false) }
                val active = connected?.peerFingerprint == device.fingerprint
                LoomCard {
                    Row(Modifier.fillMaxWidth().padding(14.dp), verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        IconTile(R.drawable.ic_devices)
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                            Text(device.name, style = MaterialTheme.typography.titleMedium, color = Foreground)
                            StatusPill(if (active) "Connected" else "Offline", active)
                        }
                        Box {
                            IconButton(onClick = { menuOpen = true }) {
                                Icon(painterResource(R.drawable.ic_more), "Actions for ${device.name}", tint = Muted)
                            }
                            DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }, containerColor = Surface) {
                                DropdownMenuItem(text = { Text("Rename") }, onClick = {
                                    menuOpen = false
                                    renameInput = device.name
                                    renameFingerprint = device.fingerprint
                                })
                                DropdownMenuItem(text = { Text("Forget") }, onClick = {
                                    menuOpen = false
                                    forgetFingerprint = device.fingerprint
                                })
                            }
                        }
                    }
                }
            }
            item {
                if (connected == null) PrimaryAction("Pair another device", onPair,
                    modifier = Modifier.fillMaxWidth(), enabled = canPair, icon = R.drawable.ic_pair)
            }
        }
        message?.let { text -> item { Text(text, color = Muted, style = MaterialTheme.typography.bodyMedium) } }
    }
}
