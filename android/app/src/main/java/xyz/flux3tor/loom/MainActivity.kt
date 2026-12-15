package xyz.flux3tor.loom

import android.os.Bundle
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private val Background = Color(0xFF101010)
private val Surface = Color(0xFF1C1C1C)
private val Muted = Color(0xFF909090)
private val Foreground = Color(0xFFF5F5F5)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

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
                LoomApp()
            }
        }
    }
}

@Composable
fun LoomApp() {
    var selectedTab by remember { mutableIntStateOf(0) }
    var showPairing by remember { mutableStateOf(false) }

    val tabs = listOf("Home", "Devices", "History")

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
                                text = listOf("⌂", "▣", "◷")[index],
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
                    onPair = { showPairing = true }
                )
                1 -> EmptyScreen(
                    title = "Devices",
                    description = "No paired devices yet.",
                    buttonText = "Pair a device",
                    onClick = { showPairing = true }
                )
                2 -> EmptyScreen(
                    title = "History",
                    description = "Your clipboard history will appear here."
                )
            }
        }
    }

    if (showPairing) {
        AlertDialog(
            onDismissRequest = { showPairing = false },
            title = { Text("Pair a device") },
            text = {
                Text(
                    "Device discovery will be available once " +
                            "the macOS companion app is connected."
                )
            },
            confirmButton = {
                TextButton(
                    onClick = { showPairing = false }
                ) {
                    Text("Close")
                }
            }
        )
    }
}

@Composable
fun HomeScreen(onPair: () -> Unit) {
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
            Text(
                text = "No device connected",
                fontSize = 18.sp,
                fontWeight = FontWeight.SemiBold
            )

            Text(
                text = "Pair your Mac to get started.",
                color = Muted,
                fontSize = 14.sp
            )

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
                    text = "+  Pair a device",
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
                text = "Waiting for connection",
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