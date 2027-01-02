package io.github.gladtbam.koi.feature.player

import io.github.gladtbam.koi.core.model.MAX_QUEUE_SIZE
import io.github.gladtbam.koi.core.model.PlayMode
import io.github.gladtbam.koi.core.model.PlaybackRequest
import io.github.gladtbam.koi.core.model.PlaystateAction
import io.github.gladtbam.koi.core.model.RemoteCommand
import io.github.gladtbam.koi.core.model.SeekSeconds
import io.github.gladtbam.koi.core.model.toPlaybackRequest

/** 手机遥控：播放别的、暂停、跳转、换集、换音轨和字幕、停止，以及显示消息。 */
internal class RemoteCommands(
    private val stage: PlayerStage,
    private val actions: PlayerActions,
    private val notices: NoticeBoard,
    private val host: Host,
) {
    interface Host {
        val seekSeconds: SeekSeconds

        /** 没有播放器时为 null。 */
        val positionMillis: Long?

        /** 跟着一起看的组。 */
        val following: Boolean

        fun play(request: PlaybackRequest)

        /** 把 [itemIds] 排在正在播的后面（[next]）或者队列最后。 */
        fun addToQueue(itemIds: List<String>, next: Boolean)

        fun stop()
    }

    fun on(command: RemoteCommand) {
        if (command !is RemoteCommand.DisplayMessage) actions.sleep.dismissPrompt()
        val ready = stage.ready
        when (command) {
            is RemoteCommand.Play -> when (command.mode) {
                PlayMode.NOW -> host.play(command.toPlaybackRequest())
                PlayMode.NEXT, PlayMode.LAST -> addToQueue(command)
            }
            is RemoteCommand.Playstate -> onPlaystate(command)
            is RemoteCommand.SetAudioStream ->
                if (ready?.audioOptions?.any { it.track.index == command.index } == true) {
                    actions.selectAudio(command.index)
                }
            is RemoteCommand.SetSubtitleStream -> when {
                // 还在加载时改的是上一集的
                command.index == PlaybackRequest.SUBTITLES_OFF -> if (ready != null) actions.selectSubtitle(null)
                ready?.subtitleOptions?.any { it.track.index == command.index } == true ->
                    actions
                        .selectSubtitle(command.index)
            }
            is RemoteCommand.DisplayMessage -> notices.show(command)
        }
    }

    /** 手机上点了“接下来播放”或“加到播放队列”：正在播的不动，放完它（或者放完整个队列）再放。 */
    private fun addToQueue(command: RemoteCommand.Play) {
        if (host.following) {
            notices.show(PlayerNotice.QUEUE_LOCKED_IN_GROUP)
            return
        }
        val next = command.mode == PlayMode.NEXT
        host.addToQueue(command.itemIds.take(MAX_QUEUE_SIZE), next)
        notices.show(if (next) PlayerNotice.QUEUED_NEXT else PlayerNotice.QUEUED_LAST)
    }

    private fun onPlaystate(command: RemoteCommand.Playstate) {
        if (command.action == PlaystateAction.STOP) {
            host.stop()
            return
        }
        val position = host.positionMillis ?: return
        if (stage.ready == null) return
        when (command.action) {
            PlaystateAction.PAUSE -> actions.pause()
            PlaystateAction.UNPAUSE -> actions.play()
            PlaystateAction.PLAY_PAUSE -> actions.togglePlay()
            PlaystateAction.SEEK -> command.seekPositionMillis?.let(actions::seekTo)
            PlaystateAction.SEEK_RELATIVE -> command.seekPositionMillis?.let { actions.seekNear(position + it) }
            PlaystateAction.REWIND -> actions.seekNear(position - host.seekSeconds.backMillis)
            PlaystateAction.FAST_FORWARD -> actions.seekNear(position + host.seekSeconds.forwardMillis)
            PlaystateAction.NEXT_TRACK -> actions.playNextEpisode()
            PlaystateAction.PREVIOUS_TRACK -> actions.playPreviousEpisode()
            PlaystateAction.STOP -> Unit
        }
    }
}
