package com.gow3.android.feature.home

import android.provider.OpenableColumns
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import com.gow3.android.ui.components.consoleClick
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.gow3.android.R
import ro.cobrabm.fexdroid.FpsSelection
import ro.cobrabm.fexdroid.PortLitePack
import ro.cobrabm.fexdroid.PortQnnFetch
import androidx.compose.ui.res.stringResource
import com.gow3.android.ui.components.LauncherColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.zip.ZipFile

internal enum class HomePopupKind { FPS, VIDEO, CHEATS, MODS }

private val cheats = listOf(
    "cheat_health" to R.string.popup_cheat_health,
    "cheat_magic" to R.string.popup_cheat_magic,
    "cheat_item" to R.string.popup_cheat_item,
    "cheat_rage" to R.string.popup_cheat_rage,
    "cheat_orbs" to R.string.popup_cheat_orbs,
    "cheat_very_hard" to R.string.popup_cheat_very_hard,
    "cheat_double_jumps" to R.string.popup_cheat_double_jumps,
    "auto_qte" to R.string.popup_cheat_auto_qte,
)
private val resolutions = listOf("240p", "360p", "424p", "480p", "540p", "720p",
    "900p", "native", "1440p", "1800p", "4K", "8K")
private val fpsLimits = listOf("30", "60", "120", "240")
private val gsrPresets = listOf(
    "0" to R.string.popup_gsr2_native_aa,
    "1" to R.string.popup_gsr2_quality,
    "2" to R.string.popup_gsr2_balanced,
    "3" to R.string.popup_gsr2_performance,
    "4" to R.string.popup_gsr2_ultra_performance,
)

@Composable
private fun PopupShell(title: String, onDismiss: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    Dialog(onDismissRequest = onDismiss) {
        Column(
            Modifier.fillMaxWidth().heightIn(max = 650.dp)
                .background(LauncherColors.surface, RoundedCornerShape(5.dp))
                .border(BorderStroke(1.dp, LauncherColors.accent), RoundedCornerShape(5.dp))
                .padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(title, color = LauncherColors.textPrimary, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                Text("✕", color = LauncherColors.textMuted,
                    modifier = Modifier.consoleClick(onClick = onDismiss).padding(horizontal = 8.dp))
            }
            content()
        }
    }
}

@Composable
private fun OptionRow(label: String, checked: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().consoleClick(onClick = onClick).padding(vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = checked, onClick = onClick)
        Text(label, color = LauncherColors.textPrimary, fontSize = 14.sp)
    }
}

@Composable
private fun PopupAction(label: String, primary: Boolean = false, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Text(
        label,
        color = LauncherColors.textPrimary,
        fontWeight = FontWeight.Bold,
        modifier = modifier
            .background(if (primary) LauncherColors.selected else LauncherColors.navSurface,
                RoundedCornerShape(5.dp))
            .border(BorderStroke(1.dp, LauncherColors.accent.copy(alpha = 0.8f)),
                RoundedCornerShape(5.dp))
            .consoleClick(onClick = onClick)
            .padding(12.dp),
    )
}

