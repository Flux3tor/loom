package xyz.flux3tor.loom.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import xyz.flux3tor.loom.networking.ConnectionManager
import xyz.flux3tor.loom.networking.DiscoveryService

@Composable
fun PairingDialog(onDismiss: () -> Unit) {

    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val discovery = remember {
        DiscoveryService(context)
    }

    val connectionManager = remember {
        ConnectionManager(context)
    }

    val devices by discovery.devices.collectAsState()
    val status by discovery.status.collectAsState()

    var connecting by remember {
        mutableStateOf(false)
    }

    var connectingDevice by remember {
        mutableStateOf<String?>(null)
    }

    var connectionMessage by remember {
        mutableStateOf<String?>(null)
    }

    var connectionSuccess by remember {
        mutableStateOf<Boolean?>(null)
    }

    LaunchedEffect(discovery) {
        discovery.start()
    }

    DisposableEffect(discovery) {
        onDispose {
            discovery.stop()
        }
    }

    AlertDialog(
        onDismissRequest = {
            if (!connecting) onDismiss()
        },
        containerColor = Color(0xFF1C1C1C),
        title = {
            Text("Pair a device")
        },
        text = {
            Column(
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {

                Text(
                    text = status,
                    fontSize = 13.sp,
                    color = Color(0xFF909090)
                )

                connectionMessage?.let { message ->

                    val messageColor = when (connectionSuccess) {
                        true -> Color(0xFF4ADE80)
                        false -> Color(0xFFF87171)
                        null -> Color(0xFFF5F5F5)
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(
                                messageColor.copy(alpha = 0.08f),
                                RoundedCornerShape(12.dp)
                            )
                            .padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {

                        if (connecting) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp,
                                color = messageColor
                            )
                        } else {
                            Text(
                                text = if (connectionSuccess == true) {
                                    "✓"
                                } else {
                                    "!"
                                },
                                color = messageColor,
                                fontWeight = FontWeight.Bold
                            )
                        }

                        Text(
                            text = message,
                            color = messageColor,
                            fontSize = 12.sp
                        )
                    }
                }

                if (devices.isEmpty()) {

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {

                        if (
                            status.startsWith("Searching") ||
                            status.startsWith("Starting")
                        ) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp
                            )
                        }

                        Text(
                            text = "Make sure loom is running on your Mac. Close and try again if no device was selected.",
                            fontSize = 12.sp
                        )
                    }

                } else {

                    LazyColumn(
                        modifier = Modifier.heightIn(max = 280.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {

                        items(devices, key = { it.name }) { device ->

                            val isConnecting =
                                connecting && connectingDevice == device.name

                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(Color(0xFF292929))
                                    .clickable(
                                        enabled = device.isResolved && !connecting
                                    ) {
                                        connecting = true
                                        connectingDevice = device.name
                                        connectionSuccess = null

                                        connectionMessage =
                                            "Connecting to ${device.name}..."

                                        scope.launch {
                                            try {
                                                connectionManager.ping(device).fold(
                                                    onSuccess = { latency ->
                                                        connectionSuccess = true
                                                        connectionMessage =
                                                            "Connection verified (${latency}ms)"
                                                    },
                                                    onFailure = { error ->
                                                        connectionSuccess = false
                                                        connectionMessage =
                                                            "Connection failed: ${error.message ?: "Unknown error"}"
                                                    }
                                                )
                                            } finally {
                                                connecting = false
                                                connectingDevice = null
                                            }
                                        }
                                    }
                                    .padding(14.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {

                                Text(
                                    text = "▣",
                                    fontSize = 26.sp,
                                    color = Color(0xFFF5F5F5)
                                )

                                Spacer(Modifier.width(12.dp))

                                Column(
                                    modifier = Modifier.weight(1f)
                                ) {

                                    Text(
                                        text = device.name,
                                        fontWeight = FontWeight.SemiBold,
                                        fontSize = 14.sp
                                    )

                                    Spacer(Modifier.height(4.dp))

                                    Text(
                                        text = when {
                                            isConnecting -> "Connecting..."
                                            device.isResolved -> "Ready to pair"
                                            else -> "Resolving device..."
                                        },
                                        fontSize = 11.sp,
                                        color = Color(0xFF909090)
                                    )

                                    if (device.isResolved) {
                                        val address = device.addresses.first()

                                        val endpoint =
                                            if (address.contains(":")) {
                                                "[$address]:${device.port}"
                                            } else {
                                                "$address:${device.port}"
                                            }

                                        Text(
                                            text = endpoint,
                                            fontSize = 10.sp,
                                            color = Color(0xFF909090)
                                        )
                                    }
                                }

                                if (isConnecting) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(16.dp),
                                        strokeWidth = 2.dp
                                    )
                                } else if (device.isResolved) {
                                    Text(
                                        text = "›",
                                        fontSize = 24.sp,
                                        color = Color(0xFF909090)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = onDismiss,
                enabled = !connecting
            ) {
                Text("Close")
            }
        }
    )
}