package io.github.gladtbam.koi.feature.player

import io.github.gladtbam.koi.core.data.FontRulesRepository
import io.github.gladtbam.koi.core.data.PlaybackMemoryRepository
import io.github.gladtbam.koi.core.data.SeriesSoundsRepository
import io.github.gladtbam.koi.core.model.Loudness
import io.github.gladtbam.koi.core.model.MediaItem
import io.github.gladtbam.koi.core.model.RepeatedSound
import io.github.gladtbam.koi.player.engine.FontSubstitution
import kotlin.math.min
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/** 放掉一个播放器时，把它播放中发现的事记下来：缺的字体、这部剧有多响、片头片尾的声音。不记录的播放不写进存储。 */
internal class PlaybackRecords(
    private val fontRules: FontRulesRepository,
    private val memory: PlaybackMemoryRepository,
    sounds: SeriesSoundsRepository,
    /** 应用级的：退出播放页以后也要写完。 */
    private val applicationScope: CoroutineScope,
    background: CoroutineDispatcher = Dispatchers.Default,
) {
    private val learning = SeriesSoundLearning(sounds, applicationScope, background)

    /**
     * [playing] 的播放器要放掉了，[recorded] 是这次播放记不记录。
     *
     * [fonts] 是字幕用了哪些替代字体，找不到的记下来，设置的字幕字体页里可以单独指定替代字体；
     * [loudness] 是量到的响度，换播放器后马上按它调音量；量得够久时按剧记住，下一集、下次播放时也用。
     */
    fun keep(playing: PlayingItem, recorded: Boolean, fonts: List<FontSubstitution>, loudness: Loudness?) {
        if (loudness != null) playing.loudness = loudness
        if (!recorded) return
        learning.keep(playing)
        val item = playing.item
        val names = fonts.filterNot { it.partial }.map { it.requested }
        val remembered = loudness?.takeIf { it.isTypicalOf(item) }
        if (names.isEmpty() && remembered == null) return
        applicationScope.launch {
            if (remembered != null) memory.rememberLoudness(playing.session, playing.group, remembered)
            // 和界面语言无关的写法：记下来以后，换了界面语言也照样显示
            val title = item.seriesName?.let { "$it - ${item.name}" } ?: item.name
            if (names.isNotEmpty()) fontRules.recordMissing(playing.session.key, names, title)
        }
    }

    /** 自动跳过 [playing] 里听出来的 [sound] 后又撤销了。 */
    fun doubt(playing: PlayingItem, sound: RepeatedSound) = learning.doubt(playing, sound)

    /** 量够 10 分钟或者全片的三分之一，才代表整部片子：只看了安静的开头就记下，下次会抬得太高。 */
    private fun Loudness.isTypicalOf(item: MediaItem): Boolean {
        val third = item.runTimeMillis?.let { it / 1000f / 3 } ?: ENOUGH_SECONDS
        return seconds >= min(ENOUGH_SECONDS, third)
    }

    private companion object {
        const val ENOUGH_SECONDS = 600f
    }
}
