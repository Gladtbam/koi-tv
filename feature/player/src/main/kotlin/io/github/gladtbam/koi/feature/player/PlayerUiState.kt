package io.github.gladtbam.koi.feature.player

import io.github.gladtbam.koi.core.fonts.CjkVariant
import io.github.gladtbam.koi.core.model.AudioTrack
import io.github.gladtbam.koi.core.model.MediaItem
import io.github.gladtbam.koi.core.model.MediaVersion
import io.github.gladtbam.koi.core.model.ServerError
import io.github.gladtbam.koi.core.model.SubtitleTrack
import io.github.gladtbam.koi.player.engine.TrackMatch
import io.github.gladtbam.koi.player.engine.cjkVariant

sealed interface PlayerUiState {
    data object Loading : PlayerUiState

    /** 还没开始播放就失败了，比如读不到条目信息。 */
    data class Failed(val error: PlayerError) : PlayerUiState

    data class Ready(
        val item: MediaItem,
        val isPlaying: Boolean = false,
        val isBuffering: Boolean = true,
        val audioOptions: List<AudioOption> = emptyList(),
        val subtitleOptions: List<SubtitleOption> = emptyList(),
        /** 当前音轨的服务器序号；播放器还没选好时为 null。 */
        val selectedAudio: Int? = null,
        /** 当前字幕的服务器序号；null 表示没有显示字幕。 */
        val selectedSubtitle: Int? = null,
        /** 播放中出错；可以从出错的位置重试。 */
        val error: PlayerError? = null,
        /** 这一集播完了，正在倒数自动播放下一集。 */
        val upNext: UpNext? = null,
    ) : PlayerUiState

    /** 播放完了，或者不能继续（比如登录失效），退出播放页。 */
    data object Finished : PlayerUiState
}

/**
 * 文件里有音轨，但一条都播放不了（比如设备不能解码 E-AC-3），这时只有画面没有声音。
 * 还没读到轨道信息时为 false。
 */
internal fun hasNoPlayableAudio(options: List<AudioOption>): Boolean =
    options.isNotEmpty() && options.none { it.available }

/** 轨道面板里的一条音轨。[available] 为 false 表示播放器读不到或设备不能解码。 */
data class AudioOption(val track: AudioTrack, val available: Boolean)

data class SubtitleOption(val track: SubtitleTrack, val available: Boolean)

/** 当前字幕该用的地区字形；没有字幕或判断不出来时为 null。 */
internal fun PlayerUiState.Ready.subtitleVariant(): CjkVariant? =
    subtitleOptions.firstOrNull { it.track.index == selectedSubtitle }?.track?.cjkVariant()

/** [secondsLeft] 秒后自动播放下一集 [episode]。 */
data class UpNext(val episode: MediaItem, val secondsLeft: Int)

sealed interface PlayerError {
    data class Load(val error: ServerError) : PlayerError

    /** 条目没有可以播放的文件。 */
    data object NoMedia : PlayerError

    /** [codeName] 是 Media3 的错误代码名，显示出来方便排查。 */
    data class Playback(val kind: PlaybackErrorKind, val codeName: String) : PlayerError
}

enum class PlaybackErrorKind {
    NETWORK,

    /** 文件格式不支持或已损坏。 */
    FILE,

    /** 设备不能解码。 */
    DECODER,
    AUDIO_OUTPUT,
    UNKNOWN,
}

/** Media3 的错误代码按千位分组：2xxx 读取数据，3xxx 解析文件，4xxx 解码，5xxx 音频输出。 */
internal fun playbackErrorKind(errorCode: Int): PlaybackErrorKind = when (errorCode / 1000) {
    2 -> PlaybackErrorKind.NETWORK
    3 -> PlaybackErrorKind.FILE
    4 -> PlaybackErrorKind.DECODER
    5 -> PlaybackErrorKind.AUDIO_OUTPUT
    else -> PlaybackErrorKind.UNKNOWN
}

internal fun audioOptions(version: MediaVersion, match: TrackMatch): List<AudioOption> =
    version.audioTracks.map { AudioOption(it, available = match.audio[it.index]?.supported == true) }

internal fun subtitleOptions(version: MediaVersion, match: TrackMatch): List<SubtitleOption> =
    version.subtitleTracks.map { SubtitleOption(it, available = match.subtitles[it.index]?.supported == true) }

/** 播放器当前选中的轨道，换算成服务器序号。 */
internal fun selectedAudio(match: TrackMatch): Int? = match.audio.entries.firstOrNull { it.value.selected }?.key

internal fun selectedSubtitle(match: TrackMatch): Int? = match.subtitles.entries.firstOrNull { it.value.selected }?.key
