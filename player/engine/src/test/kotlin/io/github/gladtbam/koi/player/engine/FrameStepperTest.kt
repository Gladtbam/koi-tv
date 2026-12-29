package io.github.gladtbam.koi.player.engine

import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.util.Clock
import androidx.media3.decoder.DecoderInputBuffer
import androidx.media3.exoplayer.ExoPlaybackException
import androidx.media3.exoplayer.FormatHolder
import androidx.media3.exoplayer.Renderer
import androidx.media3.exoplayer.RendererConfiguration
import androidx.media3.exoplayer.analytics.PlayerId
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.SampleStream
import androidx.media3.exoplayer.video.VideoFrameMetadataListener
import java.lang.reflect.Proxy
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** [FrameStepper]、[FrameAdvancer] 和 [FrameAdvancingRenderer] 连起来，配一个假的视频渲染器和播放器。 */
class FrameStepperTest {

    /** 假的视频：[frames] 是显示顺序的每一帧（毫秒），[keyFrames] 是其中的关键帧，关键帧之后按显示顺序的两帧一换送进解码器。 */
    private class Video(val frames: List<Long>, val keyFrames: Set<Long>) {
        val decodeOrder: List<Long> = buildList {
            var rest = frames
            while (rest.isNotEmpty()) {
                val next = rest.drop(1).indexOfFirst { it in keyFrames }.let { if (it < 0) rest.size else it + 1 }
                add(rest.first())
                rest.subList(1, next).chunked(2).forEach { addAll(it.reversed()) }
                rest = rest.drop(next)
            }
        }
    }

    /** 假的渲染器和播放器：跳转时从关键帧重新读，暂停时只在有请求时出一帧。 */
    private inner class FakePlayer(val video: Video, override val durationMillis: Long?) :
        SteppedPlayer,
        SampleStream {
        override var positionMillis = 0L
        val seeks = mutableListOf<Long>()
        val rendered = mutableListOf<Long>()

        /** 从关键帧重新解码了几次。 */
        var resets = 0

        /** 解码器里读到了哪里。 */
        private var reading = 0
        private var stream: SampleStream? = null
        private var frameListener: VideoFrameMetadataListener? = null
        private val decoded = sortedSetOf<Long>()
        private var showNext = false
        private var fromMillis = 0L

        /** 缓冲到这一帧为止，之后的要跳转过去才读得到。 */
        var bufferedMillis = Long.MAX_VALUE

        /** 解码时抛出的错误。 */
        var renderError: Exception? = null
        var state = Renderer.STATE_ENABLED

        private val renderer = Proxy.newProxyInstance(javaClass.classLoader, arrayOf(Renderer::class.java)) {
                _,
                method,
                args,
            ->
            when (method.name) {
                "handleMessage" -> {
                    if (args[0] == Renderer.MSG_SET_VIDEO_FRAME_METADATA_LISTENER) {
                        frameListener = args[1] as VideoFrameMetadataListener?
                    }
                    null
                }
                "getState" -> state
                "enable" -> {
                    stream = args[2] as SampleStream
                    null
                }
                "getStream" -> stream
                "supportsResetPositionWithoutKeyFrameReset" -> true
                "resetPosition" -> {
                    fromMillis = ((args[0] as Long) - OFFSET_US + 999) / 1000
                    if (args[1] as Boolean) restartAt(fromMillis)
                    showNext = true
                    null
                }
                "render" -> {
                    renderError?.let { throw it }
                    rendered += ((args[0] as Long) - OFFSET_US) / 1000
                    render()
                    null
                }
                "isEnded" -> reading == video.decodeOrder.size && decoded.isEmpty()
                "isReady" -> false
                else -> null
            }
        } as Renderer

        val wrapped = FrameAdvancingRenderer(renderer, advancer).also {
            it.init(0, PlayerId.UNSET, Clock.DEFAULT)
            it.enable(
                RendererConfiguration.DEFAULT, emptyArray(), this, OFFSET_US, false, true, OFFSET_US, OFFSET_US,
                MediaSource.MediaPeriodId(
                    Any(),
                ),
            )
        }

        private fun restartAt(millis: Long) {
            resets++
            reading = video.decodeOrder.indexOf(video.keyFrames.filter { it <= millis }.max())
            decoded.clear()
        }

        /** 边读边解，有了要显示的一帧就交出去；解码器里总是多读两帧。 */
        private fun render() {
            val buffer = DecoderInputBuffer(DecoderInputBuffer.BUFFER_REPLACEMENT_MODE_DISABLED)
            fun read() =
                stream?.readData(FormatHolder(), buffer, 0) == C.RESULT_BUFFER_READ && decoded.add(buffer.timeUs / 1000)
            while (decoded.size < 3 && read()) decoded.removeAll { it < fromMillis }
            if (!showNext || (decoded.size < 3 && reading < video.decodeOrder.size)) return
            val frame = decoded.pollFirst() ?: return
            showNext = false
            frameListener?.onVideoFrameAboutToBeRendered(frame * 1000, 0, Format.Builder().build(), null)
        }

        override fun readData(formatHolder: FormatHolder, buffer: DecoderInputBuffer, readFlags: Int): Int {
            val next =
                video.decodeOrder.getOrNull(reading)?.takeIf { it <= bufferedMillis } ?: return C.RESULT_NOTHING_READ
            reading++
            buffer.timeUs = next * 1000
            return C.RESULT_BUFFER_READ
        }

        override fun isReady() = true

        override fun maybeThrowError() = Unit

        override fun skipData(positionUs: Long) = 0

        override fun seekTo(positionMillis: Long) {
            seeks += positionMillis
            // 和 ExoPlayer 一样，已经在这一毫秒上时什么都不做
            if (positionMillis == this.positionMillis && seeks.size > 1) return
            bufferedMillis = Long.MAX_VALUE
            this.positionMillis = positionMillis
            wrapped.resetPosition(OFFSET_US + positionMillis * 1000, true)
            wrapped.render(OFFSET_US + positionMillis * 1000, 0)
        }

        override fun send(request: Any) = advancer.handleMessage(0, request)
    }

