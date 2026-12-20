package io.github.gladtbam.koi.core.data

import io.github.gladtbam.koi.core.model.PlaybackPermissions
import io.github.gladtbam.koi.core.model.allowsServerStream
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaybackPermissionsTest {

    private val remuxOnly = PlaybackPermissions(remux = true, videoTranscoding = false, audioTranscoding = false)
    private val audioOnly = PlaybackPermissions(remux = false, videoTranscoding = false, audioTranscoding = true)
    private val videoOnly = PlaybackPermissions(remux = false, videoTranscoding = true, audioTranscoding = false)

    @Test
    fun `视频要重新编码时必须能转码视频`() {
        assertTrue(videoOnly.allowsServerStream(reencodeVideo = true))
        assertFalse(remuxOnly.allowsServerStream(reencodeVideo = true))
        assertFalse(audioOnly.allowsServerStream(reencodeVideo = true))
    }

    @Test
    fun `视频原样复制时三项有一项就行`() {
        assertTrue(remuxOnly.allowsServerStream(reencodeVideo = false))
        assertTrue(audioOnly.allowsServerStream(reencodeVideo = false))
        assertTrue(videoOnly.allowsServerStream(reencodeVideo = false))
        assertFalse(PlaybackPermissions.NONE.allowsServerStream(reencodeVideo = false))
    }

    @Test
    fun `还没读到时当作都允许`() {
        val unknown: PlaybackPermissions? = null
        assertTrue(unknown.allowsServerStream(reencodeVideo = true))
        assertTrue(unknown.allowsServerStream(reencodeVideo = false))
    }
}
