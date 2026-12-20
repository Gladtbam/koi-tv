package io.github.gladtbam.koi.feature.player

/** 遥控器按键直接换字幕、换音轨时，换到哪一条。 */
internal object TrackCycling {

    /**
     * [selected] 之后的下一条字幕，按列表顺序，最后一条之后是关闭（null），关闭之后是第一条；选不了的跳过。
     * 没有能选的字幕时返回 [selected]。
     */
    fun nextSubtitle(options: List<SubtitleOption>, selected: Int?): Int? {
        val candidates = listOf<Int?>(null) + options.filter { it.available }.map { it.track.index }
        if (candidates.size < 2) return selected
        return candidates[(candidates.indexOf(selected) + 1) % candidates.size]
    }

    /** [selected] 之后的下一条能播放的音轨；只有一条或者一条都没有时为 null。 */
    fun nextAudio(options: List<AudioOption>, selected: Int?): Int? {
        val candidates = options.filter { it.available }.map { it.track.index }
        if (candidates.size < 2) return null
        return candidates[(candidates.indexOf(selected) + 1) % candidates.size]
    }
}
