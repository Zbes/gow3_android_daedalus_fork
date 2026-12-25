package com.gow3.android.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.ui.composed
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.runtime.*
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

internal object LauncherColors {
    val backgroundTop = Color(0xFF04265A)
    val backgroundBottom = Color(0xFF021337)
    val surface = Color(0xDB06285A)
    val navSurface = Color(0xD90A4084)
    val textPrimary = Color.White
    val textMuted = Color(0xFFBEDCFC)
    val accent = Color(0xFF8DE6FF)
    val selected = Color(0xFF006AC4)
    val hairline = Color(0x3A93DAFF)
}

internal fun Modifier.consoleClick(
    enabled: Boolean = true,
    role: androidx.compose.ui.semantics.Role? = androidx.compose.ui.semantics.Role.Button,
    onClick: () -> Unit,
): Modifier = composed {
    var active by remember { mutableStateOf(false) }
    this.onFocusChanged { active = it.isFocused }
        .then(if (active) Modifier.border(2.dp, Color.White, RoundedCornerShape(5.dp)) else Modifier)
        .clickable(enabled = enabled, role = role, onClick = onClick)
}

@Composable
internal fun ActionButton(label: String, primary: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Text(
        label,
        color = if (primary) LauncherColors.textPrimary else LauncherColors.textMuted,
        fontSize = 12.sp,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = 0.4.sp,
        textAlign = TextAlign.Center,
        modifier = modifier
            .clip(RoundedCornerShape(5.dp))
            .background(if (primary) LauncherColors.selected else LauncherColors.navSurface)
            .border(BorderStroke(1.dp, LauncherColors.hairline), RoundedCornerShape(5.dp))
            .consoleClick(onClick = onClick)
            .padding(vertical = 11.dp, horizontal = 8.dp),
    )
}

internal fun formatBytes(bytes: Long): String = when {
    bytes >= 1024L * 1024L -> "%.1f MB".format(bytes / (1024.0 * 1024.0))
    bytes >= 1024L -> "%d KB".format(bytes / 1024L)
    else -> "$bytes B"
}

@Composable
internal fun ScreenColumn(
    horizontalAlignment: Alignment.Horizontal = Alignment.Start,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 22.dp, vertical = 16.dp),
        horizontalAlignment = horizontalAlignment,
        verticalArrangement = Arrangement.spacedBy(12.dp),
        content = content,
    )
}

@Composable
internal fun EmptyState(title: String, description: String) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .height(320.dp)
            .clip(RoundedCornerShape(5.dp))
            .background(LauncherColors.surface)
            .border(BorderStroke(1.dp, LauncherColors.hairline), RoundedCornerShape(5.dp)),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text("◇", color = LauncherColors.accent, fontSize = 30.sp)
        Spacer(Modifier.height(16.dp))
        Text(title, color = LauncherColors.textPrimary, fontFamily = FontFamily.SansSerif, fontSize = 14.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.6.sp)
        Spacer(Modifier.height(8.dp))
        Text(description, color = LauncherColors.textMuted, fontSize = 12.sp, textAlign = TextAlign.Center)
    }
}
