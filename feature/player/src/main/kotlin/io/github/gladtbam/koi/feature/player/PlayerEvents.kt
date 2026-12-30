package io.github.gladtbam.koi.feature.player

import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.Tracks
import io.github.gladtbam.koi.player.engine.DecodeFailure
import io.github.gladtbam.koi.player.engine.decodeFailure
import io.github.gladtbam.koi.player.engine.toPlayerTracks

/** 播放器发来的事：改界面状态，再告诉播放页的各个部分。 */
internal class PlayerEvents(
    private val stage: PlayerStage,
    private val group: GroupFollower,
    private val playPause: PlayPause,
    private val tracks: SelectedTracks,
    private val frameSteps: FrameSteps,
    private val skips: SegmentSkipping,
    private val reporting: PlaybackReporting,
    private val notices: NoticeBoard,
    private val problems: PlaybackProblems,
    private val rescue: DecodeRescue,
    private val onEnded: () -> Unit,
) : Player.Listener {

    override fun onTracksChanged(tracks: Tracks) {
        // 还没读出文件里的轨道
        if (tracks.groups.isEmpty()) return
        // 设备说解不了文件里的视频：判断时没发现，换成转码；转不了时报错，不能只放声音、没有画面
        if (tracks.hasOnlyUnsupportedVideo()) {
            rescue.onFailure(
                DecodeFailure(video = true, audio = false),
                PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED,
            )
            return
        }
        // 第二条字幕也被播放器标成选中，认第一条时去掉它
        val primary = stage.playback.value?.primaryTracks(tracks) ?: tracks
        this.tracks.onTracks(primary.toPlayerTracks())
    }

    override fun onPlaybackStateChanged(playbackState: Int) {
        stage.update { it.copy(isBuffering = playbackState == Player.STATE_BUFFERING) }
        when (playbackState) {
            Player.STATE_READY -> {
                group.onReady()
                if (reporting.onReady()) {
                    notices.onStarted()
                    skips.onStarted()
                }
            }
            Player.STATE_BUFFERING -> group.onBuffering()
            Player.STATE_ENDED -> onEnded()
            Player.STATE_IDLE -> Unit
        }
        playPause.show()
    }

    // 音轨只能直通时播放器会把速度改回 1，界面按实际的速度显示
    override fun onPlaybackParametersChanged(playbackParameters: PlaybackParameters) {
        stage.update { it.copy(playbackSpeed = playbackParameters.speed) }
    }

    override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) =
        playPause.onPlayWhenReadyChanged(playWhenReady)

    override fun onIsPlayingChanged(isPlaying: Boolean) {
        stage.update { it.copy(isPlaying = isPlaying) }
        if (!isPlaying) reporting.onMoved()
        reporting.progress()
    }

    override fun onPositionDiscontinuity(
        oldPosition: Player.PositionInfo,
        newPosition: Player.PositionInfo,
        reason: Int,
    ) {
        if (reason != Player.DISCONTINUITY_REASON_SEEK) return
        if (!frameSteps.active) reporting.progress()
        playPause.onSeek()
        reporting.onMoved()
    }

    override fun onPlayerError(error: PlaybackException) {
        val failure = error.decodeFailure()
        when {
            error.isUnauthorized() -> problems.onUnauthorized(error.errorCode)
            failure != null -> rescue.onFailure(failure, error.errorCode)
            else -> rescue.onReadError(error.errorCode)
        }
    }
}
