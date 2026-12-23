package io.github.gladtbam.koi.player.engine

import androidx.annotation.OptIn
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import io.github.gladtbam.koi.core.model.AudioPassthrough
import io.github.gladtbam.koi.core.model.PassthroughFormat

/** 设置让不让 [mimeType] 这种音频直通。 */
internal fun AudioPassthrough.allowsMimeType(mimeType: String?): Boolean = allows(passthroughFormat(mimeType))

@OptIn(UnstableApi::class)
private fun passthroughFormat(mimeType: String?): PassthroughFormat? = when (mimeType) {
    MimeTypes.AUDIO_AC3 -> PassthroughFormat.AC3
    MimeTypes.AUDIO_E_AC3, MimeTypes.AUDIO_E_AC3_JOC -> PassthroughFormat.E_AC3
    MimeTypes.AUDIO_DTS, MimeTypes.AUDIO_DTS_EXPRESS -> PassthroughFormat.DTS
    MimeTypes.AUDIO_DTS_HD, MimeTypes.AUDIO_DTS_X -> PassthroughFormat.DTS_HD
    MimeTypes.AUDIO_TRUEHD -> PassthroughFormat.TRUEHD
    else -> null
}
