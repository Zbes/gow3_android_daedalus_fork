package com.gow3.android.feature.mods

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.semantics.Role
import com.gow3.android.ui.components.consoleClick
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.gow3.android.R
import ro.cobrabm.fexdroid.GpuDriverManager
import com.gow3.android.data.Gow3Ini
import com.gow3.android.ui.components.LauncherColors
import com.gow3.android.ui.components.ScreenColumn
import androidx.compose.ui.platform.testTag
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private data class PatchOption(val key: String, val label: Int, val default: String = "0")
private val options = listOf(
    PatchOption("patch_disable_ssao", R.string.patch_ssao),
    PatchOption("patch_disable_motion_blur", R.string.patch_blur),
    PatchOption("patch_disable_dof", R.string.patch_dof),
    PatchOption("patch_disable_bloom", R.string.patch_bloom),
    PatchOption("patch_disable_soft_particles", R.string.patch_particles),
    PatchOption("disable_dynamic_shadows", R.string.param_shadows),
    PatchOption("expand_video_arena", R.string.patch_texture_fix, "1"),
    PatchOption("patch_startup_black_screen", R.string.patch_black_screen, "1"),
)
private val ub2Options = listOf(
    PatchOption("patch_msaa_1x", R.string.param_ub2_msaa),
    PatchOption("ub2_texture_lod", R.string.param_ub2_texture_lod),
)

@Composable
internal fun ModsScreen() {
    val context = LocalContext.current
    val isUb2 = ro.cobrabm.fexdroid.GpuDriverManager.isUb2(context) && !GpuDriverManager.useMaliRuntime(context)
    val config = remember(context) { File(context.filesDir, "gow3port/gow3.ini") }
    var ini by remember { mutableStateOf<Map<String, String>>(emptyMap()) }
    var saving by remember { mutableStateOf(false) }
    var loaded by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(config) {
        ini = withContext(Dispatchers.IO) {
            Gow3Ini.read(File(config.parentFile, "gow3.default.ini")) + Gow3Ini.read(config)
        }
        loaded = true
    }
    fun saveOptions(values: Map<String, String>) {
        if (!loaded || saving) return
        saving = true
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    check(Gow3Ini.write(config, values))
                    Gow3Ini.read(File(config.parentFile, "gow3.default.ini")) + Gow3Ini.read(config)
                }
            }
            result.onSuccess { ini = it }
            failed = result.isFailure
            saving = false
        }
    }
    val compatibility = ini["port_text_compat"] == "1"
    val conservative = mapOf("deferred_readback" to "0", "stale_readback" to "0",
        "expand_video_arena" to "1", "ub2_texture_lod" to "0")
    fun setCompatibility(on: Boolean) {
        val changes = mutableMapOf("port_text_compat" to if (on) "1" else "0")
        for ((key,value) in conservative) {
            val previous = "port_previous_" + key
            val fallback = if (key == "ub2_texture_lod") "0" else "1"
            if (on) {
                changes[previous] = ini[key] ?: fallback
                changes[key] = value
            } else if (ini[key] == value) {
                changes[key] = ini[previous] ?: fallback
            }
        }
        saveOptions(changes)
    }
    ScreenColumn {
        Text(stringResource(R.string.nav_mods), color = LauncherColors.textPrimary,
            fontFamily = FontFamily.SansSerif, fontSize = 24.sp, fontWeight = FontWeight.Bold)
        Text(stringResource(R.string.patch_next_launch), color = LauncherColors.textMuted, fontSize = 13.sp)
        Text(stringResource(if (isUb2) R.string.patch_effect_note_regional else R.string.patch_effect_note),
            color = LauncherColors.textMuted, fontSize = 12.sp)
        if (failed) Text(stringResource(R.string.patch_save_failed), color = LauncherColors.accent)
        Row(Modifier.fillMaxWidth().background(LauncherColors.surface,RoundedCornerShape(5.dp))
            .consoleClick(enabled=loaded && !saving) { setCompatibility(!compatibility) }.padding(14.dp),
            verticalAlignment=Alignment.CenterVertically) {
            Column(Modifier.weight(1f).padding(end=14.dp)) {
                Text(stringResource(R.string.texture_safe),color=LauncherColors.accent,fontWeight=FontWeight.SemiBold)
                Text(stringResource(R.string.texture_help),color=LauncherColors.textMuted,fontSize=13.sp,lineHeight=19.sp)
            }
            Switch(checked=compatibility,onCheckedChange=null,enabled=loaded && !saving)
        }
        for (option in if (isUb2) options + ub2Options else options) {
            val available = loaded && !saving && !(compatibility && option.key in conservative)
            val on = (ini[option.key] ?: option.default) == "1"
            Row(Modifier.fillMaxWidth().background(LauncherColors.surface, RoundedCornerShape(5.dp))
                .consoleClick(enabled=available) { saveOptions(mapOf(option.key to if(on) "0" else "1")) }
                .padding(horizontal = 14.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(option.label), Modifier.weight(1f), color = LauncherColors.textPrimary)
                Switch(checked = on, enabled = available, modifier=Modifier.testTag(option.key), onCheckedChange=null)
            }
        }
        Text(stringResource(R.string.param_desc_expand_video_arena), color = LauncherColors.textMuted, fontSize = 12.sp)
    }
}
