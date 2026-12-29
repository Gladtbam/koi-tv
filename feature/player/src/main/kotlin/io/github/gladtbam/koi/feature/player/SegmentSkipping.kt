package io.github.gladtbam.koi.feature.player

import io.github.gladtbam.koi.core.model.MediaSegment
import io.github.gladtbam.koi.core.model.PlaybackRequest
import io.github.gladtbam.koi.core.model.RepeatedSound
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** 跳过片头、片尾这些片段，按提示跳的和按设置自动跳的；自动跳过后可以撤销。 */
internal class SegmentSkipping(
    private val stage: PlayerStage,
    private val scope: CoroutineScope,
    private val host: Host,
) : SkipActions {
    interface Host {
        /** 没有播放器时为 null。 */
        val positionMillis: Long?

        /** 还不知道片长时为 null。 */
        val durationMillis: Long?

        /**
         * 能不能自动跳过。跟着一起看的组时不能：跳转是整个组一起的，不能因为一个人的设置带着大家跳。
         * 按了“上一集”还在找时也不能：马上要换走了，见 [ItemSwitcher.skippedToEnd]。
         */
        val mayAutoSkip: Boolean

        fun seekTo(positionMillis: Long)

        /**
         * 跳过了一直到片尾的片段，这一集算看完了：有接着放的就换过去，换好后调 [onSwitched]；没有时调 [otherwise]。
         */
        fun skippedToEnd(otherwise: () -> Unit, onSwitched: () -> Unit)

        /** 换回自动跳过之前的那一集。 */
        fun undoSkip(request: PlaybackRequest)

        /** 自动跳过了 [playing] 里听出来的 [sound]，又撤销了。 */
        fun onWrongSound(playing: PlayingItem, sound: RepeatedSound)
    }

    /** 上一次自动跳过的是听出来的声音时，是哪一集的哪一段。 */
    private var skippedSound: Pair<PlayingItem, RepeatedSound>? = null

    /** 自动跳过片尾换到了下一集：下一集开始播放时再显示怎么撤销。 */
    private var shownWhenStarted: AutoSkipped? = null
    private var hintJob: Job? = null

    /** 开始加载别的了，上一集的不再提示。 */
    fun onLoading() {
        hintJob?.cancel()
        shownWhenStarted = null
    }

    /** 真正开始播放了。 */
    fun onStarted() {
        shownWhenStarted?.let(::showUndo)
        shownWhenStarted = null
    }

    /**
     * 跳过 [segment]：跳到它结束的地方。片段一直到片尾时（片尾曲、预告），设置里开着自动播放下一集、
     * 也有下一集时直接播下一集，否则跳到片尾，当作播完了。
     */
    override fun skip(segment: MediaSegment) {
        stage.playing?.heard?.onSkipped(segment)
        skip(segment, undo = null)
    }

    /**
     * 按设置自动跳过 [segment]。这时不能自动跳（见 [Host.mayAutoSkip]）的话返回 false，改成提示。
     * 没有播到 [segment] 里时也不跳，免得跳回前面去。
     */
    override fun autoSkip(segment: MediaSegment): Boolean {
        val ready = stage.ready ?: return false
        val position = host.positionMillis ?: return false
        if (position !in segment.startMillis - AHEAD_MS until segment.endMillis) return false
        val playing = stage.playing
        if (!host.mayAutoSkip || playing?.heard?.mayAutoSkip(segment) == false) return false
        skippedSound = playing?.heard?.segments?.get(segment)?.let { playing to it }
        val skipped = AutoSkipped(segment.type, ready.item.id, position, playing?.version?.id)
        showUndo(skipped)
        skip(segment, undo = skipped)
        return true
    }

    override fun undo() {
        val skipped = stage.ready?.autoSkipped ?: return
        hintJob?.cancel()
        stage.update { it.copy(autoSkipped = null) }
        skippedSound?.let { (playing, sound) ->
            playing.heard?.onUndone(sound)
            if (stage.ready?.recorded == true) host.onWrongSound(playing, sound)
        }
        skippedSound = null
        if (skipped.itemId == stage.playing?.id) {
            host.seekTo(skipped.positionMillis)
        } else {
            host.undoSkip(
                PlaybackRequest(
                    itemId = skipped.itemId,
                    mediaSourceId = skipped.versionId,
                    startPositionMillis = skipped.positionMillis,
                    exactPosition = true,
                ),
            )
        }
    }

    /** 紧接着 [chosen] 的片段设成自动跳过时一起跳。[undo] 是自动跳过时用来撤销的位置：换到了下一集时，等下一集开始播放再接着提示怎么撤销。 */
    private fun skip(chosen: MediaSegment, undo: AutoSkipped?) {
        if (host.positionMillis == null) return
        val ready = stage.ready ?: return
        val segment = SkipSegments.withFollowing(chosen, ready.skipSegments, ready.skipPreferences)
        val duration = host.durationMillis
        if (duration == null || segment.endMillis < duration - TO_END_TOLERANCE_MS) {
            host.seekTo(segment.endMillis)
        } else {
            host.skippedToEnd(otherwise = { host.seekTo(duration) }, onSwitched = { shownWhenStarted = undo })
        }
    }

    private fun showUndo(skipped: AutoSkipped) {
        hintJob?.cancel()
        stage.update { it.copy(autoSkipped = skipped) }
        hintJob = scope.launch {
            delay(NoticeBoard.LONG_NOTICE_MS)
            stage.update { it.copy(autoSkipped = null) }
        }
    }

    companion object {
        /** 片段结束离片尾不到这么久时，跳过它就等于播完。 */
        const val TO_END_TOLERANCE_MS = 5_000L

        /** 声音比画面早一点交给音频输出，听出来时可能还没播到片段的开头。 */
        const val AHEAD_MS = 5_000L
    }
}
