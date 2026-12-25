package io.github.gladtbam.koi.feature.player.cast

import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CastFormatTest {

    @Test
    fun `地址里有 m3u8 或者手机说是 HLS 时按 HLS 读`() {
        assertTrue(CastFormat.isHls("http://a.example/live/index.M3U8?token=1", mimeType = "video/mp4"))
        assertTrue(CastFormat.isHls("http://a.example/play?id=1", mimeType = "application/vnd.apple.mpegURL"))
        assertFalse(CastFormat.isHls("http://a.example/play?id=1", mimeType = null))
        assertFalse(CastFormat.isHls("http://192.168.1.5:8200/movie.mkv", mimeType = "video/x-matroska"))
    }

    @Test
    fun `普通文件也写明类型，不让播放器按扩展名去找没带的格式`() {
        assertEquals(MimeTypes.APPLICATION_M3U8, CastFormat.mimeType(hls = true))
        assertEquals(MimeTypes.VIDEO_UNKNOWN, CastFormat.mimeType(hls = false))
    }

    @Test
    fun `读不出格式时才算猜错`() {
        assertTrue(CastFormat.guessedWrong(hls = true, PlaybackException.ERROR_CODE_PARSING_MANIFEST_MALFORMED))
        assertTrue(CastFormat.guessedWrong(hls = false, PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED))
        assertFalse(CastFormat.guessedWrong(hls = false, PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED))
        assertFalse(CastFormat.guessedWrong(hls = true, PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS))
    }
}
