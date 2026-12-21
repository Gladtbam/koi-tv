package io.github.gladtbam.koi.feature.player

import io.github.gladtbam.koi.core.data.traits
import io.github.gladtbam.koi.core.model.MediaVersion
import io.github.gladtbam.koi.core.model.RemoteSubtitle
import io.github.gladtbam.koi.core.model.ServerError
import io.github.gladtbam.koi.core.model.SubtitleTrack
import java.util.Locale

/**
 * 在线搜索字幕的面板：搜的哪种语言、搜到了什么、下载到哪一步了。
 * 换一集时清掉；下载好、换上新字幕后也清掉，播放页提示一下。
 */
data class RemoteSubtitleSearch(
    /** 搜索的语言，三个字母的代码，见 [SubtitleSearchLanguages]。 */
    val language: String,
    val phase: RemoteSubtitlePhase,
    /** 搜到的字幕，按文件匹配的排在前面。 */
    val results: List<RemoteSubtitle> = emptyList(),
)

sealed interface RemoteSubtitlePhase {
    data object Searching : RemoteSubtitlePhase

    /** 搜完了，[RemoteSubtitleSearch.results] 可能为空。 */
    data object Done : RemoteSubtitlePhase

    data class SearchFailed(val error: ServerError) : RemoteSubtitlePhase

    /** 服务器正在下载 [subtitle]。 */
    data class Downloading(val subtitle: RemoteSubtitle) : RemoteSubtitlePhase

    /** 服务器存好了，等它刷新条目、新字幕出现在条目里。 */
    data class Waiting(val subtitle: RemoteSubtitle) : RemoteSubtitlePhase

    data class DownloadFailed(val error: ServerError) : RemoteSubtitlePhase

    /** 下载了，但等了一阵条目里还没有新字幕。 */
    data object NotAppeared : RemoteSubtitlePhase

    /** 下载了，但换上新字幕时出错（比如要重新请服务器转码时被拒）。 */
    data class SwitchFailed(val error: ServerError) : RemoteSubtitlePhase

    /** 正在下载或等服务器处理，这时不能再选别的。 */
    val busy: Boolean get() = this is Searching || this is Downloading || this is Waiting
}

/**
 * 能搜的语言。服务器（和字幕插件）用 ISO 639-2 的三个字母代码，中文、法语、德语用的是 B 代码（chi、fre、ger），
 * 和 Jellyfin、Emby 网页版字幕搜索里的一样。
 */
internal object SubtitleSearchLanguages {
    /** 三个字母的代码 → 显示名称用的 BCP 47 语言标签。 */
    private val languages = linkedMapOf(
        "chi" to "zh",
        "eng" to "en",
        "jpn" to "ja",
        "kor" to "ko",
        "fre" to "fr",
        "ger" to "de",
        "spa" to "es",
        "por" to "pt",
        "ita" to "it",
        "rus" to "ru",
        "tha" to "th",
        "vie" to "vi",
    )

    val codes: List<String> get() = languages.keys.toList()

    /** 默认按界面语言搜，界面语言不在列表里时搜英文。 */
    fun default(locale: Locale): String =
        languages.entries.firstOrNull { it.value == locale.language }?.key ?: "eng"

    /** 用 [display] 这种语言显示 [code] 的名称，比如界面是中文时 jpn 显示为“日语”。 */
    fun name(code: String, display: Locale): String {
        val tag = languages[code] ?: return code
        return Locale.forLanguageTag(tag).getDisplayLanguage(display)
            .replaceFirstChar { if (it.isLowerCase()) it.titlecase(display) else it.toString() }
            .ifEmpty { code }
    }
}

/** 按文件哈希认出来的排在前面，其余保持服务器给的顺序。 */
internal fun List<RemoteSubtitle>.sortedForDisplay(): List<RemoteSubtitle> = sortedByDescending { it.hashMatch }

/**
 * 服务器下载字幕后重新读到的 [after] 里新多出来的那条字幕：服务器告诉了序号（Emby）且确有这条时就用它；
 * 否则把字幕按特征（语言、标题、格式等）分组和 [before] 比，哪组多了几条，多出来的就是新的。
 * 同一组里优先取序号原来没有的（外挂字幕的序号可能因为多了一条而整体变动，所以不只看序号），
 * 有几条新的时取外挂的、靠后的。找不到时返回 null，可能服务器还没处理完。
 */
internal fun downloadedSubtitle(before: MediaVersion, after: MediaVersion, newIndex: Int?): SubtitleTrack? {
    newIndex?.let { index -> after.subtitleTracks.firstOrNull { it.index == index }?.let { return it } }
    val beforeGroups = before.subtitleTracks.groupBy { it.traits() }
    val added = after.subtitleTracks.groupBy { it.traits() }.flatMap { (traits, group) ->
        val old = beforeGroups[traits].orEmpty()
        val extra = group.size - old.size
        if (extra <= 0) return@flatMap emptyList()
        val oldIndices = old.map { it.index }.toSet()
        val fresh = group.filter { it.index !in oldIndices }
        (if (fresh.size >= extra) fresh else group).takeLast(extra)
    }.sortedBy { it.index }
    return added.lastOrNull { it.isExternal } ?: added.lastOrNull()
}
