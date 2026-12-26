package io.github.gladtbam.koi.player.engine

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.ForwardingAudioSink
import io.github.gladtbam.koi.core.model.AudioDelays
import io.github.gladtbam.koi.core.model.SoundOutput
import java.nio.ByteBuffer
import kotlinx.coroutines.flow.StateFlow

/**
 * 声音相对画面的延迟：正数让声音晚出现，负数让声音早出现。每个输出设备各有各的，换设备时跟着换。
 * 主线程上改，播放线程上读，所以用 volatile。
 */
internal class AudioDelay(private val output: StateFlow<SoundOutput>) {
    @Volatile
    var delays: AudioDelays = AudioDelays()

    val delayUs: Long get() = delays.of(output.value) * 1000
}

/**
 * 按 [delay] 错开声音和画面。
 *
 * 播放器以音频输出报告的位置为准，画面跟着它走。蓝牙音箱、回音壁这类设备多出来的延迟系统常常不知道，
 * 报告的位置比真正听到的靠前。这里不改声音，只改报告的位置：声音要提前 d，就把位置往回报 d，画面跟着晚 d。
 * 所以直通给功放的杜比、DTS 同样有效，换设置时声音也不会断。
 *
 * 开始播放、跳转后，往回报的位置不早于第一段声音的时间：画面先停在第一帧，等 d 之后再走，
 * 不会报出片头之前的负数位置。声音要延后时位置往前报，画面开头会跳过 d 这一小段。
 */
@OptIn(UnstableApi::class)
internal class DelayedAudioSink(
    sink: AudioSink,
    private val delay: AudioDelay,
) : ForwardingAudioSink(sink) {

    /** 这次开始播放或跳转后，第一段声音的时间；还没有声音时为 [C.TIME_UNSET]。 */
    private var firstBufferTimeUs = C.TIME_UNSET

    override fun getCurrentPositionUs(sourceEnded: Boolean): Long {
        val position = super.getCurrentPositionUs(sourceEnded)
        val delayUs = delay.delayUs
        if (position == AudioSink.CURRENT_POSITION_NOT_SET || delayUs == 0L) return position
        // 延迟是真实时间，位置是片子里的时间，变速播放时要换算
        val shifted = position + (delayUs * playbackParameters.speed).toLong()
        if (delayUs > 0 || firstBufferTimeUs == C.TIME_UNSET) return shifted
        return maxOf(shifted, minOf(position, firstBufferTimeUs))
    }

    override fun handleBuffer(buffer: ByteBuffer, presentationTimeUs: Long, encodedAccessUnitCount: Int): Boolean {
        if (firstBufferTimeUs == C.TIME_UNSET) firstBufferTimeUs = presentationTimeUs
        return super.handleBuffer(buffer, presentationTimeUs, encodedAccessUnitCount)
    }

    override fun flush() {
        firstBufferTimeUs = C.TIME_UNSET
        super.flush()
    }

    override fun reset() {
        firstBufferTimeUs = C.TIME_UNSET
        super.reset()
    }
}
