package io.github.gladtbam.koi.player.engine

import android.content.Context
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.audio.AudioCapabilities
import io.github.gladtbam.koi.core.model.PassthroughFormat

/** 按现在的设置，多声道的声音最多能分开送到几个音箱：[channels] 是 2、6（5.1）或 8（7.1）。 */
data class SpeakerOutput(
    val channels: Int,
    /** 5.1 是转成杜比数字送出去的。 */
    val dolbyDigital: Boolean,
) {
    @OptIn(UnstableApi::class)
    companion object {
        /** 要问系统的音频服务，不要在主线程调用。 */
        fun of(context: Context, tuning: PlaybackTuning): SpeakerOutput {
            val capabilities = AudioCapabilities.getCapabilities(context, AudioAttributes.DEFAULT, null)
            return of(tuning, maxPcmChannels(context), capabilities.supportsEncoding(C.ENCODING_AC3))
        }

        internal fun of(tuning: PlaybackTuning, reportedChannels: Int, supportsAc3: Boolean): SpeakerOutput {
            if (tuning.dolbyDigital && supportsAc3 && tuning.passthrough.allows(PassthroughFormat.AC3)) {
                return SpeakerOutput(
                    SURROUND_5_1,
                    dolbyDigital = true,
                )
            }
            val most = minOf(reportedChannels, tuning.pcmChannels.maxChannels ?: Int.MAX_VALUE)
            val channels = listOf(SURROUND_7_1, SURROUND_5_1).firstOrNull { it <= most } ?: STEREO
            return SpeakerOutput(channels, dolbyDigital = false)
        }

        private const val STEREO = 2
        private const val SURROUND_5_1 = 6
        private const val SURROUND_7_1 = 8
    }
}
