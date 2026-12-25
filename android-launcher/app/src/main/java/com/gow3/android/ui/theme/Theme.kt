package com.gow3.android.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import com.gow3.android.ui.components.LauncherColors

// The dialogs use the same color values as the controller navigation.
private val DaedalusColors = darkColorScheme(
    primary = LauncherColors.accent, onPrimary = Color(0xFF03244D),
    primaryContainer = LauncherColors.selected, onPrimaryContainer = Color.White,
    secondary = LauncherColors.textMuted, onSecondary = Color(0xFF07264D),
    secondaryContainer = LauncherColors.navSurface, onSecondaryContainer = Color.White,
    tertiary = Color(0xFFA9F3DE), background = LauncherColors.backgroundBottom,
    onBackground = Color.White, surface = Color(0xFF072653), onSurface = Color.White,
    surfaceContainerHigh = Color(0xFF0A346C), surfaceVariant = Color(0xFF154377),
    onSurfaceVariant = LauncherColors.textMuted, outline = Color(0xFF75A6D9),
    outlineVariant = Color(0xFF365D8D), error = Color(0xFFFFB6AF),
    onError = Color(0xFF480B19), inverseSurface = Color(0xFFD4E9FF),
    inverseOnSurface = Color(0xFF061D3E), inversePrimary = Color(0xFF025CA4)
)

@Suppress("UNUSED_PARAMETER")
@Composable
fun Gow3LauncherTheme(
    darkTheme: Boolean = true,
    dynamicColor: Boolean = false,
    content: @Composable () -> Unit
) {
    MaterialTheme(colorScheme = DaedalusColors, typography = Typography, content = content)
}