@Composable
private fun LiteImporter(onReady: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf(R.string.lite_info) }
    var percent by remember { mutableIntStateOf(-1) }
    val link = androidx.compose.ui.platform.LocalUriHandler.current
    fun prepare(uri: android.net.Uri?) {
        if (busy) return
        busy = true
        percent = -1
        scope.launch {
            try {
                val ready = withContext(Dispatchers.IO) {
                    val root = File(ctx.filesDir, "port-lite-v79")
                    val assets = PortLitePack.Assets { name -> ctx.assets.open(name) }
                    val job = coroutineContext[kotlinx.coroutines.Job]
                    ctx.assets.open("lite_manifest.txt").use { manifest ->
                        if (uri == null) {
                            var last = -1
                            PortQnnFetch.download(root, manifest, assets) { received, total ->
                                if (job?.isActive == false) throw java.io.InterruptedIOException()
                                val value = if (total > 0) (100L * received / total).toInt() else -2
                                if (last != value) {
                                    last = value
                                    scope.launch { if (busy) percent = value }
                                }
                            }
                        } else {
                            if (uri.scheme != "content") throw java.io.IOException("Invalid URI")
                            val input = ctx.contentResolver.openInputStream(uri) ?: throw java.io.IOException()
                            input.use { PortLitePack.acceptQnn(root, it, manifest, assets) }
                        }
                    } == 0
                }
                if (ready) {
                    Toast.makeText(ctx, R.string.lite_ready, Toast.LENGTH_LONG).show()
                    onReady()
                } else message = R.string.lite_bad
            } catch (cancel: kotlinx.coroutines.CancellationException) {
                throw cancel
            } catch (_: Exception) {
                message = if (uri == null) R.string.lite_net_bad else R.string.lite_bad
            } finally {
                busy = false
            }
        }
    }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) prepare(uri)
    }
    Column(verticalArrangement = Arrangement.spacedBy(7.dp), modifier = Modifier.padding(vertical = 6.dp)) {
        val info = when {
            !busy -> stringResource(message)
            percent in 0..99 -> stringResource(R.string.lite_percent, percent)
            percent == -2 -> stringResource(R.string.lite_downloading)
            else -> stringResource(R.string.lite_busy)
        }
        Text(info, color = LauncherColors.textMuted, fontSize = 13.sp)
        if (!busy) {
            PopupAction(stringResource(R.string.lite_download), primary = true, modifier = Modifier.fillMaxWidth()) { prepare(null) }
            PopupAction(stringResource(R.string.lite_import), modifier = Modifier.fillMaxWidth()) { picker.launch(arrayOf("*/*")) }
            Text(stringResource(R.string.lite_sources), color = LauncherColors.accent, fontSize = 13.sp,
                modifier = Modifier.consoleClick {
                    runCatching { link.openUri("https://github.com/Zbes/gow3_android_daedalus_fork/blob/0.61/docs/FSR41-LITE.md") }
                        .onFailure { message = R.string.lite_bad }
                }.padding(vertical = 6.dp))
        }
    }
}

