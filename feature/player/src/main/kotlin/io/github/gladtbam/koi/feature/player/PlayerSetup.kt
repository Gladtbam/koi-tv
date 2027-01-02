package io.github.gladtbam.koi.feature.player

import io.github.gladtbam.koi.core.model.PlaybackIssueKind
import io.github.gladtbam.koi.core.model.PlaybackSource
import io.github.gladtbam.koi.player.engine.KoiPlayback

/**
 * 新建、放掉播放器时要跟着做的：设上这次观看里调过的声音、速度，交给媒体会话；放掉之前记下播放中发现的事。
 */
internal class PlayerSetup(
    private val stage: PlayerStage,
    private val live: LiveSettings,
    private val tracks: SelectedTracks,
    private val speed: SpeedControl,
    private val sleep: SleepCountdown,
    private val rescue: DecodeRescue,
    private val offers: SubtitleOffers,
    private val mediaSession: SystemMediaSession,
    private val frames: FrameSteps,
    private val records: PlaybackRecords,
    private val problems: PlaybackProblems,
    private val startsPaused: () -> Boolean,
    private val onConnectionsRefused: (PlayingItem) -> Unit,
) {

    /** 刚断开了耳机或者关了电视，新的播放器要停着开始。每建一个问一次。 */
    fun soundWasLost(): Boolean = startsPaused()

    /** 建好了，还没开始读：设上声音、速度这些。 */
    fun onCreated(playback: KoiPlayback, playing: PlayingItem, source: PlaybackSource) {
        live.applyTo(playback, playing, tracks.audio, source.method)
        speed.applyTo(playback)
        playback.player.volume = sleep.volume
        playback.onSoftwareDecodeTooSlow = rescue::onSoftwareTooSlow
        playback.onConnectionsRefused = { onConnectionsRefused(playing) }
    }

    /** 开始读了，界面也换成了 [playback]。 */
    fun onStarted(playback: KoiPlayback) {
        offers.start()
        mediaSession.player = playback.player
    }

    /** 马上要放掉 [playback]：记下播放中发现的事（见 [PlaybackRecords]）、字幕有没有降级。 */
    fun onDisposing(playback: KoiPlayback) {
        frames.reset()
        mediaSession.player = null
        stage.readyForCurrentItem?.let { ready ->
            stage.playing?.let {
                records.keep(it, ready.recorded, playback.fontSubstitutions(), playback.measuredLoudness)
            }
        }
        if (playback.diagnostics.snapshot().subtitleStruggled()) {
            problems.report(PlaybackIssueKind.SUBTITLE_DEGRADED)
        }
    }
}
