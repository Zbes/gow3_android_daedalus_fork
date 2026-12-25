package com.gow3.android.feature.about

import androidx.compose.foundation.background
import com.gow3.android.ui.components.consoleClick
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.gow3.android.R
import com.gow3.android.data.PortRelease
import com.gow3.android.data.UpdateClient
import com.gow3.android.ui.components.LauncherColors
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch

@Composable
internal fun UpdateCard(installed: String) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var job by remember { mutableStateOf<Job?>(null) }
    var offer by remember { mutableStateOf<PortRelease?>(null) }
    var ready by remember { mutableStateOf(false) }
    var progress by remember { mutableIntStateOf(-1) }
    var message by remember { mutableStateOf("") }

    fun runUpdate() {
        val release = offer
        message = when {
            release == null -> context.getString(R.string.update_checking)
            ready -> context.getString(R.string.update_verify)
            else -> context.getString(R.string.update_progress, 0)
        }
        job = scope.launch {
            try {
                if (release == null) {
                    val latest = UpdateClient.latest(installed)
                    offer = latest
                    message = if (latest == null) context.getString(R.string.update_current)
                    else context.getString(R.string.update_available, latest.version,
                        (latest.size + 1048575L) / 1048576L)
                } else {
                    val uri = UpdateClient.prepare(context.applicationContext, release) { percent ->
                        progress = percent
                        message = if (percent < 100) context.getString(R.string.update_progress, percent)
                            else context.getString(R.string.update_verify)
                    }
                    ensureActive()
                    ready = true
                    message = context.getString(if (UpdateClient.install(context, uri))
                        R.string.update_confirm else R.string.update_allow)
                }
            } catch (cancelled: CancellationException) {
                message = ""
                throw cancelled
            } catch (failure: Exception) {
                val invalid = failure is IllegalArgumentException || failure is SecurityException
                message = context.getString(when {
                    release == null -> R.string.update_check_failed
                    invalid -> R.string.update_invalid
                    ready -> R.string.update_intent_failed
                    else -> R.string.update_failed
                })
                if (invalid) { offer = null; ready = false }
            } finally {
                progress = -1
                job = null
            }
        }
    }

    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (message.isNotBlank()) {
            Text(message, color = LauncherColors.textPrimary, fontSize = 14.sp, lineHeight = 20.sp)
        }
        if (progress >= 0) {
            LinearProgressIndicator(progress = { progress.coerceIn(0,100) / 100f },
                color = LauncherColors.accent, trackColor = LauncherColors.surface,
                modifier = Modifier.fillMaxWidth())
        }
        val action = when {
            job != null -> R.string.update_cancel
            offer == null -> R.string.update_check
            ready -> R.string.update_install
            else -> R.string.update_download
        }
        Text(stringResource(action), color = LauncherColors.accent, fontWeight = FontWeight.SemiBold,
            textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth()
                .clip(RoundedCornerShape(5.dp)).background(LauncherColors.navSurface)
                .consoleClick(role = Role.Button) {
                    val running = job
                    if (running != null) running.cancel() else runUpdate()
                }.padding(vertical = 14.dp))
    }
}
