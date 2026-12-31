package io.github.gladtbam.koi.player.engine

import android.media.AudioTrack
import androidx.annotation.OptIn
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.ForwardingAudioSink
import java.nio.ByteBuffer

/**
 * 用户选了输出设备时，直通开不了就改由 Koi 解码，不算播放失败。
 *
 * Media3 按选的设备判断能不能直通，却先开输出、再告诉系统用哪个设备：系统默认的是蓝牙、选的是 HDMI 时，
 * Android 8 和 9 上直通在蓝牙上打开，马上失败；之后的系统上打开了，换设备时又作废，第一次写就失败。
 * [onRefused] 记下来，之后不再直通；返回 false 时照常报错。
 */
@OptIn(UnstableApi::class)
internal class ChosenOutputSink(sink: AudioSink, private val onRefused: () -> Boolean) : ForwardingAudioSink(sink) {

    override fun handleBuffer(buffer: ByteBuffer, presentationTimeUs: Long, encodedAccessUnitCount: Int): Boolean =
        try {
            super.handleBuffer(buffer, presentationTimeUs, encodedAccessUnitCount)
        } catch (e: AudioSink.InitializationException) {
            if (e.format.sampleMimeType == MimeTypes.AUDIO_RAW || !onRefused()) throw e
            throw e.recoverable()
        } catch (e: AudioSink.WriteException) {
            val invalidated = !e.isRecoverable && e.errorCode == AudioTrack.ERROR_DEAD_OBJECT
            if (!invalidated || e.format.sampleMimeType == MimeTypes.AUDIO_RAW || !onRefused()) throw e
            throw AudioSink.WriteException(e.errorCode, e.format, true)
        }
}

/** 让播放器重新选一次轨道，接着播。 */
@OptIn(UnstableApi::class)
internal fun AudioSink.InitializationException.recoverable() =
    AudioSink.InitializationException(message.orEmpty(), audioTrackState, format, true, this)
