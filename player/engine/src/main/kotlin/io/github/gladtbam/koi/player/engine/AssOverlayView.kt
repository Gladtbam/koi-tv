package io.github.gladtbam.koi.player.engine

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.PixelFormat
import android.graphics.Point
import android.hardware.display.DisplayManager
import android.view.SurfaceHolder
import android.view.SurfaceView
import androidx.media3.common.Player
import androidx.media3.common.Tracks
import androidx.media3.common.util.Util
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.video.VideoFrameMetadataListener
import io.github.peerless2012.ass.media.AssHandler
import java.io.File

/**
 * libass 字幕层：盖在视频上的一个透明 SurfaceView，由系统的硬件合成器叠加，视频画面不经过 GPU。
 *
 * 渲染跟着视频帧走：[AssPrerenderer] 按预测的帧时间提前排版，每帧视频送显前，
 * [AssOverlayRenderer] 取出这一帧的字幕，指定同一个上屏时间提交。缓冲区按 [SubtitleRenderConfig] 限制像素数，缩放交给合成器。
 *
 * 要放在和视频画面看得见的部分一样大的位置，libass 按这个尺寸排版；画面有一部分在屏幕外，
 * 或者字幕层往下伸进了黑边时，另外设置 [PictureCrop]。
 */
@SuppressLint("ViewConstructor")
internal class AssOverlayView(
    context: Context,
    private val player: ExoPlayer,
    private val assHandler: AssHandler,
    private val renderConfig: SubtitleRenderConfig,
    private val stats: OverlayFrameStats,
    private val logStats: Boolean,
    private val debugLoadFile: File?,
    private val subtitleDelays: SubtitleDelays,
    private val secondary: SecondarySubtitles,
) : SurfaceView(context),
    SurfaceHolder.Callback {

    @Volatile
    private var renderer: AssOverlayRenderer? = null

    private val displayManager = context.getSystemService(DisplayManager::class.java)

    /** 在播放线程上调用，只转交给渲染线程。 */
    private val frameListener = VideoFrameMetadataListener { presentationTimeUs, releaseTimeNs, _, _ ->
        renderer?.requestFrame(presentationTimeUs, releaseTimeNs)
    }

    /** 暂停时换了字幕或关掉字幕，没有新的视频帧来触发，要自己重画。 */
    private val playerListener = object : Player.Listener {
        override fun onTracksChanged(tracks: Tracks) {
            renderer?.requestRedraw()
        }
    }

    /** 改了字幕延迟：提前画好的都作废，暂停时也按新的时间重画。 */
    private val delayListener: () -> Unit = { renderer?.requestRedraw() }

    /** 换了第二条字幕、它的位置，或者界面画的字幕挪了地方：同样重画。 */
    private val secondaryListener: () -> Unit = { renderer?.requestRedraw() }

    /** 换了显示模式（比如按片源切换分辨率），界面的尺寸不变，屏幕实际输出的像素变了。 */
    private val displayListener = object : DisplayManager.DisplayListener {
        override fun onDisplayAdded(displayId: Int) = Unit
        override fun onDisplayRemoved(displayId: Int) = Unit
        override fun onDisplayChanged(displayId: Int) {
            if (displayId == display?.displayId) updateBufferSize()
        }
    }

    /** 播放器的状态只能在主线程上读，定期把缓冲到的位置告诉渲染线程。 */
    private val bufferedPositionPoller = object : Runnable {
        override fun run() {
            publishBufferedPosition()
            postDelayed(this, BUFFERED_POSITION_POLL_MS)
        }
    }

    init {
        // 在视频的 SurfaceView 之上、界面窗口之下，播放控制栏照样盖在字幕上面
        setZOrderMediaOverlay(true)
        holder.setFormat(PixelFormat.TRANSLUCENT)
        holder.addCallback(this)
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        player.setVideoFrameMetadataListener(frameListener)
        player.addListener(playerListener)
        subtitleDelays.addListener(delayListener)
        secondary.addListener(secondaryListener)
        if (renderConfig.fitsDisplay) displayManager?.registerDisplayListener(displayListener, null)
        post(bufferedPositionPoller)
    }

    override fun onDetachedFromWindow() {
        removeCallbacks(bufferedPositionPoller)
        subtitleDelays.removeListener(delayListener)
        secondary.removeListener(secondaryListener)
        if (renderConfig.fitsDisplay) displayManager?.unregisterDisplayListener(displayListener)
        player.clearVideoFrameMetadataListener(frameListener)
        player.removeListener(playerListener)
        super.onDetachedFromWindow()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        updateBufferSize()
    }

    private fun updateBufferSize() {
        if (width <= 0 || height <= 0) return
        val size = SubtitleSize.of(width, height, displayScale(), renderConfig.maxPixels)
        if (size.width == width && size.height == height) {
            holder.setSizeFromLayout()
        } else {
            holder.setFixedSize(size.width, size.height)
        }
    }

    /** 屏幕实际输出的像素是界面的几倍。输出 4K、界面还是 1080p 时是 2；界面更大时按 1 算。 */
    private fun displayScale(): Float {
        val display = display?.takeIf { renderConfig.fitsDisplay } ?: return 1f
        // 界面的尺寸会随屏幕方向变，显示模式的不会，都取长边
        val logical = Point().also {
            @Suppress("DEPRECATION")
            display.getRealSize(it)
        }.let { maxOf(it.x, it.y) }
        val physical = display.mode.let { maxOf(it.physicalWidth, it.physicalHeight) }
        return if (logical > 0) (physical.toFloat() / logical).coerceAtLeast(1f) else 1f
    }

    override fun surfaceCreated(holder: SurfaceHolder) {
        renderer = AssOverlayRenderer(
            assHandler,
            holder.surface,
            renderConfig,
            stats,
            logStats,
            debugLoadFile,
            subtitleDelays,
            secondary,
        )
            .also { it.start() }
        publishBufferedPosition()
    }

    override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
        renderer?.resize(width, height)
    }

    override fun surfaceDestroyed(holder: SurfaceHolder) {
        val renderer = renderer ?: return
        this.renderer = null
        renderer.releaseBlocking()
    }

    private fun publishBufferedPosition() {
        renderer?.setBufferedPositionUs(Util.msToUs(player.bufferedPosition))
    }

    private companion object {
        const val BUFFERED_POSITION_POLL_MS = 200L
    }
}
