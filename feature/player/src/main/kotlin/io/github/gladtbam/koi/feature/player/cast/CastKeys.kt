package io.github.gladtbam.koi.feature.player.cast

import androidx.media3.common.Player
import io.github.gladtbam.koi.core.data.KeyBindings
import io.github.gladtbam.koi.core.model.RemoteAction
import io.github.gladtbam.koi.core.model.SeekSeconds
import io.github.gladtbam.koi.feature.player.KeyFeedback
import io.github.gladtbam.koi.feature.player.PlaybackActions
import io.github.gladtbam.koi.feature.player.PlaybackKeys
import io.github.gladtbam.koi.feature.player.PlayerOverlays
import io.github.gladtbam.koi.feature.player.Scrubber
import io.github.gladtbam.koi.feature.player.TrackCycling

/** 投屏播放页上遥控器按键做什么，都是和普通播放页共用的（[PlaybackKeys]）；投屏没有的功能对应的键不处理。 */
internal class CastKeys(
    private val state: () -> CastUiState,
    bindings: () -> KeyBindings,
    seekSeconds: () -> SeekSeconds,
    player: Player,
    actions: PlaybackActions,
    overlays: PlayerOverlays,
    scrubber: Scrubber,
    onExit: () -> Unit,
    onFeedback: (make: (serial: Int) -> KeyFeedback) -> Unit,
) : PlaybackKeys(state, bindings, seekSeconds, player, actions, overlays, scrubber, onExit, onFeedback) {

    override fun onBack() = when {
        state().error != null -> onExit()
        overlays.panel != null -> overlays.panel = null
        scrubber.target != null -> scrubber.cancel()
        overlays.controls -> overlays.controls = false
        overlays.exitArmed -> onExit()
        else -> overlays.exitArmed = true
    }

    // 每个操作都列出来，不写 else：加了新的操作时要想好投屏有没有
    override fun canPerform(action: RemoteAction): Boolean = when (action) {
        RemoteAction.PLAY_PAUSE, RemoteAction.PLAY, RemoteAction.PAUSE,
        RemoteAction.SCRUB_BACK, RemoteAction.SCRUB_FORWARD, RemoteAction.SEEK_BACK, RemoteAction.SEEK_FORWARD,
        RemoteAction.CHAPTER_OR_BIG_STEP_BACK, RemoteAction.CHAPTER_OR_BIG_STEP_FORWARD,
        RemoteAction.JUMP_BY_DIGIT, RemoteAction.SHOW_CONTROLS, RemoteAction.TOGGLE_NIGHT_MODE, RemoteAction.EXIT,
        -> true
        RemoteAction.SUBTITLE_PANEL -> state().subtitleOptions.isNotEmpty()
        RemoteAction.AUDIO_PANEL -> state().audioOptions.isNotEmpty()
        RemoteAction.NEXT_SUBTITLE, RemoteAction.TOGGLE_SUBTITLES -> state().subtitleOptions.any { it.available }
        RemoteAction.NEXT_AUDIO -> TrackCycling.nextAudio(state().audioOptions, state().selectedAudio) != null
        // 投来的只有一个地址，没有剧集、章节和服务器
        RemoteAction.PREVIOUS_EPISODE, RemoteAction.NEXT_EPISODE,
        RemoteAction.PREVIOUS_CHAPTER, RemoteAction.NEXT_CHAPTER, RemoteAction.CHAPTER_PANEL,
        RemoteAction.QUALITY_PANEL,
        // 投屏的播放页没做这些
        RemoteAction.JUMP_TO_TIME, RemoteAction.JUMP_BACK, RemoteAction.FRAME_BACK, RemoteAction.FRAME_FORWARD,
        RemoteAction.SPEED_PANEL, RemoteAction.FAST_WHILE_HELD,
        RemoteAction.PICTURE_SIZE_PANEL, RemoteAction.SLEEP_TIMER_PANEL,
        RemoteAction.PLAYBACK_INFO, RemoteAction.TOGGLE_FAVORITE,
        RemoteAction.SCREENSHOT, RemoteAction.SCREENSHOT_WITHOUT_SUBTITLES,
        RemoteAction.CHILD_LOCK,
        RemoteAction.SUBTITLE_EARLIER, RemoteAction.SUBTITLE_LATER,
        RemoteAction.PREVIOUS_SUBTITLE_LINE, RemoteAction.NEXT_SUBTITLE_LINE,
        RemoteAction.NONE,
        -> false
    }
}
