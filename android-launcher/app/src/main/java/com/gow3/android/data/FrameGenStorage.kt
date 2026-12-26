package com.gow3.android.data

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import java.io.File
import java.nio.charset.StandardCharsets

/**
 * One atomic state handoff shared by ZeroFG and both Bloodframe models.
 * The native presenter watches <files>/gow3port/framegen.state while the
 * launcher stores user preference in the existing "gow3" SharedPreferences.
 */
class FrameGenStorage(private val context: Context) {
    private val prefs = context.getSharedPreferences("gow3", Context.MODE_PRIVATE)
    private val base = File(context.filesDir, "gow3port")
    private val state = File(base, "framegen.state")
    private val dll = File(base, "Lossless.dll")

    fun enabledMultiplier(): Int = prefs.getInt("framegen_multiplier", 0).takeIf { it in 2..4 } ?: 0
    fun preferredMultiplier(): Int = prefs.getInt("framegen_preferred_multiplier", 2).coerceIn(2, 4)
    fun hasDll(): Boolean = dll.isFile && dll.length() > 0

    fun zeroFg(): Boolean = prefs.getBoolean("port_zerofg", false)
    fun zeroPacer(): Boolean = prefs.getBoolean("port_zero_pacer", true)
    fun model4(): Boolean = prefs.getBoolean("port_lsfg4", false)

    // Recreate the active state even after an interrupted upgrade. Preserve the saved
    // ZeroFG choice when running on a legacy renderer that only understands LSFG.
    fun prepareLaunch(allowZero: Boolean): Boolean {
        val zero = zeroFg()
        val available = if (zero) allowZero else hasDll()
        val active = if (available) enabledMultiplier() else 0
        return writeState(active, zero, zeroPacer(), flowSetting(),
            prefs.getBoolean("framegen_performance", true), prefs.getBoolean("framegen_fp16", true))
    }

    private fun flowSetting() = prefs.getString("framegen_flow", "0.75") ?: "0.75"

    fun configure(requested: Int, zero: Boolean, pacer: Boolean, lsfg4: Boolean,
                  flow: String = flowSetting(),
                  performance: Boolean = prefs.getBoolean("framegen_performance", true),
                  fp16: Boolean = prefs.getBoolean("framegen_fp16", true)): Boolean {
        if (requested != 0 && requested !in 2..4) return false
        if (requested != 0 && !zero && !hasDll()) return false
        if (!writeState(requested, zero, pacer, flow, performance, fp16)) return false
        prefs.edit().apply {
            putInt("framegen_multiplier", requested)
            if (requested >= 2) putInt("framegen_preferred_multiplier", requested)
            putBoolean("port_zerofg", zero)
            putBoolean("port_zero_pacer", pacer)
            putBoolean("port_lsfg4", lsfg4)
            putString("framegen_flow", flow)
            putBoolean("framegen_performance", performance)
            putBoolean("framegen_fp16", fp16)
        }.apply()
        File(base, "framegen.stats").delete()
        return true
    }

    /** Atomic file hand-off, parsed by Gow3LsfgState::Watcher every 250 ms. */
    private fun writeState(multiplier: Int, zero: Boolean, pacer: Boolean,
                           flow: String, performance: Boolean, fp16: Boolean): Boolean {
        if (!base.isDirectory && !base.mkdirs()) return false
        val temp = File(base, "framegen.state.tmp")
        return try {
            val text = buildString {
                appendLine("multiplier=$multiplier")
                appendLine("flow=${flow.toFloatOrNull()?.takeIf { it in 0.25f..1f } ?: 0.75f}")
                appendLine("performance=${if (performance) 1 else 0}")
                appendLine("fp16=${if (fp16) 1 else 0}")
                appendLine("zero_fg=${if (zero) 1 else 0}")
                appendLine("zero_pacer=${if (pacer) 1 else 0}")
            }
            if (state.isFile && state.length() <= 1024 && state.readText() == text) return true
            temp.outputStream().use { out ->
                out.write(text.toByteArray(StandardCharsets.US_ASCII))
                out.fd.sync()
            }
            if (!temp.renameTo(state)) {
                temp.delete()
                return false
            }
            true
        } catch (_: Exception) {
            temp.delete()
            false
        }
    }

    /** User must provide their own genuine Lossless.dll; it is never bundled. */
    fun importDll(uri: Uri): Boolean {
        val resolver = context.contentResolver
        val name = try {
            resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
                val col = it.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (col >= 0 && it.moveToFirst()) it.getString(col) else null
            }
        } catch (_: Exception) { null } ?: uri.lastPathSegment?.substringAfterLast('/')
        if (!name.equals("Lossless.dll", ignoreCase = true)) return false
        if (!base.isDirectory && !base.mkdirs()) return false
        val temp = File(base, ".Lossless.dll.tmp")
        var count = 0L
        return try {
            val input = resolver.openInputStream(uri) ?: return false
            input.use { from ->
                temp.outputStream().use { to ->
                    val buf = ByteArray(64 * 1024)
                    while (true) {
                        val n = from.read(buf)
                        if (n < 0) break
                        count += n
                        if (count > 128L * 1024 * 1024) throw IllegalArgumentException("DLL too large")
                        to.write(buf, 0, n)
                    }
                    to.flush()
                }
            }
            if (count == 0L || !temp.renameTo(dll)) {
                temp.delete()
                false
            } else true
        } catch (_: Exception) {
            temp.delete()
            false
        }
    }
}
