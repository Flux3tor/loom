package xyz.flux3tor.loom.ui.components

import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.core.content.ContextCompat
import xyz.flux3tor.loom.networking.DiscoveryService

@Composable
fun PairingDialog(onDismiss: () -> Unit) {

    val context = LocalContext.current

    val discovery = remember {
        DiscoveryService(context)
    }

    val devices by discovery.devices.collectAsState()
    val status by discovery.status.collectAsState()

    val permission = "android.permission.ACCESS_LOCAL_NETWORK"

    var permissionDenied by remember {
        mutableStateOf(false)
    }

    val permissionLauncher =
        rememberLauncherForActivityResult(
            ActivityResultContracts.RequestPermission()
        ) { granted ->
            permissionDenied = !granted

            if (granted) {
                discovery.start()
            }
        }

    LaunchedEffect(Unit) {
        if (
            Build.VERSION.SDK_INT >= 37 &&
            ContextCompat.checkSelfPermission(
                context,
                permission
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            permissionLauncher.launch(permission)
        } else {
            discovery.start()
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            discovery.stop()
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Color(0xFF1C1C1C),

        title = {
            Text("Pair a device")
        },

        text = {
            Column(
                verticalArrangement =
                    Arrangement.spacedBy(14.dp)
            ) {

                Text(
                    text = if (permissionDenied) {
                        "Local network access is required."
                    } else {
                        status
                    },
                    color = Color(0xFF909090),
                    fontSize = 13.sp
                )

                if (permissionDenied) {
                    TextButton(
                        onClick = {
                            permissionLauncher.launch(permission)
                        }
                    ) {
                        Text("Grant permission")
                    }
                } else if (devices.isEmpty()) {
                    Row(
                        verticalAlignment =
                            Alignment.CenterVertically,
                        horizontalArrangement =
                            Arrangement.spacedBy(12.dp)
                    ) {
                        if (status.startsWith("Searching") ||
                            status.startsWith("Starting")) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp
                            )
                        }

                        Text(
                            "Make sure loom is running on your Mac.",
                            fontSize = 12.sp
                        )
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier.heightIn(max = 280.dp),
                        verticalArrangement =
                            Arrangement.spacedBy(8.dp)
                    ) {
                        items(devices, key = { it.name }) { device ->

                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(
                                        Color(0xFF292929),
                                        RoundedCornerShape(12.dp)
                                    )
                                    .padding(14.dp),
                                verticalAlignment =
                                    Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "▣",
                                    fontSize = 26.sp
                                )

                                Spacer(
                                    modifier = Modifier.width(12.dp)
                                )

                                Column(
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Text(
                                        text = device.name,
                                        fontWeight =
                                            FontWeight.SemiBold,
                                        fontSize = 14.sp
                                    )

                                    Text(
                                        text = if (device.isResolved) {
                                            "Ready to pair"
                                        } else {
                                            "Resolving device..."
                                        },
                                        fontSize = 11.sp,
                                        color = Color(0xFF909090)
                                    )

                                    if (device.isResolved) {
                                        Text(
                                            text = "${device.addresses.first()}:${device.port}",
                                            fontSize = 10.sp,
                                            color = Color(0xFF707070)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        },

        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("Close")
            }
        }
    )
}
