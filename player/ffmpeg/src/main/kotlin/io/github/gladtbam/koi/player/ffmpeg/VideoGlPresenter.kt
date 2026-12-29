package io.github.gladtbam.koi.player.ffmpeg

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
import android.util.Log
import android.view.Surface
import androidx.media3.common.C
import androidx.media3.common.util.GlProgram
import androidx.media3.common.util.GlUtil
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/**
 * FFmpeg 解出的画面的显示线程：把 Y、U、V 平面上传成纹理，在着色器里转成 RGB，画到视频的 Surface 上。
 *
 * 每帧用 `eglPresentationTimeANDROID` 指定上屏时间。这个时间和硬解时 MediaCodec 送显的算法一样（对齐屏幕刷新），
 * 字幕层用的也是它，所以软解时字幕照样和视频在同一次屏幕刷新时显示。
 * Surface 的缓冲区设成和画面一样大，GL 按 1:1 画，缩放和像素宽高比都交给系统合成器。
 */
internal class VideoGlPresenter(private val logStats: Boolean) :
    HandlerThread("KoiVideoGl", Process.THREAD_PRIORITY_DISPLAY),
    Handler.Callback {

    private class Frame(val buffer: FfmpegVideoOutputBuffer, val surface: Surface, val releaseTimeNs: Long)

    /** 等着上屏的帧。GL 线程跟不上时，已经过了上屏时间的旧帧直接丢掉。 */
    private val queue = ArrayDeque<Frame>()

    @Volatile
    private var handler: Handler? = null

    /** 显示出错后记下来，渲染器下一帧时抛出，让播放报错而不是一直黑屏。 */
    @Volatile
    var failure: Exception? = null
        private set

    private var eglDisplay: EGLDisplay = EGL14.EGL_NO_DISPLAY
    private var eglContext: EGLContext = EGL14.EGL_NO_CONTEXT
    private var eglSurface: EGLSurface = EGL14.EGL_NO_SURFACE
    private var currentSurface: Surface? = null
    private var bufferWidth = 0
    private var bufferHeight = 0
    private var program: GlProgram? = null
    private var quadBuffer = 0
    private val textures = IntArray(3)
    private val textureWidths = IntArray(3)
    private val textureHeights = IntArray(3)

    private val stats = Stats()

    /** 上屏线程来不及画、丢掉的帧，等播放线程取走记进丢帧数。 */
    private val droppedSinceTaken = AtomicInteger()

    /** 上次取以来上屏线程丢掉的帧数。在播放线程上调用。 */
    fun takeDropped(): Int = droppedSinceTaken.getAndSet(0)

    /** 交给 GL 线程上屏，之后由它负责释放 [buffer]。在播放线程上调用。 */
    fun present(buffer: FfmpegVideoOutputBuffer, surface: Surface, releaseTimeNs: Long) {
        if (failure != null) {
            buffer.release()
            return
        }
        val h = handler ?: startThread()
        buffer.presenting = true
        synchronized(queue) { queue.addLast(Frame(buffer, surface, releaseTimeNs)) }
        h.sendEmptyMessage(MSG_PRESENT)
    }

    /** 不再往当前 Surface 上画：断开 EGL，让别的解码器（比如 MediaCodec）能接着用。等 GL 线程做完再返回。 */
    fun detachBlocking() {
        val h = handler ?: return
        val done = CountDownLatch(1)
        h.obtainMessage(MSG_DETACH, done).sendToTarget()
        if (!done.await(BLOCKING_TIMEOUT_MS, TimeUnit.MILLISECONDS)) Log.w(TAG, "Timed out detaching the video surface")
    }

    /** 释放 GL 资源并结束线程。 */
    fun releaseBlocking() {
        val h = handler
        if (h == null) {
            quit()
            return
        }
        val done = CountDownLatch(1)
        h.obtainMessage(MSG_RELEASE, done).sendToTarget()
        if (!done.await(BLOCKING_TIMEOUT_MS, TimeUnit.MILLISECONDS)) {
            Log.w(
                TAG,
                "Timed out releasing the video presenter",
            )
        }
        handler = null
    }

    @Synchronized
    private fun startThread(): Handler {
        handler?.let { return it }
        start()
        return Handler(looper, this).also { handler = it }
    }

    override fun handleMessage(msg: Message): Boolean {
        when (msg.what) {
            MSG_PRESENT -> drainQueue()
            MSG_DETACH -> {
                detach()
                (msg.obj as CountDownLatch).countDown()
            }
            MSG_RELEASE -> {
                detach()
                releaseContext()
                quit()
                (msg.obj as CountDownLatch).countDown()
            }
        }
        return true
    }

    private fun drainQueue() {
        while (true) {
            val dropped = ArrayList<Frame>()
            val frame = synchronized(queue) {
                val nowNs = System.nanoTime()
                while (queue.size > 1 && queue.first().releaseTimeNs < nowNs) dropped += queue.removeFirst()
                queue.removeFirstOrNull()
            }
            for (old in dropped) old.buffer.release()
            stats.dropped += dropped.size
            if (dropped.isNotEmpty()) droppedSinceTaken.addAndGet(dropped.size)
            frame ?: return
            try {
                if (failure == null) draw(frame)
            } catch (e: Exception) {
                Log.e(TAG, "Video rendering failed", e)
                failure = e
                detach()
            } finally {
                frame.buffer.release()
            }
        }
    }

    private fun draw(frame: Frame) {
        val buffer = frame.buffer
        val planes = buffer.yuvPlanes
        if (buffer.mode != C.VIDEO_OUTPUT_MODE_SURFACE_YUV || planes == null) return
        val startNs = System.nanoTime()
        val sideways = FrameRotation.isSideways(buffer.rotationDegrees)
        ensureSurface(
            frame.surface,
            width = if (sideways) buffer.frameHeight else buffer.frameWidth,
            height = if (sideways) buffer.frameWidth else buffer.frameHeight,
        )
        upload(buffer, planes)
        drawQuad(buffer)
        EGLExt.eglPresentationTimeANDROID(eglDisplay, eglSurface, frame.releaseTimeNs)
        if (!EGL14.eglSwapBuffers(eglDisplay, eglSurface)) throw eglException("eglSwapBuffers")
        if (logStats) stats.record(System.nanoTime() - startNs, frame.releaseTimeNs - System.nanoTime())
    }

    private fun ensureSurface(surface: Surface, width: Int, height: Int) {
        if (eglDisplay == EGL14.EGL_NO_DISPLAY) {
            eglDisplay = GlUtil.getDefaultEglDisplay()
            eglContext = GlUtil.createEglContext(eglDisplay)
        }
        if (surface === currentSurface && width == bufferWidth && height == bufferHeight) return
        // 换了 Surface 或画面尺寸：重建 EGL Surface，新尺寸从第一帧就生效
        destroyEglSurface()
        if (surface !== currentSurface) currentSurface?.let(::resetBufferSize)
        currentSurface = surface
        if (nativeSetBufferSize(surface, width, height) != 0) {
            throw GlUtil.GlException("Failed to set the video buffer size to ${width}x$height")
        }
        eglSurface = GlUtil.createEglSurface(eglDisplay, surface, C.COLOR_TRANSFER_SDR, false)
        if (!EGL14.eglMakeCurrent(eglDisplay, eglSurface, eglSurface, eglContext)) throw eglException("eglMakeCurrent")
        bufferWidth = width
        bufferHeight = height
        if (program == null) initGl()
        GLES20.glViewport(0, 0, width, height)
    }

    private fun eglException(call: String) =
        GlUtil.GlException("$call failed: 0x${Integer.toHexString(EGL14.eglGetError())}")

    private fun initGl() {
        program = GlProgram(VERTEX_SHADER, FRAGMENT_SHADER)
        val ids = IntArray(1)
        GLES20.glGenBuffers(1, ids, 0)
        quadBuffer = ids[0]
        val quad = ByteBuffer.allocateDirect(UNIT_QUAD.size * Float.SIZE_BYTES)
            .order(ByteOrder.nativeOrder())
            .asFloatBuffer()
            .put(UNIT_QUAD)
            .position(0)
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, quadBuffer)
        GLES20.glBufferData(GLES20.GL_ARRAY_BUFFER, UNIT_QUAD.size * Float.SIZE_BYTES, quad, GLES20.GL_STATIC_DRAW)
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, 0)
        GLES20.glGenTextures(3, textures, 0)
        for (texture in textures) {
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texture)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
        }
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, 0)
        // 平面按画面宽度紧密排列，行与行之间没有对齐填充
        GLES20.glPixelStorei(GLES20.GL_UNPACK_ALIGNMENT, 1)
        textureWidths.fill(0)
        textureHeights.fill(0)
        GlUtil.checkGlError()
    }

    private fun upload(buffer: FfmpegVideoOutputBuffer, planes: Array<ByteBuffer>) {
        val chromaWidth = (buffer.frameWidth + 1) / 2
        val chromaHeight = (buffer.frameHeight + 1) / 2
        for (i in 0..2) {
            val width = if (i == 0) buffer.frameWidth else chromaWidth
            val height = if (i == 0) buffer.frameHeight else chromaHeight
            val plane = planes[i]
            plane.position(0)
            GLES20.glActiveTexture(GLES20.GL_TEXTURE0 + i)
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, textures[i])
            if (width != textureWidths[i] || height != textureHeights[i]) {
                GLES20.glTexImage2D(
                    GLES20.GL_TEXTURE_2D, 0, GLES20.GL_LUMINANCE, width, height, 0,
                    GLES20.GL_LUMINANCE, GLES20.GL_UNSIGNED_BYTE, plane,
                )
                textureWidths[i] = width
                textureHeights[i] = height
            } else {
                GLES20.glTexSubImage2D(
                    GLES20.GL_TEXTURE_2D, 0, 0, 0, width, height,
                    GLES20.GL_LUMINANCE, GLES20.GL_UNSIGNED_BYTE, plane,
                )
            }
        }
    }

    private fun drawQuad(buffer: FfmpegVideoOutputBuffer) {
        val program = checkNotNull(program)
        program.use()
        val unit = program.getAttributeArrayLocationAndEnable("a_Unit")
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, quadBuffer)
        GLES20.glVertexAttribPointer(unit, 2, GLES20.GL_FLOAT, false, 0, 0)
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, 0)
        GLES20.glUniform1i(program.getUniformLocation("u_Y"), 0)
        GLES20.glUniform1i(program.getUniformLocation("u_U"), 1)
        GLES20.glUniform1i(program.getUniformLocation("u_V"), 2)
        val rotation = FrameRotation.matrix(buffer.rotationDegrees)
        GLES20.glUniformMatrix2fv(program.getUniformLocation("u_Rotation"), 1, false, rotation, 0)
        val conversion = buffer.conversion
        GLES20.glUniformMatrix3fv(program.getUniformLocation("u_Matrix"), 1, false, conversion.matrix, 0)
        GLES20.glUniform3fv(program.getUniformLocation("u_Offset"), 1, conversion.offset, 0)
        // 4:2:0 的色度样本和左边那列亮度对齐（H.264 默认），比按中心采样往左偏了四分之一个色度像素。
        // 宽度是奇数时色度纹理多出半个像素，按比例缩回去。
        val chromaWidth = (buffer.frameWidth + 1) / 2
        val chromaHeight = (buffer.frameHeight + 1) / 2
        GLES20.glUniform2f(
            program.getUniformLocation("u_ChromaScale"),
            buffer.frameWidth / (2f * chromaWidth),
            buffer.frameHeight / (2f * chromaHeight),
        )
        GLES20.glUniform2f(program.getUniformLocation("u_ChromaOffset"), 0.25f / chromaWidth, 0f)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
        GlUtil.checkGlError()
    }

    private fun detach() {
        val dropped = synchronized(queue) { ArrayList(queue).also { queue.clear() } }
        for (frame in dropped) frame.buffer.release()
        try {
            destroyEglSurface()
        } catch (e: GlUtil.GlException) {
            Log.w(TAG, "Failed to destroy the video EGL surface", e)
        }
        currentSurface?.let(::resetBufferSize)
        currentSurface = null
        bufferWidth = 0
        bufferHeight = 0
        if (logStats) stats.flush()
    }

    private fun destroyEglSurface() {
        if (eglSurface == EGL14.EGL_NO_SURFACE) return
        EGL14.eglMakeCurrent(eglDisplay, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
        GlUtil.destroyEglSurface(eglDisplay, eglSurface)
        eglSurface = EGL14.EGL_NO_SURFACE
    }

    /** 还给下一个用这个 Surface 的解码器：缓冲区恢复成默认大小。 */
    private fun resetBufferSize(surface: Surface) {
        if (surface.isValid) nativeSetBufferSize(surface, 0, 0)
    }

    private fun releaseContext() {
        if (eglDisplay == EGL14.EGL_NO_DISPLAY) return
        try {
            // GL 对象跟着上下文一起销毁
            GlUtil.destroyEglContext(eglDisplay, eglContext)
        } catch (e: GlUtil.GlException) {
            Log.w(TAG, "Failed to release the video EGL context", e)
        } finally {
            program = null
            eglDisplay = EGL14.EGL_NO_DISPLAY
            eglContext = EGL14.EGL_NO_CONTEXT
        }
    }

    private external fun nativeSetBufferSize(surface: Surface, width: Int, height: Int): Int

    /** 调试版每 10 秒写一次：每帧 GL 用时，和提交时离上屏还剩多少时间（负数说明晚了）。 */
    private class Stats {
        var frames = 0
        var dropped = 0
        var late = 0
        var totalCostNs = 0L
        var maxCostNs = 0L
        var minMarginNs = Long.MAX_VALUE
        var sinceNs = System.nanoTime()

        fun record(costNs: Long, marginNs: Long) {
            frames++
            totalCostNs += costNs
            maxCostNs = maxOf(maxCostNs, costNs)
            minMarginNs = minOf(minMarginNs, marginNs)
            if (marginNs < 0) late++
            if (System.nanoTime() - sinceNs >= STATS_INTERVAL_NS) flush()
        }

        fun flush() {
            if (frames > 0 || dropped > 0) {
                Log.i(
                    STATS_TAG,
                    "video gl: $frames frames, late $late, dropped $dropped, " +
                        "cost avg %.1f ms max %.1f ms, min margin %.1f ms".format(
                            totalCostNs / 1e6 / maxOf(frames, 1),
                            maxCostNs / 1e6,
                            if (frames > 0) minMarginNs / 1e6 else 0.0,
                        ),
                )
            }
            frames = 0
            dropped = 0
            late = 0
            totalCostNs = 0
            maxCostNs = 0
            minMarginNs = Long.MAX_VALUE
            sinceNs = System.nanoTime()
        }
    }

    private companion object {
        const val TAG = "KoiVideoGl"
        const val STATS_TAG = "KoiDecoders"
        const val STATS_INTERVAL_NS = 10_000_000_000L
        const val BLOCKING_TIMEOUT_MS = 1_000L
        const val MSG_PRESENT = 1
        const val MSG_DETACH = 2
        const val MSG_RELEASE = 3

        val UNIT_QUAD = floatArrayOf(0f, 0f, 1f, 0f, 0f, 1f, 1f, 1f)

        // 色度坐标在顶点着色器里算好：低端 GPU（Mali-400/450）片段着色器只有 16 位浮点，
        // 直接用插值出的坐标取纹理精度才够，在片段着色器里再算会让 1080p 的取样偏掉一个像素
        val VERTEX_SHADER = """
            attribute vec2 a_Unit;
            uniform mat2 u_Rotation;
            uniform vec2 u_ChromaScale;
            uniform vec2 u_ChromaOffset;
            varying vec2 v_Luma;
            varying vec2 v_Chroma;
            void main() {
                gl_Position = vec4(a_Unit * 2.0 - 1.0, 0.0, 1.0);
                // 纹理的第一行是画面顶部，GL 的 y 轴朝上，翻过来
                v_Luma = u_Rotation * (vec2(a_Unit.x, 1.0 - a_Unit.y) - 0.5) + 0.5;
                v_Chroma = v_Luma * u_ChromaScale + u_ChromaOffset;
            }
        """.trimIndent()

        val FRAGMENT_SHADER = """
            precision mediump float;
            uniform sampler2D u_Y;
            uniform sampler2D u_U;
            uniform sampler2D u_V;
            uniform mat3 u_Matrix;
            uniform vec3 u_Offset;
            varying vec2 v_Luma;
            varying vec2 v_Chroma;
            void main() {
                vec3 yuv = vec3(
                    texture2D(u_Y, v_Luma).r,
                    texture2D(u_U, v_Chroma).r,
                    texture2D(u_V, v_Chroma).r);
                gl_FragColor = vec4(u_Matrix * (yuv - u_Offset), 1.0);
            }
        """.trimIndent()
    }
}
