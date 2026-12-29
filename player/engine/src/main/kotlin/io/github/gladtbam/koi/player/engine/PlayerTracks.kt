package io.github.gladtbam.koi.player.engine

import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import io.github.gladtbam.koi.core.model.AudioTrack
import io.github.gladtbam.koi.core.model.ExternalSubtitle
import io.github.gladtbam.koi.core.model.SubtitleTrack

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
        codec = serverCodecName(format),
        label = format.label,
        channels = format.channelCount.takeIf { it != Format.NO_VALUE },
        forced = format.selectionFlags and C.SELECTION_FLAG_FORCED != 0,
    )
}

/**
 * 播放器的格式换成服务器式的编码名，好和服务器列出的轨道一样显示。
 * 字幕在读文件时就解析了，原来的格式在 codecs 里。
 */
internal fun serverCodecName(format: Format): String? {
    val mimeType = if (format.sampleMimeType == MimeTypes.APPLICATION_MEDIA3_CUES) {
        format.codecs
    } else {
        format.sampleMimeType
    }
    return when (mimeType) {
        MimeTypes.AUDIO_AAC -> "aac"
        MimeTypes.AUDIO_AC3 -> "ac3"
        MimeTypes.AUDIO_E_AC3, MimeTypes.AUDIO_E_AC3_JOC -> "eac3"
        MimeTypes.AUDIO_TRUEHD -> "truehd"
        MimeTypes.AUDIO_DTS, MimeTypes.AUDIO_DTS_HD, MimeTypes.AUDIO_DTS_EXPRESS -> "dts"
        MimeTypes.AUDIO_FLAC -> "flac"
        MimeTypes.AUDIO_ALAC -> "alac"
        MimeTypes.AUDIO_OPUS -> "opus"
        MimeTypes.AUDIO_VORBIS -> "vorbis"
        MimeTypes.AUDIO_MPEG -> "mp3"
        MimeTypes.AUDIO_RAW -> "pcm"
        MimeTypes.TEXT_SSA -> "ass"
        MimeTypes.APPLICATION_SUBRIP -> "subrip"
        MimeTypes.TEXT_VTT -> "webvtt"
        MimeTypes.APPLICATION_PGS -> "pgssub"
        MimeTypes.APPLICATION_VOBSUB -> "dvdsub"
        MimeTypes.APPLICATION_DVBSUBS -> "dvbsub"
        MimeTypes.APPLICATION_TX3G -> "mov_text"
        MimeTypes.APPLICATION_TTML -> "ttml"
        else -> null
    }
}

/** 服务器没列出的音轨，按播放器读到的信息拼成服务器那样的轨道来显示。 */
fun PlayerTrack.toAudioTrack(index: Int) = AudioTrack(
    index = index,
    codec = codec,
    profile = null,
    language = language,
    title = label,
    channels = channels,
    isDefault = false,
)

fun PlayerTrack.toSubtitleTrack(index: Int) = SubtitleTrack(
    index = index,
    codec = codec,
    language = language,
    title = label,
    isDefault = false,
    isForced = forced,
    isExternal = false,
    isHearingImpaired = false,
)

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
