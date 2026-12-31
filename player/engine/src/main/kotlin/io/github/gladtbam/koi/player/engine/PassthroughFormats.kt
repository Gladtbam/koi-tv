package io.github.gladtbam.koi.player.engine

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import io.github.gladtbam.koi.core.model.AudioPassthrough
import io.github.gladtbam.koi.core.model.PassthroughFormat

/** 设置让不让 [mimeType] 这种音频直通。 */
internal fun AudioPassthrough.allowsMimeType(mimeType: String?): Boolean = allows(passthroughFormat(mimeType))

/**
 * 设备报告的格式 [encodings]（和 AudioFormat 的值相同）里有没有 [mimeType] 这种压缩音频能直通的。
 * 空的是设备没说，当作有；不是压缩音频的不管。
 */
internal fun passesThrough(mimeType: String?, encodings: IntArray): Boolean {
    val needed = passthroughFormat(mimeType)?.let(::encodingsOf) ?: return true
    return encodings.isEmpty() || encodings.any { it in needed }
}

/** DTS-HD 送不了时可以只送里面的 DTS。 */
@OptIn(UnstableApi::class)
private fun encodingsOf(format: PassthroughFormat): Set<Int> = when (format) {
    PassthroughFormat.AC3 -> setOf(C.ENCODING_AC3)
    PassthroughFormat.E_AC3 -> setOf(C.ENCODING_E_AC3, C.ENCODING_E_AC3_JOC)
    PassthroughFormat.DTS -> setOf(C.ENCODING_DTS, C.ENCODING_DTS_HD)
    PassthroughFormat.DTS_HD -> setOf(C.ENCODING_DTS_HD, C.ENCODING_DTS_UHD_P2, C.ENCODING_DTS)
    PassthroughFormat.TRUEHD -> setOf(C.ENCODING_DOLBY_TRUEHD)
}

@OptIn(UnstableApi::class)
private fun passthroughFormat(mimeType: String?): PassthroughFormat? = when (mimeType) {
    MimeTypes.AUDIO_AC3 -> PassthroughFormat.AC3
    MimeTypes.AUDIO_E_AC3, MimeTypes.AUDIO_E_AC3_JOC -> PassthroughFormat.E_AC3
    MimeTypes.AUDIO_DTS, MimeTypes.AUDIO_DTS_EXPRESS -> PassthroughFormat.DTS
    MimeTypes.AUDIO_DTS_HD, MimeTypes.AUDIO_DTS_X -> PassthroughFormat.DTS_HD
    MimeTypes.AUDIO_TRUEHD -> PassthroughFormat.TRUEHD
    else -> null
}
