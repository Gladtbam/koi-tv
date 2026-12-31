package io.github.gladtbam.koi.player.engine

import androidx.media3.common.Format
import androidx.media3.extractor.FlacStreamMetadata

/** FLAC 开头的 STREAMINFO：一帧最多多大、采样几位等，在初始化数据里。 */
internal object FlacStreamInfo {

    /** FLAC 数据开头的 "fLaC"，后面是 4 字节的块头，再后面是 STREAMINFO。 */
    private val STREAM_MARKER = byteArrayOf(0x66, 0x4c, 0x61, 0x43)
    private const val BLOCK_HEADER_SIZE = 4
    private const val STREAM_INFO_SIZE = 34
    private const val STREAM_INFO_BLOCK_TYPE = 0

    fun of(format: Format): FlacStreamMetadata? = format.initializationData.firstOrNull()?.let(::read)

    /** 不是 FLAC 的初始化数据，或者不完整时返回 null。 */
    fun read(data: ByteArray): FlacStreamMetadata? {
        val offset = STREAM_MARKER.size + BLOCK_HEADER_SIZE
        if (data.size < offset + STREAM_INFO_SIZE) return null
        if (!data.copyOfRange(0, STREAM_MARKER.size).contentEquals(STREAM_MARKER)) return null
        // 块头第一个字节的低 7 位是块类型，第一块必须是 STREAMINFO
        if (data[STREAM_MARKER.size].toInt() and 0x7f != STREAM_INFO_BLOCK_TYPE) return null
        return FlacStreamMetadata(data, offset)
    }
}