    private var now = 0L

    private val advancer: FrameAdvancer = FrameAdvancer(
        post = { delay, action ->
            now += delay
            action()
        },
        elapsedRealtime = { now },
    )

    private fun player(
        vararg frames: Long,
        keyFrames: Set<Long> = setOf(frames.first()),
        startAt: Long = frames.first(),
    ): FakePlayer = FakePlayer(Video(frames.toList(), keyFrames), durationMillis = frames.last() + 40).also {
        it.seekTo(startAt)
        it.seeks.clear()
        it.resets = 0
    }

    private fun FakePlayer.step(forward: Boolean) = runBlocking { FrameStepper(advancer, this@step).step(forward) }

    private val shown: Long? get() = advancer.shown.value?.let { it.timeUs / 1000 }

    @Test
    fun `前进不跳转，帧率会变也一帧不漏`() {
        val player = player(0, 40, 80, 500, 520, 560, 600, 640)
        val seen = buildList {
            while (player.step(forward = true) == FrameStepResult.SHOWN) add(shown)
        }
        assertEquals(listOf<Long?>(40, 80, 500, 520, 560, 600, 640), seen)
        assertEquals(emptyList<Long>(), player.seeks)
        assertEquals(0, player.resets)
        assertEquals(640L, shown)
    }

    @Test
    fun `前进后字幕按画面上的帧，接着播放前跳到这一帧`() {
        val player = player(0, 40, 80, 120, 160, startAt = 40)
        val stepper = FrameStepper(advancer, player)
        assertNull(stepper.aheadMillis)
        var followed: Long? = null
        advancer.addFollower { followed = advancer.positionUs }
        player.step(forward = true)
        assertEquals(OFFSET_US + 80_000, followed)
        assertEquals(80L, stepper.aheadMillis)
        // 播放器自己渲染时也留在这一帧
        player.rendered.clear()
        player.wrapped.render(OFFSET_US + 40_000, 0)
        assertEquals(listOf(80L), player.rendered)

        stepper.sync()
        assertEquals(listOf(80L), player.seeks)
        assertNull(stepper.aheadMillis)
        assertEquals(80L, shown)
        stepper.sync()
        assertEquals(1, player.seeks.size)
    }

    @Test
    fun `后面没缓冲到时改用跳转`() {
        val player = player(0, 40, 80, 120, 160, 200)
        player.bufferedMillis = 80
        while (shown != 40L) if (player.step(forward = true) != FrameStepResult.SHOWN) break
        assertEquals(FrameStepResult.SHOWN, player.step(forward = true))
        assertTrue(player.seeks.isNotEmpty())
        assertEquals(80L, shown)
    }

    @Test
    fun `解码出错时不崩溃，改用跳转`() {
        val player = player(0, 40, 80, 120, 160)
        player.renderError = IllegalStateException()
        runBlocking {
            val request = FrameAdvancer.Advance()
            player.send(request)
            assertEquals(AdvanceResult.FAILED, request.result.await())
            player.renderError = ExoPlaybackException.createForUnexpected(RuntimeException(), 0)
            val again = FrameAdvancer.Advance()
            player.send(again)
            assertEquals(AdvanceResult.FAILED, again.result.await())
        }
    }

    @Test
    fun `没暂停时不走`() {
        val player = player(0, 40, 80, 120)
        player.state = Renderer.STATE_STARTED
        runBlocking {
            val request = FrameAdvancer.Advance()
            player.send(request)
            assertEquals(AdvanceResult.FAILED, request.result.await())
        }
    }

    @Test
    fun `后退跳到读到过的上一帧`() {
        val player = player(0, 40, 80, 500, 520, 560, 600, startAt = 520)
        assertEquals(FrameStepResult.SHOWN, player.step(forward = false))
        assertEquals(500L, shown)
        assertEquals(listOf(500L), player.seeks)
        player.step(forward = false)
        assertEquals(80L, shown)
    }

    @Test
    fun `前进再后退，播放器还在原来的位置也退得回去`() {
        val player = player(0, 40, 80, 120, 160, startAt = 40)
        player.step(forward = true)
        assertEquals(80L, shown)
        assertEquals(FrameStepResult.SHOWN, player.step(forward = false))
        assertEquals(40L, shown)
        assertEquals(listOf(39L), player.seeks)
    }

    @Test
    fun `退回第一帧`() {
        val player = player(0, 40, 80, 120, 160)
        player.step(forward = true)
        assertEquals(FrameStepResult.SHOWN, player.step(forward = false))
        assertEquals(0L, shown)
        assertEquals(FrameStepResult.NO_FRAME, player.step(forward = false))
        assertEquals(0L, shown)
    }

    @Test
    fun `退到上一个关键帧那一段，前一帧停了多久都找得到`() {
        val frames = longArrayOf(0, 40, 80, 120, 2000, 2040, 2080, 2120)
        val player = player(*frames, keyFrames = setOf(0L, 2000L), startAt = 2040)
        player.step(forward = false)
        assertEquals(2000L, shown)
        assertEquals(FrameStepResult.SHOWN, player.step(forward = false))
        assertEquals(120L, shown)
    }

    @Test
    fun `播放器看到的还是原来的流`() {
        val player = player(0, 40, 80)
        assertSame(player, player.wrapped.stream)
    }

    private companion object {
        const val OFFSET_US = 1_000_000_000_000L
    }
}
