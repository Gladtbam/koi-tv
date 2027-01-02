package io.github.gladtbam.koi.server.common

import io.github.gladtbam.koi.core.model.ExternalSubtitle
import io.github.gladtbam.koi.core.model.FontAttachment
import io.github.gladtbam.koi.core.model.MediaVersion

/**
 * [version] 的字幕文件，地址在 [videoPath] 下面。请求原格式，服务器原样返回文件，ASS 的样式和字体段都保留；
 * [nameOf] 是服务器怎么称呼这种格式。
 * 片子里的字幕（[includeEmbedded]）服务器会先从文件里取出来，第一次请求要等它读完整个文件。
 */
fun subtitleFiles(
    videoPath: String,
    version: MediaVersion,
    includeEmbedded: Boolean,
    nameOf: (format: String) -> String = { it },
): List<ExternalSubtitle> = version.subtitleTracks
    .filter { includeEmbedded || it.isExternal }
    .mapNotNull { track ->
        val format = externalSubtitleFormat(track.codec) ?: return@mapNotNull null
        ExternalSubtitle(
            index = track.index,
            url = "$videoPath/Subtitles/${track.index}/Stream.${nameOf(format)}",
            format = format,
            language = track.language,
            title = track.title,
        )
    }

/** 转码时要另外取的字体，只在有 ASS 字幕时才要；[urlOf] 是第几个附件的地址。 */
fun fontsForAss(version: MediaVersion, urlOf: (index: Int) -> String): List<FontAttachment> {
    if (version.subtitleTracks.none { externalSubtitleFormat(it.codec) in ASS_FORMATS }) return emptyList()
    return version.attachments.filter { it.isFont }.map {
        FontAttachment(url = urlOf(it.index), fileName = it.fileName)
    }
}

private val ASS_FORMATS = setOf("ass", "ssa")
