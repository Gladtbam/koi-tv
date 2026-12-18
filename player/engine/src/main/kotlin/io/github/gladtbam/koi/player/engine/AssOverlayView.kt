package io.github.gladtbam.koi.player.engine

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.PixelFormat
import android.view.SurfaceHolder
import android.view.SurfaceView
import androidx.media3.common.Player
import androidx.media3.common.Tracks
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.video.VideoFrameMetadataListener
import io.github.peerless2012.ass.media.AssHandler

/**
 * libass 字幕层：盖在视频上的一个透明 SurfaceView，由系统的硬件合成器叠加，视频画面不经过 GPU。
 *
 * 渲染跟着视频帧走：每帧视频送显前，[AssOverlayRenderer] 用这一帧的时间戳画字幕，
 * 指定同一个上屏时间提交。缓冲区按档位限制像素数，放大交给合成器。
 *
 * 要放在和视频画面一样大的位置，libass 按这个尺寸排版。
 */
@SuppressLint("ViewConstructor")
internal class AssOverlayView(
    context: Context,
    private val player: ExoPlayer,
    private val assHandler: AssHandler,
    private val logStats: Boolean,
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
    }

    override fun onDetachedFromWindow() {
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
        renderer = AssOverlayRenderer(assHandler, holder.surface, logStats).also { it.start() }
    }

    override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
        renderer?.resize(width, height)
    }

    override fun surfaceDestroyed(holder: SurfaceHolder) {
        val renderer = renderer ?: return
        this.renderer = null
        renderer.releaseBlocking()
    }
}
