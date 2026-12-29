package io.github.gladtbam.koi.feature.player

import io.github.gladtbam.koi.core.model.MediaVersion
import io.github.gladtbam.koi.core.model.PlayMethod
import io.github.gladtbam.koi.core.model.PlaybackSource
import io.github.gladtbam.koi.player.engine.AudioDecoding
import io.github.gladtbam.koi.player.engine.DiagnosticsSnapshot
import io.github.gladtbam.koi.player.engine.SubtitleRenderer
import java.util.Locale

/** 播放方式：direct（直接播放）、remux（服务器转封装）或 transcode（服务器转码）。 */
internal fun PlaybackSource?.issueMethod(): String = when {
    this == null -> "unknown"
    method == PlayMethod.DIRECT_PLAY -> "direct"
    remux -> "remux"
    else -> "transcode"
}

/**
 * 播放问题报告里的格式和设备情况。只有编码、分辨率、解码器这类信息，不带片名、路径和服务器地址。
 * 播放器读到的格式优先；播放器还没读到视频时（比如设备根本解不了）用服务器给的信息。
 */
internal fun playbackIssueDetails(snapshot: DiagnosticsSnapshot?, version: MediaVersion?): Map<String, String> =
    buildMap {
        version?.container?.let { put("container", it.lowercase(Locale.ROOT)) }
        val video = snapshot?.video
        if (video != null) {
            put("video.codec", video.codec)
            put("video.size", "${video.width}x${video.height}")
            video.frameRate?.let { put("video.fps", String.format(Locale.ROOT, "%.3f", it)) }
            video.bitDepth?.let { put("video.bit_depth", it.toString()) }
            video.hdr?.let { put("video.hdr", it) }
            video.decoder?.let {
                put("video.decoder", it.name)
                put("video.decoder_kind", it.kind.name.lowercase(Locale.ROOT))
            }
            put("video.rendered_frames", video.renderedFrames.toString())
            put("video.dropped_frames", video.droppedFrames.toString())
        } else {
            version?.video?.let { stream ->
                stream.codec?.let { put("video.codec", it.lowercase(Locale.ROOT)) }
                stream.profile?.let { put("video.profile", it) }
                if (stream.width != null && stream.height != null) put("video.size", "${stream.width}x${stream.height}")
                stream.frameRate?.let { put("video.fps", String.format(Locale.ROOT, "%.3f", it)) }
                stream.bitDepth?.let { put("video.bit_depth", it.toString()) }
                put("video.range", stream.dynamicRange.name.lowercase(Locale.ROOT))
                if (stream.interlaced) put("video.interlaced", "true")
            }
        }
        snapshot?.audio?.let { audio ->
            put("audio.codec", audio.codec)
            audio.channels?.let { put("audio.channels", it.toString()) }
            audio.sampleRate?.let { put("audio.sample_rate", it.toString()) }
            put(
                "audio.decoding",
                when (val decoding = audio.decoding) {
                    AudioDecoding.Passthrough -> "passthrough"
                    AudioDecoding.NotNeeded -> "pcm"
                    AudioDecoding.Unknown -> "unknown"
                    is AudioDecoding.Decoder -> decoding.info.name
                },
            )
        }
        snapshot?.subtitle?.let { subtitle ->
            put("subtitle.format", subtitle.format)
            put("subtitle.renderer", subtitle.renderer.name.lowercase(Locale.ROOT))
            if (subtitle.renderer == SubtitleRenderer.LIBASS) {
                put("subtitle.level", subtitle.level.toString())
                put("subtitle.presented_frames", subtitle.presentedFrames.toString())
                put("subtitle.late_frames", subtitle.lateFrames.toString())
                put("subtitle.missed_frames", subtitle.missedFrames.toString())
            }
        }
        snapshot?.deviceTier?.let { put("device.tier", it.name.lowercase(Locale.ROOT)) }
    }

/** ASS 字幕降了档，或者漏了不少帧：值得报告一次。 */
internal fun DiagnosticsSnapshot.subtitleStruggled(): Boolean {
    val subtitle = subtitle ?: return false
    return subtitle.renderer == SubtitleRenderer.LIBASS &&
        (subtitle.level > 0 || subtitle.missedFrames >= SUBTITLE_MISSED_FRAMES_TO_REPORT)
}

private const val SUBTITLE_MISSED_FRAMES_TO_REPORT = 24
