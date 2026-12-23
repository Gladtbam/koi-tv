package io.github.gladtbam.koi.player.engine

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.PixelFormat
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
 * [AssOverlayRenderer] 取出这一帧的字幕，指定同一个上屏时间提交。缓冲区按档位限制像素数，放大交给合成器。
 *
 * 要放在和视频画面看得见的部分一样大的位置，libass 按这个尺寸排版；画面有一部分在屏幕外，
 * 或者字幕层往下伸进了黑边时，另外设置 [PictureCrop]。
 */
@SuppressLint("ViewConstructor")
internal class AssOverlayView(
    context: Context,
    private val player: ExoPlayer,
    private val assHandler: AssHandler,
    private val prerenderConfig: SubtitlePrerenderConfig,
    private val stats: OverlayFrameStats,
    private val logStats: Boolean,
    private val debugLoadFile: File?,
    private val subtitleDelay: SubtitleDelay,
    private val secondary: SecondarySubtitles,
) : SurfaceView(context), SurfaceHolder.Callback {

    @Volatile
    private var renderer: AssOverlayRenderer? = null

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
        subtitleDelay.addListener(delayListener)
        secondary.addListener(secondaryListener)
        post(bufferedPositionPoller)
    }

    override fun onDetachedFromWindow() {
        removeCallbacks(bufferedPositionPoller)
        subtitleDelay.removeListener(delayListener)
        secondary.removeListener(secondaryListener)
        player.clearVideoFrameMetadataListener(frameListener)
        player.removeListener(playerListener)
        super.onDetachedFromWindow()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (w <= 0 || h <= 0) return
        val renderSize = assHandler.computeRenderSize(w, h)
        if (renderSize.width < w || renderSize.height < h) {
            holder.setFixedSize(renderSize.width, renderSize.height)
        } else {
            holder.setSizeFromLayout()
        }
    }

    override fun surfaceCreated(holder: SurfaceHolder) {
        renderer = AssOverlayRenderer(assHandler, holder.surface, prerenderConfig, stats, logStats, debugLoadFile, subtitleDelay, secondary)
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
