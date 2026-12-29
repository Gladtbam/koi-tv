package io.github.gladtbam.koi.feature.player

import io.github.gladtbam.koi.core.data.AlignedSubtitle
import io.github.gladtbam.koi.core.data.PlaybackMemoryRepository
import io.github.gladtbam.koi.core.model.SubtitleTiming
import kotlin.math.abs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** 播放中调字幕的时间：马上生效，停下来一会儿后按文件记下，下次播放照样用。 */
internal class SubtitleSync(
    private val stage: PlayerStage,
    /** 应用级的：调完马上退出播放也能存上。 */
    private val applicationScope: CoroutineScope,
    private val memory: PlaybackMemoryRepository,
) {
    /**
     * 在当前的字幕延迟上改：正数让字幕晚出现，负数让字幕早出现，最多前后各 [MAX_DELAY_MS]。
     * 校正越播越偏时算出的开头的延迟可能更多，这时从那里往回调，不一下子跳回上限。
     * 按住方向键时按键来得比界面刷新快，所以由这里按最新的值算，不用界面上显示的。
     */
    fun update(transform: (Long) -> Long) {
        val playing = stage.playing ?: return
        val delay = playing.subtitleTiming.delayMillis
        val limit = maxOf(MAX_DELAY_MS, abs(delay))
        val value = transform(delay).coerceIn(-limit, limit)
        if (value == delay) return
        playing.subtitleTimedByHand = true
        change(playing, playing.subtitleTiming.copy(delayMillis = value))
    }

    /**
     * 字幕越播越偏时校正：在前面把字幕调准后按一次，往后播一段再调准后按一次，由两处算出快慢，这部剧以后都用它。
     * 离第一处还太近时改用这里作为第一处；已经校正过时取消校正。[position] 是视频播到哪。
     */
    fun alignByHand(position: Long) {
        val playing = stage.playing ?: return
        val timing = playing.subtitleTiming
        val here = SubtitleTiming.Aligned(position, timing.delayMillis)
        val fit = playing.alignedSubtitles?.let { SubtitleTiming.fit(it, here) }
        playing.alignedSubtitles = here.takeIf { timing.driftPpm == 0 && fit == null }
        val alignment = when {
            timing.driftPpm != 0 -> SubtitleAlignment.None
            fit == null -> SubtitleAlignment.First(position)
            fit is SubtitleTiming.Fit.Drift -> SubtitleAlignment.None
            fit == SubtitleTiming.Fit.Same -> SubtitleAlignment.Same
            else -> SubtitleAlignment.TooDifferent
        }
        playing.subtitleTimedByHand = true
        stage.update { it.copy(subtitleAlignment = alignment, subtitleOffer = null) }
        val changed = when {
            timing.driftPpm != 0 -> timing.copy(driftPpm = 0)
            fit is SubtitleTiming.Fit.Drift -> fit.timing
            else -> return
        }
        change(playing, changed)
        // 单独对齐过的字幕，快慢和延迟一起按这个文件记
        if (playing.subtitleTimings.alignedKey != null) return
        applicationScope.launch { memory.rememberSubtitleDrift(playing.session, playing.group, changed.driftPpm) }
    }

    /** 按片子里的字幕对齐正在显示的这条外挂字幕，别的字幕不变。 */
    fun align(timing: SubtitleTiming) {
        val playing = stage.playing ?: return
        playing.subtitleTimings.align(timing)
        applyAndSave(playing)
    }

    /** 正在显示的这条外挂字幕不用对齐，下次播放也不再提示。 */
    fun keep() {
        val playing = stage.playing ?: return
        val (key, settled) = playing.subtitleTimings.settle() ?: return
        applicationScope.launch {
            memory.rememberAlignedSubtitle(playing.session, playing.id, playing.version.id, key, settled)
        }
    }

    /** 换了字幕：换成这条字幕自己的时间；前一条字幕手动对准的那一处不能和后一条的一起算。 */
    fun onSubtitleChanged() {
        val playing = stage.playing ?: return
        val shown = stage.ready?.selectedSubtitle
        val before = playing.subtitleTiming
        playing.subtitleTimings.show(playing.version.subtitleTracks.firstOrNull { it.index == shown })
        playing.alignedSubtitles = null
        stage.update { it.copy(subtitleAlignment = SubtitleAlignment.None, subtitleOffer = null) }
        if (playing.subtitleTiming != before) use(playing)
    }

    /** 第二条字幕要换成序号是 [index] 的，null 是只显示一条：单独对齐过的用它自己的时间。在它显示出来之前调用。 */
    fun onSecondaryChanging(index: Int?) {
        val playing = stage.playing ?: return
        playing.subtitleTimings.showSecond(playing.version.subtitleTracks.firstOrNull { it.index == index })
        use(playing)
    }

    private fun use(playing: PlayingItem) {
        stage.playback.value?.setSubtitleTimings(playing.subtitleTiming, playing.subtitleTimings.second)
        stage.update { it.copy(subtitleTiming = playing.subtitleTiming) }
    }

    private fun change(playing: PlayingItem, timing: SubtitleTiming) {
        playing.subtitleTimings.change(timing)
        applyAndSave(playing)
    }

    private fun applyAndSave(playing: PlayingItem) {
        use(playing)
        stage.update { it.copy(subtitleOffer = null) }
        val aligned = playing.subtitleTimings.alignedKey
        val timing = playing.subtitleTiming
        val settled = playing.subtitleTimings.settled
        // 连按调整时只在最后存一次；放在应用级作用域里，马上退出播放也能存上
        playing.subtitleSaveJobs[aligned]?.cancel()
        playing.subtitleSaveJobs[aligned] = applicationScope.launch {
            delay(SAVE_DELAY_MS)
            if (aligned != null) {
                memory.rememberAlignedSubtitle(
                    playing.session,
                    playing.id,
                    playing.version.id,
                    aligned,
                    AlignedSubtitle(timing, settled),
                )
            } else {
                memory.rememberSubtitleDelay(playing.session, playing.id, playing.version.id, timing.delayMillis)
            }
        }
    }

    companion object {
        /** 字幕延迟最多前后各调这么多；再多多半是字幕对应的不是这个版本。 */
        const val MAX_DELAY_MS = 60_000L

        /** 停止调整字幕时间这么久后才存下。 */
        const val SAVE_DELAY_MS = 1_000L
    }
}
