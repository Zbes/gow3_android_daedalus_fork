package com.gow3.android.data

import java.io.DataInputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** The pinned ARM64 picker sends rendered labels and icon paths, without slot IDs.
 * Resolve timestamps only when this snapshot identifies a single slot. Never
 * infer an index from filesystem order or feed a different order to the game. */
internal object SaveTimestamps {
    private const val SUFFIX = ".sce_sys"
    private data class Slot(val id: String, val title: String, val subtitle: String, val seconds: Long)

    @JvmStatic
    fun resolve(base: File, update: String?, game: String?, labels: Array<String>,
                icons: Array<String>, first: Int): Array<String?> {
        val empty = arrayOfNulls<String>(labels.size)
        return try {
            val user = File(base, "user/savedata/" + SaveArchive.USER_ID)
            if (user.canonicalFile != File(base.canonicalFile, "user/savedata/" + SaveArchive.USER_ID)) return empty
            val title = listOfNotNull(update, game).firstNotNullOfOrNull {
                GameSfo.saveDirName(File(it, "sce_sys/param.sfo"))
            } ?: return empty
            if (!title.matches(Regex("[A-Za-z0-9_-]{1,15}"))) return empty
            lines(File(user, title), labels, icons, first, ZoneId.systemDefault())
        } catch (_: Exception) {
            empty // Missing or changing metadata must never interrupt save/load.
        }
    }

    // Match the C picker's 118-byte UTF-8 title/subtitle limit.
    private fun field(bytes: ByteArray, offset: Int): String {
        var n = 0
        while (n < 118 && bytes[offset + n].toInt() != 0) n++
        while (n > 0 && (bytes[offset + n].toInt() and 0xc0) == 0x80) n--
        return String(bytes, offset, n, Charsets.UTF_8)
    }

    internal fun lines(dir: File, labels: Array<String>, icons: Array<String>,
                       first: Int, zone: ZoneId): Array<String?> {
        val result = arrayOfNulls<String>(labels.size)
        if (!Files.isDirectory(dir.toPath(), NOFOLLOW_LINKS)) return result
        val entries = dir.listFiles { _, name -> name.endsWith(SUFFIX) } ?: return result
        if (entries.size > 128) return result
        val slots = entries.mapNotNull { meta ->
            val id = meta.name.removeSuffix(SUFFIX)
            if (id.isEmpty() || id.startsWith('.') || !Files.isDirectory(meta.toPath(), NOFOLLOW_LINKS) ||
                !Files.isDirectory(File(dir, id).toPath(), NOFOLLOW_LINKS)) return@mapNotNull null
            val path = File(meta, "param.bin").toPath()
            if (!Files.isRegularFile(path, NOFOLLOW_LINKS) || Files.size(path) < 1328) return@mapNotNull null
            val data = ByteArray(1328)
            DataInputStream(Files.newInputStream(path, NOFOLLOW_LINKS)).use { it.readFully(data) }
            // OrbisSaveDataParam.mtime, written in epoch seconds by write_param().
            val saved = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN).getLong(1288)
            val seconds = if (saved in 1L..253402300799L) saved else meta.resolve("param.bin").lastModified() / 1000
            Slot(id, field(data, 0).ifEmpty { id }, field(data, 128), seconds)
        }
        val date = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss", Locale.ROOT).withZone(zone)
        for (i in first until labels.size) {
            val parts = labels[i].split('\n', limit = 3)
            if (parts.size != 3) continue
            val split = parts[1].indexOf("  |  ")
            if (split < 0) continue
            // A generic game icon has no association with a save slot.
            val icon = File(icons[i]).toPath().normalize()
            val id = if (icon.startsWith(dir.toPath()) && icon.nameCount > dir.toPath().nameCount + 1)
                icon.getName(dir.toPath().nameCount).toString().removeSuffix(SUFFIX) else null
            val slot = slots.singleOrNull {
                (id == null || it.id == id) && it.title == parts[0] && it.subtitle == parts[2]
            } ?: continue
            if (slot.seconds in 1L..253402300799L)
                result[i] = date.format(Instant.ofEpochSecond(slot.seconds)) + parts[1].substring(split)
        }
        return result
    }
}
