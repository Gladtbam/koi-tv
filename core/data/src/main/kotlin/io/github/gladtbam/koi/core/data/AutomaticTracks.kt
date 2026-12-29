package io.github.gladtbam.koi.core.data

import io.github.gladtbam.koi.core.data.subtitles.withLocalSubtitles
import io.github.gladtbam.koi.core.model.MediaVersion

/**
 * 没有另外指定时播哪条音轨、哪条字幕：依次看为这部剧选过的 [preferences]、[settings] 里的首选语言、服务器的默认选择。
 * 详情页显示的和实际播的都从这里来，两边才会一样。
 *
 * [localSubtitle] 是从手机传给这一集的字幕里，上次用着的那条；传来的其他几条不自动选。
 */
class AutomaticTracks(
    private val preferences: List<TrackPreference> = emptyList(),
    private val settings: PlaybackSettings = PlaybackSettings(),
    private val localSubtitle: Int? = null,
) {
    fun audio(version: MediaVersion): Int? = version.preferredAudio(preferences, settings.languages)

    /** 播 [audioIndex] 这条音轨时的字幕，null 表示不显示。 */
    fun subtitle(version: MediaVersion, audioIndex: Int?): Int? = localSubtitle ?: fileSubtitle(version, audioIndex)

    /** 同 [subtitle]，只看片子自己的，不算传来的。 */
    fun fileSubtitle(version: MediaVersion, audioIndex: Int?): Int? {
        val keywords = SubtitleKeywords(settings.subtitleKeywords)
        return version.withLocalSubtitles(emptyList())
            .preferredSubtitle(preferences, settings.languages, audioIndex, keywords)
    }
}
