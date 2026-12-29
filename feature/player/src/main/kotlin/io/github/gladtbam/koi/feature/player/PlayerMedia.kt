package io.github.gladtbam.koi.feature.player

import androidx.core.net.toUri
import androidx.media3.common.C
import androidx.media3.common.MediaItem as Media3Item
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Tracks
import androidx.media3.datasource.HttpDataSource
import io.github.gladtbam.koi.core.data.subtitles.LocalSubtitle
import io.github.gladtbam.koi.core.data.subtitles.LocalSubtitles
import io.github.gladtbam.koi.core.model.MediaItem
import io.github.gladtbam.koi.core.model.PlayMethod
import io.github.gladtbam.koi.core.model.PlaybackSource
import io.github.gladtbam.koi.player.engine.TrackMatcher
import io.github.gladtbam.koi.player.engine.mimeType
import java.util.Locale

private const val HTTP_UNAUTHORIZED = 401

/** 交给播放器的条目，外挂字幕和从手机传来的字幕 [local] 都带上。 */
internal fun PlaybackSource.toMedia3Item(itemId: String, local: List<LocalSubtitle>): Media3Item {
    // 传来的字幕由这里加，服务器按版本列出的不算
    val files = externalSubtitles.filterNot { LocalSubtitles.isLocal(it.index) } + local.map { it.toExternal() }
    val subtitles = files.mapNotNull { subtitle ->
        val mimeType = subtitle.mimeType() ?: return@mapNotNull null
        Media3Item.SubtitleConfiguration.Builder(subtitle.url.toUri())
            .setId(TrackMatcher.externalSubtitleId(subtitle.index))
            .setMimeType(mimeType)
            .setLanguage(subtitle.language)
            .setLabel(subtitle.title)
            .build()
    }
    return Media3Item.Builder()
        .setMediaId(itemId)
        .setUri(url)
        // 服务器转码出来的是 HLS 流
        .setMimeType(if (method == PlayMethod.DIRECT_PLAY) null else MimeTypes.APPLICATION_M3U8)
        .setSubtitleConfigurations(subtitles)
        .build()
}

/** 文件里有视频，但没有一条设备能解。 */
internal fun Tracks.hasOnlyUnsupportedVideo(): Boolean {
    val video = groups.filter { it.type == C.TRACK_TYPE_VIDEO }
    // 码流标的 level 高过解码器报告的不算：Media3 照样会用它，多半也能解
    return video.isNotEmpty() && video.none { it.isSupported(/* allowExceedsCapabilities = */ true) }
}

/** 视频地址返回了 401。 */
internal fun PlaybackException.isUnauthorized(): Boolean = generateSequence<Throwable>(this) { it.cause }
    .any { it is HttpDataSource.InvalidResponseCodeException && it.responseCode == HTTP_UNAUTHORIZED }

/** 上传网页上写的片名。和界面语言无关：看网页的是手机，语言跟着手机的浏览器走。 */
internal fun uploadTitle(item: MediaItem): String {
    val series = item.seriesName ?: return item.name
    val season = item.seasonNumber
    val episodes = item.episodeNumbers
    val code = if (season != null && episodes != null) {
        listOf(episodes.first, episodes.last).distinct().joinToString(
            "-",
            prefix = String.format(Locale.ROOT, "S%02d", season),
        ) {
            String.format(Locale.ROOT, "E%02d", it)
        }
    } else {
        null
    }
    return listOfNotNull(series, code, item.name).joinToString(" ")
}
