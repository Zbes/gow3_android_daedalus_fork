package com.gow3.android.feature.about

import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import com.gow3.android.ui.components.consoleClick
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.TextButton
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.text.font.FontFamily as NoticeFontFamily
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.gow3.android.R
import com.gow3.android.data.LanguageManager
import com.gow3.android.data.LogArchive
import com.gow3.android.data.LogManager
import com.gow3.android.data.LogResult
import com.gow3.android.data.SaveArchive
import com.gow3.android.data.SaveManager
import com.gow3.android.data.SaveResult
import com.gow3.android.ui.components.LauncherColors
import com.gow3.android.ui.components.ScreenColumn

@Composable
internal fun AboutScreen(
    saves: SaveManager,
    logs: LogManager,
    onChangeLanguage: (String) -> Unit,
) {
    val context = LocalContext.current
    var showNotices by remember { mutableStateOf(false) }
    var selectedNotice by remember { mutableStateOf<String?>(null) }
    var hasSaves by remember { mutableStateOf(SaveArchive.hasSaves(saves.savedataDir())) }
    var hasLogs by remember { mutableStateOf(LogArchive.hasLogs(logs.logsDir())) }

    fun refresh() {
        hasSaves = SaveArchive.hasSaves(saves.savedataDir())
        hasLogs = LogArchive.hasLogs(logs.logsDir())
    }

    fun toast(message: String) {
        Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
    }

    // 玩家可能在应用退到后台期间备份/恢复存档、安装运行时或运行游戏，
    // 因此每次 About 回到前台时都会从磁盘重新读取 savedata/日志状态。
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) refresh()
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    ScreenColumn {
        Text(stringResource(R.string.about_title), color = LauncherColors.textPrimary, fontFamily = FontFamily.SansSerif, fontSize = 20.sp, fontWeight = FontWeight.Bold)
        val version = remember(context) { context.packageManager.getPackageInfo(context.packageName, 0).versionName.orEmpty() }
        Text(stringResource(R.string.about_version_fmt, version), color = LauncherColors.accent, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
        Text(stringResource(R.string.about_description), color = LauncherColors.textMuted, fontSize = 13.sp, lineHeight = 19.sp)
        UpdateCard(version)
        Spacer(Modifier.height(8.dp))
        ContactCard()
        GitHubCard()
        Text(stringResource(R.string.lite_thanks), color = LauncherColors.textMuted, fontSize = 12.sp, lineHeight = 17.sp)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(5.dp))
                .background(LauncherColors.surface)
                .border(BorderStroke(1.dp, LauncherColors.hairline), RoundedCornerShape(5.dp))
                .consoleClick { selectedNotice = null; showNotices = true }
                .padding(horizontal = 16.dp, vertical = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(stringResource(R.string.about_third_party_licenses), color = LauncherColors.textPrimary, fontSize = 14.sp, fontWeight = FontWeight.Medium)
            Text("›", color = LauncherColors.accent, fontSize = 24.sp)
        }
    }
    if (showNotices) {
        val notices = remember(context) {
            val bundled = runCatching {
                context.assets.open("release-notices/index.txt").bufferedReader().useLines { lines ->
                    lines.filter { it.isNotBlank() }.toList()
                }
            }.getOrDefault(emptyList())
            val optional = listOf("upscaler_notices.txt", "zerofg_notice.txt",
                "lite_credits.txt", "port_lite_notice.txt", "port_lite_license.txt").filter { name ->
                runCatching { context.assets.open(name).use { it.read() != -1 } }.getOrDefault(false)
            }
            (bundled + optional).distinct()
        }
        val entry = selectedNotice
        if (entry == null) {
            AlertDialog(onDismissRequest = { showNotices = false },
                title = { Text(stringResource(R.string.about_third_party_licenses)) },
                text = {
                    Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement=Arrangement.spacedBy(8.dp)) {
                        if (notices.isEmpty()) Text(stringResource(R.string.about_license_missing))
                        notices.forEach { name ->
                            Text(name.removePrefix("release-notices/"), color=LauncherColors.textPrimary,
                                modifier=Modifier.fillMaxWidth().consoleClick { selectedNotice=name }.padding(vertical=8.dp))
                        }
                    }
                },
                confirmButton = { TextButton(onClick={showNotices=false}) { Text(stringResource(R.string.popup_close)) } })
        } else {
            val body=remember(entry) { runCatching {
                context.assets.open(entry).bufferedReader().use { it.readText() }
            }.getOrNull() }
            AlertDialog(onDismissRequest={selectedNotice=null},
                title={Text(entry.substringAfterLast('/'))},
                text={Column(Modifier.verticalScroll(rememberScrollState())) {
                    Text(body ?: stringResource(R.string.about_license_missing), fontSize=12.sp,
                        fontFamily=NoticeFontFamily.Monospace)
                }},
                confirmButton={TextButton(onClick={selectedNotice=null}){Text(stringResource(R.string.popup_close))}})
        }
    }
}

/** English is the default even on devices configured for another locale. */
@Composable
internal fun LanguageSetting(onChange: (String) -> Unit) {
    val context = LocalContext.current
    val current = LanguageManager.read(context)
    val options = listOf(
        R.string.language_en to LanguageManager.EN,
        R.string.language_ko to LanguageManager.KO,
    )
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(5.dp))
            .background(LauncherColors.surface)
            .border(BorderStroke(1.dp, LauncherColors.hairline), RoundedCornerShape(5.dp))
            .padding(horizontal = 16.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(stringResource(R.string.language_setting), color = LauncherColors.textPrimary, fontSize = 14.sp, fontWeight = FontWeight.Medium)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            options.forEach { (labelRes, value) ->
                val selected = current == value
                Text(
                    stringResource(labelRes),
                    color = if (selected) LauncherColors.textPrimary else LauncherColors.textMuted,
                    fontSize = 12.sp,
                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                    textAlign = TextAlign.Center,
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(5.dp))
                        .background(if (selected) LauncherColors.selected else LauncherColors.navSurface)
                        .border(BorderStroke(1.dp, LauncherColors.hairline), RoundedCornerShape(5.dp))
                        .consoleClick { onChange(value) }
                        .padding(vertical = 10.dp, horizontal = 8.dp),
                )
            }
        }
    }
}
