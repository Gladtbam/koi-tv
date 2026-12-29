package io.github.gladtbam.koi.feature.player.cast

import androidx.annotation.OptIn
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.util.UnstableApi

/**
 * 投来的视频是 HLS 还是普通文件。手机说的类型常常不对，地址也不一定带扩展名，所以先猜，猜错了换另一种再试一次。
 */
internal object CastFormat {
    private val HLS_MIME_TYPES = setOf(
        "application/vnd.apple.mpegurl",
        "application/x-mpegurl",
        "application/mpegurl",
        "audio/mpegurl",
        "audio/x-mpegurl",
        "video/x-mpegurl",
        "video/m3u8",
    )

    fun isHls(url: String, mimeType: String?): Boolean =
        url.contains(".m3u8", ignoreCase = true) || mimeType?.lowercase() in HLS_MIME_TYPES

    /**
     * 交给播放器的类型。普通文件也要写一个：不写时 Media3 按扩展名猜，遇到 `.mpd` 这类 Koi 没带的格式会直接抛异常；
     * 写了以后按文件内容认，认不出时照常报错。
     */
    @OptIn(UnstableApi::class)
    fun mimeType(hls: Boolean): String = if (hls) MimeTypes.APPLICATION_M3U8 else MimeTypes.VIDEO_UNKNOWN

    /** 按 [hls] 读时出的 [errorCode] 像是猜错了。 */
    fun guessedWrong(hls: Boolean, errorCode: Int): Boolean = errorCode == if (hls) {
        PlaybackException.ERROR_CODE_PARSING_MANIFEST_MALFORMED
    } else {
        PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED
    }
}
