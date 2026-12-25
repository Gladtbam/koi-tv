package io.github.gladtbam.koi.player.engine

import androidx.media3.common.C
import androidx.media3.exoplayer.source.MediaPeriod
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test
import java.lang.reflect.Proxy

class ExternalSubtitlePeriodTest {
    private val asked = mutableListOf<String>()
    private var prepared: MediaPeriod.Callback? = null

    /** 重新下载过的字幕：要求跳到 0。 */
    private val period = Proxy.newProxyInstance(javaClass.classLoader, arrayOf(MediaPeriod::class.java)) { _, method, args ->
        asked += method.name
        when (method.name) {
            "readDiscontinuity" -> 0L
            "prepare" -> prepared = args[0] as MediaPeriod.Callback
            "setEndPositionUs" -> 7L
            else -> error("没想到会调用 ${method.name}")
        }
    } as MediaPeriod

    @Test
    fun `字幕重新下载好时视频不跳回开头`() {
        assertEquals(C.TIME_UNSET, ExternalSubtitlePeriod(period).readDiscontinuity())
        assertEquals(listOf("readDiscontinuity"), asked)
    }

    @Test
    fun `通知播放器时用的是自己`() {
        val received = mutableListOf<MediaPeriod>()
        val wrapped = ExternalSubtitlePeriod(period)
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
        assertEquals(7L, ExternalSubtitlePeriod(period).setEndPositionUs(5L))
    }
}
