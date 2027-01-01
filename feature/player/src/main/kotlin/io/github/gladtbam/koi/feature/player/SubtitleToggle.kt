package io.github.gladtbam.koi.feature.player

import io.github.gladtbam.koi.core.data.closestIn
import io.github.gladtbam.koi.core.data.traits
import io.github.gladtbam.koi.core.model.SubtitleTrack

/** 用一个键关掉字幕、再按恢复：记着关掉的是哪几条。放在 ViewModel 里，换播放器、换集以后还记得。 */
class SubtitleToggle {
    /** 之后显示的字幕：[primary] 为 null 是关掉；[secondary] 是同时显示的第二条。 */
    data class Shown(val primary: Int?, val secondary: Int? = null)

    private data class Hidden(val primary: SubtitleTrack, val secondary: SubtitleTrack?)

    private var hidden: Hidden? = null

    /**
     * 按了一下。[options] 是现在的字幕，按列表上的顺序（首选语言在前）；[primary]、[secondary] 是正显示的。
     *
     * 正显示着就关掉；关着时恢复刚才关掉的，换了一集时找最像的。没有用这个键关过、或者找不到时，显示列表里的第一条。
     */
    fun press(options: List<SubtitleOption>, primary: Int?, secondary: Int?): Shown {
        val tracks = options.filter { it.available }.map { it.track }
        if (primary != null) {
            options.firstOrNull { it.track.index == primary }?.let { shown ->
                hidden = Hidden(shown.track, options.firstOrNull { it.track.index == secondary }?.track)
            }
            return Shown(primary = null)
        }
        val first = hidden?.primary?.sameIn(tracks) ?: return Shown(tracks.firstOrNull()?.index)
        val second = hidden?.secondary?.sameIn(tracks - first)
        return Shown(first.index, second?.index)
    }

    private fun SubtitleTrack.sameIn(tracks: List<SubtitleTrack>): SubtitleTrack? =
        tracks.firstOrNull { it == this } ?: traits().closestIn(tracks)
}
