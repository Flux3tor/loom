package xyz.flux3tor.loom.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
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
import xyz.flux3tor.loom.networking.NotificationSyncManager

private val Surface = Color(0xFF1C1C1C)
private val Muted = Color(0xFF909090)
private val Foreground = Color(0xFFF5F5F5)

@Composable
fun SettingsScreen(
    notificationSync: NotificationSyncManager?,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current

    var clipboardEnabled by remember { mutableStateOf(true) }
    var notificationEnabled by remember { mutableStateOf(true) }
    var blocklistInput by remember { mutableStateOf("") }
    var blockedPackages by remember { mutableStateOf(emptyList<String>()) }
    var message by remember { mutableStateOf<String?>(null) }
    var messageSuccess by remember { mutableStateOf<Boolean?>(null) }

    fun refreshBlocked() {
        blockedPackages = notificationSync?.blockedPackages()?.toList() ?: emptyList()
    }

    // Snapshot of current blocklist (refreshed on show).
    LaunchedEffect(Unit) {
        refreshBlocked()
    }

    fun addBlocked() {
        val pkg = blocklistInput.trim()
        if (pkg.isEmpty()) return
        notificationSync?.addBlockedPackage(pkg)
        blocklistInput = ""
        refreshBlocked()
        message = "Blocked $pkg."
        messageSuccess = true
    }

    fun removeBlocked(pkg: String) {
        notificationSync?.removeBlockedPackage(pkg)
        refreshBlocked()
        message = "Unblocked $pkg."
        messageSuccess = true
    }

    Column(
        modifier = Modifier.fillMaxSize().padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Text(
            text = "Settings",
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

        // MARK: Local network
        Section("Local network") {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "Bonjour / NSD discovery",
                    fontSize = 14.sp,
                    color = Foreground
                )
                Text(
                    text = "Running",
                    fontSize = 13.sp,
                    color = Color(0xFF4ADE80)
                )
            }
            Text(
                text = "loom advertises and discovers peers on the local network over mutual TLS.",
                fontSize = 12.sp,
                color = Muted
            )
        }

        // MARK: Clipboard
        Section("Clipboard") {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Switch(
                    checked = clipboardEnabled,
                    onCheckedChange = { clipboardEnabled = it },
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = Color(0xFF4ADE80),
                        uncheckedThumbColor = Muted
                    )
                )
                Text(
                    text = "Clipboard synchronization",
                    fontSize = 14.sp,
                    color = Foreground
                )
            }
            Text(
                text = "Text clipboard changes are pushed to paired peers and mirrored locally.",
                fontSize = 12.sp,
                color = Muted
            )
        }

        // MARK: Notification
        Section("Notifications") {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Switch(
                    checked = notificationEnabled,
                    onCheckedChange = { notificationEnabled = it },
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = Color(0xFF4ADE80),
                        uncheckedThumbColor = Muted
                    )
                )
                Text(
                    text = "Notification mirroring",
                    fontSize = 14.sp,
                    color = Foreground
                )
            }
            Text(
                text = "Notifications from other apps are forwarded to paired peers. " +
                    "Grant Notification access in Settings → Apps → Special app access → loom.",
                fontSize = 12.sp,
                color = Muted
            )
        }

        // MARK: Blocklist
        Section("Notification blocklist") {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                TextField(
                    value = blocklistInput,
                    onValueChange = { blocklistInput = it },
                    label = { Text("Package name") },
                    modifier = Modifier.weight(1f),
                    singleLine = true
                )
                Button(
                    onClick = { addBlocked() },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = Color(0xFF292929),
                        contentColor = Foreground
                    )
                ) {
                    Text("Add")
                }
            }
            if (blockedPackages.isNotEmpty()) {
                LazyColumn(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    items(items = blockedPackages, key = { item: String -> item }) { pkg: String ->
                        BlockedItem(pkg, { removeBlocked(pkg) })
                    }
                }
            } else {
                Text(
                    text = "No blocked packages. Notifications from all apps are mirrored.",
                    fontSize = 12.sp,
                    color = Muted
                )
            }
            Text(
                text = "Add app package names (e.g. com.example.bank) whose notifications must never leave this device.",
                fontSize = 12.sp,
                color = Muted
            )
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

private @Composable fun Section(
    title: String,
    content: @Composable () -> Unit
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(
            text = title,
            fontSize = 10.sp,
            fontWeight = FontWeight.SemiBold,
            letterSpacing = 2.sp,
            color = Muted
        )
        content()
    }
}

@Composable
private fun BlockedItem(pkg: String, onRemove: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(Color(0xFF292929), RoundedCornerShape(8.dp))
            .padding(10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(text = pkg, fontSize = 13.sp, color = Foreground)
        TextButton(onClick = onRemove) {
            Text("Remove")
        }
    }
}
