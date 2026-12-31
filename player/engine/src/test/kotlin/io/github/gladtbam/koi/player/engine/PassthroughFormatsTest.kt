package io.github.gladtbam.koi.player.engine

import androidx.media3.common.C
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

    @Test
    fun `选的设备只直通它报告的格式，没报告的当作都行`() {
        val receiver = intArrayOf(C.ENCODING_PCM_16BIT, C.ENCODING_AC3, C.ENCODING_DTS)
        assertEquals(
            // DTS-HD 可以只送里面的 DTS；没列出来的格式不归这里管
            listOf(MimeTypes.AUDIO_AC3, MimeTypes.AUDIO_DTS, MimeTypes.AUDIO_DTS_HD, MimeTypes.AUDIO_AC4),
            compressed.filter { passesThrough(it, receiver) },
        )
        assertFalse("喇叭", passesThrough(MimeTypes.AUDIO_AC3, intArrayOf(C.ENCODING_PCM_16BIT)))
        assertTrue(compressed.all { passesThrough(it, intArrayOf()) })
        assertTrue(passesThrough(MimeTypes.AUDIO_RAW, intArrayOf(C.ENCODING_PCM_16BIT)))
    }
}
