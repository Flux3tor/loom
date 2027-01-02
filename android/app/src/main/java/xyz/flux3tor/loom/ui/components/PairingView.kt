package xyz.flux3tor.loom.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.ui.draw.clip
import xyz.flux3tor.loom.R
import xyz.flux3tor.loom.ui.theme.Border
import androidx.compose.foundation.selection.selectable
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import xyz.flux3tor.loom.models.Device
import xyz.flux3tor.loom.networking.ConnectionManager
import xyz.flux3tor.loom.networking.ConnectionStatus
import xyz.flux3tor.loom.networking.DiscoveryService
import xyz.flux3tor.loom.ui.theme.Background
import xyz.flux3tor.loom.ui.theme.ElevatedSurface
import xyz.flux3tor.loom.ui.theme.Foreground
import xyz.flux3tor.loom.ui.theme.Muted
import xyz.flux3tor.loom.ui.theme.Surface

@Composable
fun PairingView(
    onDismiss: () -> Unit,
    connectionManager: ConnectionManager,
    discovery: DiscoveryService
) {
    val scope = rememberCoroutineScope()
    val devices by discovery.devices.collectAsState()
    val status by discovery.status.collectAsState()
    val connectionStatus by connectionManager.connectionStatus.collectAsState()
    var selected by remember { mutableStateOf<Device?>(null) }
    var pairing by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    fun dismiss() {
        if (pairing) connectionManager.cancelPending()
        onDismiss()
    }

    AlertDialog(
        onDismissRequest = ::dismiss,
        containerColor = Surface,
        titleContentColor = Foreground,
        textContentColor = Foreground,
        title = { Column(verticalArrangement = Arrangement.spacedBy(10.dp)) { IconTile(R.drawable.ic_devices, size = 46); Text("Pair a device", fontWeight = FontWeight.SemiBold) } },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Select your Mac, then accept the request on it.", color = Muted, fontSize = 14.sp)
                if (pairing) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        CircularProgressIndicator(modifier = Modifier.size(20.dp), color = Foreground, strokeWidth = 2.dp)
                        Text(
                            if (connectionStatus is ConnectionStatus.AwaitingApproval) "Waiting for your Mac to accept…" else "Connecting…",
                            color = Foreground
                        )
                    }
                } else if (devices.none { it.isResolved }) {
                    Row(Modifier.fillMaxWidth().padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        if (status.startsWith("Searching") || status.startsWith("Starting") || status.startsWith("Resolving")) {
                            CircularProgressIndicator(Modifier.size(20.dp), color = Muted, strokeWidth = 2.dp)
                        }
                        Text(status, color = Muted)
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier.fillMaxWidth().heightIn(max = 240.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(devices.filter { it.isResolved }, key = { it.name }) { device ->
                            val chosen = selected?.name == device.name
                            Row(
                                modifier = Modifier.fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(if (chosen) ElevatedSurface else Background)
                                    .border(1.dp, if (chosen) Muted else Border, RoundedCornerShape(12.dp))
                                    .selectable(selected = chosen, role = Role.RadioButton, onClick = { selected = device; error = null })
                                    .padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                IconTile(R.drawable.ic_devices, size = 36)
                                Spacer(Modifier.width(10.dp))
                                Text(device.name, modifier = Modifier.weight(1f), color = Foreground)
                                RadioButton(
                                    selected = chosen,
                                    onClick = null,
                                    colors = RadioButtonDefaults.colors(selectedColor = Foreground, unselectedColor = Muted)
                                )
                            }
                        }
                    }
                }
                error?.let { Text(it, color = Muted, fontSize = 13.sp) }
            }
        },
        confirmButton = {
            Button(
                enabled = devices.any { it.name == selected?.name && it.isResolved } && !pairing,
                colors = ButtonDefaults.buttonColors(containerColor = Foreground, contentColor = Background),
                onClick = {
                    val device = devices.firstOrNull { it.name == selected?.name && it.isResolved } ?: return@Button
                    pairing = true
                    error = null
                    scope.launch {
                        try {
                            val result = connectionManager.pair(device)
                            pairing = false
                            result.fold(
                                onSuccess = { onDismiss() },
                                onFailure = { error = it.message ?: "Could not pair. Try again." }
                            )
                        } catch (cancelled: CancellationException) {
                            connectionManager.cancelPending()
                            throw cancelled
                        }
                    }
                }
            ) { Text(if (pairing) "Pairing…" else "Pair") }
        },
        dismissButton = { TextButton(onClick = ::dismiss) { Text("Cancel", color = Muted) } }
    )
}
