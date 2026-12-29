package io.github.gladtbam.koi.player.engine

import androidx.media3.common.C
import androidx.media3.common.ColorInfo
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import io.github.gladtbam.koi.core.model.HdrVideoMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HdrOutputTest {

    private fun choose(
        mode: HdrVideoMode,
        display: Boolean = false,
        decoder: Boolean = false,
        server: Boolean = false,
    ) = HdrOutput.choose(mode, displaySupportsHdr = display, decoderConverts = decoder, serverAllowed = server)

    @Test
    fun `自动时只在电视不支持 HDR、解码器又能转时在本机转，不麻烦服务器`() {
        assertEquals(HdrOutput.SDR_ON_DEVICE, choose(HdrVideoMode.AUTO, decoder = true, server = true))
        assertEquals(HdrOutput.ORIGINAL, choose(HdrVideoMode.AUTO, display = true, decoder = true, server = true))
        assertEquals(HdrOutput.ORIGINAL, choose(HdrVideoMode.AUTO, decoder = false, server = true))
    }

    @Test
    fun `不转换时始终原样播放`() {
        assertEquals(HdrOutput.ORIGINAL, choose(HdrVideoMode.ORIGINAL, decoder = true, server = true))
    }

    @Test
    fun `在本机转时不看电视，解码器不能转就交给服务器，没有权限时原样播放`() {
        assertEquals(
            HdrOutput.SDR_ON_DEVICE,
            choose(HdrVideoMode.SDR_ON_DEVICE, display = true, decoder = true, server = true),
        )
        assertEquals(HdrOutput.SDR_ON_SERVER, choose(HdrVideoMode.SDR_ON_DEVICE, server = true))
        assertEquals(HdrOutput.ORIGINAL, choose(HdrVideoMode.SDR_ON_DEVICE))
    }

    @Test
    fun `选了服务器但账号没有权限时当作自动`() {
        assertEquals(
            HdrOutput.SDR_ON_SERVER,
            choose(HdrVideoMode.SDR_ON_SERVER, display = true, decoder = true, server = true),
        )
        assertEquals(HdrOutput.SDR_ON_DEVICE, choose(HdrVideoMode.SDR_ON_SERVER, decoder = true))
        assertEquals(HdrOutput.ORIGINAL, choose(HdrVideoMode.SDR_ON_SERVER, display = true, decoder = true))
    }

    private val query = ToneMappingQuery("c2.vendor.hevc.decoder", MimeTypes.VIDEO_H265, hlg = false, uhd = true)

    @Test
    fun `每个解码器只问一次，Android 12 之前不问`() {
        var asked = 0
        val support = ToneMappingSupport(sdkInt = 31) {
            asked++
            true
        }
        assertNull(support.known(query))
        assertTrue(support.supports(query))
        assertTrue(support.supports(query))
        assertEquals(1, asked)
        assertEquals(true, support.known(query))
        support.supports(query.copy(hlg = true))
        assertEquals(2, asked)

        val old = ToneMappingSupport(sdkInt = 30) {
            asked++
            true
        }
        assertFalse(old.supports(query))
        assertEquals(2, asked)
    }

    @Test
    fun `解码器一时创建不了时当作不能转，下次再问`() {
        var busy = true
        val support = ToneMappingSupport(sdkInt = 34) { if (busy) error("busy") else true }
        assertFalse(support.supports(query))
        assertNull(support.known(query))
        busy = false
        assertTrue(support.supports(query))
    }

    @Test
    fun `解码器明确不接受时记住，不再问`() {
        var asked = 0
        val support = ToneMappingSupport(sdkInt = 34) {
            asked++
            throw IllegalArgumentException()
        }
        assertFalse(support.supports(query))
        assertFalse(support.supports(query))
        assertEquals(1, asked)
        assertEquals(false, support.known(query))
    }

    private val hdr10 = Format.Builder()
        .setSampleMimeType(MimeTypes.VIDEO_H265)
        .setWidth(3840)
        .setHeight(2160)
        .setColorInfo(
            ColorInfo.Builder().setColorSpace(C.COLOR_SPACE_BT2020).setColorTransfer(C.COLOR_TRANSFER_ST2084).build(),
        )
        .build()
    private val decoder = DecoderInfo(query.decoder, DecoderKind.HARDWARE)

    @Test
    fun `播放信息写明解码器能不能转`() {
        val answers = mapOf(query.decoder to true, "c2.other.hevc.decoder" to false)
        val support = ToneMappingSupport(sdkInt = 31) { answers.getValue(it.decoder) }
        val converter = HdrConverter(support, enabled = false)
        // 还没问过
        assertEquals(HdrConversion.UNKNOWN, converter.status(hdr10, decoder))
        support.supports(query)
        support.supports(query.copy(decoder = "c2.other.hevc.decoder"))
        assertEquals(HdrConversion.AVAILABLE, converter.status(hdr10, decoder))
        assertEquals(HdrConversion.UNSUPPORTED, converter.status(hdr10, decoder.copy(name = "c2.other.hevc.decoder")))
        assertEquals(HdrConversion.UNKNOWN, converter.status(hdr10, null))
        assertEquals(HdrConversion.UNSUPPORTED, converter.status(hdr10, DecoderInfo("ffmpegLavc", DecoderKind.FFMPEG)))
        val old = HdrConverter(ToneMappingSupport(sdkInt = 28) { true }, enabled = true)
        assertEquals(HdrConversion.SYSTEM_TOO_OLD, old.status(hdr10, decoder))
    }

    @Test
    fun `问的内容和视频一致`() {
        assertEquals(query, hdr10.toneMappingQuery(query.decoder, MimeTypes.VIDEO_H265))
        val hlg = hdr10.buildUpon().setWidth(1920).setHeight(1080)
            .setColorInfo(ColorInfo.Builder().setColorTransfer(C.COLOR_TRANSFER_HLG).build()).build()
        assertEquals(query.copy(hlg = true, uhd = false), hlg.toneMappingQuery(query.decoder, MimeTypes.VIDEO_H265))
        // 有些 1080p 视频的高是 1088
        assertFalse(isUhd(1920, 1088))
        assertTrue(isUhd(3840, 1608))
    }
}
