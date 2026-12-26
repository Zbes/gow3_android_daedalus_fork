package com.gow3.android.feature.home

import android.content.Context
import android.widget.Toast
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.*
import androidx.compose.ui.unit.*
import androidx.compose.ui.window.Dialog
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.gow3.android.R
import com.gow3.android.data.Gow3Ini
import com.gow3.android.ui.components.LauncherColors
import com.gow3.android.ui.components.consoleClick
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import ro.cobrabm.fexdroid.FpsSelection
import ro.cobrabm.fexdroid.GpuDriverManager
import java.io.File

private enum class Panel { FILES, GRAPHICS, EXTRAS }

@Composable
internal fun HomeScreen(
    onStartGame: () -> Unit,
    onCompileAot: () -> Unit,
    onChooseGameFolder: () -> Unit,
    onChooseUpdateFolder: () -> Unit,
    onInstallBasePkg: () -> Unit,
    onInstallUpdatePkg: () -> Unit,
    pkgInstallBusy: Boolean,
    aotBusy: Boolean,
    pkgGeneration: Int,
) {
    val context = LocalContext.current
    val isBionic = ro.cobrabm.fexdroid.GpuDriverManager.supported(context)
    val supportsAot = ro.cobrabm.fexdroid.GpuDriverManager.isUb2(context)
    var iniValues by remember { mutableStateOf(loadIni(context)) }
    var gameDir by remember(pkgGeneration) { mutableStateOf(currentGameDir(context)) }
    var updateDir by remember(pkgGeneration) { mutableStateOf(currentUpdateDir(context)) }

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                gameDir = currentGameDir(context)
                updateDir = currentUpdateDir(context)
                iniValues = loadIni(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    fun save(key: String, value: String) {
        if (Gow3Ini.write(gow3IniFile(context), mapOf(key to value))) {
            iniValues = loadIni(context)
        } else {
            Toast.makeText(context, context.getString(R.string.settings_save_failed), Toast.LENGTH_SHORT).show()
        }
    }

    var popup by remember { mutableStateOf<HomePopupKind?>(null) }
    fun applyChanges(values: Map<String, String>): Boolean {
        if (!Gow3Ini.write(gow3IniFile(context), values)) return false
        iniValues = loadIni(context)
        return listOf("upscaler", "port_scaler", "port_lite_fallback").all {
            it !in values || iniValues[it] == values[it]
        }
    }
    var panel by remember { mutableStateOf<Panel?>(null) }
    val version = remember(context) { context.packageManager.getPackageInfo(context.packageName, 0).versionName.orEmpty() }
    val gpu by produceState("", context) {
        value = withContext(Dispatchers.IO) { GpuDriverManager.displayRenderer() }
    }
    val fps = FpsSelection.selected(iniValues) + " FPS"
    val resolution = iniValues["render_resolution"] ?: "720p"
    val enabled = !aotBusy && !pkgInstallBusy
    val tiles = listOf(
        Tile(R.string.deck_fps, R.drawable.dash_speed, 0xFF098FDB, 0xFF0455AD) { popup = HomePopupKind.FPS },
        Tile(R.string.deck_video, R.drawable.dash_video, 0xFF136DE1, 0xFF073DA1) { popup = HomePopupKind.VIDEO },
        Tile(R.string.deck_graphics, R.drawable.dash_layers, 0xFF077FB9, 0xFF005783) { panel = Panel.GRAPHICS },
        Tile(R.string.deck_files, R.drawable.dash_files, 0xFF306ED1, 0xFF163D97) { panel = Panel.FILES },
        Tile(R.string.deck_extras, R.drawable.dash_mods, 0xFF5268DB, 0xFF252684) { panel = Panel.EXTRAS }
    )
    val metadata = listOfNotNull(
        if (supportsAot) stringResource(R.string.home_cpu_aot) else null,
        fps, resolution,
        if (isBionic) when {
            iniValues["upscaler"] == "gsr2" -> stringResource(R.string.deck_gsr)
            iniValues["port_scaler"] == "sgsr1" -> "SGSR 1"
            iniValues["port_scaler"] == "fsr1" -> "FSR 1"
            iniValues["port_scaler"] == "npu15" -> "NPU 1.5×"
            iniValues["port_scaler"] == "fsr41" -> "FSR 4.1 Lite"
            else -> null
        } else null,
        gpu.takeIf { it.isNotBlank() }
    ).joinToString("    ·    ")
    Dashboard(
        tiles, enabled, stringResource(R.string.app_name), stringResource(R.string.about_version_fmt,version),
        metadata, gameDir?.isNotBlank() == true,
        play = { if (gameDir.isNullOrBlank()) panel = Panel.FILES else onStartGame() }
    )
    fun act(action: () -> Unit) { panel = null; action() }
    if (enabled) panel?.let { which ->
        val label = when (which) {
            Panel.FILES -> R.string.deck_files
            Panel.GRAPHICS -> R.string.deck_graphics
            Panel.EXTRAS -> R.string.deck_extras
        }
        Dialog(onDismissRequest = { panel = null }) {
            Column(Modifier.fillMaxWidth().heightIn(max = 680.dp)
                .background(LauncherColors.backgroundBottom, RoundedCornerShape(8.dp))
                .border(1.dp,LauncherColors.hairline,RoundedCornerShape(8.dp))
                .padding(18.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Text(stringResource(label), color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Light)
                Column(Modifier.fillMaxWidth().weight(1f, fill = false).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(9.dp)) {
                    when (which) {
                        Panel.FILES -> {
                            HomeAction(R.string.home_select_game, R.drawable.ic_folder, gameDir) { act(onChooseGameFolder) }
                            HomeAction(R.string.home_select_update, R.drawable.ic_folder, updateDir) { act(onChooseUpdateFolder) }
                            HomeAction(R.string.home_install_pkg, R.drawable.ic_download) { act(onInstallBasePkg) }
                            HomeAction(R.string.home_install_update_pkg, R.drawable.ic_download) { act(onInstallUpdatePkg) }
                            if (supportsAot) HomeAction(R.string.home_compile_aot, R.drawable.ic_refresh) {
                                act(if (gameDir.isNullOrBlank()) onChooseGameFolder else onCompileAot)
                            }
                        }
                        Panel.GRAPHICS -> {
                            if (gpu.isNotEmpty()) Text(stringResource(R.string.deck_gpu) + "  ·  " + gpu,
                                color = LauncherColors.accent, fontSize = 14.sp)
                            HomeAction(R.string.deck_video,R.drawable.dash_video, resolution) { act { popup = HomePopupKind.VIDEO } }
                            Row(Modifier.fillMaxWidth(),verticalAlignment = Alignment.CenterVertically) {
                                Text(stringResource(R.string.home_swap_rb),color = Color.White, modifier=Modifier.weight(1f))
                                Switch(checked = iniValues["swap_rb"] == "1",
                                    onCheckedChange = { save("swap_rb",if (it) "1" else "0") })
                            }
                            Text(stringResource(R.string.home_swap_rb_hint), color = LauncherColors.textMuted, fontSize = 12.sp)
                            if (supportsAot && !GpuDriverManager.useMaliRuntime(context)) {
                                EffectSettings(iniValues, ::save)
                            }
                            if (isBionic) FrameGenerationCard(enabled = enabled,
                                automatic = iniValues["renderer_policy"] != "classic",
                                liteSelected = iniValues["port_scaler"] in listOf("fsr41", "npu15") && GpuDriverManager.hasLitePack(context))
                        }
                        Panel.EXTRAS -> {
                            HomeAction(R.string.home_mods_action,R.drawable.ic_tune) { act { popup = HomePopupKind.MODS } }
                            HomeAction(R.string.home_cheats_action,R.drawable.ic_cheats) { act { popup = HomePopupKind.CHEATS } }
                        }
                    }
                }
                Text(stringResource(R.string.popup_close),color = LauncherColors.accent,
                    modifier=Modifier.align(Alignment.End).consoleClick { panel=null }.padding(12.dp))
            }
        }
    }
    if (!aotBusy) popup?.let { which ->
        HomePopup(which, iniValues, ::applyChanges, close = { popup = null })
    }
}

private data class Tile(val name: Int, val icon: Int, val start: Long, val end: Long, val open: () -> Unit)

@Composable
private fun Dashboard(tiles: List<Tile>, enabled: Boolean, title: String, version: String,
                      metadata: String, ready: Boolean, play: () -> Unit) {
    val start = remember { FocusRequester() }
    var active by remember { mutableIntStateOf(0) }
    LaunchedEffect(enabled) { if (enabled) start.requestFocus() }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val wide = maxWidth >= 650.dp && maxWidth > maxHeight
        val pad = if (wide) maxWidth * .065f else 20.dp
        val available = maxWidth - pad * 2
        val gap = if (wide) (available * .012f).coerceIn(8.dp,18.dp) else 10.dp
        val large = if (wide) minOf(available * .217f, maxHeight * .43f, 256.dp).coerceAtLeast(126.dp)
                    else minOf(available * .39f, 218.dp)
        val small = if (wide) minOf((available - large - gap * 5) / 5, large * .78f)
                    else (available - gap * 2) / 3
        val height = maxHeight
        val game: @Composable () -> Unit = {
            val action=stringResource(if (ready) R.string.deck_launch else R.string.deck_setup)
            Column(Modifier.width(large).focusRequester(start)
                .onFocusChanged { if (it.isFocused) active=0 }
                .dashboardButton(active==0, enabled,play)) {
                Image(painterResource(R.drawable.icon), null,
                    Modifier.fillMaxWidth().aspectRatio(1f),contentScale=ContentScale.Crop)
                Row(Modifier.fillMaxWidth().height(if (large < 165.dp) 36.dp else 42.dp)
                    .background(Color(0xEF04245A)),horizontalArrangement=Arrangement.Center,
                    verticalAlignment=Alignment.CenterVertically) {
                    Image(painterResource(if (ready) R.drawable.ic_play else R.drawable.ic_folder),
                        null,Modifier.size(17.dp),colorFilter=ColorFilter.tint(Color.White))
                    Spacer(Modifier.width(6.dp))
                    Text(action,color=Color.White,fontSize=if(large<165.dp) 13.sp else 16.sp,
                        fontWeight=FontWeight.Medium,maxLines=1,overflow=TextOverflow.Ellipsis)
                }
            }
        }
        val button: @Composable (Int) -> Unit = { index ->
            val item=tiles[index]
            val selected=active==index+1
            Column(Modifier.size(small).onFocusChanged { if (it.isFocused) active=index+1 }
                .dashboardButton(selected,enabled,item.open)
                .background(Brush.linearGradient(listOf(Color(item.start),Color(item.end)))),
                horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.Center) {
                Image(painterResource(item.icon),null, Modifier.size(small*.36f),colorFilter=ColorFilter.tint(Color.White))
                Spacer(Modifier.height(small*.10f))
                Text(stringResource(item.name),Modifier.padding(horizontal=3.dp),color=Color.White,
                    fontSize=if(small<119.dp) 11.sp else 13.sp,fontWeight=FontWeight.Medium,
                    textAlign=TextAlign.Center, maxLines=2, lineHeight=15.sp,overflow=TextOverflow.Ellipsis)
            }
        }
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).heightIn(min=height)
            .padding(horizontal=pad)) {
            Spacer(Modifier.weight(0.8f))
            Spacer(Modifier.height(12.dp))
            if (wide) {
                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(gap)) {
                    game()
                    tiles.indices.forEach { button(it) }
                }
                Spacer(Modifier.height(if(height<375.dp) 14.dp else 27.dp))
                Text(title,color=Color.White,fontSize=if(available<720.dp) 29.sp else 37.sp,
                    fontWeight=FontWeight.Light,letterSpacing=(-.55).sp,lineHeight=42.sp)
                Spacer(Modifier.height(7.dp))
                Text(metadata, color=LauncherColors.textMuted,fontSize=14.sp,lineHeight=20.sp)
            } else {
                Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
                    game()
                    Column(Modifier.weight(1f).padding(start=19.dp),verticalArrangement=Arrangement.spacedBy(10.dp)) {
                        Text(title,color=Color.White,fontSize=if(available<400.dp) 22.sp else 31.sp,
                            fontWeight=FontWeight.Light,lineHeight=if(available<400.dp) 26.sp else 36.sp)
                        Text(metadata.replace("    ·    ","   ·   "),color=LauncherColors.textMuted,fontSize=13.sp,lineHeight=20.sp)
                    }
                }
                Spacer(Modifier.height(27.dp))
                tiles.indices.chunked(3).forEach { line ->
                    Row(horizontalArrangement=Arrangement.spacedBy(gap)) {
                        line.forEach { button(it) }
                    }
                    Spacer(Modifier.height(gap))
                }
            }
            Spacer(Modifier.weight(1f))
            Spacer(Modifier.height(18.dp))
            Box(Modifier.fillMaxWidth().height(1.dp).background(LauncherColors.hairline))
            Row(Modifier.fillMaxWidth().height(50.dp),verticalAlignment=Alignment.CenterVertically) {
                if (available >= 455.dp) {
                    Guide("✕", R.string.deck_select)
                    Guide("○", R.string.deck_back)
                }
                Guide("L1  R1", R.string.deck_tabs)
                Spacer(Modifier.weight(1f))
                Text(version, color=LauncherColors.textMuted,fontSize=12.sp)
            }
        }
    }
}

