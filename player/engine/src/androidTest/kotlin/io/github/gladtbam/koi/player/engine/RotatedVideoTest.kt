package io.github.gladtbam.koi.player.engine

import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.PixelCopy
import android.view.SurfaceView
import android.widget.FrameLayout
import androidx.activity.ComponentActivity
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import androidx.media3.decoder.ffmpeg.FfmpegLibrary
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.Renderer
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import io.github.gladtbam.koi.player.ffmpeg.FfmpegVideoRenderer
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

/** 手机竖着拍的视频用 FFmpeg 解时也要转过来。FFmpeg 只编了 ARM 的，别的设备上跳过。 */
@androidx.annotation.OptIn(UnstableApi::class)
class RotatedVideoTest {

    private val instrumentation = InstrumentationRegistry.getInstrumentation()

    @Volatile
    private var size = VideoSize.UNKNOWN
    private val firstFrame = CountDownLatch(1)

    /**
     * 原图 160×96，左上红、右上绿、左下蓝、右下白，写着顺时针转 90 度显示：
     * 转过来是 96×160，左上蓝、右上红、左下白、右下绿。
     */
    @Test
    fun 写着要转90度的视频_画面和尺寸都转过来() {
        assumeTrue(FfmpegLibrary.isAvailable())
        val context = instrumentation.targetContext
        val file = File(context.cacheDir, "rotated-sample.mp4")
        instrumentation.context.assets.open(file.name).use { input -> file.outputStream().use(input::copyTo) }
        lateinit var view: SurfaceView
        val activity = ActivityScenario.launch(ComponentActivity::class.java)
        activity.onActivity {
            view = SurfaceView(it)
            it.setContentView(FrameLayout(it).apply { addView(view, FrameLayout.LayoutParams(192, 320)) })
        }
        lateinit var player: ExoPlayer
        instrumentation.runOnMainSync {
            player = ExoPlayer.Builder(context) { handler, listener, _, _, _ ->
                arrayOf<Renderer>(FfmpegVideoRenderer(context, 0, handler, listener, 0, logStats = false))
            }.build()
            player.addListener(
                object : Player.Listener {
                    override fun onVideoSizeChanged(videoSize: VideoSize) {
                        size = videoSize
                    }

                    override fun onRenderedFirstFrame() = firstFrame.countDown()
                },
            )
            player.setVideoSurfaceView(view)
            player.setMediaItem(MediaItem.fromUri(Uri.fromFile(file)))
            player.prepare()
            player.play()
        }
        try {
            assertTrue("没有画面", firstFrame.await(10, TimeUnit.SECONDS))
            assertEquals(96 to 160, size.width to size.height)
            val shown = Bitmap.createBitmap(96, 160, Bitmap.Config.ARGB_8888)
            // 第一帧交出去以后，过一会儿才真的显示
            val deadline = SystemClock.uptimeMillis() + 5_000
            while (copy(view, shown) != PixelCopy.SUCCESS || shown.getPixel(48, 40) == 0) {
                assertTrue("截不到画面", SystemClock.uptimeMillis() < deadline)
                SystemClock.sleep(50)
            }
            val colors = listOf(24 to 40, 72 to 40, 24 to 120, 72 to 120).map { (x, y) -> name(shown.getPixel(x, y)) }
            assertEquals(listOf("蓝", "红", "白", "绿"), colors)
        } finally {
            instrumentation.runOnMainSync { player.release() }
            activity.close()
            file.delete()
        }
    }

    private fun copy(view: SurfaceView, to: Bitmap): Int {
        val done = CountDownLatch(1)
        var result = PixelCopy.ERROR_UNKNOWN
        PixelCopy.request(
            view,
            to,
            {
                result = it
                done.countDown()
            },
            Handler(Looper.getMainLooper()),
        )
        done.await(2, TimeUnit.SECONDS)
        return result
    }

    private fun name(color: Int): String {
        fun lit(channel: Int) = channel > 128
        return when (Triple(lit(Color.red(color)), lit(Color.green(color)), lit(Color.blue(color)))) {
            Triple(true, false, false) -> "红"
            Triple(false, true, false) -> "绿"
            Triple(false, false, true) -> "蓝"
            Triple(true, true, true) -> "白"
            else -> "#${Integer.toHexString(color)}"
        }
    }
}
