package io.github.gladtbam.koi.player.engine

import androidx.media3.common.PlaybackException
import androidx.media3.exoplayer.ExoPlaybackException
import androidx.media3.exoplayer.Renderer
import androidx.media3.exoplayer.RendererCapabilities
import java.io.IOException
import java.lang.reflect.Proxy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class DelayedTextRendererTest {

    private val rendered = mutableListOf<Long>()
    private var renderError: Exception? = null
    private var streamError: IOException? = null

    /** 一直没放完、也没准备好的渲染器，记下渲染的位置，按需要抛异常。 */
    private val renderer = Proxy.newProxyInstance(javaClass.classLoader, arrayOf(Renderer::class.java)) { _, method, args ->
        when (method.name) {
            "render" -> {
                renderError?.let { throw it }
                rendered += args[0] as Long
                null
            }
            "maybeThrowStreamError" -> streamError?.let { throw it }
            "isReady", "isEnded", "hasReadStreamToEnd" -> false
            "getCapabilities" -> Proxy.newProxyInstance(javaClass.classLoader, arrayOf(RendererCapabilities::class.java)) { _, _, _ -> 0 }
            else -> null
        }
    } as Renderer

    private val delay = SubtitleDelay()

    @Test
    fun `按延迟错开位置`() {
        delay.set(300)
        DelayedTextRenderer(renderer, delay, FrameAdvancer()).render(1_000, 0)
        assertEquals(listOf(700L), rendered)
    }

    @Test
    fun `第二条字幕读取出错后当作放完，不影响视频`() {
        val secondary = DelayedTextRenderer(renderer, delay, FrameAdvancer(), KoiTrackSelector.SECONDARY_TEXT_TRACK_TYPE)
        assertFalse(secondary.isReady)
        streamError = IOException("HTTP 500")
        secondary.maybeThrowStreamError()

        assertTrue(secondary.isReady && secondary.isEnded && secondary.hasReadStreamToEnd())
        secondary.maybeThrowStreamError()
        secondary.render(1_000, 0)
        assertEquals(emptyList<Long>(), rendered)
    }

    @Test
    fun `第二条字幕解析出错也一样`() {
        renderError = ExoPlaybackException.createForUnexpected(RuntimeException(), PlaybackException.ERROR_CODE_UNSPECIFIED)
        val secondary = DelayedTextRenderer(renderer, delay, FrameAdvancer(), KoiTrackSelector.SECONDARY_TEXT_TRACK_TYPE)
        secondary.render(1_000, 0)
        assertTrue(secondary.isEnded)
    }

    @Test
    fun `第一条的错误照旧交给播放器`() {
        streamError = IOException("HTTP 500")
        assertThrows(IOException::class.java) { DelayedTextRenderer(renderer, delay, FrameAdvancer()).maybeThrowStreamError() }
    }
}