@Composable
private fun RendererSelector(enhanced: Boolean, choose: (Boolean) -> Unit) {
    Text(stringResource(R.string.renderer_title), color = LauncherColors.accent,
        fontWeight = FontWeight.Medium, fontSize = 15.sp)
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        for (mode in listOf(true, false)) {
            val active = enhanced == mode
            val label = stringResource(if (mode) R.string.renderer_auto else R.string.renderer_classic)
            var focused by remember { mutableStateOf(false) }
            val shape = RoundedCornerShape(6.dp)
            Box(Modifier.weight(1f).heightIn(min = 48.dp)
                .background(if (active) Color(0xFF0968C6) else LauncherColors.navSurface, shape)
                .border(if (focused) 2.dp else 1.dp,
                    if (focused) Color.White else if (active) LauncherColors.accent else LauncherColors.hairline,
                    shape)
                .onFocusChanged { focused = it.isFocused }
                .consoleClick { if (!active) choose(mode) }
                .padding(horizontal = 8.dp, vertical = 10.dp), contentAlignment = Alignment.Center) {
                Text((if (active) "✓ " else "") + label, color = Color.White, fontSize = 14.sp,
                    textAlign = TextAlign.Center, fontWeight = if (active) FontWeight.Medium else FontWeight.Normal)
            }
        }
    }
    Text(stringResource(R.string.renderer_hint), color = LauncherColors.textMuted,
        fontSize = 12.sp, lineHeight = 17.sp)
}

