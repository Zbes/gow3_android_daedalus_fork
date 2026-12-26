package com.gow3.android.feature.mods

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.RoundedCornerShape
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
import com.gow3.android.data.LanguageManager
import com.gow3.android.ui.components.LauncherColors
import com.gow3.android.ui.components.ScreenColumn
import androidx.compose.ui.platform.testTag
import java.io.File
import com.gow3.android.data.GameSfo
import ro.cobrabm.fexdroid.Arm64Preparation
import java.security.MessageDigest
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

private val effects = (options + ub2Options).filter {
    it.key.startsWith("patch_disable_") || it.key == "disable_dynamic_shadows" || it.key == "patch_msaa_1x"
}
private val sceneKeys = effects.map { it.key }.toSet() - "patch_msaa_1x"
private data class MobilePreset(val size: String, val en: String, val ko: String, val disable: Set<String>)
private val presets = listOf(
    MobilePreset("540p", "Performance", "성능", sceneKeys),
    MobilePreset("720p", "Balanced", "균형", setOf("patch_disable_ssao", "patch_disable_motion_blur")),
    MobilePreset("900p", "Quality", "화질", emptySet()),
)
private val presetSizes = presets.map { it.size }.toSet()

private data class EffectSource(val title: String, val hash: String) {
    val korean get() = title == "CUSA01741"
    fun keys(record: String?): Set<String>? {
        if (hash.isEmpty() || record == null || !record.startsWith("$title $hash ")) return null
        val value = record.removePrefix("$title $hash ")
        if (value == "-") return emptySet()
        return value.split(',').toSet().takeIf { keys -> keys.all { key -> effects.any { it.key == key } } }
    }

    fun sizes(record: String?): Set<String>? {
        if (!korean || hash.isEmpty() || record == null || !record.startsWith("$title $hash ")) return null
        val result = record.removePrefix("$title $hash ")
        if (result == "-") return emptySet()
        val tokens = result.split(',')
        return tokens.toSet().takeIf { it.size == tokens.size && presetSizes.containsAll(it) }
    }

    // Regional effect opt-ins must never be inherited from a different eboot.
    // International builds verify native dimensions in the existing launch planner.
    fun presetValues(preset: MobilePreset, verified: Set<String>?, sizes: Set<String>?,
                     ini: Map<String, String>): Map<String, String>? {
        if (hash.isEmpty() || verified == null || (korean && sizes?.contains(preset.size) != true)) return null
        val prefix = if (korean) "kr_" else ""
        val values = mutableMapOf("render_resolution" to preset.size, "fps_limit" to "60",
            "expand_video_arena" to "1")
        for (key in sceneKeys) {
            values[prefix + key] = if (key in preset.disable && key in verified) "1" else "0"
        }
        if (korean) values["kr_effects_eboot"] = hash
        // Keep a compatible manual MSAA selection, never activate one as a preset.
        if ("patch_msaa_1x" !in verified || (korean && ini["kr_effects_eboot"] != hash)) {
            values[prefix + "patch_msaa_1x"] = "0"
        }
        return values
    }
}

// Read only the selected base/update metadata and executable. The runtime
// checks the merged game view independently before allowing any opt-in.
private fun effectSource(game: String?, update: String?): EffectSource? {
    if (game.isNullOrBlank()) return null
    val base = File(game)
    val overlay = update?.takeIf { it.isNotBlank() }?.let { File(it) }
    val sfo = overlay?.let { File(it, "sce_sys/param.sfo") }?.takeIf { it.isFile }
        ?: File(base, "sce_sys/param.sfo")
    val title = GameSfo.read(sfo)?.get("TITLE_ID") ?: return null
    val hash = runCatching {
        val digest = MessageDigest.getInstance("SHA-256")
        File(overlay ?: base, "eboot.bin").inputStream().use { input ->
            val buffer = ByteArray(128 * 1024)
            while (true) {
                val size = input.read(buffer)
                if (size < 0) break
                digest.update(buffer, 0, size)
            }
        }
        digest.digest().joinToString("") { "%02x".format(it.toInt() and 255) }
    }.getOrDefault("")
    return EffectSource(title, hash)
}

