package com.gow3.android.data

import java.io.File

/**
 * gow3.ini 的安全读写器（key=value 行，`#` 注释），与 Java 前端的
 * SettingsDialog.load()/save() 语义一致：整文件重写，保留其他所有行
 * （注释、空行、未修改的键），在原位替换被修改的键，并在末尾追加缺失的键。
 * 写入先写临时文件再原子重命名，因此失败绝不会破坏原文件。这是 launcher
 * 唯一的启动参数持久化通道；游戏（Gow3Settings::Load）、run-gow3.sh 和
 * 游戏内菜单共享同一文件。
 */
internal object Gow3Ini {

    /** 将 key=value 行解析为映射；`#` 注释和空行被忽略。文件缺失 -> 返回空映射。 */
    fun read(path: File): Map<String, String> {
        if (!path.isFile) return emptyMap()
        val values = LinkedHashMap<String, String>()
        try {
            path.forEachLine { line ->
                val eq = line.indexOf('=')
                if (eq > 0 && !line.startsWith("#")) {
                    values[line.substring(0, eq).trim()] = line.substring(eq + 1).trim()
                }
            }
        } catch (_: Exception) {
            return emptyMap()
        }
        return values
    }

    /**
     * 应用 `updates` 后整体重写 `path`（被修改的键替换其所在行，缺失的键追加到
     * 末尾；其余行原样保留）。成功返回 true；任何失败都会保持原文件不变并返回 false。
     */
    fun write(path: File, updates: Map<String, String>): Boolean =
        rewrite(path, updates, emptySet())

    // The removed 0.2 preset wrote four real options. Undo only its own
    // changes, including on direct launch, before AOT checks the settings.
    fun retireTextPreset(path: File): Boolean {
        val current = read(path)
        val flag = "port_text_compat"
        if (flag !in current) return true
        val forced = mapOf("deferred_readback" to "0", "stale_readback" to "0",
            "expand_video_arena" to "1", "ub2_texture_lod" to "0")
        val remove = mutableSetOf(flag)
        val restore = mutableMapOf<String, String>()
        for ((key, value) in forced) {
            val previous = "port_previous_$key"
            remove.add(previous)
            if (current[flag] == "1" && current[key] == value) {
                val fallback = if (key == "ub2_texture_lod") "0" else "1"
                restore[key] = current[previous]?.takeIf { it == "0" || it == "1" } ?: fallback
            }
        }
        return rewrite(path, restore, remove)
    }

    private fun rewrite(path: File, updates: Map<String, String>, remove: Set<String>): Boolean {
        val lines = try {
            if (path.exists()) path.readLines(Charsets.UTF_8) else emptyList()
        } catch (_: Exception) {
            return false
        }
        // Home may save a single option before runtime installation. Once the
        // packaged defaults exist, seed missing keys on every write as well.
        val existing = read(path)
        val pending = LinkedHashMap(read(File(path.parentFile, "gow3.default.ini"))
            .filterKeys { it !in existing })
        pending.keys.removeAll(remove)
        pending.putAll(updates)
        if ("fps_limit" in updates) pending.putAll(ro.cobrabm.fexdroid.FpsSelection.settings(updates.getValue("fps_limit")))
        // Both the engine and launcher use the last occurrence. Do not leave a
        // stale duplicate after replacing the first occurrence of an updated key.
        val replaced = pending.keys.toSet()
        val out = mutableListOf<String>()
        for (line in lines) {
            val eq = line.indexOf('=')
            val key = if (eq > 0 && !line.startsWith("#")) line.substring(0, eq).trim() else null
            if (key != null && key in remove) continue
            if (key != null && pending.containsKey(key)) {
                out.add("$key=${pending.remove(key)}")
            } else if (key == null || key !in replaced) {
                out.add(line)
            }
        }
        for ((k, v) in pending) out.add("$k=$v")
        val temporary = File(path.path + ".tmp")
        if (temporary.exists() && !temporary.isFile) return false
        return try {
            temporary.parentFile?.mkdirs()
            temporary.writeText(out.joinToString("\n") + "\n", Charsets.UTF_8)
            if (temporary.renameTo(path)) {
                true
            } else {
                temporary.delete()
                false
            }
        } catch (_: Exception) {
            temporary.delete()
            false
        }
    }
}
