package io.github.gladtbam.koi.player.engine

import androidx.media3.common.C
import androidx.media3.common.ColorInfo
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class HdrPictureTest {

    private var converting = false
    private var changes = 0
    private val picture = HdrPicture { converting }.apply { onChanged = { changes++ } }

    private fun format(transfer: Int?, mimeType: String = MimeTypes.VIDEO_H265): Format =
        Format.Builder().setSampleMimeType(mimeType)
            .setColorInfo(transfer?.let { ColorInfo.Builder().setColorTransfer(it).build() })
            .build()

    @Test
    fun `HDR10、HLG 和杜比视界是 HDR，普通的和没写明的不是`() {
        assertEquals("HDR10", format(C.COLOR_TRANSFER_ST2084).hdrName())
        assertEquals("HLG", format(C.COLOR_TRANSFER_HLG).hdrName())
        assertEquals("Dolby Vision", format(null, MimeTypes.VIDEO_DOLBY_VISION).hdrName())
        assertNull(format(C.COLOR_TRANSFER_SDR).hdrName())
        assertNull(format(null).hdrName())
    }

    @Test
    fun `画面变成 HDR、换回普通的时候都说一声，没变时不说`() {
        picture.onFormat(format(C.COLOR_TRANSFER_SDR))
        assertEquals(false to 0, picture.shown.value to changes)
        picture.onFormat(format(C.COLOR_TRANSFER_ST2084))
        picture.onDecoder()
        assertEquals(true to 1, picture.shown.value to changes)
        picture.onFormat(format(C.COLOR_TRANSFER_SDR))
        assertEquals(false to 2, picture.shown.value to changes)
    }

    @Test
    fun `解码器转成 SDR 以后不算 HDR`() {
        picture.onFormat(format(C.COLOR_TRANSFER_ST2084))
        // 先知道格式，再创建解码器
        converting = true
        picture.onDecoder()
        assertEquals(false, picture.shown.value)
    }
}
