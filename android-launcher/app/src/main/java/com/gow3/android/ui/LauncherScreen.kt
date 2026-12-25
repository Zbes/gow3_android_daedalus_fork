package com.gow3.android.ui

import android.view.KeyEvent
import android.widget.TextClock
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.key.*
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.gow3.android.R
import com.gow3.android.data.LogManager
import com.gow3.android.data.SaveManager
import com.gow3.android.feature.about.AboutScreen
import com.gow3.android.feature.home.HomeScreen
import com.gow3.android.feature.settings.GeneralSettingsScreen
import com.gow3.android.feature.mods.ModsScreen
import com.gow3.android.ui.components.LauncherColors
import com.gow3.android.ui.components.consoleClick

private enum class LauncherTab(val title: Int, val icon: Int) {
    HOME(R.string.nav_home, R.drawable.ic_home),
    MODS(R.string.nav_mods, R.drawable.ic_tune),
    SETTINGS(R.string.nav_settings, R.drawable.ic_settings),
    ABOUT(R.string.nav_about, R.drawable.ic_info)
}

@Composable
internal fun LauncherScreen(
    onStartGame: () -> Unit,
    onCompileAot: () -> Unit,
    aotBusy: Boolean,
    aotPercent: Int,
    aotMessage: Int?,
    onChooseGameFolder: () -> Unit,
    onChooseUpdateFolder: () -> Unit,
    onInstallBasePkg: () -> Unit,
    onInstallUpdatePkg: () -> Unit,
    pkgInstallBusy: Boolean,
    pkgInstallMessage: String?,
    pkgGeneration: Int,
    saves: SaveManager,
    logs: LogManager,
    onChangeLanguage: (String) -> Unit,
) {
    var selectedTab by rememberSaveable { mutableIntStateOf(0) }
    val tabs = LauncherTab.entries
    val tab = if (aotBusy) LauncherTab.HOME else tabs[selectedTab]
    val anchors = remember { tabs.map { FocusRequester() } }
    fun select(index: Int) {
        if (aotBusy) return
        selectedTab = (index + tabs.size) % tabs.size
        anchors[selectedTab].requestFocus()
    }
    BackHandler(enabled = !aotBusy && tab != LauncherTab.HOME) { select(0) }

    Box(Modifier.fillMaxSize()) {
        ConsoleBackground()
        Column(Modifier.fillMaxSize().onPreviewKeyEvent {
            val step = when (it.nativeKeyEvent.keyCode) {
                KeyEvent.KEYCODE_BUTTON_L1 -> -1
                KeyEvent.KEYCODE_BUTTON_R1 -> 1
                else -> return@onPreviewKeyEvent false
            }
            if (it.type == KeyEventType.KeyDown && it.nativeKeyEvent.repeatCount == 0)
                select(selectedTab + step)
            true
        }) {
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                val wide = maxWidth >= 640.dp
                val margin = if (wide) maxWidth * 0.055f else 12.dp
                Row(Modifier.padding(horizontal = margin).fillMaxWidth()
                    .height(if (wide) 66.dp else 60.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(if (wide) 10.dp else 0.dp)) {
                    tabs.forEach { item ->
                        val current = tab == item
                        Column(
                            modifier = (if (wide) Modifier.widthIn(min = 92.dp) else Modifier.weight(1f))
                                .focusRequester(anchors[item.ordinal])
                                .semantics { selected = current }
                                .consoleClick(enabled = !aotBusy) { select(item.ordinal) }
                                .padding(horizontal = if (wide) 11.dp else 2.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            val ink = if (current) Color.White else LauncherColors.textMuted
                            Row(Modifier.height(48.dp),verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                if (wide) Image(painterResource(item.icon), null,
                                    Modifier.size(19.dp), colorFilter = ColorFilter.tint(ink))
                                Text(stringResource(item.title), color = ink, maxLines = 1,
                                    fontWeight = if (current) FontWeight.Bold else FontWeight.Medium,
                                    fontSize = if (wide) 13.sp else 11.sp, letterSpacing = 0.6.sp)
                            }
                            Box(Modifier.height(2.dp).width(44.dp).background(
                                if (current) LauncherColors.accent else Color.Transparent))
                        }
                    }
                    if (wide) {
                        Spacer(Modifier.weight(1f))
                        AndroidView(factory = { ctx ->
                            TextClock(ctx).apply {
                                format12Hour = "h:mm a"
                                format24Hour = "HH:mm"
                                textSize = 18f
                                setTextColor(android.graphics.Color.WHITE)
                                isFocusable = false
                            }
                        })
                    }
                }
            }
            if (aotBusy || aotMessage != null || pkgInstallMessage != null) {
                Column(Modifier.fillMaxWidth().background(LauncherColors.surface)
                    .padding(horizontal = 24.dp, vertical = 9.dp),
                    verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    if (aotBusy) {
                        Text(stringResource(R.string.aot_progress,aotPercent), color = Color.White, fontSize = 14.sp)
                        Box(Modifier.fillMaxWidth().height(4.dp).background(LauncherColors.navSurface)) {
                            Box(Modifier.fillMaxWidth(aotPercent.coerceIn(0,100) / 100f)
                                .height(4.dp).background(LauncherColors.accent))
                        }
                    } else if (aotMessage != null) {
                        Text(stringResource(aotMessage), color = Color.White, fontSize = 13.sp)
                    }
                    if (pkgInstallMessage != null)
                        Text(pkgInstallMessage, color = LauncherColors.textMuted, fontSize = 13.sp, maxLines = 3)
                }
            }
            Box(Modifier.fillMaxWidth().weight(1f),contentAlignment = Alignment.TopCenter) {
                if (tab == LauncherTab.HOME) {
                    HomeScreen(onStartGame, onCompileAot, onChooseGameFolder, onChooseUpdateFolder,
                        onInstallBasePkg, onInstallUpdatePkg, pkgInstallBusy, aotBusy, pkgGeneration)
                } else {
                    Box(Modifier.widthIn(max = 860.dp).fillMaxSize()) {
                        when (tab) {
                            LauncherTab.MODS -> ModsScreen()
                            LauncherTab.SETTINGS -> GeneralSettingsScreen(saves, logs, onChangeLanguage)
                            LauncherTab.ABOUT -> AboutScreen(saves, logs, onChangeLanguage)
                            else -> Unit
                        }
                    }
                }
            }
        }
    }
}

// Cached Bézier ribbons. There is no animation clock running behind a game.
@Composable
private fun ConsoleBackground() {
    Box(Modifier.fillMaxSize().drawWithCache {
        val w=size.width
        val h=size.height
        val sky=Brush.verticalGradient(0f to Color(0xFF04265A), .32f to Color(0xFF0852B2),
            .67f to Color(0xFF053D92), 1f to Color(0xFF021337))
        val light=Brush.radialGradient(listOf(Color(0xC7009FFF),Color.Transparent),
            center=Offset(w*.78f,h*.32f),radius=maxOf(w*.56f,h*.53f))
        val edge=Brush.horizontalGradient(0f to Color(0x605DD9FF),.29f to Color(0x092B95EB),
            .63f to Color(0x4165ECFF),.86f to Color(0xC5D2FCFF),1f to Color(0x775FD2FF))
        fun curve(t: Float) = Path().apply {
            moveTo(-w*.04f,h*(.41f+t*.19f))
            cubicTo(w*.23f,h*(.21f+t*.19f),w*.44f,h*(.95f-t*.32f),w*.78f,h*(.57f-t*.07f))
            cubicTo(w*.90f,h*(.44f-t*.015f),w*1.03f,h*(.16f+t*.28f),w*1.10f,h*.22f)
        }
        val waves = List(28) { curve(it/27f) }
        val band = curve(0f).apply {
            lineTo(w*1.1f,h*1.05f)
            lineTo(-w*.04f,h*1.05f)
            close()
        }
        val shade=Brush.verticalGradient(listOf(Color(0x50239CFF),Color(0x080761BC),Color.Transparent),
            startY=h*.32f,endY=h*.92f)
        onDrawBehind {
            drawRect(sky)
            drawRect(light)
            drawPath(band,shade)
            waves.forEachIndexed { i, path ->
                drawPath(path, edge, alpha=if (i==0) .9f else if (i==27) .34f else .11f,
                    style=Stroke(if (i==0) 1.2.dp.toPx() else .55.dp.toPx()))
            }
        }
    })
}
