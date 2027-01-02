package io.github.gladtbam.koi.player.engine

import android.net.Uri
import android.view.SurfaceView
import androidx.activity.ComponentActivity
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DecoderCounters
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import io.github.gladtbam.koi.core.model.AudioDelays
import io.github.gladtbam.koi.core.model.DialogueBoost
import io.github.gladtbam.koi.core.model.SubtitleLook
import java.io.File
import java.util.concurrent.Semaphore
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 选了更快地跳转时，真的停在关键帧上，不用解码前面的画面。两个文件都大约每 10 秒一个关键帧，共 32 秒。 */
@androidx.annotation.OptIn(UnstableApi::class)
class FasterSeekingDeviceTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val firstFrame = Semaphore(0)

    @Test
    fun MKV() = check("seek-sample.mkv", keyFrame = 20_000)

    /** 第三个关键帧在 20.854167 秒，不在整毫秒上。 */
    @Test
    fun MP4() = check("seek-sample.mp4", keyFrame = 20_855)

    private fun check(name: String, keyFrame: Long) {
        val file = File(context.cacheDir, name)
        instrumentation.context.assets.open(name).use { input -> file.outputStream().use(input::copyTo) }
        lateinit var playback: KoiPlayback
        val activity = ActivityScenario.launch(ComponentActivity::class.java)
        activity.onActivity { screen ->
            playback = testPlayback(context)
            val view = SurfaceView(screen)
            screen.setContentView(view)
            playback.player.addListener(
                object : Player.Listener {
                    override fun onRenderedFirstFrame() = firstFrame.release()
                },
            )
            playback.player.setVideoSurfaceView(view)
            playback.player.setMediaItem(MediaItem.fromUri(Uri.fromFile(file)))
            playback.player.prepare()
        }
        try {
            awaitFrame()
            // 从 20 秒的关键帧解码到 27 秒，有一百多帧不显示；其中没有别的帧要参考的，可能连解码也省了
            val exact = jump(playback, 27_000)
            assertEquals(27_000L, exact.first)
            assertTrue("精确跳转丢了 ${exact.second} 帧", exact.second > 50)
            jump(playback, 8_000)
            onMain { playback.adjust(adjustments(fasterSeeking = true)) }
            val fast = jump(playback, 23_000)
            assertEquals(keyFrame, fast.first)
            assertTrue("跳到关键帧还丢了 ${fast.second} 帧", fast.second <= 1)
        } finally {
            onMain { playback.release() }
            activity.close()
            file.delete()
        }
    }

    /** 跳过去，等画面出来。返回停在哪，和途中解码了又丢掉的有几帧。 */
    private fun jump(playback: KoiPlayback, positionMillis: Long): Pair<Long, Int> {
        val player = playback.player
        firstFrame.drainPermits()
        val skipped = onMain {
            player.seekTo(playback.nearbyPosition(positionMillis))
            player.videoDecoderCounters?.skipped() ?: 0
        }
        awaitFrame()
        return onMain { player.currentPosition to (player.videoDecoderCounters?.skipped() ?: 0) - skipped }
    }

    private fun DecoderCounters.skipped(): Int {
        ensureUpdated()
        return skippedOutputBufferCount
    }

    private fun adjustments(fasterSeeking: Boolean) = PlaybackAdjustments(
        volumeLeveling = false,
        nightMode = false,
        dialogueBoost = DialogueBoost.OFF,
        subtitleLook = SubtitleLook(),
        audioDelays = AudioDelays(),
        fasterSeeking = fasterSeeking,
    )

    private fun awaitFrame() = assertTrue("没有画面", firstFrame.tryAcquire(20, TimeUnit.SECONDS))

    private fun <T> onMain(block: () -> T): T {
        var result: Result<T>? = null
        instrumentation.runOnMainSync { result = runCatching(block) }
        return result!!.getOrThrow()
    }
}