@Composable
internal fun HomePopup(
    kind: HomePopupKind,
    ini: Map<String, String>,
    apply: (Map<String, String>) -> Boolean,
    close: () -> Unit,
) {
    if (kind == HomePopupKind.MODS) {
        ModsPopup(ini, apply, close)
        return
    }
    var fps by remember(kind) { mutableStateOf(FpsSelection.selected(ini)) }
    var resolution by remember(kind) { mutableStateOf(ini["render_resolution"] ?: "720p") }
    var fullscreen by remember(kind) { mutableStateOf(ini["android_fullscreen"] == "1") }
    val isBionic = ro.cobrabm.fexdroid.GpuDriverManager.supported(LocalContext.current)
    val hasSpatial = isBionic && ro.cobrabm.fexdroid.GpuDriverManager.isUb2(LocalContext.current) &&
        !ro.cobrabm.fexdroid.GpuDriverManager.useMaliRuntime(LocalContext.current)
    val liteContext = LocalContext.current
    val canImportLite = remember(liteContext, hasSpatial) {
        hasSpatial && ro.cobrabm.fexdroid.GpuDriverManager.supportsLiteImport(liteContext)
    }
    var offerLite by remember(liteContext, hasSpatial) {
        mutableStateOf(canImportLite && ro.cobrabm.fexdroid.GpuDriverManager.hasLitePack(liteContext))
    }
    var scaler by remember(kind) { mutableStateOf(if (ini["upscaler"] == "gsr2") "gsr2"
        else ini["port_scaler"]?.takeIf { (hasSpatial && it in listOf("fsr1", "sgsr1")) || (offerLite && it in listOf("fsr41", "npu15")) } ?: "off") }
    var liteSaver by remember(kind) { mutableStateOf(ini["port_lite_fallback"] != "gpu") }
    var gsrPreset by remember(kind) {
        mutableStateOf((ini["preset"] ?: "0").takeIf { it in listOf("0", "1", "2", "3", "4") } ?: "0")
    }
    val enabled = remember(kind) { mutableStateMapOf<String, Boolean>().apply {
        cheats.forEach { (key, _) -> put(key, ini[key] == "1") }
    } }
    val context = LocalContext.current
    val title = when (kind) {
        HomePopupKind.FPS -> stringResource(R.string.popup_fps_title)
        HomePopupKind.VIDEO -> stringResource(R.string.popup_video_title)
        HomePopupKind.CHEATS -> stringResource(R.string.popup_cheats_title)
        HomePopupKind.MODS -> "Mods"
    }
    PopupShell(title, close) {
        Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())) {
            when (kind) {
                HomePopupKind.FPS -> {
                    fpsLimits.forEach { value ->
                        val hint = if (value.toInt() > 60) " · " + stringResource(R.string.fps_patch_needed) else ""
                        OptionRow("$value FPS$hint", fps == value) { fps = value }
                    }
                    Text(stringResource(R.string.fps_target_description), color = LauncherColors.textMuted,
                        fontSize = 13.sp, modifier = Modifier.padding(top = 8.dp))
                }
                HomePopupKind.VIDEO -> {
                    if (isBionic) {
                        Text(stringResource(R.string.port_scaling_title), color = LauncherColors.accent,
                            fontWeight = FontWeight.Bold)
                        OptionRow(stringResource(R.string.popup_gsr2_off), scaler == "off") { scaler = "off" }
                        if (hasSpatial) {
                            OptionRow("FSR 1 · EASU", scaler == "fsr1") { scaler = "fsr1" }
                            OptionRow("Snapdragon GSR 1", scaler == "sgsr1") { scaler = "sgsr1" }
                            if (canImportLite && !offerLite) {
                                Text(stringResource(R.string.npu_setup), color = LauncherColors.accent,
                                    fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 6.dp))
                                LiteImporter { offerLite = true }
                            }
                            if (offerLite) {
                                OptionRow(stringResource(R.string.npu_spatial_name), scaler == "npu15") {
                                    scaler = "npu15"
                                    resolution = "720p"
                                }
                                if (scaler == "npu15") {
                                    Text(stringResource(R.string.npu_spatial_hint), color = LauncherColors.accent, fontSize = 12.sp)
                                }
                                OptionRow(stringResource(R.string.lite_v79_name), scaler == "fsr41") { scaler = "fsr41" }
                                if (scaler == "fsr41") {
                                    Text(stringResource(R.string.lite_v79_hint), color = LauncherColors.accent, fontSize = 12.sp)
                                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                        Column(Modifier.weight(1f)) {
                                            Text(stringResource(R.string.lite_power_save), color = LauncherColors.textPrimary)
                                            Text(stringResource(if (liteSaver) R.string.lite_power_spatial else R.string.lite_power_gpu),
                                                color = LauncherColors.textMuted, fontSize = 12.sp)
                                        }
                                        Switch(checked = liteSaver, onCheckedChange = { liteSaver = it })
                                    }
                                }
                            }
                            Text(stringResource(R.string.port_scaling_hint),
                                color = LauncherColors.textMuted, fontSize = 12.sp)
                        }
                        if (!canImportLite) {
                            val chip = if (android.os.Build.VERSION.SDK_INT >= 31)
                                android.os.Build.SOC_MODEL else android.os.Build.HARDWARE
                            Text(stringResource(R.string.lite_unavailable, listOf(chip, android.os.Build.MODEL)
                                .filterNotNull().filter { it.isNotBlank() }.joinToString(" / ").ifEmpty { "—" }),
                                color = LauncherColors.textMuted, fontSize = 12.sp,
                                modifier = Modifier.padding(vertical = 6.dp))
                        }
                        OptionRow(stringResource(R.string.popup_gsr2_on), scaler == "gsr2") { scaler = "gsr2" }
                        if (scaler == "gsr2") {
                            Text(stringResource(R.string.popup_gsr2_spatial_notice),
                                color = LauncherColors.textMuted, fontSize = 12.sp)
                        }
                        Spacer(Modifier.height(10.dp))
                    }
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween) {
                        Column(Modifier.weight(1f)) {
                            Text(stringResource(R.string.settings_fullscreen_title),
                                color = LauncherColors.textPrimary, fontWeight = FontWeight.Bold)
                            Text(stringResource(R.string.settings_fullscreen_desc),
                                color = LauncherColors.textMuted, fontSize = 12.sp)
                        }
                        Switch(checked = fullscreen, onCheckedChange = { fullscreen = it })
                    }
                    Text(stringResource(R.string.popup_internal_resolution), color = LauncherColors.accent,
                        fontWeight = FontWeight.Bold)
                    resolutions.forEach { value ->
                        val label = when (value) {
                            "native" -> stringResource(R.string.popup_native_resolution)
                            "8K" -> stringResource(R.string.popup_8k_resolution)
                            else -> value
                        }
                        // Every resolution remains available with GSR2 spatial.
                        OptionRow(label, resolution == value) {
                                resolution = value
                                if (scaler == "npu15" && value != "720p") scaler = "sgsr1"
                            }
                    }
                    Text(stringResource(R.string.popup_8k_warning),
                        color = LauncherColors.textMuted, fontSize = 12.sp)
                }
                HomePopupKind.CHEATS -> {
                    Text(stringResource(R.string.popup_cheat_warning),
                        color = LauncherColors.textMuted, fontSize = 12.sp)
                    cheats.forEach { (key, label) ->
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(stringResource(label), Modifier.weight(1f), color = LauncherColors.textPrimary, fontSize = 14.sp)
                            Switch(checked = enabled[key] == true,
                                onCheckedChange = { enabled[key] = it })
                        }
                    }
                }
                HomePopupKind.MODS -> Unit
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            PopupAction(stringResource(R.string.popup_cancel), modifier = Modifier.weight(1f), onClick = close)
            PopupAction(stringResource(R.string.popup_apply), primary = true, modifier = Modifier.weight(1f)) {
                val updates = when (kind) {
                    HomePopupKind.FPS -> FpsSelection.settings(fps)
                    HomePopupKind.VIDEO -> if (isBionic) mapOf(
                        "render_resolution" to resolution,
                        "android_fullscreen" to (if (fullscreen) "1" else "0"),
                        "upscaler" to (if (scaler == "gsr2") "gsr2" else "off"),
                        "port_scaler" to (if (scaler == "gsr2") "off" else scaler),
                        "port_lite_fallback" to (if (liteSaver) "sgsr1" else "gpu"),
                        "preset" to "0", // Spatial filter has no quality presets
                    ) else mapOf("render_resolution" to resolution,
                        "android_fullscreen" to (if (fullscreen) "1" else "0"))
                    HomePopupKind.CHEATS -> enabled.mapValues { if (it.value) "1" else "0" }
                    HomePopupKind.MODS -> emptyMap()
                }
                if (apply(updates)) {
                    if (kind == HomePopupKind.VIDEO) {
                        val selected = when (scaler) {
                            "npu15" -> "NPU 1.5×"
                            "fsr41" -> "FSR 4.1 Lite"
                            "sgsr1" -> "Snapdragon GSR 1"
                            "gsr2" -> "GSR 2"
                            "fsr1" -> "FSR 1"
                            else -> context.getString(R.string.popup_gsr2_off)
                        }
                        Toast.makeText(context, context.getString(R.string.video_saved_filter, selected), Toast.LENGTH_SHORT).show()
                    }
                    close()
                }
                else Toast.makeText(context, context.getString(R.string.popup_save_failed), Toast.LENGTH_LONG).show()
            }
        }
    }
}

