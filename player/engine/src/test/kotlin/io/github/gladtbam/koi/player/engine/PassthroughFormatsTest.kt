package io.github.gladtbam.koi.player.engine

import androidx.media3.common.MimeTypes
import io.github.gladtbam.koi.core.model.AudioPassthrough
import io.github.gladtbam.koi.core.model.PassthroughFormat
import io.github.gladtbam.koi.core.model.PassthroughMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PassthroughFormatsTest {

    private val compressed = listOf(
        MimeTypes.AUDIO_AC3,
        MimeTypes.AUDIO_E_AC3,
        MimeTypes.AUDIO_E_AC3_JOC,
        MimeTypes.AUDIO_DTS,
        MimeTypes.AUDIO_DTS_HD,
        MimeTypes.AUDIO_TRUEHD,
        MimeTypes.AUDIO_AC4,
    )

    @Test
    fun `自动时都可以直通，关闭时都不直通，以前关过的格式不影响`() {
        val none = PassthroughFormat.entries.fold(AudioPassthrough()) { it, format -> it.withSelected(format, false) }
        assertTrue(compressed.all(none::allowsMimeType))
        assertTrue(compressed.none(AudioPassthrough(mode = PassthroughMode.OFF)::allowsMimeType))
    }

    @Test
    fun `按格式选时只关掉选的那几种`() {
        val custom = AudioPassthrough(mode = PassthroughMode.CUSTOM)
            .withSelected(PassthroughFormat.E_AC3, false)
            .withSelected(PassthroughFormat.DTS_HD, false)
        // 带全景声的 E-AC-3 也算 E-AC-3；没列出来的格式照旧直通
        assertEquals(
            listOf(MimeTypes.AUDIO_E_AC3, MimeTypes.AUDIO_E_AC3_JOC, MimeTypes.AUDIO_DTS_HD),
            compressed.filterNot(custom::allowsMimeType),
        )
    }

    @Test
    fun `每种格式各开各的`() {
        PassthroughFormat.entries.forEach { format ->
            val off = AudioPassthrough(mode = PassthroughMode.CUSTOM).withSelected(format, false)
            assertFalse(off.allows(format))
            assertEquals(PassthroughFormat.entries - format, PassthroughFormat.entries.filter(off::allows))
            assertEquals(AudioPassthrough(mode = PassthroughMode.CUSTOM), off.withSelected(format, true))
        }
    }
}
