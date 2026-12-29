package io.github.gladtbam.koi.player.engine

import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import org.junit.Assert.assertEquals
import org.junit.Test

class FlacInputSizeTest {

    /** MKV 里 FLAC 的初始化数据：fLaC、块头、STREAMINFO，后面可能还有别的块。 */
    private fun codecPrivate(
        maxBlockSize: Int = 4096,
        maxFrameSize: Int,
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

    private fun flacFormat(data: ByteArray) =
        Format.Builder().setSampleMimeType(MimeTypes.AUDIO_FLAC).setInitializationData(listOf(data)).build()

    @Test
    fun `uses the max frame size from STREAMINFO`() {
        // 虫师 S1E24 的 FLAC 5.1、24 位
        assertEquals(52546, FlacInputSize.of(flacFormat(codecPrivate(maxFrameSize = 52546))))
        // 机动战舰 S1E1 的 FLAC 5.1、16 位
        assertEquals(32909, FlacInputSize.of(flacFormat(codecPrivate(maxFrameSize = 32909, bitsPerSample = 16))))
    }

    @Test
    fun `falls back to an uncompressed frame when the max frame size is unknown`() {
        // 4096 个采样 × 6 声道 × 25 位 = 76800 字节，加上帧头等
        assertEquals(76864, FlacInputSize.of(flacFormat(codecPrivate(maxFrameSize = 0))))
        assertEquals(
            4608 * 2 * 17 / 8 + 64,
            FlacInputSize.of(
                flacFormat(codecPrivate(maxBlockSize = 4608, maxFrameSize = 0, channels = 2, bitsPerSample = 16)),
            ),
        )
    }

    @Test
    fun `ignores data that is not a FLAC stream header`() {
        val valid = codecPrivate(maxFrameSize = 52546)
        assertEquals(Format.NO_VALUE, FlacInputSize.fromInitializationData(valid.copyOfRange(0, 20)))
        assertEquals(
            Format.NO_VALUE,
            FlacInputSize.fromInitializationData(byteArrayOf(0) + valid.copyOfRange(1, valid.size)),
        )
        assertEquals(
            Format.NO_VALUE,
            FlacInputSize.fromInitializationData(codecPrivate(maxFrameSize = 52546, blockType = 4)),
        )
        // 最后一块的标志位不影响
        assertEquals(52546, FlacInputSize.fromInitializationData(codecPrivate(maxFrameSize = 52546, blockType = 0x80)))
    }

    @Test
    fun `only applies to FLAC`() {
        val aac = Format.Builder()
            .setSampleMimeType(MimeTypes.AUDIO_AAC)
            .setInitializationData(listOf(codecPrivate(maxFrameSize = 52546)))
            .build()
        assertEquals(Format.NO_VALUE, FlacInputSize.of(aac))
        assertEquals(
            Format.NO_VALUE,
            FlacInputSize.of(Format.Builder().setSampleMimeType(MimeTypes.AUDIO_FLAC).build()),
        )
    }
}