@Composable
private fun EffectSettings(values: Map<String, String>, save: (String, String) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    val automatic = values["renderer_policy"] != "classic"
    RendererSelector(automatic) { save("renderer_policy", if (it) "auto" else "classic") }
    if (!automatic) return
    HomeAction(R.string.sync2_title, R.drawable.ic_tune,
        stringResource(if (expanded) R.string.sync2_hide else R.string.sync2_show)) {
        expanded = !expanded
    }
    if (expanded) {
        for (option in ro.cobrabm.fexdroid.ScreenEffect.values()) {
            val enabled = option.enabled(values[option.key])
            var focused by remember { mutableStateOf(false) }
            val shape = RoundedCornerShape(6.dp)
            Row(Modifier.fillMaxWidth().heightIn(min = 52.dp)
                .background(LauncherColors.navSurface, shape)
                .border(1.dp, if (focused) Color.White else LauncherColors.hairline, shape)
                .onFocusChanged { focused = it.isFocused }
                .consoleClick { save(option.key, if (enabled) "0" else "1") }
                .padding(12.dp), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Column(Modifier.weight(1f)) {
                    Text(stringResource(option.label) + " · " +
                        stringResource(if (enabled) R.string.param_option_on else R.string.param_option_off),
                        color = Color.White, fontSize = 15.sp)
                    Text(stringResource(option.hint), color = LauncherColors.textMuted,
                        fontSize = 12.sp, lineHeight = 17.sp)
                }
                Switch(checked = enabled, onCheckedChange = null)
            }
        }
    }
}

