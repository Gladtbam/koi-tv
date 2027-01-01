package io.github.gladtbam.koi.feature.player

import io.github.gladtbam.koi.core.data.SubtitleTrackTraits
import io.github.gladtbam.koi.core.data.TrackPreference
import io.github.gladtbam.koi.core.data.closestIn
import io.github.gladtbam.koi.core.data.subtitles.LocalSubtitles
import io.github.gladtbam.koi.core.data.traits
import io.github.gladtbam.koi.core.model.SubtitleTrack

/**
 * 关掉了的字幕，用一个键再打开时恢复。同一个文件里认得出是哪条，换了一集、重新播放时找最像的。
 * 从手机传来的只有这一集有，另外记着，不影响这部剧的。
 */
internal class HiddenSubtitles {
    private class Hidden(val traits: SubtitleTrackTraits, val track: SubtitleTrack? = null) {
        fun findIn(tracks: List<SubtitleTrack>) = tracks.firstOrNull { it == track } ?: traits.closestIn(tracks)
    }

    private class Shown(val primary: SubtitleTrack, val secondary: SubtitleTrack?)

    private var group: String? = null
    private var primary: Hidden? = null
    private var secondary: Hidden? = null

    /** 关掉的是从手机传来的那条。 */
    private var local: Shown? = null

    /**
     * 开始播 [group]（一部剧或一部电影）里的一集，[remembered] 是为它记下的，没关着也用：这一次可能是手机点播时要求不显示字幕。
     */
    fun begin(group: String, remembered: TrackPreference?) {
        if (group != this.group) {
            primary = null
            secondary = null
            local = null
        }
        this.group = group
        val subtitle = remembered?.subtitle ?: return
        // 一样的不换：还是同一个文件时，认得出是哪条更准
        if (primary?.traits != subtitle) primary = Hidden(subtitle)
        if (secondary?.traits !=
            remembered.secondarySubtitle
        ) {
            secondary = remembered.secondarySubtitle?.let { Hidden(it) }
        }
    }

    /** 关掉了 [primary] 和同时显示的第二条 [secondary]。 */
    fun hide(primary: SubtitleTrack, secondary: SubtitleTrack? = null) {
        local = Shown(primary, secondary).takeIf { LocalSubtitles.isLocal(primary.index) }
        if (local != null) return
        this.primary = Hidden(primary.traits(), primary)
        this.secondary = secondary?.let { Hidden(it.traits(), it) }
    }

    /** 只有一条字幕的播放页上按一下以后显示哪条：显示着时是 null（关掉），关着时是刚才的。 */
    fun next(status: PlaybackStatus): Int? =
        if (status.selectedSubtitle == null) restored(status.subtitleOptions).firstOrNull() else null

    /** 该恢复 [options] 里的哪几条，按顺序；没有关掉过、或者这一集里没有时是列表里的第一条。都不能用时是空的。 */
    fun restored(options: List<SubtitleOption>): List<Int> {
        val tracks = options.filter { it.available }.map { it.track }
        local?.takeIf { it.primary in tracks }?.let { shown ->
            return listOfNotNull(shown.primary, shown.secondary?.takeIf { it in tracks }).map { it.index }
        }
        val first = primary?.findIn(tracks) ?: return tracks.take(1).map { it.index }
        return listOfNotNull(first, secondary?.findIn(tracks - first)).map { it.index }
    }
}
