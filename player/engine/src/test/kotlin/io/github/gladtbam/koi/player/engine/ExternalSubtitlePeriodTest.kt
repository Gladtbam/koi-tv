package io.github.gladtbam.koi.player.engine

import androidx.media3.common.C
import androidx.media3.exoplayer.source.MediaPeriod
import io.github.gladtbam.koi.core.model.SubtitleTiming
import java.lang.reflect.Proxy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

class ExternalSubtitlePeriodTest {
    private val asked = mutableListOf<String>()
    private var prepared: MediaPeriod.Callback? = null
    private val delay = SubtitleDelay()
    private var buffered = 0L

    /** 不照做时返回这个位置。 */
    private var seekResult: Long? = null

    /** 重新下载过的字幕：要求跳到 0。 */
    private val period = Proxy.newProxyInstance(javaClass.classLoader, arrayOf(MediaPeriod::class.java)) {
            _,
            method,
            args,
        ->
        asked += method.name
        when (method.name) {
            "readDiscontinuity" -> 0L
            "prepare" -> prepared = args[0] as MediaPeriod.Callback
            "setEndPositionUs" -> 7L
            "seekToUs" -> (args[0] as Long).let {
                asked[asked.lastIndex] = "跳到 $it"
                seekResult ?: it
            }
            "discardBuffer" -> asked[asked.lastIndex] = "丢掉 ${args[0]} 之前"
            "getBufferedPositionUs", "getNextLoadPositionUs" -> buffered
            else -> error("没想到会调用 ${method.name}")
        }
    } as MediaPeriod

    @Test
    fun `字幕重新下载好时视频不跳回开头`() {
        assertEquals(C.TIME_UNSET, ExternalSubtitlePeriod(period) { delay }.readDiscontinuity())
        assertEquals(listOf("readDiscontinuity"), asked)
    }

    @Test
    fun `通知播放器时用的是自己`() {
        val received = mutableListOf<MediaPeriod>()
        val wrapped = ExternalSubtitlePeriod(period) { delay }
        wrapped.prepare(
            object : MediaPeriod.Callback {
                override fun onPrepared(mediaPeriod: MediaPeriod) {
                    received += mediaPeriod
                }

                override fun onContinueLoadingRequested(source: MediaPeriod) {
                    received += source
                }
            },
            0,
        )
        prepared!!.onPrepared(period)
        prepared!!.onContinueLoadingRequested(period)

        assertEquals(2, received.size)
        received.forEach { assertSame(wrapped, it) }
    }

    @Test
    fun `接口里有默认实现的方法也交给原来的来源`() {
        assertEquals(7L, ExternalSubtitlePeriod(period) { delay }.setEndPositionUs(5L))
    }

    @Test
    fun `字幕往后挪时，跳转后从该显示的那一句开始读`() {
        delay.set(SubtitleTiming(delayMillis = 2_000, driftPpm = 40_000))
        val wrapped = ExternalSubtitlePeriod(period) { delay }
        assertEquals(100_000_000L, wrapped.seekToUs(100_000_000))
        wrapped.discardBuffer(200_000_000, false)
        assertEquals(1_000_000L, wrapped.seekToUs(1_000_000))
        assertEquals(listOf("跳到 94000000", "丢掉 190000000 之前", "跳到 0"), asked)
    }

    @Test
    fun `换成第二条字幕后，用第二条的时间`() {
        val delays = SubtitleDelays()
        delays.primary.set(SubtitleTiming(delayMillis = 2_000))
        delays.secondary.set(SubtitleTiming(delayMillis = 5_000))
        var second = false
        val wrapped = ExternalSubtitlePeriod(period) { if (second) delays.secondary else delays.primary }
        wrapped.seekToUs(100_000_000)
        second = true
        wrapped.seekToUs(100_000_000)
        assertEquals(listOf("跳到 98000000", "跳到 95000000"), asked)
    }

    @Test
    fun `字幕没按要求的位置跳时照实说`() {
        delay.set(SubtitleTiming(delayMillis = 2_000))
        seekResult = 0
        assertEquals(0L, ExternalSubtitlePeriod(period) { delay }.seekToUs(100_000_000))
    }

    @Test
    fun `读到哪按视频的时间说，字幕提前很多时才会接着往后读`() {
        delay.set(SubtitleTiming(delayMillis = -30_000))
        val wrapped = ExternalSubtitlePeriod(period) { delay }
        buffered = 100_000_000
        assertEquals(70_000_000L, wrapped.bufferedPositionUs)
        assertEquals(70_000_000L, wrapped.nextLoadPositionUs)
        buffered = 0
        assertEquals(0L, wrapped.nextLoadPositionUs)
        buffered = C.TIME_END_OF_SOURCE
        assertEquals(C.TIME_END_OF_SOURCE, wrapped.bufferedPositionUs)
    }
}