@Composable
private fun Guide(key: String,label: Int) {
    Text(key,color=Color.White,fontSize=13.sp,fontWeight=FontWeight.Medium)
    Spacer(Modifier.width(6.dp))
    Text(stringResource(label),color=LauncherColors.textMuted,fontSize=12.sp)
    Spacer(Modifier.width(22.dp))
}

@Composable
private fun Modifier.dashboardButton(focused:Boolean, enabled:Boolean, onClick:()->Unit): Modifier {
    val scale by animateFloatAsState(if (focused) 1.034f else 1f, tween(145),label="tile focus")
    return this.graphicsLayer {
        scaleX=scale; scaleY=scale; alpha=if (enabled) 1f else .64f
        shadowElevation=if(focused) 12.dp.toPx() else 3.dp.toPx()
        shape=RoundedCornerShape(3.dp); clip=true
    }.border(if(focused) 2.5.dp else 1.dp,
        if(focused) Color.White else LauncherColors.hairline,RoundedCornerShape(3.dp))
        .clickable(enabled=enabled, role=androidx.compose.ui.semantics.Role.Button, onClick=onClick)
}

@Composable
private fun HomeAction(label:Int,icon:Int, detail:String?=null, onClick:()->Unit) {
    Row(Modifier.fillMaxWidth().background(LauncherColors.navSurface,RoundedCornerShape(4.dp))
        .consoleClick(onClick=onClick).padding(14.dp),
        verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)) {
        Image(painterResource(icon),null,Modifier.size(22.dp),colorFilter=ColorFilter.tint(LauncherColors.accent))
        Column(Modifier.weight(1f)) {
            Text(stringResource(label),color=Color.White,fontSize=15.sp)
            if(!detail.isNullOrEmpty()) Text(detail,color=LauncherColors.textMuted,fontSize=12.sp,
                maxLines=2,overflow=TextOverflow.Ellipsis)
        }
        Text("›",color=LauncherColors.accent,fontSize=20.sp)
    }
}

private fun gow3IniFile(context: Context): File = File(context.filesDir, "gow3port/gow3.ini")

private fun loadIni(context: Context): Map<String, String> {
    val config = gow3IniFile(context)
    return Gow3Ini.read(java.io.File(config.parentFile, "gow3.default.ini")) + Gow3Ini.read(config)
}

private fun currentGameDir(context: Context): String? =
    context.getSharedPreferences("gow3", Context.MODE_PRIVATE).getString("game_dir", null)

private fun currentUpdateDir(context: Context): String? =
    context.getSharedPreferences("gow3", Context.MODE_PRIVATE).getString("update_dir", null)

