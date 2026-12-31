package io.github.gladtbam.koi.player.engine

import androidx.media3.common.C
import androidx.media3.common.MimeTypes

/** 播放信息里显示的编码名。这些是技术名词，不翻译。 */
internal object MediaLabels {

    private val CODECS = mapOf(
        MimeTypes.VIDEO_H264 to "H.264",
        MimeTypes.VIDEO_H265 to "HEVC",
        MimeTypes.VIDEO_AV1 to "AV1",
        MimeTypes.VIDEO_VP9 to "VP9",
        MimeTypes.VIDEO_VP8 to "VP8",
        MimeTypes.VIDEO_MPEG2 to "MPEG-2",
        MimeTypes.VIDEO_MP4V to "MPEG-4",
        MimeTypes.VIDEO_DOLBY_VISION to "Dolby Vision",
        MimeTypes.VIDEO_VC1 to "VC-1",
        MimeTypes.AUDIO_AAC to "AAC",
        MimeTypes.AUDIO_AC3 to "AC-3",
        MimeTypes.AUDIO_E_AC3 to "E-AC-3",
        MimeTypes.AUDIO_E_AC3_JOC to "E-AC-3 JOC",
        MimeTypes.AUDIO_AC4 to "AC-4",
        MimeTypes.AUDIO_TRUEHD to "TrueHD",
        MimeTypes.AUDIO_DTS to "DTS",
        MimeTypes.AUDIO_DTS_HD to "DTS-HD",
        MimeTypes.AUDIO_DTS_EXPRESS to "DTS Express",
        MimeTypes.AUDIO_FLAC to "FLAC",
        MimeTypes.AUDIO_OPUS to "Opus",
        MimeTypes.AUDIO_VORBIS to "Vorbis",
        MimeTypes.AUDIO_MPEG to "MP3",
        MimeTypes.AUDIO_MPEG_L2 to "MP2",
        MimeTypes.AUDIO_ALAC to "ALAC",
        MimeTypes.AUDIO_RAW to "PCM",
        MimeTypes.TEXT_SSA to "ASS",
        MimeTypes.APPLICATION_SUBRIP to "SRT",
        MimeTypes.TEXT_VTT to "WebVTT",
        MimeTypes.APPLICATION_TTML to "TTML",
        MimeTypes.APPLICATION_PGS to "PGS",
        MimeTypes.APPLICATION_VOBSUB to "VobSub",
        MimeTypes.APPLICATION_DVBSUBS to "DVB",
        MimeTypes.APPLICATION_TX3G to "TX3G",
    )

    /**
     * [sampleMimeType] 的编码名，不认识的原样返回。Media3 读文件时就把文字字幕解析好了，
     * 这时 MIME 类型是 [MimeTypes.APPLICATION_MEDIA3_CUES]，原来的类型在 [codecs] 里。
     */
    fun codec(sampleMimeType: String?, codecs: String? = null): String {
        val mime = if (sampleMimeType == MimeTypes.APPLICATION_MEDIA3_CUES) codecs else sampleMimeType
        return mime?.let { CODECS[it] ?: it } ?: "?"
    }

    /** 送进 AudioTrack 的格式：PCM 说明是解码后的声音，其余是直通。 */
    fun audioEncoding(encoding: Int): String = when (encoding) {
        C.ENCODING_PCM_8BIT -> "PCM 8-bit"
        C.ENCODING_PCM_16BIT -> "PCM 16-bit"
        C.ENCODING_PCM_24BIT -> "PCM 24-bit"
        C.ENCODING_PCM_32BIT -> "PCM 32-bit"
        C.ENCODING_PCM_FLOAT -> "PCM 32-bit float"
        C.ENCODING_AC3 -> "AC-3"
        C.ENCODING_E_AC3 -> "E-AC-3"
        C.ENCODING_E_AC3_JOC -> "E-AC-3 JOC"
        C.ENCODING_AC4 -> "AC-4"
        C.ENCODING_DTS -> "DTS"
        C.ENCODING_DTS_HD -> "DTS-HD"
        C.ENCODING_DOLBY_TRUEHD -> "TrueHD"
        else -> "encoding $encoding"
    }

    /**
     * 看名字判断解码器是哪一类：FFmpeg 的名字以 ffmpegLavc 开头；
     * Android 自带的软件解码器是 OMX.google.*、c2.android.*、c2.google.*，其余是芯片厂商的硬件解码器。
     */
    fun decoderKind(name: String): DecoderKind = when {
        name.startsWith("ffmpegLavc") -> DecoderKind.FFMPEG
        SOFTWARE_PREFIXES.any { name.startsWith(it, ignoreCase = true) } -> DecoderKind.SOFTWARE
        else -> DecoderKind.HARDWARE
    }

    private val SOFTWARE_PREFIXES = listOf("OMX.google.", "c2.android.", "c2.google.")
}
