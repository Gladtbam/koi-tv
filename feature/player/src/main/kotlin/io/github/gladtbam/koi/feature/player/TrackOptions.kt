package io.github.gladtbam.koi.feature.player

import io.github.gladtbam.koi.core.data.TrackOrder
import io.github.gladtbam.koi.core.model.AudioTrack
import io.github.gladtbam.koi.core.model.MediaVersion
import io.github.gladtbam.koi.core.model.SubtitleTrack
import io.github.gladtbam.koi.player.engine.PlayerTrack
import io.github.gladtbam.koi.player.engine.TrackMatch
import io.github.gladtbam.koi.player.engine.playerOnlyAudio
import io.github.gladtbam.koi.player.engine.playerOnlySubtitles
import io.github.gladtbam.koi.player.engine.toAudioTrack
import io.github.gladtbam.koi.player.engine.toSubtitleTrack

/**
 * 轨道面板里的一条音轨。[available] 为 false 表示选不了：设备不能解码，服务器也不能转码。
 * [viaServer] 为 true 时选了要请服务器转码，从当前位置重新开始加载。
 */
data class AudioOption(val track: AudioTrack, val available: Boolean, val viaServer: Boolean = false)

/** 字幕面板里的一条字幕。[available] 为 false 表示设备显示不了。 */
data class SubtitleOption(val track: SubtitleTrack, val available: Boolean)

/**
 * [serverStream] 为 true 时播的是服务器转出来的流，里面只有一条音轨，换别的都要请服务器重新转。
 * 直接播放时，设备能解的直接切换；解不了的和外挂的，[viaServer] 时请服务器转。
 */
internal fun audioOptions(
    version: MediaVersion,
    match: TrackMatch,
    serverStream: Boolean,
    viaServer: Boolean,
): List<AudioOption> = version.audioTracks.map { track ->
    val inStream = match.audio[track.index]?.supported == true
    when {
        serverStream -> AudioOption(track, available = true)
        inStream -> AudioOption(track, available = true)
        viaServer -> AudioOption(track, available = true, viaServer = true)
        else -> AudioOption(track, available = false)
    }
} + match.playerOnlyAudio().map { (index, track) ->
    // 服务器不知道这条音轨，没法转码
    AudioOption(track.toAudioTrack(index), available = track.supported)
}

internal fun subtitleOptions(version: MediaVersion, match: TrackMatch): List<SubtitleOption> =
    version.subtitleTracks.map { SubtitleOption(it, available = match.subtitles[it.index]?.supported == true) } +
        match.playerOnlySubtitles().map { (index, track) ->
            SubtitleOption(track.toSubtitleTrack(index), available = track.supported)
        }

/** 列表里的音轨，按 [PlayingItem.trackOrder] 排。 */
internal fun PlayingItem.audioOptions(match: TrackMatch, serverStream: Boolean, viaServer: Boolean) =
    trackOrder.audio(audioOptions(version, match, serverStream, viaServer)) { it.track }

/** 列表里的字幕，按 [PlayingItem.trackOrder] 排。 */
internal fun PlayingItem.subtitleOptions(match: TrackMatch) =
    trackOrder.subtitles(subtitleOptions(version, match)) { it.track }

/** 投屏的视频没有服务器的条目，列表就是播放器读出来的轨道，序号是它们的先后。 */
internal fun TrackOrder.audioOptions(tracks: List<PlayerTrack>): List<AudioOption> =
    audio(tracks.mapIndexed { i, track -> AudioOption(track.toAudioTrack(i), track.supported) }) { it.track }

internal fun TrackOrder.subtitleOptions(tracks: List<PlayerTrack>): List<SubtitleOption> =
    subtitles(tracks.mapIndexed { i, track -> SubtitleOption(track.toSubtitleTrack(i), track.supported) }) { it.track }
