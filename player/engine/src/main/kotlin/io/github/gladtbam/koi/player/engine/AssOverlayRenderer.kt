package io.github.gladtbam.koi.player.engine

import android.opengl.EGL14
import android.opengl.EGLContext
import android.opengl.EGLDisplay
import android.opengl.EGLExt
import android.opengl.EGLSurface
import android.opengl.GLES20
import android.os.Handler
import android.os.HandlerThread
import android.os.Message
import android.os.Process
import android.os.SystemClock
import android.util.Log
import android.view.Surface
import androidx.media3.common.C
import androidx.media3.common.util.GlProgram
import androidx.media3.common.util.GlUtil
import io.github.peerless2012.ass.media.AssHandler
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

/**
 * libass 字幕层的显示线程。
 *
 * libass 排版交给 [AssPrerenderer] 提前做好，这里只负责到点上屏：每帧视频送显前，取出这一帧的字幕，
 * 用 `eglPresentationTimeANDROID` 指定和这一帧相同的上屏时间，字幕和视频就在同一次屏幕刷新时显示。
 * 内容和屏幕上一样的帧不重画也不提交。要的帧还没画好就先等着，下一帧视频来了还没好，这帧就保留上一张字幕。
 */
internal class AssOverlayRenderer(
    private val assHandler: AssHandler,
    private val surface: Surface,
    private val renderConfig: SubtitleRenderConfig,
    private val stats: OverlayFrameStats,
    private val logStats: Boolean,
    private val debugLoadFile: File?,
    private val subtitleDelays: SubtitleDelays,
    private val secondary: SecondarySubtitles,
) : HandlerThread("KoiAssOverlay", Process.THREAD_PRIORITY_DISPLAY),
    Handler.Callback {

    /** [fromVideo] 为 false 的是暂停时的重画，上屏时间就是现在，不算晚。 */
    private class FrameRequest(val ptsUs: Long, val releaseTimeNs: Long, val fromVideo: Boolean)

    /** 还没处理的最新一帧。处理得比视频慢时，旧的请求直接被新的替换掉。 */
    private val pending = AtomicReference<FrameRequest?>()

    @Volatile
    private var handler: Handler? = null

    @Volatile
    private var bufferedPositionUs = C.TIME_UNSET

    private var eglDisplay: EGLDisplay = EGL14.EGL_NO_DISPLAY
    private var eglContext: EGLContext = EGL14.EGL_NO_CONTEXT
    private var eglSurface: EGLSurface = EGL14.EGL_NO_SURFACE
    private var program: GlProgram? = null
    private var quadBuffer = 0
    private var width = 0
    private var height = 0

    private var prerenderer: AssPrerenderer? = null

    /** 最近一次要画的视频帧时间，暂停时换字幕、改尺寸要按它重画。 */
    private var lastPtsUs = C.TIME_UNSET

    /** 在等预渲染线程画的那一帧。 */
    private var waiting: FrameRequest? = null

    /** 屏幕上现在显示的那一帧。null 表示缓冲区的内容不确定（刚建好或改过尺寸），下一帧一定要画。 */
    private var onScreen: SubtitleFrame? = null

    /** 屏幕上那一帧画的时候的亮度，见 [SecondarySubtitles.brightness]。 */
    private var onScreenBrightness = 1f

    private val released = CountDownLatch(1)

    /** 出错后重建过几次。 */
    private var glRestarts = 0
    private var lastGlRestartMs = 0L

    override fun start() {
        super.start()
        // looper 准备好之前，播放线程来的请求会被忽略
        val h = Handler(looper, this)
        h.sendEmptyMessage(MSG_INIT)
        handler = h
    }

    /** 视频帧送显前调用，在播放线程上。 */
    fun requestFrame(ptsUs: Long, releaseTimeNs: Long) {
        val previous = pending.getAndSet(FrameRequest(ptsUs, releaseTimeNs, fromVideo = true))
        if (previous == null) {
            handler?.sendEmptyMessage(MSG_DRAW)
        } else {
            stats.countStale()
        }
    }

    /** 字幕轨变了（换了、关了），画好的作废，按上一帧的时间重画。暂停时也要立即生效。 */
    fun requestRedraw() {
        handler?.sendEmptyMessage(MSG_REDRAW)
    }

    fun resize(width: Int, height: Int) {
        handler?.obtainMessage(MSG_RESIZE, width, height)?.sendToTarget()
    }

    /** 播放器已经缓冲到的位置，预渲染不超过它。在主线程上定期调用。 */
    fun setBufferedPositionUs(positionUs: Long) {
        bufferedPositionUs = positionUs
    }

    /** 释放 EGL 资源并结束线程。SurfaceView 要求 surfaceDestroyed 返回前不再用这个 Surface，所以等它做完。 */
    fun releaseBlocking() {
        val h = handler
        if (h == null) {
            quit()
            return
        }
        h.sendEmptyMessage(MSG_RELEASE)
        if (!released.await(RELEASE_TIMEOUT_MS, TimeUnit.MILLISECONDS)) {
            Log.w(TAG, "Timed out releasing the subtitle surface")
        }
    }

    override fun handleMessage(msg: Message): Boolean {
        try {
            when (msg.what) {
                MSG_INIT -> init()
                MSG_DRAW -> pending.getAndSet(null)?.let(::serve)
                MSG_FRAME_READY -> showWaitingFrame()
                MSG_REDRAW -> redraw(flush = true)
                MSG_RESIZE -> onResize(msg.arg1, msg.arg2)
                MSG_RELEASE -> releaseInternal()
            }
        } catch (e: GlUtil.GlException) {
            Log.e(TAG, "Subtitle rendering failed", e)
            restartGl()
        }
        return true
    }

    /**
     * GL 出错（弱设备上显存一时不够、驱动丢了上下文）时全部重建再画，不然直到离开播放页都没有字幕。
     * 一直出错就不再试，也不影响视频。隔了很久才又出错的重新算次数。
     */
    private fun restartGl() {
        val h = handler
        val nowMs = SystemClock.elapsedRealtime()
        if (nowMs - lastGlRestartMs > GL_RESTART_RESET_MS) glRestarts = 0
        lastGlRestartMs = nowMs
        if (h == null || ++glRestarts > MAX_GL_RESTARTS) {
            releaseInternal()
            return
        }
        releaseGl()
        h.sendEmptyMessageDelayed(MSG_INIT, GL_RESTART_DELAY_MS)
    }

    private fun init() {
        eglDisplay = GlUtil.getDefaultEglDisplay()
        eglContext = GlUtil.createEglContext(eglDisplay)
        createEglSurface()

        program = GlProgram(VERTEX_SHADER, FRAGMENT_SHADER)
        val buffers = IntArray(1)
        GLES20.glGenBuffers(1, buffers, 0)
        quadBuffer = buffers[0]
        uploadStaticBuffer(quadBuffer, UNIT_QUAD)
        // 预渲染线程没有 GL 时，这边临时上传位图
        GLES20.glPixelStorei(GLES20.GL_UNPACK_ALIGNMENT, 1)
        GLES20.glEnable(GLES20.GL_BLEND)
        // 结果是预乘透明度，和系统合成透明 Surface 的方式一致
        GLES20.glBlendFuncSeparate(
            GLES20.GL_SRC_ALPHA,
            GLES20.GL_ONE_MINUS_SRC_ALPHA,
            GLES20.GL_ONE,
            GLES20.GL_ONE_MINUS_SRC_ALPHA,
        )
        GlUtil.checkGlError()

        prerenderer = AssPrerenderer(
            assHandler = assHandler,
            sharedContext = eglContext,
            renderConfig = renderConfig,
            bufferedPositionUs = { bufferedPositionUs },
            stats = stats,
            logLevels = logStats,
            debugLoadFile = debugLoadFile,
            subtitleDelays = subtitleDelays,
            secondary = secondary,
            onFrameReady = {
                handler?.let { if (!it.hasMessages(MSG_FRAME_READY)) it.sendEmptyMessage(MSG_FRAME_READY) }
            },
        ).also { it.start() }
        // 出错后重建的：尺寸早就知道了，马上补画现在这一帧
        if (width > 0 && height > 0) applySize()
    }

    private fun createEglSurface() {
        eglSurface = GlUtil.createEglSurface(eglDisplay, surface, C.COLOR_TRANSFER_SDR, false)
        if (!EGL14.eglMakeCurrent(eglDisplay, eglSurface, eglSurface, eglContext)) throw eglException("eglMakeCurrent")
    }

    private fun eglException(call: String) =
        GlUtil.GlException("$call failed: 0x${Integer.toHexString(EGL14.eglGetError())}")

    /**
     * 缓冲区还是旧尺寸时重建 EGL Surface。不重建的话，第一帧会画进尺寸改变之前就取出来的缓冲区，字偏了位、
     * 还会拉伸，到下一次上屏才正常；字幕不变或者暂停着时，会一直错下去。
     */
    private fun matchBufferSize() {
        val size = IntArray(2)
        EGL14.eglQuerySurface(eglDisplay, eglSurface, EGL14.EGL_WIDTH, size, 0)
        EGL14.eglQuerySurface(eglDisplay, eglSurface, EGL14.EGL_HEIGHT, size, 1)
        if (size[0] == width && size[1] == height) return
        EGL14.eglMakeCurrent(eglDisplay, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
        GlUtil.destroyEglSurface(eglDisplay, eglSurface)
        eglSurface = EGL14.EGL_NO_SURFACE
        createEglSurface()
    }

    private fun onResize(width: Int, height: Int) {
        this.width = width
        this.height = height
        if (eglDisplay != EGL14.EGL_NO_DISPLAY) applySize()
    }

    private fun applySize() {
        matchBufferSize()
        GLES20.glViewport(0, 0, width, height)
        // 缓冲区换过，原来的内容作废；libass 按新尺寸重新排版
        onScreen?.release()
        onScreen = null
        prerenderer?.setOutputSize(width, height)
        redraw(flush = false)
    }

    /** 没有新的视频帧时，按上一帧的时间重画。 */
    private fun redraw(flush: Boolean) {
        val prerenderer = prerenderer ?: return
        if (flush) prerenderer.flush()
        val ptsUs = lastPtsUs
        if (ptsUs != C.TIME_UNSET) {
            serve(FrameRequest(ptsUs, System.nanoTime(), fromVideo = false))
        } else if (onScreen == null && width > 0) {
            show(FrameRequest(C.TIME_UNSET, System.nanoTime(), fromVideo = false), SubtitleFrame.EMPTY)
        }
    }

    private fun serve(request: FrameRequest) {
        val prerenderer = prerenderer ?: return
        waiting?.let { skipped ->
            // 上一帧等到现在还没画好，它的上屏时间已经过了
            if (skipped.fromVideo) {
                stats.countMissed()
                prerenderer.onMissed()
            }
        }
        waiting = request
        lastPtsUs = request.ptsUs
        if (request.fromVideo) prerenderer.onVideoFrame(request.ptsUs)
        showWaitingFrame()
    }

    private fun showWaitingFrame() {
        val request = waiting ?: return
        val prerenderer = prerenderer ?: return
        if (width <= 0 || height <= 0) return
        // 还没画好时预渲染线程会优先画它，画好后发来 MSG_FRAME_READY
        val frame = prerenderer.take(request.ptsUs) ?: return
        waiting = null
        show(request, frame)
    }

    /** 上屏 [frame]，接管它的引用。 */
    private fun show(request: FrameRequest, frame: SubtitleFrame) {
        val brightness = secondary.brightness
        // 字幕没变、只是调了亮度时 libass 给的还是同一帧，也要重画
        if (frame === onScreen && brightness == onScreenBrightness) {
            frame.release()
            stats.recordUnchanged()
            return
        }
        val startNs = System.nanoTime()
        GlUtil.clearFocusedBuffers()
        if (frame.count > 0) drawFrame(frame, brightness)
        // 和视频帧同一个上屏时间。已经过了的话系统会尽快显示
        EGLExt.eglPresentationTimeANDROID(
            eglDisplay,
            eglSurface,
            if (request.fromVideo) request.releaseTimeNs else startNs,
        )
        // 没上屏（驱动丢了上下文等）时重建，见 restartGl。当作画好了的话，这句字幕不变就一直不出来
        if (!EGL14.eglSwapBuffers(eglDisplay, eglSurface)) throw eglException("eglSwapBuffers")
        onScreen?.release()
        onScreen = frame
        onScreenBrightness = brightness
        // 界面画的那条字幕（SRT、PGS 等）要按屏幕上 libass 字幕的位置摆
        secondary.publishLibassLayouts(frame.layouts ?: SubtitleLayouts.EMPTY)
        val nowNs = System.nanoTime()
        stats.recordPresented(nowNs - startNs, if (request.fromVideo) request.releaseTimeNs - nowNs else null)
        if (logStats && stats.isLogDue()) stats.log(TAG, prerenderer?.describe())
    }

    /** 每张图画成一个矩形，位置按 libass 排版的尺寸换算，降了分辨率的帧在这里放大回来。颜色乘上 [brightness]。 */
    private fun drawFrame(frame: SubtitleFrame, brightness: Float) {
        val program = requireNotNull(program)
        program.use()
        val unit = program.getAttributeArrayLocationAndEnable("a_Unit")
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, quadBuffer)
        GLES20.glVertexAttribPointer(unit, 2, GLES20.GL_FLOAT, false, 0, 0)
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, 0)
        val rectUniform = program.getUniformLocation("u_Rect")
        val colorUniform = program.getUniformLocation("u_Color")
        val frameWidth = frame.frameWidth.toFloat()
        val frameHeight = frame.frameHeight.toFloat()
        val colorScale = brightness / 255f

        for (i in 0 until frame.count) {
            var temporaryTexture = 0
            val texture = frame.textureAt(i).takeIf { it > 0 }
                ?: frame.bitmapAt(i)?.let(SubtitleFrame::uploadAlphaTexture)?.also { temporaryTexture = it }
                ?: continue
            // 换算成 GL 的坐标：x 从 -1 到 1，y 向上
            val left = 2f * frame.x[i] / frameWidth - 1f
            val right = 2f * (frame.x[i] + frame.width[i]) / frameWidth - 1f
            val top = 1f - 2f * frame.y[i] / frameHeight
            val bottom = 1f - 2f * (frame.y[i] + frame.height[i]) / frameHeight
            GLES20.glUniform4f(rectUniform, left, top, right, bottom)
            // libass 的颜色是 RRGGBBAA，AA 是透明度：0 不透明
            val color = frame.color[i]
            val r = (color ushr 24) and 0xFF
            val g = (color ushr 16) and 0xFF
            val b = (color ushr 8) and 0xFF
            val a = 0xFF - (color and 0xFF)
            GLES20.glUniform4f(colorUniform, r * colorScale, g * colorScale, b * colorScale, a / 255f)
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texture)
            GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
            if (temporaryTexture != 0) {
                GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, 0)
                GlUtil.deleteTexture(temporaryTexture)
            }
        }
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, 0)
        GlUtil.checkGlError()
    }

    private fun releaseInternal() {
        handler = null
        pending.set(null)
        releaseGl()
        if (logStats) stats.log(TAG, null)
        quit()
        released.countDown()
    }

    private fun releaseGl() {
        waiting = null
        // 先停预渲染线程，它释放自己手上的纹理
        prerenderer?.shutdown(PRERENDER_JOIN_TIMEOUT_MS)
        prerenderer = null
        if (eglDisplay != EGL14.EGL_NO_DISPLAY) {
            try {
                onScreen?.release()
                program?.delete()
                GlUtil.deleteBuffer(quadBuffer)
                GlUtil.destroyEglSurface(eglDisplay, eglSurface)
                GlUtil.destroyEglContext(eglDisplay, eglContext)
            } catch (e: GlUtil.GlException) {
                Log.e(TAG, "Failed to release subtitle GL resources", e)
            } finally {
                onScreen = null
                program = null
                eglDisplay = EGL14.EGL_NO_DISPLAY
                eglContext = EGL14.EGL_NO_CONTEXT
                eglSurface = EGL14.EGL_NO_SURFACE
            }
        }
    }

    private fun uploadStaticBuffer(buffer: Int, data: FloatArray) {
        val floats = ByteBuffer.allocateDirect(data.size * Float.SIZE_BYTES)
            .order(ByteOrder.nativeOrder())
            .asFloatBuffer()
            .put(data)
        floats.position(0)
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, buffer)
        GLES20.glBufferData(GLES20.GL_ARRAY_BUFFER, data.size * Float.SIZE_BYTES, floats, GLES20.GL_STATIC_DRAW)
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, 0)
    }

    private companion object {
        const val TAG = "KoiAssOverlay"
        const val MAX_GL_RESTARTS = 3
        const val GL_RESTART_DELAY_MS = 500L
        const val GL_RESTART_RESET_MS = 5 * 60_000L
        const val MSG_INIT = 1
        const val MSG_DRAW = 2
        const val MSG_RESIZE = 3
        const val MSG_RELEASE = 4
        const val MSG_FRAME_READY = 5
        const val MSG_REDRAW = 6
        const val RELEASE_TIMEOUT_MS = 1_000L

        /** 预渲染线程可能正在画一帧重的，最多等这么久。 */
        const val PRERENDER_JOIN_TIMEOUT_MS = 500L

        /** 单位正方形，左上角是 (0, 0)，三角形带的顺序：左上、右上、左下、右下。 */
        val UNIT_QUAD = floatArrayOf(0f, 0f, 1f, 0f, 0f, 1f, 1f, 1f)

        val VERTEX_SHADER = """
            attribute vec2 a_Unit;
            // 这张图在屏幕上的位置：左、上、右、下
            uniform vec4 u_Rect;
            varying vec2 v_TexCoord;
            void main() {
                gl_Position = vec4(mix(u_Rect.x, u_Rect.z, a_Unit.x), mix(u_Rect.y, u_Rect.w, a_Unit.y), 0.0, 1.0);
                v_TexCoord = a_Unit;
            }
        """.trimIndent()

        // libass 的每张图只有透明度，颜色由 u_Color 给出
        val FRAGMENT_SHADER = """
            precision mediump float;
            varying vec2 v_TexCoord;
            uniform sampler2D u_Texture;
            uniform vec4 u_Color;
            void main() {
                float alpha = texture2D(u_Texture, v_TexCoord).a;
                gl_FragColor = vec4(u_Color.rgb, u_Color.a * alpha);
            }
        """.trimIndent()
    }
}
