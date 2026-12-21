package io.github.gladtbam.koi.core.model

/**
 * 服务器在字幕网站上搜到的一条字幕，见 [PlaybackService.searchRemoteSubtitles]。
 *
 * [id] 由服务器的字幕插件生成，下载时原样交回。[language] 是三个字母的语言代码。
 * [hashMatch] 表示字幕网站按文件的哈希认出就是这个文件（Emby 才有）。
 */
data class RemoteSubtitle(
    val id: String,
    val name: String,
    val provider: String?,
    val format: String?,
    val language: String?,
    val author: String? = null,
    val comment: String? = null,
    val downloadCount: Int? = null,
    val rating: Float? = null,
    val hashMatch: Boolean = false,
    val isForced: Boolean = false,
    val isHearingImpaired: Boolean = false,
    /** 机器翻译或 AI 翻译的字幕（Jellyfin 才有）。 */
    val machineTranslated: Boolean = false,
)
