package xyz.flux3tor.loom.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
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
import xyz.flux3tor.loom.models.Device
import xyz.flux3tor.loom.networking.ClipboardSyncManager
import xyz.flux3tor.loom.networking.ConnectionManager
import xyz.flux3tor.loom.networking.NotificationSyncManager
import xyz.flux3tor.loom.networking.PairingManager

private val Surface = Color(0xFF1C1C1C)
private val Muted = Color(0xFF909090)
private val Foreground = Color(0xFFF5F5F5)

@Composable
fun DeviceScreen(
    connectionManager: ConnectionManager,
    clipboardSync: ClipboardSyncManager?,
    notificationSync: NotificationSyncManager?,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val pairingManager = remember { PairingManager.get(context) }

    val pairedDevices by remember {
        mutableStateOf(pairingManager.pairedDevices.toMutableList())
    }
    var renameDialogOpen by remember { mutableStateOf(false) }
    var renameFingerprint by remember { mutableStateOf("") }
    var renameInput by remember { mutableStateOf("") }
    var forgetDialogOpen by remember { mutableStateOf(false) }
    var forgetFingerprint by remember { mutableStateOf("") }
    var message by remember { mutableStateOf<String?>(null) }
    var messageSuccess by remember { mutableStateOf<Boolean?>(null) }

    fun refresh() {
        pairedDevices.clear()
        pairedDevices.addAll(pairingManager.pairedDevices)
    }

    AlertDialog(
        onDismissRequest = { renameDialogOpen = false },
        title = { Text("Rename device") },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                TextField(
                    value = renameInput,
                    onValueChange = { renameInput = it },
                    label = { Text("New name") },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    pairingManager.rename(renameFingerprint, renameInput)
                    refresh()
                    renameDialogOpen = false
                    renameInput = ""
                    message = "Renamed."
                    messageSuccess = true
                }
            ) {
                Text("Save")
            }
        },
        dismissButton = {
            TextButton(onClick = { renameDialogOpen = false; renameInput = "" }) {
                Text("Cancel")
            }
        }
    )

    AlertDialog(
        onDismissRequest = { forgetDialogOpen = false },
        title = { Text("Forget device") },
        text = {
            Text(
                text = "Remove trust for \"${
                    pairedDevices.firstOrNull { it.fingerprint == forgetFingerprint }?.name
                        ?: forgetFingerprint
                }\"? This cannot be undone; you will need to pair again.",
                fontSize = 14.sp,
                color = Foreground
            )
        },
        confirmButton = {
            TextButton(
                onClick = {
                    pairingManager.forget(forgetFingerprint)
                    refresh()
                    forgetDialogOpen = false
                    message = "Device forgotten."
                    messageSuccess = true
                },
                colors = ButtonDefaults.buttonColors(
                    containerColor = Color(0xFFF87171),
                    contentColor = Color(0xFF101010)
                )
            ) {
                Text("Forget")
            }
        },
        dismissButton = {
            TextButton(onClick = { forgetDialogOpen = false }) {
                Text("Cancel")
            }
        }
    )

    Column(
        modifier = Modifier.fillMaxSize().padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Text(
            text = "Devices",
            fontSize = 32.sp,
            fontWeight = FontWeight.Bold,
            color = Foreground
        )

        message?.let { msg ->
            Text(
                text = msg,
                fontSize = 13.sp,
                color = if (messageSuccess == true) Color(0xFF4ADE80) else Color(0xFFF87171)
            )
        }

        if (pairedDevices.isEmpty()) {
            Text(
                text = "No paired devices yet. Pair a device from the Home screen.",
                fontSize = 14.sp,
                color = Muted
            )
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(
                    items = pairedDevices,
                    key = { it.fingerprint }
                ) { device ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(Surface, RoundedCornerShape(12.dp))
                            .padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = device.name,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = Foreground
                            )
                            Text(
                                text = device.fingerprint.chunked(4).joinToString(" "),
                                fontSize = 11.sp,
                                color = Muted
                            )
                            Row(
                                modifier = Modifier.padding(top = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                TextButton(
                                    onClick = {
                                        renameFingerprint = device.fingerprint
                                        renameInput = device.name
                                        renameDialogOpen = true
                                    }
                                ) {
                                    Text("Rename")
                                }
                                TextButton(
                                    onClick = {
                                        forgetFingerprint = device.fingerprint
                                        forgetDialogOpen = true
                                    }
                                ) {
                                    Text("Forget")
                                }
                            }
                        }
                    }
                }
            }
        }

        Spacer(modifier = Modifier.weight(1f))

        Button(
            onClick = { onDismiss() },
            modifier = Modifier.fillMaxWidth(),
            colors = ButtonDefaults.buttonColors(
                containerColor = Surface,
                contentColor = Foreground
            )
        ) {
            Text("Done")
        }
    }
}
