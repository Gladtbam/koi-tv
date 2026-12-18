package io.github.gladtbam.koi.player.engine

import android.util.Log
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.Tracks
import androidx.media3.common.util.Util
import androidx.media3.exoplayer.DecoderReuseEvaluation
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.exoplayer.audio.AudioSink

/** 调试版把用上的解码器、音频输出方式和丢帧写进日志，用来确认走的是直通、设备解码器还是 FFmpeg。 */
internal object DecoderLogger : AnalyticsListener {
    private const val TAG = "KoiDecoders"

    override fun onTracksChanged(eventTime: AnalyticsListener.EventTime, tracks: Tracks) {
        for (group in tracks.groups) {
            val kind = when (group.type) {
                C.TRACK_TYPE_AUDIO -> "audio"
                C.TRACK_TYPE_VIDEO -> "video"
                C.TRACK_TYPE_TEXT -> "text"
                else -> continue
            }
            for (i in 0 until group.length) {
                Log.i(
                    TAG,
                    "$kind option: ${Format.toLogString(group.getTrackFormat(i))}, " +
                        Util.getFormatSupportString(group.getTrackSupport(i)) +
                        if (group.isTrackSelected(i)) ", selected" else "",
                )
            }
        }
    }

    override fun onAudioInputFormatChanged(
        eventTime: AnalyticsListener.EventTime,
        format: Format,
        decoderReuseEvaluation: DecoderReuseEvaluation?,
    ) {
        Log.i(TAG, "audio track: ${Format.toLogString(format)}")
    }

    override fun onAudioDecoderInitialized(
        eventTime: AnalyticsListener.EventTime,
        decoderName: String,
        initializedTimestampMs: Long,
        initializationDurationMs: Long,
    ) {
        Log.i(TAG, "audio decoder: $decoderName")
    }

    override fun onAudioTrackInitialized(
        eventTime: AnalyticsListener.EventTime,
        audioTrackConfig: AudioSink.AudioTrackConfig,
    ) {
        Log.i(
            TAG,
            "audio output: ${encodingName(audioTrackConfig.encoding)}, " +
                "${audioTrackConfig.sampleRate} Hz, channel mask 0x${Integer.toHexString(audioTrackConfig.channelConfig)}",
        )
    }

    override fun onVideoDecoderInitialized(
        eventTime: AnalyticsListener.EventTime,
        decoderName: String,
        initializedTimestampMs: Long,
        initializationDurationMs: Long,
    ) {
        Log.i(TAG, "video decoder: $decoderName")
    }

    override fun onVideoInputFormatChanged(
        eventTime: AnalyticsListener.EventTime,
        format: Format,
        decoderReuseEvaluation: DecoderReuseEvaluation?,
    ) {
        Log.i(TAG, "video track: ${Format.toLogString(format)}")
    }

    override fun onDroppedVideoFrames(eventTime: AnalyticsListener.EventTime, droppedFrames: Int, elapsedMs: Long) {
        Log.i(TAG, "video dropped $droppedFrames frames in $elapsedMs ms")
    }

    /** 送进 AudioTrack 的格式：PCM 说明是解码后的声音，其余是直通。 */
    private fun encodingName(encoding: Int): String = when (encoding) {
        C.ENCODING_PCM_16BIT -> "PCM 16-bit"
        C.ENCODING_PCM_FLOAT -> "PCM float"
        C.ENCODING_AC3 -> "passthrough AC-3"
        C.ENCODING_E_AC3 -> "passthrough E-AC-3"
        C.ENCODING_E_AC3_JOC -> "passthrough E-AC-3 JOC"
        C.ENCODING_DTS -> "passthrough DTS"
        C.ENCODING_DTS_HD -> "passthrough DTS-HD"
        C.ENCODING_DOLBY_TRUEHD -> "passthrough TrueHD"
        else -> "encoding $encoding"
    }
}