private fun listModNames(folder: File): List<String> {
    return folder.listFiles()?.asSequence()
        ?.filter { it.isDirectory || (it.isFile && it.extension.equals("zip", ignoreCase = true)) }
        ?.map { if (it.isDirectory) it.name else it.nameWithoutExtension }
        ?.distinct()?.sortedWith(String.CASE_INSENSITIVE_ORDER)?.toList() ?: emptyList()
}

@Composable
private fun ModsPopup(
    ini: Map<String, String>,
    apply: (Map<String, String>) -> Boolean,
    close: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val folder = remember { File(context.filesDir, "gow3port/mods").apply { mkdirs() } }
    val settings = remember { File(context.filesDir, "gow3port/mods.json") }
    var names by remember { mutableStateOf(listModNames(folder)) }
    val original = remember {
        runCatching { JSONObject(settings.readText()) }.getOrElse { JSONObject() }
    }
    val disabled = remember {
        mutableStateListOf<String>().apply {
            val arr = original.optJSONArray("disabled") ?: JSONArray()
            for (i in 0 until arr.length()) add(arr.optString(i))
        }
    }
    val order = remember {
        mutableStateListOf<String>().apply {
            val arr = original.optJSONArray("order") ?: JSONArray()
            for (i in 0 until arr.length()) add(arr.optString(i))
            names.forEach { if (it !in this) add(it) }
        }
    }
    var allEnabled by remember { mutableStateOf(ini["load_mods"] != "0") }
    var importing by remember { mutableStateOf(false) }
    val importer = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null && !importing) {
            importing = true
            scope.launch {
                val outcome = withContext(Dispatchers.IO) {
                    runCatching {
                        val name = context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME),
                            null, null, null)?.use { c ->
                            if (c.moveToFirst()) c.getString(0) else null
                        } ?: "mod.zip"
                        require(name.endsWith(".zip", ignoreCase = true)) { context.getString(R.string.popup_mods_select_zip) }
                        val safe = name.substringBeforeLast('.').replace(Regex("[^A-Za-z0-9._-]"), "_")
                            .take(72).trim('.', '_', '-')
                        require(safe.isNotEmpty()) { context.getString(R.string.popup_mods_invalid_name) }
                        val target = File(folder, "$safe.zip")
                        require(!target.exists() && !File(folder, safe).exists()) { context.getString(R.string.popup_mods_exists) }
                        val temp = File(folder, "$safe.zip.part")
                        try {
                            context.contentResolver.openInputStream(uri).use { input ->
                                requireNotNull(input) { context.getString(R.string.popup_mods_unavailable) }
                                temp.outputStream().use { output ->
                                    val buf = ByteArray(64 * 1024)
                                    var total = 0L
                                    while (true) {
                                        val n = input.read(buf)
                                        if (n < 0) break
                                        total += n
                                        require(total <= (16L shl 30)) { context.getString(R.string.popup_mods_too_large) }
                                        output.write(buf, 0, n)
                                    }
                                }
                            }
                            ZipFile(temp).use { zip -> require(zip.size() > 0) { context.getString(R.string.popup_mods_empty_zip) } }
                            check(temp.renameTo(target)) { context.getString(R.string.popup_mods_install_failed) }
                        } finally {
                            temp.delete()
                        }
                        safe
                    }
                }
                importing = false
                outcome.onSuccess {
                    names = listModNames(folder)
                    if (it !in order) order.add(it)
                    Toast.makeText(context, context.getString(R.string.popup_mods_imported_fmt, it), Toast.LENGTH_SHORT).show()
                }.onFailure {
                    Toast.makeText(context, it.message ?: context.getString(R.string.popup_mods_import_failed), Toast.LENGTH_LONG).show()
                }
            }
        }
    }
    PopupShell("Mods · SpartanPort 2.6", close) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.popup_mods_load), color = LauncherColors.textPrimary)
            Switch(checked = allEnabled, onCheckedChange = { allEnabled = it })
        }
        Text(stringResource(R.string.popup_mods_order_help),
            color = LauncherColors.textMuted, fontSize = 12.sp)
        Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())) {
            if (names.isEmpty()) {
                Text(stringResource(R.string.popup_mods_none),
                    color = LauncherColors.textMuted)
            }
            order.filter { it in names }.forEach { mod ->
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Switch(checked = mod !in disabled && allEnabled, enabled = allEnabled,
                        onCheckedChange = { on -> if (on) disabled.remove(mod) else if (mod !in disabled) disabled.add(mod) })
                    Text(mod, Modifier.weight(1f), color = LauncherColors.textPrimary, fontSize = 13.sp)
                    Text("↑", Modifier.consoleClick {
                        val idx = order.indexOf(mod)
                        if (idx > 0) { order.removeAt(idx); order.add(idx - 1, mod) }
                    }.padding(9.dp), color = LauncherColors.accent)
                    Text("↓", Modifier.consoleClick {
                        val idx = order.indexOf(mod)
                        if (idx in 0 until order.lastIndex) { order.removeAt(idx); order.add(idx + 1, mod) }
                    }.padding(9.dp), color = LauncherColors.accent)
                }
            }
        }
        PopupAction(if (importing) stringResource(R.string.popup_mods_importing) else stringResource(R.string.popup_mods_import)) {
            if (!importing) importer.launch(arrayOf("application/zip", "application/octet-stream"))
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            PopupAction(stringResource(R.string.popup_cancel), modifier = Modifier.weight(1f), onClick = close)
            PopupAction(stringResource(R.string.popup_apply), primary = true, modifier = Modifier.weight(1f)) {
                val obj = JSONObject().put("order", JSONArray(order)).put("disabled", JSONArray(disabled))
                val success = runCatching {
                    settings.parentFile?.mkdirs()
                    val tmp = File(settings.path + ".tmp")
                    tmp.writeText(obj.toString(2))
                    check(tmp.renameTo(settings))
                    check(apply(mapOf("load_mods" to if (allEnabled) "1" else "0")))
                }.isSuccess
                if (success) close() else Toast.makeText(context, context.getString(R.string.popup_mods_save_failed), Toast.LENGTH_LONG).show()
            }
        }
    }
}
