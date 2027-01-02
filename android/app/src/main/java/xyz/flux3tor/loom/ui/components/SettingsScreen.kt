package xyz.flux3tor.loom.ui.components

import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import xyz.flux3tor.loom.R
import xyz.flux3tor.loom.networking.NotificationSyncManager
import xyz.flux3tor.loom.ui.theme.*

data class InstalledApp(val name: String, val packageName: String)

@Composable
fun SettingsScreen(
    notificationSync: NotificationSyncManager?,
    clipboardEnabled: Boolean,
    onClipboardEnabledChange: (Boolean) -> Unit,
    notificationEnabled: Boolean,
    notificationPermissionGranted: Boolean,
    onNotificationEnabledChange: (Boolean) -> Unit,
    onOpenHistory: () -> Unit
) {
    val context = LocalContext.current
    var blocklistDialogOpen by remember { mutableStateOf(false) }
    var blocklistSearch by remember { mutableStateOf("") }
    var blockedApps by remember { mutableStateOf(emptyList<String>()) }
    var installedApps by remember { mutableStateOf(emptyList<InstalledApp>()) }
    var appListLoading by remember { mutableStateOf(true) }
    var message by remember { mutableStateOf<String?>(null) }

    fun refreshBlocked() {
        blockedApps = notificationSync?.blockedPackages()?.toList() ?: emptyList()
    }

    LaunchedEffect(notificationSync) {
        refreshBlocked()
        installedApps = withContext(Dispatchers.IO) {
            runCatching {
                val pm = context.packageManager
                pm.getInstalledApplications(0).map { info ->
                    InstalledApp(runCatching { info.loadLabel(pm).toString() }.getOrDefault(info.packageName), info.packageName)
                }.sortedBy { it.name.lowercase() }
            }.getOrDefault(emptyList())
        }
        appListLoading = false
    }

    fun toggleBlocked(packageName: String) {
        if (blockedApps.contains(packageName)) notificationSync?.removeBlockedPackage(packageName)
        else notificationSync?.addBlockedPackage(packageName)
        refreshBlocked()
    }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(top = 24.dp, bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(22.dp)
    ) {
        PageHeading("Settings", "Choose what stays in sync.")

        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            SectionLabel("Clipboard")
            LoomCard {
                SettingRow(R.drawable.ic_content_paste, "Clipboard synchronization", "Sync text across devices",
                    trailing = { LoomSwitch(clipboardEnabled, onClipboardEnabledChange, "Clipboard synchronization") })
                LoomDivider()
                SettingRow(R.drawable.ic_history, "Clipboard history", "Manage saved clipboard items", onClick = onOpenHistory)
            }
            Text("Android clipboard access requires loom to be in focus. Use Send to Mac from selected text to send from other apps.",
                color = Muted, style = MaterialTheme.typography.bodySmall)
        }
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            SectionLabel("Notifications")
            LoomCard {
                SettingRow(R.drawable.ic_notifications, "Notification mirroring", "Receive phone notifications on Mac",
                    trailing = { LoomSwitch(notificationEnabled, onNotificationEnabledChange, "Notification mirroring") })
                LoomDivider()
                SettingRow(R.drawable.ic_shield, "Notification access",
                    if (notificationPermissionGranted) "Permission granted" else "Permission required",
                    onClick = {
                        runCatching { context.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) }
                            .onFailure { message = "Could not open notification settings." }
                    })
                LoomDivider()
                SettingRow(R.drawable.ic_notifications, "Blocked apps",
                    if (appListLoading) "Loading apps…" else if (blockedApps.isEmpty()) "No apps blocked" else "${blockedApps.size} blocked",
                    onClick = if (appListLoading) null else ({ blocklistSearch = ""; blocklistDialogOpen = true }))
            }
            Text("Notifications from blocked apps are not forwarded.", color = Muted, style = MaterialTheme.typography.bodySmall)
            message?.let { Text(it, color = Muted, style = MaterialTheme.typography.bodySmall) }
        }
    }

    if (blocklistDialogOpen) {
        val allApps = (installedApps + blockedApps.filter { pkg -> installedApps.none { it.packageName == pkg } }
            .map { InstalledApp(it, it) }).distinctBy { it.packageName }
        val filtered = allApps.filter {
            it.name.contains(blocklistSearch, ignoreCase = true) || it.packageName.contains(blocklistSearch, ignoreCase = true)
        }
        AlertDialog(
            onDismissRequest = { blocklistDialogOpen = false },
            containerColor = Surface,
            title = { Text("Blocked apps") },
            text = {
                Column(Modifier.fillMaxWidth().heightIn(max = 390.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(blocklistSearch, { blocklistSearch = it }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                        placeholder = { Text("Search apps") },
                        leadingIcon = { Icon(painterResource(R.drawable.ic_search), null, tint = Muted) })
                    Text("Select apps to exclude from mirroring.", color = Muted, style = MaterialTheme.typography.bodySmall)
                    if (filtered.isEmpty()) Text("No matching apps.", color = Muted)
                    else LazyColumn(Modifier.fillMaxWidth().weight(1f, fill = false)) {
                        items(filtered, key = { it.packageName }) { app ->
                            Row(Modifier.fillMaxWidth().toggleable(value = app.packageName in blockedApps, role = Role.Checkbox, onValueChange = { toggleBlocked(app.packageName) }).padding(vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically) {
                                Checkbox(checked = app.packageName in blockedApps, onCheckedChange = null,
                                    modifier = Modifier.padding(12.dp),
                                    colors = CheckboxDefaults.colors(checkedColor = Foreground, checkmarkColor = Background, uncheckedColor = Muted))
                                Column(Modifier.weight(1f)) {
                                    Text(app.name, style = MaterialTheme.typography.bodyMedium, color = Foreground)
                                    Text(app.packageName, style = MaterialTheme.typography.bodySmall, color = Muted, maxLines = 1)
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { blocklistDialogOpen = false }) { Text("Done") } }
        )
    }
}
