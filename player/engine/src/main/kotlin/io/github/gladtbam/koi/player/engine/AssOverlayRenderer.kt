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
import android.util.Log
import android.view.Surface
import androidx.media3.common.C
import androidx.media3.common.util.GlProgram
import androidx.media3.common.util.GlUtil
import io.github.peerless2012.ass.AssFrame
import io.github.peerless2012.ass.AssRender
import io.github.peerless2012.ass.AssTexType
import io.github.peerless2012.ass.media.AssHandler
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

/**
 * libass 字幕层的渲染线程。
 *
 * 每帧视频送显前，用这一帧自己的时间戳让 libass 排版，再用 `eglPresentationTimeANDROID`
 * 指定和这一帧相同的上屏时间，字幕和视频就在同一次屏幕刷新时显示。
 * 字幕内容没变的帧不重画也不提交，屏幕上保留上一张。
 */
internal class AssOverlayRenderer(
    private val assHandler: AssHandler,
    private val surface: Surface,
    private val logStats: Boolean,
) : HandlerThread("KoiAssOverlay"), Handler.Callback {

    /** [fromVideo] 为 false 的是暂停时的重画，上屏时间就是现在，不算晚。 */
    private class FrameRequest(val ptsUs: Long, val releaseTimeNs: Long, val fromVideo: Boolean)

    /** 还没画的最新一帧。画得比视频慢时，旧的请求直接被新的替换掉，不再补画。 */
    private val pending = AtomicReference<FrameRequest?>()

    @Volatile
    private var handler: Handler? = null

    /** 最近一次画过的视频帧时间，暂停时换字幕、改尺寸要按它重画。 */
    @Volatile
    private var lastPtsUs = C.TIME_UNSET

    private val stats = OverlayFrameStats()

    private var eglDisplay: EGLDisplay = EGL14.EGL_NO_DISPLAY
    private var eglContext: EGLContext = EGL14.EGL_NO_CONTEXT
    private var eglSurface: EGLSurface = EGL14.EGL_NO_SURFACE
    private var program: GlProgram? = null
    private var vertexBuffer = 0
    private var texCoordBuffer = 0

    /** 有 GL_EXT_unpack_subimage 时 libass 直接建纹理，没有时（如 Mali-470、模拟器）先出位图再上传。 */
    private var useNativeTexture = false

    private var width = 0
    private var height = 0

    /** 屏幕上现在有字幕。清空过就不用再清。 */
    private var surfaceDirty = false

    /**
     * 屏幕上显示的就是 libass 上一次给出的结果。libass 只报告和它上一次相比有没有变化，
     * 关过字幕（这期间没调用它）、换过缓冲区之后两边就对不上了。
     */
    private var screenMatchesLibass = true

    /** 按我们的缓冲区尺寸设置过帧尺寸的那个 libass 渲染器。 */
    private var sizedRender: AssRender? = null
    private var sizedWidth = 0
    private var sizedHeight = 0

    private val released = CountDownLatch(1)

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

    /** 没有新的视频帧时（暂停中换字幕等）按上一帧的时间重画，立即上屏。 */
    fun requestRedraw() {
        val ptsUs = lastPtsUs
        if (ptsUs == C.TIME_UNSET) return
        if (pending.getAndSet(FrameRequest(ptsUs, System.nanoTime(), fromVideo = false)) == null) {
            handler?.sendEmptyMessage(MSG_DRAW)
        }
    }

    fun resize(width: Int, height: Int) {
        handler?.obtainMessage(MSG_RESIZE, width, height)?.sendToTarget()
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
                MSG_DRAW -> pending.getAndSet(null)?.let(::draw)
                MSG_RESIZE -> onResize(msg.arg1, msg.arg2)
                MSG_RELEASE -> releaseInternal()
            }
        } catch (e: GlUtil.GlException) {
            Log.e(TAG, "Subtitle rendering failed", e)
            releaseInternal()
        }
        return true
    }

    private fun init() {
        eglDisplay = GlUtil.getDefaultEglDisplay()
        eglContext = GlUtil.createEglContext(eglDisplay)
        eglSurface = GlUtil.createEglSurface(eglDisplay, surface, C.COLOR_TRANSFER_SDR, false)
        EGL14.eglMakeCurrent(eglDisplay, eglSurface, eglSurface, eglContext)

        val extensions = GLES20.glGetString(GLES20.GL_EXTENSIONS).orEmpty()
        useNativeTexture = "GL_EXT_unpack_subimage" in extensions

        program = GlProgram(VERTEX_SHADER, FRAGMENT_SHADER)
        val buffers = IntArray(2)
        GLES20.glGenBuffers(2, buffers, 0)
        vertexBuffer = buffers[0]
        texCoordBuffer = buffers[1]
        uploadStaticBuffer(vertexBuffer, QUAD_POSITIONS)
        uploadStaticBuffer(texCoordBuffer, QUAD_TEX_COORDS)
        // libass 的位图是一字节一像素，行宽不一定是 4 的倍数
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
    }

    private fun onResize(width: Int, height: Int) {
        if (eglDisplay == EGL14.EGL_NO_DISPLAY) return
        this.width = width
        this.height = height
        GLES20.glViewport(0, 0, width, height)
        // 缓冲区换过，原来的内容作废，按上一帧的时间重画
        surfaceDirty = true
        screenMatchesLibass = false
        val ptsUs = lastPtsUs
        if (ptsUs != C.TIME_UNSET) {
            draw(FrameRequest(ptsUs, System.nanoTime(), fromVideo = false))
        } else {
            clear(System.nanoTime())
        }
    }

    private fun draw(request: FrameRequest) {
        if (eglDisplay == EGL14.EGL_NO_DISPLAY || width <= 0 || height <= 0) return
        lastPtsUs = request.ptsUs
        val render = assHandler.render
        if (render == null) {
            clear(request.releaseTimeNs)
            screenMatchesLibass = false
            return
        }
        matchFrameSize(render)

        val startNs = System.nanoTime()
        var frame = renderFrame(render, request.ptsUs)
        if (frame != null && frame.changed == 0 && frame.images == null && !screenMatchesLibass) {
            // libass 说没变，可屏幕上不是它上次的结果，让它整张重新出图
            invalidateLibass(render)
            frame = renderFrame(render, request.ptsUs)
        }
        stats.recordLibass(System.nanoTime() - startNs)
        if (logStats) stats.logIfDue(TAG)

        // 没有结果：这一帧没有字幕，或者字幕关了（这时 libass 根本没被调用）
        if (frame == null) {
            if (surfaceDirty) {
                clear(request.releaseTimeNs)
                stats.recordPresented(System.nanoTime() - startNs, slackNs(request))
            }
            screenMatchesLibass = false
            return
        }
        // 内容没变时 libass 不给图片，只给 changed = 0
        if (frame.changed == 0 && (frame.images == null || screenMatchesLibass)) {
            // 给了图片的话 libass 可能已经建了纹理，要删掉
            deleteTextures(frame)
            stats.recordUnchanged()
            return
        }

        GlUtil.clearFocusedBuffers()
        drawImages(frame)
        present(request.releaseTimeNs)
        surfaceDirty = !frame.images.isNullOrEmpty()
        screenMatchesLibass = true
        stats.recordPresented(System.nanoTime() - startNs, slackNs(request))
    }

    private fun renderFrame(render: AssRender, ptsUs: Long): AssFrame? {
        val texType = if (useNativeTexture) AssTexType.TEXTURE else AssTexType.BITMAP_ALPHA
        return render.renderFrame(ptsUs / 1000, texType, assHandler.videoColorSpace)
    }

    /**
     * 让 libass 忘掉上一次的结果，下一帧一定给出完整的图片。改一次帧尺寸再改回来会让它重新配置，
     * 字形缓存也会清空，所以只在屏幕和它对不上时用。
     */
    private fun invalidateLibass(render: AssRender) {
        render.setFrameSize(width, height + 2)
        render.setFrameSize(width, height)
    }

    /** libass 按我们的缓冲区尺寸排版，画的时候就是一比一，不用缩放。 */
    private fun matchFrameSize(render: AssRender) {
        if (render === sizedRender && sizedWidth == width && sizedHeight == height) return
        render.setFrameSize(width, height)
        sizedRender = render
        sizedWidth = width
        sizedHeight = height
    }

    private fun drawImages(frame: AssFrame) {
        val program = requireNotNull(program)
        program.use()
        val position = program.getAttributeArrayLocationAndEnable("a_Position")
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, vertexBuffer)
        GLES20.glVertexAttribPointer(position, 2, GLES20.GL_FLOAT, false, 0, 0)
        val texCoord = program.getAttributeArrayLocationAndEnable("a_TexCoord")
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, texCoordBuffer)
        GLES20.glVertexAttribPointer(texCoord, 2, GLES20.GL_FLOAT, false, 0, 0)
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, 0)
        val colorUniform = program.getUniformLocation("u_Color")

        for (image in frame.images.orEmpty()) {
            val texId = if (useNativeTexture) image.tex else image.bitmap?.let(GlUtil::createTexture) ?: 0
            if (texId <= 0) continue
            // libass 的颜色是 RRGGBBAA，AA 是透明度：0 不透明
            val r = (image.color ushr 24) and 0xFF
            val g = (image.color ushr 16) and 0xFF
            val b = (image.color ushr 8) and 0xFF
            val a = 0xFF - (image.color and 0xFF)
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texId)
            // GL 的原点在左下角
            GLES20.glViewport(image.x, height - image.y - image.h, image.w, image.h)
            GLES20.glUniform4f(colorUniform, r / 255f, g / 255f, b / 255f, a / 255f)
            GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, 0)
            GlUtil.deleteTexture(texId)
        }
        GLES20.glViewport(0, 0, width, height)
        GlUtil.checkGlError()
    }

    private fun deleteTextures(frame: AssFrame) {
        if (!useNativeTexture) return
        frame.images?.forEach { if (it.tex > 0) GlUtil.deleteTexture(it.tex) }
    }

    private fun clear(releaseTimeNs: Long) {
        if (!surfaceDirty) return
        GlUtil.clearFocusedBuffers()
        present(releaseTimeNs)
        surfaceDirty = false
    }

    /** 和视频帧同一个上屏时间。已经过了的话系统会尽快显示。 */
    private fun present(releaseTimeNs: Long) {
        EGLExt.eglPresentationTimeANDROID(eglDisplay, eglSurface, releaseTimeNs)
        EGL14.eglSwapBuffers(eglDisplay, eglSurface)
    }

    /** 提交时离视频帧上屏还有多久，负数表示晚了。重画没有这个时间，返回 null。 */
    private fun slackNs(request: FrameRequest): Long? =
        if (request.fromVideo) request.releaseTimeNs - System.nanoTime() else null

    private fun releaseInternal() {
        handler = null
        pending.set(null)
        if (eglDisplay != EGL14.EGL_NO_DISPLAY) {
            try {
                program?.delete()
                GlUtil.deleteBuffer(vertexBuffer)
                GlUtil.deleteBuffer(texCoordBuffer)
                GlUtil.destroyEglSurface(eglDisplay, eglSurface)
                GlUtil.destroyEglContext(eglDisplay, eglContext)
            } catch (e: GlUtil.GlException) {
                Log.e(TAG, "Failed to release subtitle GL resources", e)
            } finally {
                program = null
                eglDisplay = EGL14.EGL_NO_DISPLAY
                eglContext = EGL14.EGL_NO_CONTEXT
                eglSurface = EGL14.EGL_NO_SURFACE
            }
        }
        if (logStats) stats.log(TAG)
        quit()
        released.countDown()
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
        const val MSG_INIT = 1
        const val MSG_DRAW = 2
        const val MSG_RESIZE = 3
        const val MSG_RELEASE = 4
        const val RELEASE_TIMEOUT_MS = 1_000L

        val QUAD_POSITIONS = floatArrayOf(-1f, 1f, 1f, 1f, -1f, -1f, 1f, -1f)
        val QUAD_TEX_COORDS = floatArrayOf(0f, 0f, 1f, 0f, 0f, 1f, 1f, 1f)

        val VERTEX_SHADER = """
            attribute vec4 a_Position;
            attribute vec2 a_TexCoord;
            varying vec2 v_TexCoord;
            void main() {
                gl_Position = a_Position;
                v_TexCoord = a_TexCoord;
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
