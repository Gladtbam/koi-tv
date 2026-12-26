package io.github.gladtbam.koi.player.engine

import androidx.media3.common.PlaybackParameters
import androidx.media3.exoplayer.audio.AudioSink
import io.github.gladtbam.koi.core.model.AudioDelays
import io.github.gladtbam.koi.core.model.SoundOutput
import io.github.gladtbam.koi.core.model.SoundOutputKind
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Test
import java.lang.reflect.Proxy
import java.nio.ByteBuffer

class DelayedAudioSinkTest {

    private var position = 0L
    private var speed = 1f

    /** 只管报告的位置和速度，其余调用都不做事。 */
    private val output = Proxy.newProxyInstance(
        AudioSink::class.java.classLoader,
        arrayOf(AudioSink::class.java),
    ) { _, method, _ ->
        when (method.name) {
            "getCurrentPositionUs" -> position
            "getPlaybackParameters" -> PlaybackParameters(speed)
            "handleBuffer" -> true
            else -> null
        }
    } as AudioSink

    private val soundOutput = MutableStateFlow(SoundOutput(SoundOutputKind.HDMI))
    private val delay = AudioDelay(soundOutput)
    private val sink = DelayedAudioSink(output, delay)

    private fun startAt(timeUs: Long) {
        sink.flush()
        sink.handleBuffer(ByteBuffer.allocate(0), timeUs, 1)
        position = timeUs
    }

    private fun reported() = sink.getCurrentPositionUs(false)

    @Test
    fun `没有延迟时位置不变`() {
        startAt(5_000_000)
        assertEquals(5_000_000, reported())
        position = 6_000_000
        assertEquals(6_000_000, reported())
    }

    @Test
    fun `声音提前时画面先停在开头，之后一直晚这么多`() {
        delay.delays = AudioDelays(otherwise = -200)
        startAt(5_000_000)
        assertEquals(5_000_000, reported())
        position = 5_150_000
        assertEquals(5_000_000, reported())
        position = 5_500_000
        assertEquals(5_300_000, reported())
    }

    @Test
    fun `声音延后时画面一直早这么多`() {
        delay.delays = AudioDelays(otherwise = 200)
        startAt(5_000_000)
        assertEquals(5_200_000, reported())
        position = 6_000_000
        assertEquals(6_200_000, reported())
    }

    @Test
    fun `跳转后按新的开头算`() {
        delay.delays = AudioDelays(otherwise = -200)
        startAt(60_000_000)
        position = 61_000_000
        assertEquals(60_800_000, reported())
        startAt(10_000_000)
        assertEquals(10_000_000, reported())
        position = 10_300_000
        assertEquals(10_100_000, reported())
    }

    @Test
    fun `变速时按片子里的时间换算`() {
        delay.delays = AudioDelays(otherwise = -200)
        speed = 2f
        startAt(0)
        position = 1_000_000
        assertEquals(600_000, reported())
    }

    @Test
    fun `还没有位置时原样返回`() {
        delay.delays = AudioDelays(otherwise = 200)
        position = AudioSink.CURRENT_POSITION_NOT_SET
        assertEquals(AudioSink.CURRENT_POSITION_NOT_SET, reported())
    }

    @Test
    fun `换了输出设备，换成那个设备的`() {
        delay.delays = AudioDelays(mapOf("BLUETOOTH:Flip 5" to -200L), otherwise = 0)
        startAt(5_000_000)
        position = 6_000_000
        assertEquals(6_000_000, reported())
        soundOutput.value = SoundOutput(SoundOutputKind.BLUETOOTH, "Flip 5")
        assertEquals(5_800_000, reported())
        soundOutput.value = SoundOutput(SoundOutputKind.BLUETOOTH, "Buds")
        assertEquals(6_000_000, reported())
    }
}
