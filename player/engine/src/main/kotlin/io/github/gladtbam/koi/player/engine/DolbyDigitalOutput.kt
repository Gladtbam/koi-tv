package io.github.gladtbam.koi.player.engine

import android.util.Log
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.audio.AudioProcessingPipeline
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.ForwardingAudioSink
import com.google.common.collect.ImmutableList
import io.github.gladtbam.koi.player.ffmpeg.Ac3Encoder
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** 编码器，测试里换成假的。用法见 [Ac3Encoder]。 */
internal interface SurroundEncoder : AutoCloseable {
    fun queue(pcm: ByteBuffer)
    fun encode(output: ByteBuffer): Int
    fun finish()
}

/** “多声道转为杜比数字”现在的情况，播放线程上写，主线程上读。 */
internal class DolbyDigitalOutput(val enabled: Boolean) {
    /** 正在输出的是 Koi 编出来的 AC-3，不是片子里原来的。 */
    @Volatile
    var active = false
}

/**
 * 把多声道 PCM 编成 AC-3 再交给音频输出，给只支持杜比数字的功放、回音壁用：
 * 它们收不了多声道 PCM，不转的话 AAC、FLAC 的 5.1 只能混成立体声。
 *
 * 只接要编码的格式（见 [supportsFormat]），所以单独给一个 FFmpeg 音频渲染器、一个接 PCM 的渲染器用，都排在普通的那个前面；
 * 设备不支持 AC-3、声道数不够、不让直通（变速播放）时选轨会落到普通的那个上，照旧输出 PCM。
 *
 * [processors] 是对白增强等处理（见 [AudioEffects]）：音频输出不处理已经编码的声音，所以在编码之前做。
 */
