package io.github.gladtbam.koi.feature.player

import androidx.media3.common.Player
import io.github.gladtbam.koi.core.model.MediaItem
import io.github.gladtbam.koi.core.model.PlaybackRequest

/** 跟着一起看的组时，换到别的条目由组来换，见 [GroupFollower]。返回 null 表示没跟着组，由播放页自己处理。 */
internal interface GroupItems {
    val following: Boolean

    /** 换到组播放列表的下一项；没有下一项时返回 false。 */
    fun next(): Boolean?

    fun previous(): Boolean?

    /** 这一项播完了，换到下一项；没有下一项时返回 false。 */
    fun ended(): Boolean?

    /** 让整个组从 [request] 开始播，返回 true；没跟着组时返回 false。 */
    fun playItem(request: PlaybackRequest): Boolean

    fun leave()
}

/**
 * 一个条目放完了、要换到别的时听谁的：跟着一起看的组时由组来换，睡眠定时选了“本集结束”时放完就停，
 * 其余的交给 [ItemSwitcher]。只在主线程上用。
 */
internal class ItemEnding(
    private val stage: PlayerStage,
    private val player: () -> Player?,
    private val sleep: SleepCountdown,
    private val group: GroupItems,
    private val switcher: ItemSwitcher,
    private val notices: NoticeBoard,
    /** 正在播的算看完了，不管播到了哪里。 */
    private val countAsWatched: () -> Unit,
    /** 播完了，后面也没有要接着放的，马上要退出。 */
    private val onPlayedToEnd: suspend () -> Unit,
    /** 结束播放，退出播放页，播放器放掉时照常报告进度。 */
    private val finish: () -> Unit,
) {
    /** 睡眠定时选了“本集结束”，而且正在播的放完就算结束：分段影片要到最后一段；一起看时照组的列表放，不会自己接下一段。 */
    val endsHere: Boolean get() = sleep.endsWithEpisode && (group.following || !stage.hasNextPart)

    /** 睡眠定时到了：退出播放页。也离开一起看的组，不然组换下一集时又会打开播放页。 */
    fun stopForSleep() {
        sleep.set(SleepTimerOption.OFF)
        group.leave()
        finish()
    }

    /** 跟着一起看的组时让组换到下一项（没有时提示），返回 true；不跟着组时返回 false。 */
    fun groupNext(): Boolean {
        val moved = group.next() ?: return false
        if (!moved) notices.show(PlayerNotice.NO_NEXT)
        return true
    }

    fun groupPrevious(): Boolean {
        val moved = group.previous() ?: return false
        if (!moved) notices.show(PlayerNotice.NO_PREVIOUS)
        return true
    }

    /** 一起看的组换成了 [request]，[toNext] 是往后换了一项：睡眠定时选了再播几集时只数这种。别人的下一集指令可能比这边播完早到，睡眠定时选了“本集结束”时不跟过去。 */
    fun onGroupMoved(request: PlaybackRequest, toNext: Boolean) {
        val player = player()
        if (sleep.endsWithEpisode && player != null && request.itemId != stage.playing?.id &&
            SleepTimers.isEpisodeOver(player.currentPosition, player.duration)
        ) {
            stopForSleep()
        } else {
            if (toNext && request.itemId != stage.playing?.id) sleep.movedOn(1)
            switcher.play(request, unseen = true)
        }
    }

    /**
     * 控制栏下方“本季剧集”里选了一集：跟着一起看的组时让整个组换过去，否则自己换过去，
     * 从那一集上次看到的地方开始。选的是正在播的这一集时不动。有播放队列时，放完选的这一集队列接着放。
     */
    fun playEpisode(episode: MediaItem) {
        val current = stage.ready?.item ?: return
        if (episode.id == current.id) return
        val request = PlaybackRequest(itemId = episode.id, startPositionMillis = episode.resumePositionMillis ?: 0)
        if (!group.playItem(request)) switcher.play(episode)
    }

    /** 跳过了一直到片尾的片段，见 [ItemSwitcher.skippedToEnd]。 */
    fun onSkippedToEnd(otherwise: () -> Unit, onSwitched: () -> Unit) {
        // 睡眠定时选了“本集结束”：跳过片尾就是这一集看完了。组里的其他人照常接着看
        if (endsHere) {
            countAsWatched()
            stopForSleep()
            return
        }
        // 组里没有下一项时跳到片尾
        val moved = group.next() ?: return switcher.skippedToEnd(otherwise, onSwitched)
        if (!moved) otherwise()
    }

    /** 播完了：设置里开着自动播放、也有下一集（或者合集里的下一部）时马上接着播，否则退出。 */
    fun onEnded() {
        if (stage.ready == null) {
            stage.ui.value = PlayerUiState.Finished
            return
        }
        // 睡眠定时选了“本集结束”：不播下一集，组里的其他人照常接着看
        if (endsHere) {
            stopForSleep()
            return
        }
        // 跟着一起看的组：组的播放列表还有下一项就让组换过去，没有就退出
        group.ended()?.let { moved ->
            if (!moved) stage.ui.value = PlayerUiState.Finished
            return
        }
        switcher.ended {
            onPlayedToEnd()
            stage.ui.value = PlayerUiState.Finished
        }
    }
}
