package io.github.gladtbam.koi.feature.player

import io.github.gladtbam.koi.core.data.FontRulesRepository
import io.github.gladtbam.koi.core.data.PlaybackMemoryRepository
import io.github.gladtbam.koi.player.engine.FontSubstitution
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/** 放掉一个播放器时，把它播放中发现的事记下来：缺的字体、这部剧有多响。不记录的播放不写进存储。 */
internal class PlaybackRecords(
    private val fontRules: FontRulesRepository,
    private val memory: PlaybackMemoryRepository,
    /** 应用级的：退出播放页以后也要写完。 */
    private val applicationScope: CoroutineScope,
) {
    /**
     * [playing] 的播放器要放掉了，[recorded] 是这次播放记不记录。
     *
     * [fonts] 是字幕用了哪些替代字体，找不到的记下来，设置的字幕字体页里可以单独指定替代字体；
     * [loudness] 是量到的响度，同一部剧下一集、换播放器后一开始就按它调音量。
     */
    fun keep(playing: PlayingItem, recorded: Boolean, fonts: List<FontSubstitution>, loudness: Float?) {
        if (loudness != null) playing.loudness = loudness
        if (!recorded) return
        val item = playing.item
        val names = fonts.filterNot { it.partial }.map { it.requested }
        if (names.isEmpty() && loudness == null) return
        applicationScope.launch {
            if (loudness != null) memory.rememberLoudness(playing.session, playing.group, loudness)
            // 和界面语言无关的写法：记下来以后，换了界面语言也照样显示
            val title = item.seriesName?.let { "$it - ${item.name}" } ?: item.name
            if (names.isNotEmpty()) fontRules.recordMissing(playing.session.key, names, title)
        }
    }
}
