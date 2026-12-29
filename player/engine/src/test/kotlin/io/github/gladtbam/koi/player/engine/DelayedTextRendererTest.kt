package io.github.gladtbam.koi.player.engine

import androidx.media3.common.PlaybackException
import androidx.media3.exoplayer.ExoPlaybackException
import androidx.media3.exoplayer.Renderer
import androidx.media3.exoplayer.RendererCapabilities
import androidx.media3.exoplayer.RendererConfiguration
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.SampleStream
import io.github.gladtbam.koi.core.model.SubtitleTiming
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
    private val renderer = Proxy.newProxyInstance(javaClass.classLoader, arrayOf(Renderer::class.java)) {
            _,
            method,
            args,
        ->
        when (method.name) {
            "render" -> {
                renderError?.let { throw it }
                rendered += args[0] as Long
                null
            }
            "maybeThrowStreamError" -> streamError?.let { throw it }
            "isReady", "isEnded", "hasReadStreamToEnd" -> false
            "getCapabilities" -> Proxy.newProxyInstance(
                javaClass.classLoader,
                arrayOf(RendererCapabilities::class.java),
            ) { _, _, _ -> 0 }
            else -> null
        }
    } as Renderer

    private val delay = SubtitleDelay()

    private val stream =
        Proxy.newProxyInstance(
            javaClass.classLoader,
            arrayOf(SampleStream::class.java),
        ) { _, _, _ -> null } as SampleStream

    @Test
    fun `按延迟错开位置`() {
        delay.set(SubtitleTiming(delayMillis = 300))
        DelayedTextRenderer(renderer, delay, FrameAdvancer()).render(1_000_000, 0)
        assertEquals(listOf(700_000L), rendered)
    }

    @Test
    fun `越播越偏的按片子里的位置算，不算播放器加的偏移`() {
        delay.set(SubtitleTiming(delayMillis = 300, driftPpm = 40_000))
        val subject = DelayedTextRenderer(renderer, delay, FrameAdvancer())
        val offset = 1_000_000_000_000L
        subject.enable(
            RendererConfiguration.DEFAULT, emptyArray(), stream, offset, false, true, offset, offset,
            MediaSource.MediaPeriodId(
                Any(),
            ),
        )
        subject.render(offset + 100_000_000, 0)
        assertEquals(listOf(offset + 100_000_000 - 300_000 - 4_000_000), rendered)
    }

    @Test
    fun `第二条字幕读取出错后当作放完，不影响视频`() {
        val secondary =
            DelayedTextRenderer(renderer, delay, FrameAdvancer(), KoiTrackSelector.SECONDARY_TEXT_TRACK_TYPE)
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
        renderError = ExoPlaybackException.createForUnexpected(
            RuntimeException(),
            PlaybackException.ERROR_CODE_UNSPECIFIED,
        )
        val secondary =
            DelayedTextRenderer(renderer, delay, FrameAdvancer(), KoiTrackSelector.SECONDARY_TEXT_TRACK_TYPE)
        secondary.render(1_000, 0)
        assertTrue(secondary.isEnded)
    }

    @Test
    fun `第一条的错误照旧交给播放器`() {
        streamError = IOException("HTTP 500")
        assertThrows(IOException::class.java) {
            DelayedTextRenderer(renderer, delay, FrameAdvancer()).maybeThrowStreamError()
        }
    }
}
