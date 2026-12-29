package io.github.gladtbam.koi.player.engine

import androidx.media3.common.C
import androidx.media3.common.ColorInfo
import androidx.media3.common.DataReader
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.ParsableByteArray
import androidx.media3.extractor.ExtractorOutput
import androidx.media3.extractor.SeekMap
import androidx.media3.extractor.TrackOutput
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

class DolbyVisionBaseLayerTest {

    /** x265 编的 4K 10 位画面的 VPS、SPS、PPS。 */
    private val parameterSets = listOf(
        "40010c01ffff022000000300900000030000030096959409",
        "420101022000000300900000030000030096a001e020021c4d965654a4c2f016a122012080000003008000000c04",
        "4401c073c189",
    ).joinToString("") { "00000001$it" }.chunked(2).map { it.toInt(16).toByte() }.toByteArray()

    private val hdr10 = ColorInfo.Builder()
        .setColorSpace(C.COLOR_SPACE_BT2020)
        .setColorRange(C.COLOR_RANGE_LIMITED)
        .setColorTransfer(C.COLOR_TRANSFER_ST2084)
        .build()

    private fun dolbyVision(codecs: String) = Format.Builder()
        .setId("1")
        .setSampleMimeType(MimeTypes.VIDEO_DOLBY_VISION)
        .setCodecs(codecs)
        .setWidth(3840)
        .setHeight(2160)
        .setColorInfo(hdr10)
        .setInitializationData(listOf(parameterSets))
        .build()

    @Test
    fun `Profile 7 的基础层是 HDR10 的 HEVC`() {
        val base = DolbyVisionBaseLayer.of(dolbyVision("dvhe.07.06"))!!

        assertEquals(MimeTypes.VIDEO_H265, base.sampleMimeType)
        assertEquals("hvc1.2.4.L150.90", base.codecs)
        assertEquals(3840 to 2160, base.width to base.height)
        assertEquals(hdr10, base.colorInfo)
        assertSame(parameterSets, base.initializationData.single())
        assertEquals(MimeTypes.VIDEO_H265, DolbyVisionBaseLayer.of(dolbyVision("dvh1.07.06"))?.sampleMimeType)
    }

    @Test
    fun `别的 Profile 和普通视频不改`() {
        // 5 没有兼容的画面，4 和 8 由 Media3 自己退回
        for (codecs in listOf("dvhe.05.06", "dvhe.04.06", "dvhe.08.06", "dvav.09.05")) {
            assertNull(DolbyVisionBaseLayer.of(dolbyVision(codecs)))
        }
        val hevc = Format.Builder().setSampleMimeType(MimeTypes.VIDEO_H265).setCodecs("hvc1.2.4.L153.B0").build()
        assertNull(DolbyVisionBaseLayer.of(hevc))
    }

    @Test
    fun `设备放不了 Profile 7 时交给播放器的是基础层`() {
        assertEquals(MimeTypes.VIDEO_H265, delivered(dolbyVision("dvhe.07.06"), playable = false).sampleMimeType)
    }

    @Test
    fun `设备能放时原样交给播放器`() {
        val format = dolbyVision("dvhe.07.06")
        assertSame(format, delivered(format, playable = true))
    }

    @Test
    fun `别的视频不问设备`() {
        val format = dolbyVision("dvhe.08.06")
        val output = Tracks()
        DolbyVisionBaseLayer.Output(output) { throw AssertionError("不该问") }.track(1, C.TRACK_TYPE_VIDEO).format(format)
        assertSame(format, output.formats.single())
    }

    private fun delivered(format: Format, playable: Boolean): Format {
        val output = Tracks()
        DolbyVisionBaseLayer.Output(output) { playable }.track(1, C.TRACK_TYPE_VIDEO).format(format)
        return output.formats.single()
    }

    private class Tracks :
        ExtractorOutput,
        TrackOutput {
        val formats = mutableListOf<Format>()

        override fun track(id: Int, type: Int): TrackOutput = this

        override fun endTracks() = Unit

        override fun seekMap(seekMap: SeekMap) = Unit

        override fun format(format: Format) {
            formats += format
        }

        override fun sampleData(input: DataReader, length: Int, allowEndOfInput: Boolean, sampleDataPart: Int): Int =
            throw UnsupportedOperationException()

        override fun sampleData(data: ParsableByteArray, length: Int, sampleDataPart: Int) = Unit

        override fun sampleMetadata(
            timeUs: Long,
            flags: Int,
            size: Int,
            offset: Int,
            cryptoData: TrackOutput.CryptoData?,
        ) = Unit
    }
}
