package io.github.gladtbam.koi.player.engine

import androidx.media3.common.C
import androidx.media3.common.MimeTypes
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import io.github.gladtbam.koi.core.model.ExternalSubtitle

/** 播放器当前的音轨和字幕轨。每个轨道组只取第一条：直连播放的文件里一组就是一条轨道。 */
fun Tracks.toPlayerTracks(): List<PlayerTrack> = groups.mapIndexedNotNull { groupIndex, group ->
    val type = when (group.type) {
        C.TRACK_TYPE_AUDIO -> PlayerTrack.Type.AUDIO
        C.TRACK_TYPE_TEXT -> PlayerTrack.Type.TEXT
        else -> return@mapIndexedNotNull null
    }
    val format = group.getTrackFormat(0)
    PlayerTrack(
        groupIndex = groupIndex,
        type = type,
        formatId = format.id,
        language = format.language,
        supported = group.isSupported,
        selected = group.isSelected,
    )
}

/** 选定音轨；[track] 为 null 时交给播放器按默认规则选。 */
fun Player.selectAudioTrack(track: PlayerTrack?) {
    val builder = trackSelectionParameters.buildUpon()
    if (track == null) {
        builder.clearOverridesOfType(C.TRACK_TYPE_AUDIO)
    } else {
        builder.setOverrideForType(TrackSelectionOverride(currentTracks.groups[track.groupIndex].mediaTrackGroup, 0))
    }
    trackSelectionParameters = builder.build()
}

/** 选定字幕；[track] 为 null 时关闭字幕。 */
fun Player.selectSubtitleTrack(track: PlayerTrack?) {
    val builder = trackSelectionParameters.buildUpon()
    if (track == null) {
        builder.clearOverridesOfType(C.TRACK_TYPE_TEXT)
            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
    } else {
        builder.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
            .setOverrideForType(TrackSelectionOverride(currentTracks.groups[track.groupIndex].mediaTrackGroup, 0))
    }
    trackSelectionParameters = builder.build()
}

/** 外挂字幕的 MIME 类型；不认识的格式返回 null。 */
fun ExternalSubtitle.mimeType(): String? = when (format) {
    "ass", "ssa" -> MimeTypes.TEXT_SSA
    "srt" -> MimeTypes.APPLICATION_SUBRIP
    "vtt" -> MimeTypes.TEXT_VTT
    "sup" -> MimeTypes.APPLICATION_PGS
    else -> null
}
