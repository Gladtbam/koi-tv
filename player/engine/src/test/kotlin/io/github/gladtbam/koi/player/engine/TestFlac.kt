package io.github.gladtbam.koi.player.engine

import androidx.media3.common.Format
import androidx.media3.common.MimeTypes

/** MKV 里 FLAC 的初始化数据：fLaC、块头、STREAMINFO，后面可能还有别的块。 */
internal fun flacCodecPrivate(
    maxBlockSize: Int = 4096,
    maxFrameSize: Int = 52546,
    channels: Int = 6,
    bitsPerSample: Int = 24,
    blockType: Int = 0,
): ByteArray {
    val bits = StringBuilder()
    fun put(value: Long, width: Int) = bits.append(value.toString(2).padStart(width, '0'))
    put(4096, 16) // 最小块大小
    put(maxBlockSize.toLong(), 16)
    put(32, 24) // 最小帧大小
    put(maxFrameSize.toLong(), 24)
    put(48000, 20)
    put((channels - 1).toLong(), 3)
    put((bitsPerSample - 1).toLong(), 5)
    put(0, 36) // 总采样数
    val streamInfo = ByteArray(34)
    for (i in 0 until bits.length / 8) {
        streamInfo[i] = bits.substring(i * 8, i * 8 + 8).toInt(2).toByte()
    }
    val header = byteArrayOf(blockType.toByte(), 0, 0, 34)
    // 后面跟一个 VORBIS_COMMENT 块，和真实文件一样
    val extra = byteArrayOf(0x84.toByte(), 0, 0, 0)
    return "fLaC".toByteArray() + header + streamInfo + extra
}

internal fun flacFormat(data: ByteArray) =
    Format.Builder().setSampleMimeType(MimeTypes.AUDIO_FLAC).setInitializationData(listOf(data)).build()
