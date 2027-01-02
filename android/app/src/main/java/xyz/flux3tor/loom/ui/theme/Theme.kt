package xyz.flux3tor.loom.ui.theme

import android.app.Activity
import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext

private val DarkColorScheme = darkColorScheme(
    primary = Foreground,
    onPrimary = Background,
    background = Background,
    onBackground = Foreground,
    surface = Surface,
    onSurface = Foreground,
    surfaceVariant = ElevatedSurface,
    onSurfaceVariant = Muted,
    surfaceContainer = Surface,
    surfaceContainerHigh = ElevatedSurface,
    outline = Muted,
    outlineVariant = Border,
    tertiary = Foreground,
    onTertiary = Background,
    tertiaryContainer = ElevatedSurface,
    onTertiaryContainer = Foreground,
    surfaceTint = Background,
    errorContainer = ElevatedSurface,
    onErrorContainer = Foreground,
    secondary = Muted,
    onSecondary = Background,
    secondaryContainer = ElevatedSurface,
    onSecondaryContainer = Foreground,
    error = Foreground,
    onError = Background,
)

private val LightColorScheme = lightColorScheme(
    primary = Foreground,
    onPrimary = Background,
    background = Background,
    onBackground = Foreground,
    surface = Surface,
    onSurface = Foreground,
    surfaceVariant = ElevatedSurface,
    onSurfaceVariant = Muted,
    surfaceContainer = Surface,
    surfaceContainerHigh = ElevatedSurface,
    outline = Muted,
    outlineVariant = Border,
    tertiary = Foreground,
    onTertiary = Background,
    tertiaryContainer = ElevatedSurface,
    onTertiaryContainer = Foreground,
    surfaceTint = Background,
    errorContainer = ElevatedSurface,
    onErrorContainer = Foreground,
    secondary = Muted,
    onSecondary = Background,
    secondaryContainer = ElevatedSurface,
    onSecondaryContainer = Foreground,
    error = Foreground,
    onError = Background,
)

@Composable
fun LoomTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    dynamicColor: Boolean = false,
    content: @Composable () -> Unit
) {
    val colorScheme = when {
        darkTheme -> DarkColorScheme
        else -> LightColorScheme
    }

    MaterialTheme(
        colorScheme = colorScheme,
        typography = Typography,
        content = content
    )
}
