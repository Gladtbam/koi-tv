package io.github.gladtbam.koi.player.engine

import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import org.junit.Assert.assertEquals
import org.junit.Test

class FlacInputSizeTest {

    @Test
    fun `uses the max frame size from STREAMINFO`() {
        // 虫师 S1E24 的 FLAC 5.1、24 位
        assertEquals(52546, FlacInputSize.of(flacFormat(flacCodecPrivate(maxFrameSize = 52546))))
        // 机动战舰 S1E1 的 FLAC 5.1、16 位
        assertEquals(32909, FlacInputSize.of(flacFormat(flacCodecPrivate(maxFrameSize = 32909, bitsPerSample = 16))))
    }

    @Test
    fun `falls back to an uncompressed frame when the max frame size is unknown`() {
        // 4096 个采样 × 6 声道 × 25 位 = 76800 字节，加上帧头等
        assertEquals(76864, FlacInputSize.of(flacFormat(flacCodecPrivate(maxFrameSize = 0))))
        assertEquals(
            4608 * 2 * 17 / 8 + 64,
            FlacInputSize.of(
                flacFormat(flacCodecPrivate(maxBlockSize = 4608, maxFrameSize = 0, channels = 2, bitsPerSample = 16)),
            ),
        )
    }

    @Test
    fun `ignores data that is not a FLAC stream header`() {
        val valid = flacCodecPrivate(maxFrameSize = 52546)
        assertEquals(Format.NO_VALUE, FlacInputSize.fromInitializationData(valid.copyOfRange(0, 20)))
        assertEquals(
            Format.NO_VALUE,
            FlacInputSize.fromInitializationData(byteArrayOf(0) + valid.copyOfRange(1, valid.size)),
        )
        assertEquals(
            Format.NO_VALUE,
            FlacInputSize.fromInitializationData(flacCodecPrivate(maxFrameSize = 52546, blockType = 4)),
        )
        // 最后一块的标志位不影响
        assertEquals(
            52546,
            FlacInputSize.fromInitializationData(flacCodecPrivate(maxFrameSize = 52546, blockType = 0x80)),
        )
    }

    @Test
    fun `only applies to FLAC`() {
        val aac = Format.Builder()
            .setSampleMimeType(MimeTypes.AUDIO_AAC)
            .setInitializationData(listOf(flacCodecPrivate(maxFrameSize = 52546)))
            .build()
        assertEquals(Format.NO_VALUE, FlacInputSize.of(aac))
        assertEquals(
            Format.NO_VALUE,
            FlacInputSize.of(Format.Builder().setSampleMimeType(MimeTypes.AUDIO_FLAC).build()),
        )
    }
}