@Composable
internal fun ModsScreen() {
    val context = LocalContext.current
    val isUb2 = ro.cobrabm.fexdroid.GpuDriverManager.isUb2(context) && !GpuDriverManager.useMaliRuntime(context)
    val config = remember(context) { File(context.filesDir, "gow3port/gow3.ini") }
    var ini by remember { mutableStateOf<Map<String, String>>(emptyMap()) }
    var saving by remember { mutableStateOf(false) }
    var loaded by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    val prefs = remember(context) { context.getSharedPreferences("gow3", android.content.Context.MODE_PRIVATE) }
    var source by remember { mutableStateOf<EffectSource?>(null) }
    var checked by remember { mutableStateOf<Set<String>?>(null) }
    var sizes by remember { mutableStateOf<Set<String>?>(null) }
    val ko = remember(context) { LanguageManager.read(context) == LanguageManager.KO }
    var last by remember { mutableStateOf<Set<String>?>(null) }
    var checking by remember { mutableStateOf(false) }
    var scanFailed by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(config) {
        ini = withContext(Dispatchers.IO) {
            Gow3Ini.read(File(config.parentFile, "gow3.default.ini")) + Gow3Ini.read(config)
        }
        if (isUb2) {
            source = withContext(Dispatchers.IO) {
                effectSource(prefs.getString("game_dir",null),prefs.getString("update_dir",null))
            }
            checked = source?.keys(prefs.getString("effects40_check",null))
            sizes = source?.sizes(prefs.getString("sizes41_check",null))
            last = source?.keys(prefs.getString("effects40_last",null))
        }
        loaded = true
    }
    fun saveOptions(values: Map<String, String>) {
        if (!loaded || saving || checking) return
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
    val current = source
    val korean = current?.korean == true
    val bound = current != null && current.hash.isNotEmpty() && ini["kr_effects_eboot"] == current.hash
    fun checkEffects(selected: EffectSource) {
        if (saving || checking || !loaded) return
        checking = true
        scanFailed = false
        checked = null
        sizes = null
        prefs.edit().remove("effects40_check").remove("sizes41_check").apply()
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val preparation = Arm64Preparation(context)
                    preparation.checkEffectPatches() to preparation.checkedSizes()
                }.getOrNull()
            }
            checked = selected.keys(result?.first)
            scanFailed = checked == null
            if (checked != null && result != null) {
                sizes = selected.sizes(result.second)
                prefs.edit().putString("effects40_check", result.first)
                    .putString("sizes41_check", result.second.takeIf { sizes != null }).apply()
            }
            checking = false
        }
    }
    ScreenColumn {
        Text(stringResource(R.string.nav_mods), color = LauncherColors.textPrimary,
            fontFamily = FontFamily.SansSerif, fontSize = 24.sp, fontWeight = FontWeight.Bold)
        Text(stringResource(R.string.patch_next_launch), color = LauncherColors.textMuted, fontSize = 13.sp)
        if (current != null) {
            Row(Modifier.fillMaxWidth().background(LauncherColors.surface, RoundedCornerShape(6.dp))
                .consoleClick(enabled = loaded && !saving && !checking) { checkEffects(current) }
                .padding(horizontal = 14.dp, vertical = 13.dp),verticalAlignment = Alignment.CenterVertically) {
                Text(current.title, Modifier.weight(1f), color = LauncherColors.textPrimary, fontWeight = FontWeight.Bold)
                Text(stringResource(when {
                    checking -> R.string.effect_checking
                    checked != null -> R.string.effect_recheck
                    else -> R.string.effect_check
                }), color = LauncherColors.accent, fontWeight = FontWeight.Bold)
            }
            Text(stringResource(if (korean) R.string.effect_kr_info else R.string.effect_global_info),
                color = LauncherColors.textMuted, fontSize = 13.sp)
            checked?.let { Text(stringResource(R.string.effect_count, it.size, effects.size),
                color = LauncherColors.accent, fontSize = 13.sp) }
            if (scanFailed) Text(stringResource(R.string.effect_check_failed), color = LauncherColors.accent)
            Text(if (ko) "모바일 그래픽 프리셋 · 60 FPS" else "Mobile graphics presets · 60 FPS",
                color = LauncherColors.textPrimary, fontWeight = FontWeight.Bold)
            val verified = checked
            val confirmedSizes = sizes
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (preset in presets) {
                    val values = current.presetValues(preset, verified, confirmedSizes, ini)
                    val active = values != null && values.all { (key, value) -> ini[key] == value }
                    val enabled = values != null && loaded && !checking && !saving
                    val tint = if (enabled) LauncherColors.textPrimary else LauncherColors.textMuted
                    Column(Modifier.weight(1f).background(
                        if (active) LauncherColors.selected else LauncherColors.surface, RoundedCornerShape(6.dp))
                        .testTag("preset_" + preset.size)
                        .consoleClick(enabled = enabled) { if (values != null) saveOptions(values) }
                        .padding(horizontal = 10.dp, vertical = 10.dp)) {
                        Text(if (ko) preset.ko else preset.en, fontWeight = FontWeight.Bold,
                            color = tint, fontSize = 15.sp)
                        val detail = when {
                            verified == null || (korean && confirmedSizes == null) -> if (ko) "확인 필요" else "Check first"
                            values == null -> if (ko) "지원 안 함" else "Unavailable"
                            preset.disable.isEmpty() -> if (ko) "효과 복원" else "Restore FX"
                            else -> {
                                val count = preset.disable.count { it in verified.orEmpty() }
                                if (ko) "효과 ${count}개 끔" else "$count FX off"
                            }
                        }
                        Text(preset.size + " · " + detail, color = tint, fontSize = 12.sp)
                    }
                }
            }
            val hint = when {
                verified == null || (korean && confirmedSizes == null) ->
                    if (ko) "위에서 패치 호환성을 확인해 주세요." else "Check patch compatibility above to unlock presets."
                korean && confirmedSizes.isNullOrEmpty() ->
                    if (ko) "이 버전에서 확인된 해상도가 없습니다." else "No preset resolution was verified for this version."
                else ->
                    if (ko) "성능은 지원되는 효과를 최대 6개, 균형은 SSAO와 모션 블러만 끕니다. MSAA 1x는 별도 선택입니다."
                    else "Performance disables up to six supported effects. Balanced disables only SSAO and motion blur. MSAA 1x is optional."
            }
            Text(hint, color = LauncherColors.textMuted, fontSize = 12.sp)
        } else {
            Text(stringResource(if (isUb2) R.string.patch_effect_note_regional else R.string.patch_effect_note),
                color = LauncherColors.textMuted, fontSize = 12.sp)
        }
        if (failed) Text(stringResource(R.string.patch_save_failed), color = LauncherColors.accent)
        for (option in if (isUb2) options + ub2Options else options) {
            if (korean && option.key == "patch_startup_black_screen") continue
            val effect = option in effects && current != null
            val isolated = effect && korean
            val key = if (isolated) "kr_" + option.key else option.key
            val on = (!isolated || bound) && (ini[key] ?: option.default) == "1"
            val compatible = checked?.contains(option.key)
            val available = loaded && !saving && !checking &&
                (!effect || on || compatible == true || (!korean && compatible == null))
            Row(Modifier.fillMaxWidth().background(LauncherColors.surface, RoundedCornerShape(5.dp))
                .consoleClick(enabled=available) {
                    val values = mutableMapOf<String,String>()
                    if (isolated && current != null) {
                        if (!bound) effects.forEach { values["kr_" + it.key] = "0" }
                        values["kr_effects_eboot"] = current.hash
                    }
                    values[key] = if (on) "0" else "1"
                    saveOptions(values)
                }
                .padding(horizontal = 14.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(stringResource(option.label), color = LauncherColors.textPrimary)
                    if (option.key == "patch_msaa_1x") {
                        Text(stringResource(R.string.patch_msaa_1x_hint),
                            fontSize = 12.sp, color = LauncherColors.textMuted)
                    }
                    if (effect) {
                        val previous = last?.contains(option.key) == true
                        val status = when {
                            checking -> R.string.effect_checking
                            compatible == false -> R.string.effect_unsupported
                            previous && on -> R.string.effect_applied
                            previous -> R.string.effect_restore
                            on -> R.string.effect_pending
                            compatible == true -> R.string.effect_available
                            else -> R.string.effect_unchecked
                        }
                        Text(stringResource(status), fontSize = 12.sp,
                            color = if (available) LauncherColors.accent else LauncherColors.textMuted)
                    }
                }
                Switch(checked = on, enabled = available, modifier=Modifier.testTag(option.key), onCheckedChange=null)
            }
        }
        Text(stringResource(R.string.param_desc_expand_video_arena), color = LauncherColors.textMuted, fontSize = 12.sp)
    }
}
