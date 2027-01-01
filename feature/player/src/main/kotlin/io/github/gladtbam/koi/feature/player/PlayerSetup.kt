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
    private val mediaSession: PlayerMediaSession,
    private val frames: FrameSteps,
    private val records: PlaybackRecords,
    private val problems: PlaybackProblems,
    private val startsPaused: () -> Boolean,
    private val onConnectionsRefused: (PlayingItem) -> Unit,
) : CurrentPlayer.Host {

    override fun soundWasLost() = startsPaused()

    override fun onCreated(playback: KoiPlayback, playing: PlayingItem, source: PlaybackSource) {
        live.applyTo(playback, playing, tracks.audio, source.method)
        speed.applyTo(playback)
        playback.player.volume = sleep.volume
        playback.onSoftwareDecodeTooSlow = rescue::onSoftwareTooSlow
        playback.onConnectionsRefused = { onConnectionsRefused(playing) }
    }

    override fun onStarted(playback: KoiPlayback) {
        offers.start()
        mediaSession.player = playback.player
    }

    /** 记下播放中发现的事（见 [PlaybackRecords]）、字幕有没有降级。 */
    override fun onDisposing(playback: KoiPlayback) {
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
