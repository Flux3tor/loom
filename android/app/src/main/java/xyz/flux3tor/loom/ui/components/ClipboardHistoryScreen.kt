package xyz.flux3tor.loom.ui.components

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import xyz.flux3tor.loom.R
import xyz.flux3tor.loom.networking.ClipboardHistoryManager
import xyz.flux3tor.loom.networking.ClipboardSyncManager
import xyz.flux3tor.loom.networking.ConnectionManager
import xyz.flux3tor.loom.ui.theme.*
import java.text.DateFormat
import java.util.Date

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ClipboardHistoryScreen(
    onDismiss: () -> Unit,
    connectionManager: ConnectionManager,
    clipboardSync: ClipboardSyncManager?
) {
    val context = LocalContext.current
    val history = remember { ClipboardHistoryManager.get(context) }
    var enabled by remember { mutableStateOf(history.isEnabled) }
    val items by history.itemsFlow.collectAsState()
    var confirmClear by remember { mutableStateOf(false) }
    val dateFormat = remember { DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT) }

    Scaffold(containerColor = Background, topBar = {
        TopAppBar(
            colors = TopAppBarDefaults.topAppBarColors(containerColor = Background),
            title = { Text("Clipboard history", style = MaterialTheme.typography.titleLarge) },
            navigationIcon = {
                IconButton(onClick = onDismiss) { Icon(painterResource(R.drawable.ic_arrow_back), "Back", tint = Foreground) }
            }
        )
    }) { padding ->
        LazyColumn(Modifier.fillMaxSize().padding(padding), contentPadding = PaddingValues(horizontal = 24.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item {
                LoomCard {
                    SettingRow(R.drawable.ic_history, "Remember copied items", "Save clipboard text locally",
                        trailing = { LoomSwitch(enabled, { enabled = it; history.setEnabled(it) }, "Remember copied items") })
                }
            }
            if (!enabled || items.isEmpty()) {
                item {
                    LoomCard {
                        EmptyState(R.drawable.ic_content_paste,
                            if (enabled) "No copied items yet" else "History is off",
                            if (enabled) "Copied text will appear here." else "Enable history to remember new clipboard items.")
                    }
                }
            }
            if (items.isNotEmpty() && enabled) {
                item {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.weight(1f)) { SectionLabel("${items.size} saved items") }
                        TextButton(onClick = { confirmClear = true }) { Text("Clear all") }
                    }
                }
                items(items, key = { it.id }) { item ->
                    LoomCard {
                        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(item.text, style = MaterialTheme.typography.bodyMedium, color = Foreground,
                                maxLines = 4, overflow = TextOverflow.Ellipsis)
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                Text(dateFormat.format(Date(item.timestamp)), color = Muted,
                                    style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                                IconButton(onClick = {
                                    history.copy(item)
                                    Toast.makeText(context, "Copied", Toast.LENGTH_SHORT).show()
                                }) { Icon(painterResource(R.drawable.ic_content_copy), "Copy", tint = Foreground) }
                                IconButton(onClick = { history.delete(item) }) {
                                    Icon(painterResource(R.drawable.ic_delete), "Delete", tint = Muted)
                                }
                            }
                        }
                    }
                }
            }
            if (!enabled && items.isNotEmpty()) {
                item { TextButton(onClick = { confirmClear = true }) { Text("Clear saved history") } }
            }
        }
    }

    if (confirmClear) {
        AlertDialog(onDismissRequest = { confirmClear = false }, containerColor = Surface,
            title = { Text("Clear clipboard history?") },
            text = { Text("All saved items on this device will be deleted.", color = Muted) },
            confirmButton = { TextButton(onClick = { history.clearAll(); confirmClear = false }) { Text("Clear") } },
            dismissButton = { TextButton(onClick = { confirmClear = false }) { Text("Cancel") } })
    }
}
