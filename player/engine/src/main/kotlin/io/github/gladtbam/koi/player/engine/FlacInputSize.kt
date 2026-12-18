package io.github.gladtbam.koi.player.engine

import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.extractor.FlacStreamMetadata

/**
 * FLAC 一帧最大有多少字节，用来给设备的 FLAC 解码器配置输入缓冲区。
 *
 * Media3 解析 FLAC 文件时会把 STREAMINFO 里的最大帧大小填进 [Format.maxInputSize]，解析 MKV、MP4 里的
 * FLAC 时却不填，设备解码器就用默认的输入缓冲区（常见的是 32 KB）。多声道、24 位的 FLAC 一帧经常比这大
 * （虫师 S1E24 的 5.1 声道最大 52546 字节），塞不进去时 Media3 会跳过这一帧并重置解码器，接着播放就出错。
 */
internal object FlacInputSize {

    /** FLAC 数据开头的 "fLaC"，后面是 4 字节的块头，再后面是 STREAMINFO。 */
    private val STREAM_MARKER = byteArrayOf(0x66, 0x4c, 0x61, 0x43)
    private const val BLOCK_HEADER_SIZE = 4
    private const val STREAM_INFO_SIZE = 34
    private const val STREAM_INFO_BLOCK_TYPE = 0

    // 帧头最多 16 字节，每个子帧头最多 2 字节（8 个声道），帧尾 CRC 2 字节，留足余量
    private const val FRAME_OVERHEAD_BYTES = 64

    /** [format] 是 FLAC 且能从初始化数据里读出 STREAMINFO 时，返回一帧的最大字节数，否则返回 [Format.NO_VALUE]。 */
    fun of(format: Format): Int {
        if (format.sampleMimeType != MimeTypes.AUDIO_FLAC) return Format.NO_VALUE
        val data = format.initializationData.firstOrNull() ?: return Format.NO_VALUE
        return fromInitializationData(data)
    }

    fun fromInitializationData(data: ByteArray): Int {
        val streamInfoOffset = STREAM_MARKER.size + BLOCK_HEADER_SIZE
        if (data.size < streamInfoOffset + STREAM_INFO_SIZE) return Format.NO_VALUE
        if (!data.copyOfRange(0, STREAM_MARKER.size).contentEquals(STREAM_MARKER)) return Format.NO_VALUE
        // 块头第一个字节的低 7 位是块类型，第一块必须是 STREAMINFO
        if (data[STREAM_MARKER.size].toInt() and 0x7f != STREAM_INFO_BLOCK_TYPE) return Format.NO_VALUE
        val info = FlacStreamMetadata(data, streamInfoOffset)
        if (info.maxFrameSize > 0) return info.maxFrameSize
        // 编码器没写最大帧大小时按最坏情况算：整帧不压缩原样存放，侧声道多 1 位
        if (info.maxBlockSizeSamples <= 0) return Format.NO_VALUE
        val bits = info.maxBlockSizeSamples.toLong() * info.channels * (info.bitsPerSample + 1)
        return ((bits + 7) / 8 + FRAME_OVERHEAD_BYTES).toInt()
    }
}
