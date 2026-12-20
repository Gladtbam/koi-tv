package io.github.gladtbam.koi.player.engine

import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PlayerTracksTest {

    private fun format(sampleMimeType: String, codecs: String? = null) =
        Format.Builder().setSampleMimeType(sampleMimeType).setCodecs(codecs).build()

    @Test
    fun `播放器的格式换成服务器式的编码名`() {
        assertEquals("truehd", serverCodecName(format(MimeTypes.AUDIO_TRUEHD)))
        assertEquals("eac3", serverCodecName(format(MimeTypes.AUDIO_E_AC3_JOC)))
        assertEquals("dts", serverCodecName(format(MimeTypes.AUDIO_DTS_HD)))
        assertEquals("pgssub", serverCodecName(format(MimeTypes.APPLICATION_PGS)))
        assertNull(serverCodecName(format(MimeTypes.VIDEO_H264)))
    }

    @Test
    fun `读文件时就解析了的字幕，看原来的格式`() {
        assertEquals("subrip", serverCodecName(format(MimeTypes.APPLICATION_MEDIA3_CUES, MimeTypes.APPLICATION_SUBRIP)))
        assertEquals("ass", serverCodecName(format(MimeTypes.APPLICATION_MEDIA3_CUES, MimeTypes.TEXT_SSA)))
    }
}
