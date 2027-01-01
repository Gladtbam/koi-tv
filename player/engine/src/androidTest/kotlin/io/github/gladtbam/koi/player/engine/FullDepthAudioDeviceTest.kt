package io.github.gladtbam.koi.player.engine

import android.media.AudioManager
import android.net.Uri
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.exoplayer.audio.AudioSink
import androidx.test.platform.app.InstrumentationRegistry
import io.github.gladtbam.koi.core.model.AudioPassthrough
import io.github.gladtbam.koi.core.model.BufferSize
import io.github.gladtbam.koi.core.model.LeadingSilence
import io.github.gladtbam.koi.core.model.PcmChannels
import io.github.gladtbam.koi.core.model.SubtitleResolution
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.math.PI
import kotlin.math.sin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assume.assumeTrue
import org.junit.Test

/** 24 位的声音真的按浮点数交给系统，打开音效时换成 16 位，关掉后换回来。 */
@androidx.annotation.OptIn(UnstableApi::class)
class FullDepthAudioDeviceTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext

    /** 依次打开的音频输出各是什么格式。 */
    private val opened = LinkedBlockingQueue<Int>()

    @Test
    fun 打开和关掉音量增强时换输出_一直在播() {
        val speakers = context.getSystemService(AudioManager::class.java).getDevices(AudioManager.GET_DEVICES_OUTPUTS)
        assumeTrue(speakers.any { takesMoreThan16Bits(it.encodings) })
        play(fullDepth = true) { playback ->
            assertEquals(C.ENCODING_PCM_FLOAT, nextOutput())
            instrumentation.runOnMainSync { playback.volumeBoostDb = 6 }
            assertEquals(C.ENCODING_PCM_16BIT, nextOutput())
            instrumentation.runOnMainSync { playback.volumeBoostDb = 0 }
            assertEquals(C.ENCODING_PCM_FLOAT, nextOutput())
            instrumentation.runOnMainSync { playback.playbackSpeed = 1.5f }
            assertEquals(C.ENCODING_PCM_16BIT, nextOutput())
            instrumentation.runOnMainSync { assertEquals(1.5f, playback.player.playbackParameters.speed) }
        }
    }

    @Test
    fun 在设置里关掉时一直是16位() {
        play(fullDepth = false) { playback ->
            assertEquals(C.ENCODING_PCM_16BIT, nextOutput())
            instrumentation.runOnMainSync { playback.volumeBoostDb = 6 }
            assertNull("音效本来就能直接用，不用换", opened.poll(1, TimeUnit.SECONDS))
        }
    }

    private fun nextOutput(): Int? = opened.poll(10, TimeUnit.SECONDS)

    private fun play(fullDepth: Boolean, test: (KoiPlayback) -> Unit) {
        val file = File(context.cacheDir, "full-depth.wav").apply { writeBytes(wav()) }
        lateinit var playback: KoiPlayback
        instrumentation.runOnMainSync {
            playback = KoiPlayerFactory(context, DeviceTier.detect(context), { _, _ -> emptyList() }).create(
                PlaybackTuning(
                    SubtitleResolution.entries.first(),
                    BufferSize.entries.first(),
                    bufferToStorage = false,
                    bufferVolumeId = null,
                    PcmChannels.AUTO,
                    AudioPassthrough(),
                    dolbyDigital = false,
                    fullDepthAudio = fullDepth,
                    LeadingSilence.OFF,
                    longerRebuffer = true,
                ),
            )
            playback.player.addAnalyticsListener(
                object : AnalyticsListener {
                    override fun onAudioTrackInitialized(
                        eventTime: AnalyticsListener.EventTime,
                        audioTrackConfig: AudioSink.AudioTrackConfig,
                    ) {
                        opened += audioTrackConfig.encoding
                    }
                },
            )
            playback.player.setMediaItem(MediaItem.fromUri(Uri.fromFile(file)))
            playback.player.repeatMode = Player.REPEAT_MODE_ONE
            playback.player.prepare()
            playback.player.play()
        }
        try {
            test(playback)
            instrumentation.runOnMainSync { assertNull(playback.player.playerError) }
        } finally {
            instrumentation.runOnMainSync { playback.release() }
            file.delete()
        }
    }

    /** 30 秒很轻的 24 位立体声正弦波。 */
    private fun wav(): ByteArray {
        val frames = 30 * RATE
        val size = frames * FRAME_BYTES
        val out = ByteBuffer.allocate(44 + size).order(ByteOrder.LITTLE_ENDIAN)
        out.put("RIFF".toByteArray()).putInt(36 + size).put("WAVEfmt ".toByteArray()).putInt(16)
        out.putShort(1).putShort(2).putInt(RATE).putInt(RATE * FRAME_BYTES).putShort(FRAME_BYTES.toShort()).putShort(24)
        out.put("data".toByteArray()).putInt(size)
        repeat(frames) { frame ->
            val sample = (sin(2 * PI * 440 * frame / RATE) * 2_000).toInt()
            repeat(2) { out.put(sample.toByte()).putShort((sample shr 8).toShort()) }
        }
        return out.array()
    }

    private companion object {
        const val RATE = 48_000
        const val FRAME_BYTES = 6
    }
}
