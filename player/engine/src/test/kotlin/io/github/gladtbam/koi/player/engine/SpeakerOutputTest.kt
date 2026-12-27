package io.github.gladtbam.koi.player.engine

import io.github.gladtbam.koi.core.model.AudioPassthrough
import io.github.gladtbam.koi.core.model.BufferSize
import io.github.gladtbam.koi.core.model.PassthroughMode
import io.github.gladtbam.koi.core.model.PcmChannels
import io.github.gladtbam.koi.core.model.SubtitleResolution
import org.junit.Assert.assertEquals
import org.junit.Test

class SpeakerOutputTest {
    private fun output(
        reported: Int,
        supportsAc3: Boolean = false,
        channels: PcmChannels = PcmChannels.AUTO,
        passthrough: AudioPassthrough = AudioPassthrough(),
        dolbyDigital: Boolean = false,
    ) = SpeakerOutput.of(
        PlaybackTuning(SubtitleResolution.entries.first(), BufferSize.entries.first(), bufferToStorage = false, channels, passthrough, dolbyDigital),
        reported,
        supportsAc3,
    )

    @Test
    fun `能单独测的音箱以设备报告的声道数为准`() {
        assertEquals(SpeakerOutput(2, dolbyDigital = false), output(reported = 2))
        assertEquals(SpeakerOutput(6, dolbyDigital = false), output(reported = 6))
        assertEquals(SpeakerOutput(8, dolbyDigital = false), output(reported = 8))
        // 报告的数和常见的摆法对不上时往下取
        assertEquals(SpeakerOutput(2, dolbyDigital = false), output(reported = 4))
        assertEquals(SpeakerOutput(8, dolbyDigital = false), output(reported = 10))
    }

    @Test
    fun `设置里限制了输出声道时照着限制`() {
        assertEquals(SpeakerOutput(2, dolbyDigital = false), output(reported = 8, channels = PcmChannels.STEREO))
        assertEquals(SpeakerOutput(6, dolbyDigital = false), output(reported = 8, channels = PcmChannels.SURROUND_5_1))
    }

    @Test
    fun `转成杜比数字时能测 5_1，哪怕 PCM 只有立体声`() {
        assertEquals(SpeakerOutput(6, dolbyDigital = true), output(reported = 2, supportsAc3 = true, dolbyDigital = true))
        // 功放不支持、没有打开，或者关掉了 AC-3 直通时用不了
        assertEquals(SpeakerOutput(2, dolbyDigital = false), output(reported = 2, supportsAc3 = false, dolbyDigital = true))
        assertEquals(SpeakerOutput(2, dolbyDigital = false), output(reported = 2, supportsAc3 = true, dolbyDigital = false))
        assertEquals(
            SpeakerOutput(2, dolbyDigital = false),
            output(reported = 2, supportsAc3 = true, dolbyDigital = true, passthrough = AudioPassthrough(mode = PassthroughMode.OFF)),
        )
    }
}
