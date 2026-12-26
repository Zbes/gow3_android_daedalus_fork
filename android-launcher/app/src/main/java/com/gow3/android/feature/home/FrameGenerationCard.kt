package com.gow3.android.feature.home

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import com.gow3.android.ui.components.consoleClick
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import ro.cobrabm.fexdroid.GpuDriverManager
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import android.widget.Toast
import com.gow3.android.R
import androidx.compose.ui.res.stringResource
import com.gow3.android.data.FrameGenStorage
import com.gow3.android.ui.components.LauncherColors

/** The launcher saves a request. Only the in-game HUD reports completed output. */
@Composable
internal fun FrameGenerationCard(enabled: Boolean = true, automatic: Boolean = true, liteSelected: Boolean = false) {
    val context = LocalContext.current
    val storage = remember(context) { FrameGenStorage(context) }
    val canZero = remember(context, automatic) { automatic && GpuDriverManager.hasZeroFg(context) }
    val dllFound = storage.hasDll()
    val unavailable = storage.zeroFg() && !canZero
    var selected by remember(context, canZero) { mutableIntStateOf(if (unavailable) 0 else storage.enabledMultiplier()) }
    var model by remember(context, canZero) { mutableIntStateOf(
        when { storage.zeroFg() && canZero -> 0; storage.model4() -> 4; else -> 3 }
    ) }
    var pacer by remember(context) { mutableStateOf(storage.zeroPacer()) }
    val canEnable = model == 0 || dllFound
    fun choose(value: Int, version: Int = model, pace: Boolean = pacer) {
        // Selecting LSFG without a DLL should never leave the preceding engine running.
        val next = if (version != 0 && !dllFound) 0 else value
        val lsfg4 = if (version == 0) storage.model4() else version == 4
        if (storage.configure(next, version == 0, pace, lsfg4)) {
            selected = next
            model = version
            pacer = pace
        } else Toast.makeText(context, R.string.settings_save_failed, Toast.LENGTH_LONG).show()
    }
    Column(
        modifier = Modifier.fillMaxWidth()
            .background(LauncherColors.surface, RoundedCornerShape(5.dp))
            .border(BorderStroke(1.dp, LauncherColors.hairline), RoundedCornerShape(5.dp))
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(9.dp),
    ) {
        Text(stringResource(R.string.framegen_section), color = LauncherColors.accent,
            fontWeight = FontWeight.Bold, fontSize = 12.sp)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for (version in if (canZero) listOf(3, 4, 0) else listOf(3, 4)) {
                val current = model == version
                Text(when (version) { 0 -> "ZeroFG 1.3"; 4 -> "LSFG 4.0"; else -> "LSFG 3.1" },
                    modifier = Modifier.weight(1f)
                        .background(if (current) LauncherColors.selected else LauncherColors.navSurface, RoundedCornerShape(5.dp))
                        .consoleClick(enabled = enabled) {
                            choose(selected, version)
                        }.padding(12.dp), color = LauncherColors.textPrimary, fontSize = 14.sp,
                    fontWeight = if (current) FontWeight.Bold else FontWeight.Normal)
            }
        }
        if (model == 4) Text(stringResource(R.string.model4_hint), color = LauncherColors.textMuted, fontSize = 12.sp)
        if (model == 0) {
            Text(stringResource(R.string.zero_hint), color = LauncherColors.textMuted, fontSize = 12.sp)
            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.zero_pacer), color = LauncherColors.textPrimary,
                    modifier = Modifier.weight(1f), fontSize = 14.sp)
                Switch(checked = pacer, onCheckedChange = { choose(selected, pace = it) }, enabled = enabled)
            }
        } else if (unavailable) {
            Text(stringResource(R.string.zero_unavailable), color = LauncherColors.textMuted, fontSize = 12.sp)
        }
        if (liteSelected) Text(stringResource(R.string.lite_v79_conflict),
            color = if (selected > 2) LauncherColors.accent else LauncherColors.textMuted, fontSize = 12.sp)
        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(if (selected >= 2 && model == 0) "ZeroFG · ${selected}×"
                else if (selected >= 2 && model == 4) "LSFG 4.0 · ${selected}×"
                else if (selected >= 2) stringResource(R.string.framegen_status_on_fmt, selected)
                else stringResource(R.string.framegen_status_off),
                modifier = Modifier.weight(1f), color = LauncherColors.textPrimary, fontSize = 14.sp)
            Switch(checked = selected >= 2, onCheckedChange = {
                choose(if (it) storage.preferredMultiplier() else 0)
            }, enabled = enabled && (canEnable || selected >= 2))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for (multiplier in 2..4) {
                Text("${multiplier}x",
                    modifier = Modifier.weight(1f)
                        .background(if (selected == multiplier) LauncherColors.selected
                                    else LauncherColors.navSurface, RoundedCornerShape(5.dp))
                        .consoleClick(enabled = enabled && canEnable) { choose(multiplier) }
                        .padding(12.dp),
                    color = if (canEnable) LauncherColors.textPrimary else LauncherColors.textMuted,
                    fontWeight = if (selected == multiplier) FontWeight.Bold else FontWeight.Normal)
            }
        }
        Text(if (canEnable) stringResource(R.string.framegen_next_launch)
             else stringResource(R.string.framegen_missing_hint),
             color = LauncherColors.textMuted, fontSize = 11.sp)
    }
}
