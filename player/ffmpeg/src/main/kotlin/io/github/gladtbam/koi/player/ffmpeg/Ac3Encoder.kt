package io.github.gladtbam.koi.player.ffmpeg

import androidx.media3.decoder.ffmpeg.FfmpegLibrary
import java.nio.ByteBuffer

/**
 * 用 FFmpeg 把多声道 PCM 编成 AC-3（杜比数字）：48 kHz、640 kbps、5.1 声道（输入是 5.0 时为 5.0，7.1 的侧环绕并进后环绕）。
 *
 * 用法：[queue] 交一段 PCM，反复调用 [encode] 取编好的帧，直到返回 0；全部交完后 [finish] 再取一次。
 * 只在一个线程上用。
 *
 * @param channelCount 输入的声道数，5 到 8。
 * @throws IllegalStateException FFmpeg 加载失败或编码器建不起来。
 */
class Ac3Encoder(sampleRate: Int, channelCount: Int) : AutoCloseable {
    private var handle = 0L

    init {
        check(FfmpegLibrary.isAvailable()) { "Failed to load the FFmpeg library" }
        handle = nativeCreate(sampleRate, channelCount)
        check(handle != 0L) { "Failed to create the AC-3 encoder" }
    }

    /** 交一段交错排列的 16 位 PCM，全部收下。[pcm] 要是直接缓冲区。上一段编出来的帧要先取完。 */
    fun queue(pcm: ByteBuffer) {
        require(pcm.isDirect)
        nativeQueue(handle, pcm, pcm.position(), pcm.remaining())
        pcm.position(pcm.limit())
    }

    /** 编一帧，从头写进 [output]（直接缓冲区，至少 [MAX_FRAME_BYTES]），返回字节数；采样不够一帧时返回 0，出错时返回负数。 */
    fun encode(output: ByteBuffer): Int = nativeEncode(handle, output, output.capacity())

    /** 后面没有了，不够一帧的用静音补满。 */
    fun finish() = nativeFinish(handle)

    override fun close() {
        if (handle != 0L) nativeRelease(handle)
        handle = 0
    }

    private external fun nativeCreate(sampleRate: Int, channelCount: Int): Long
    private external fun nativeQueue(handle: Long, pcm: ByteBuffer, offset: Int, size: Int)
    private external fun nativeEncode(handle: Long, output: ByteBuffer, capacity: Int): Int
    private external fun nativeFinish(handle: Long)
    private external fun nativeRelease(handle: Long)

    companion object {
        /** 编出来的采样率。 */
        const val SAMPLE_RATE = 48_000

        /** 每帧每个声道的采样数。 */
        const val FRAME_SAMPLES = 1536

        /** 编码器自己多出来的采样数：第 n 帧的声音比交进去的第 n 段晚这么多。 */
        const val PRIMING_SAMPLES = 256

        const val MAX_FRAME_BYTES = 4096

        /** 能编的声道数。 */
        val CHANNEL_COUNTS = 5..8
    }
}