@OptIn(UnstableApi::class)
internal class DolbyDigitalAudioSink(
    sink: AudioSink,
    private val output: DolbyDigitalOutput,
    private val allowed: () -> Boolean,
    processors: List<AudioProcessor>,
    /** 播放器的音量变了，由 [processors] 里的调，见 [setVolume]。 */
    private val onVolume: (Float) -> Unit = {},
    private val createEncoder: (sampleRate: Int, channelCount: Int) -> SurroundEncoder = ::FfmpegAc3Encoder,
) : ForwardingAudioSink(sink) {
    private val pipeline = AudioProcessingPipeline(ImmutableList.copyOf(processors))
    private var inputFormat = AudioProcessor.AudioFormat.NOT_SET
    private var encoder: SurroundEncoder? = null

    /** 编好的一帧；音频输出一次收不完时下次还要交同一个缓冲区。 */
    private val encoded = ByteBuffer.allocateDirect(Ac3Encoder.MAX_FRAME_BYTES).order(ByteOrder.nativeOrder())
    private var pending = false
    private var pendingTimeUs = 0L

    /** 从 [encoder] 建好起，交进去的采样数、编出来的帧数，和最后交进去的声音到什么时候为止。 */
    private var queuedSamples = 0L
    private var encodedFrames = 0L
    private var queuedUntilUs = 0L
    private var finished = false

    /** 片子的开头在播放器时间轴上的位置；[positionKnown] 是已经告诉 [pipeline] 现在播到片子的哪里。 */
    private var streamOffsetUs = 0L
    private var positionKnown = false

    override fun supportsFormat(format: Format): Boolean =
        output.enabled && isSurroundPcm(format) && allowed() && super.supportsFormat(AC3_FORMAT)

    override fun getFormatSupport(format: Format): Int =
        if (supportsFormat(format)) AudioSink.SINK_FORMAT_SUPPORTED_DIRECTLY else AudioSink.SINK_FORMAT_UNSUPPORTED

    // 解码出来的声道数可能和文件里写的不一样，不用编码时原样往下传
    override fun configure(config: AudioSink.AudioSinkConfig) {
        stop()
        if (!isSurroundPcm(config.format)) return super.configure(config)
        inputFormat = AudioProcessor.AudioFormat(config.format)
        try {
            encoder = createEncoder(inputFormat.sampleRate, inputFormat.channelCount)
        } catch (e: IllegalStateException) {
            Log.w(TAG, "AC-3 编码器建不起来，照旧输出 PCM", e)
            return super.configure(config)
        }
        output.active = true
        pipeline.configure(inputFormat)
        pipeline.flush()
        super.configure(
            AudioSink.AudioSinkConfig.Builder(AC3_FORMAT)
                .setTimeline(config.timeline)
                .setMediaPeriodId(config.mediaPeriodId)
                .build(),
        )
    }

    override fun handleBuffer(buffer: ByteBuffer, presentationTimeUs: Long, encodedAccessUnitCount: Int): Boolean {
        if (!output.active) return super.handleBuffer(buffer, presentationTimeUs, encodedAccessUnitCount)
        // 一段声音一次全收下，编出来的没交完就还返回 false，渲染器会拿同一个（已经读完的）缓冲区再来
        if (!drain()) return false
        if (buffer.hasRemaining()) queue(buffer, presentationTimeUs)
        return drain()
    }

    override fun setOutputStreamOffsetUs(outputStreamOffsetUs: Long) {
        streamOffsetUs = outputStreamOffsetUs
        super.setOutputStreamOffsetUs(outputStreamOffsetUs)
    }

    private fun queue(buffer: ByteBuffer, presentationTimeUs: Long) {
        if (!positionKnown) {
            // 和 DefaultAudioSink 一样，跳转后收到第一段声音才知道从哪里开始
            positionKnown = true
            pipeline.flush(AudioProcessor.StreamMetadata(presentationTimeUs - streamOffsetUs))
        }
        val encoder = encoder ?: createEncoder(inputFormat.sampleRate, inputFormat.channelCount).also { encoder = it }
        val samples = buffer.remaining() / inputFormat.bytesPerFrame
        queuedSamples += samples
        queuedUntilUs = presentationTimeUs + durationUs(samples.toLong(), inputFormat.sampleRate)
        if (pipeline.isOperational) {
            while (buffer.hasRemaining()) {
                pipeline.queueInput(buffer)
                val processed = pipeline.output
                if (processed.hasRemaining()) encoder.queue(processed)
            }
        } else {
            encoder.queue(buffer)
        }
    }

    /** 把编好的都交给音频输出，交不完时返回 false。 */
    private fun drain(): Boolean {
        val encoder = encoder ?: return true
        while (true) {
            if (!pending) {
                encoded.clear()
                val size = encoder.encode(encoded)
                if (size == 0) return true
                pendingTimeUs = nextFrameTimeUs()
                encodedFrames++
                if (size < 0) continue
                encoded.limit(size)
                pending = true
            }
            if (!super.handleBuffer(encoded, pendingTimeUs, 1)) return false
            pending = false
        }
    }

    /** 下一帧开头的时间：最后交进去的声音的结尾，往前减掉还没编的那些，再减掉编码器自己的延迟。 */
    private fun nextFrameTimeUs(): Long {
        val position = encodedFrames * Ac3Encoder.FRAME_SAMPLES - Ac3Encoder.PRIMING_SAMPLES
        return queuedUntilUs - durationUs(queuedSamples, inputFormat.sampleRate) + durationUs(
            position,
            Ac3Encoder.SAMPLE_RATE,
        )
    }

    override fun playToEndOfStream() {
        if (output.active) {
            if (!drain()) return
            if (!finished) {
                finished = true
                encoder?.finish()
                if (!drain()) return
            }
        }
        super.playToEndOfStream()
    }

    override fun isEnded(): Boolean = !pending && super.isEnded()

    /** 编好的 AC-3 系统调不了音量，在编之前调；不用编码时由系统调。 */
    override fun setVolume(volume: Float) {
        onVolume(volume)
        super.setVolume(volume)
    }

    override fun flush() {
        discard()
        if (output.active) pipeline.flush()
        super.flush()
    }

    override fun reset() {
        stop()
        super.reset()
    }

    override fun release() {
        stop()
        super.release()
    }

    private fun stop() {
        discard()
        if (output.active) pipeline.reset()
        output.active = false
    }

    /** 编码器里留着的声音和下一段接不上，不要了；下次用时重新建。 */
    private fun discard() {
        encoder?.close()
        encoder = null
        pending = false
        finished = false
        positionKnown = false
        queuedSamples = 0
        encodedFrames = 0
    }

    private fun isSurroundPcm(format: Format): Boolean = format.sampleMimeType == MimeTypes.AUDIO_RAW &&
        format.pcmEncoding == C.ENCODING_PCM_16BIT &&
        format.channelCount in Ac3Encoder.CHANNEL_COUNTS

    private fun durationUs(samples: Long, sampleRate: Int) = samples * C.MICROS_PER_SECOND / sampleRate

    private companion object {
        const val TAG = "DolbyDigitalAudioSink"

        val AC3_FORMAT: Format = Format.Builder()
            .setSampleMimeType(MimeTypes.AUDIO_AC3)
            .setChannelCount(6)
            .setSampleRate(Ac3Encoder.SAMPLE_RATE)
            .build()
    }
}

private class FfmpegAc3Encoder(sampleRate: Int, channelCount: Int) : SurroundEncoder {
    private val encoder = Ac3Encoder(sampleRate, channelCount)
    override fun queue(pcm: ByteBuffer) = encoder.queue(pcm)
    override fun encode(output: ByteBuffer): Int = encoder.encode(output)
    override fun finish() = encoder.finish()
    override fun close() = encoder.close()
}
