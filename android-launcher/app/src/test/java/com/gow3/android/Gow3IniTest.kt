package com.gow3.android

import org.junit.Test
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import com.gow3.android.data.Gow3Ini
import java.io.File

class Gow3IniTest {
    @Test
    fun switchingFiltersReplacesEveryDuplicateAndSurvivesReload() {
        val file = File(tempDir(), "gow3.ini")
        file.writeText("# user\nport_scaler=sgsr1\nupscaler=gsr2\nport_scaler = fsr41\nupscaler=off\nkeep=1\n")
        for ((scaler, up) in listOf("sgsr1" to "off", "off" to "gsr2", "off" to "off", "fsr41" to "off", "npu15" to "off")) {
            val next = mapOf("port_scaler" to scaler, "upscaler" to up, "port_lite_fallback" to "sgsr1")
            assertTrue(Gow3Ini.write(file, next))
            val saved = Gow3Ini.read(file)
            for ((k, v) in next) {
                assertEquals(v, saved[k])
                assertEquals(1, file.readLines().count { it.substringBefore('=').trim() == k })
            }
            assertEquals("1", saved["keep"])
            assertTrue(file.readText().startsWith("# user\n"))
        }
    }

    private fun tempDir(): File {
        val dir = java.nio.file.Files.createTempDirectory("gow3ini-test").toFile()
        dir.deleteOnExit()
        return dir
    }

    @Test
    fun `read parses keys and ignores comments and blanks`() {
        val file = File(tempDir(), "gow3.ini")
        file.writeText(
            "# gow3 settings\n\n" +
                "upscaler=fsr3\n" +
                "fps_limit = 60\n" +
                "# a comment line\n" +
                "skip_intro=0\n",
        )
        val values = Gow3Ini.read(file)
        assertEquals(3, values.size)
        assertEquals("fsr3", values["upscaler"])
        assertEquals("60", values["fps_limit"])
        assertEquals("0", values["skip_intro"])
    }

    @Test
    fun `read returns empty map for missing file`() {
        val values = Gow3Ini.read(File(tempDir(), "does-not-exist.ini"))
        assertTrue(values.isEmpty())
    }

    @Test
    fun `write replaces existing key in place and keeps other lines`() {
        val dir = tempDir()
        val file = File(dir, "gow3.ini")
        file.writeText("# header\nupscaler=fsr3\nfps_limit=60\n\nskip_intro=0\n")
        val ok = Gow3Ini.write(file, mapOf("fps_limit" to "120"))
        assertTrue(ok)
        val content = file.readText()
        assertEquals("# header\nupscaler=fsr3\nfps_limit=120\n\nskip_intro=0\nengine_fps=120\nvsync=0\n", content)
        assertTrue(Gow3Ini.write(file, mapOf("fps_limit" to "0")))
        assertEquals("# header\nupscaler=fsr3\nfps_limit=60\n\nskip_intro=0\nengine_fps=60\nvsync=0\n",file.readText())
    }

    @Test
    fun `write appends missing keys at the end`() {
        val dir = tempDir()
        val file = File(dir, "gow3.ini")
        file.writeText("upscaler=fsr3\n")
        val ok = Gow3Ini.write(file, mapOf("debug_camera" to "1", "skip_intro" to "1"))
        assertTrue(ok)
        assertEquals("upscaler=fsr3\ndebug_camera=1\nskip_intro=1\n", file.readText())
    }

    @Test
    fun `write preserves comments and blank lines`() {
        val dir = tempDir()
        val file = File(dir, "gow3.ini")
        file.writeText("# keep me\nupscaler=fsr3\n\n# and me\nfps_limit=60\n")
        val ok = Gow3Ini.write(file, mapOf("upscaler" to "off"))
        assertTrue(ok)
        assertEquals("# keep me\nupscaler=off\n\n# and me\nfps_limit=60\n", file.readText())
    }

    @Test
    fun `write leaves original untouched when temp write fails`() {
        val dir = tempDir()
        val file = File(dir, "gow3.ini")
        file.writeText("upscaler=fsr3\nfps_limit=60\n")
        // 让临时路径不可写：用目录占据它，使临时写入失败。
        val tmp = File(dir, "gow3.ini.tmp")
        assertTrue(tmp.mkdir())
        val ok = Gow3Ini.write(file, mapOf("fps_limit" to "0"))
        assertFalse(ok)
        assertEquals("upscaler=fsr3\nfps_limit=60\n", file.readText())
    }

    @Test
    fun `write creates missing parent directory`() {
        val dir = tempDir()
        val nested = File(dir, "gow3port")
        val file = File(nested, "gow3.ini")
        val ok = Gow3Ini.write(file, mapOf("upscaler" to "fsr3"))
        assertTrue(ok)
        assertEquals("upscaler=fsr3\n", file.readText())
    }
    @Test
    fun `write fills packaged defaults without resetting choices`() {
        val dir = tempDir()
        File(dir, "gow3.default.ini").writeText(
            "render_resolution=720p\nengine_fps=120\nframes_queued=2\n")
        val file = File(dir, "gow3.ini")
        file.writeText("# user settings\nengine_fps=240\ncustom_key=keep\n")
        assertTrue(Gow3Ini.write(file, mapOf("show_fps" to "1")))
        val values = Gow3Ini.read(file)
        assertEquals("720p", values["render_resolution"])
        assertEquals("240", values["engine_fps"])
        assertEquals("2", values["frames_queued"])
        assertEquals("keep", values["custom_key"])
        val first = file.readText()
        assertTrue(first.startsWith("# user settings\n"))
        assertTrue(Gow3Ini.write(file, mapOf("show_fps" to "1")))
        assertEquals(first, file.readText())
        assertTrue(Gow3Ini.write(file, mapOf("render_resolution" to "480p")))
        assertEquals("480p", Gow3Ini.read(file)["render_resolution"])
    }

    @Test
    fun retirePresetRestoresOnlySettingsStillOverridden() {
        val file = File(tempDir(), "gow3.ini")
        file.writeText("# game\nport_text_compat=1\nshow_fps=1\nrender_resolution=540p\n" +
            "deferred_readback=0\nport_previous_deferred_readback=1\n" +
            "stale_readback=0\nport_previous_stale_readback=0\n" +
            "expand_video_arena=1\nport_previous_expand_video_arena=0\n" +
            "ub2_texture_lod=1\nport_previous_ub2_texture_lod=0\n")
        val before = file.readText()
        val blocked = File(file.path + ".tmp")
        assertTrue(blocked.mkdir())
        assertFalse(Gow3Ini.retireTextPreset(file))
        assertEquals(before, file.readText())
        assertTrue(blocked.delete())
        assertTrue(Gow3Ini.retireTextPreset(file))
        val next = file.readText()
        assertEquals("# game\nshow_fps=1\nrender_resolution=540p\ndeferred_readback=1\n" +
            "stale_readback=0\nexpand_video_arena=0\nub2_texture_lod=1\n", next)
        assertTrue(Gow3Ini.retireTextPreset(file))
        assertEquals(next, file.readText())
    }

    @Test
    fun inactivePresetNeverChangesCurrentValues() {
        val file = File(tempDir(), "gow3.ini")
        file.writeText("port_text_compat=0\nport_previous_deferred_readback=1\ndeferred_readback=0\n")
        assertTrue(Gow3Ini.retireTextPreset(file))
        assertEquals("deferred_readback=0\n", file.readText())
    }
}
