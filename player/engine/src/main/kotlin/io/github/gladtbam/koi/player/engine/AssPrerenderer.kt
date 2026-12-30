package io.github.gladtbam.koi.player.engine

import android.opengl.EGL14
import android.opengl.EGLContext
import android.opengl.GLES20
import android.util.Log
import androidx.media3.common.C
import androidx.media3.common.util.GlUtil
import io.github.peerless2012.ass.AssFrame
import io.github.peerless2012.ass.AssRender
import io.github.peerless2012.ass.AssTexType
import io.github.peerless2012.ass.AssTrack
import io.github.peerless2012.ass.media.AssHandler
import java.io.File
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock
import kotlin.math.roundToInt

/**
 * libass 的预渲染线程。
 *
 * 按预测的视频帧时间提前排版（最多提前 [SubtitlePrerenderConfig.lookaheadUs]），画好的帧放进队列，
 * 显示线程到点直接取用，libass 偶尔一帧慢也拖不住正在上屏的那一帧。显示线程要的帧不在队列里
 * （刚开始播放、跳转、预测不准、画得太慢）时，先画那一帧。跟不上时按 [SubtitleLevelController]
 * 降低排版分辨率、隔帧画动画。
 *
 * 不超过已经缓冲到的位置：MKV 里的字幕是边下载边交给 libass 的，再往后的可能还没读到。
 *
 * libass 只在这个线程上调用。纹理建在和显示线程共享的 GL 上下文里，建好后 glFinish 再交出去。
 */
internal class AssPrerenderer(
    private val assHandler: AssHandler,
    private val sharedContext: EGLContext,
    renderConfig: SubtitleRenderConfig,
    private val bufferedPositionUs: () -> Long,
    private val stats: OverlayFrameStats,
    private val logLevels: Boolean,
    private val debugLoadFile: File?,
    /** 按视频帧画字幕时，取这一帧的时间减去延迟，两条字幕各减各的。 */
    private val subtitleDelays: SubtitleDelays,
    /** 第二条字幕：是 ASS 时在这里一起画，两条的位置在这里摆好。 */
    private val secondary: SecondarySubtitles,
    private val onFrameReady: () -> Unit,
) : Thread("KoiAssPrerender") {

    private class Task(
        val ptsUs: Long,
        val generation: Int,
        val urgent: Boolean,
        val outputWidth: Int,
        val outputHeight: Int,
        val scale: Float,
        /** 隔帧画：这一帧画好后，下一帧沿用它。 */
        val halfRate: Boolean,
        val intervalUs: Long,
    )

    private val config = renderConfig.prerender
    private val primaryOversized = OversizedSubtitles()
    private val secondaryOversized = OversizedSubtitles()
    private val lock = ReentrantLock()
    private val workAvailable = lock.newCondition()

    // 以下由 lock 保护
    private val queue = SubtitleFrameQueue<SubtitleFrame>()
    private val estimator = FrameIntervalEstimator()
    private val levels = SubtitleLevelController(renderConfig.usualPixels)

    init {
        // 字幕层重建时从原样开始
        stats.level = levels.level
    }
    private var running = true

    /** 清空队列时加一。正在画的那帧画完发现变了，就作废。 */
    private var generation = 0
    private var latestVideoPtsUs = C.TIME_UNSET

    /** 显示线程在等的那一帧。 */
    private var wantedPtsUs = C.TIME_UNSET

    /** 最后安排画的一帧，预测从它后面接着排。 */
    private var lastScheduledPtsUs = C.TIME_UNSET
    private var outputWidth = 0
    private var outputHeight = 0
    private val mispredictionTimesNs = ArrayDeque<Long>()
    private var predictionPausedUntilNs = Long.MIN_VALUE

    // 以下只在本线程上用
    private var eglDisplay = EGL14.EGL_NO_DISPLAY
    private var eglContext = EGL14.EGL_NO_CONTEXT
    private var eglSurface = EGL14.EGL_NO_SURFACE
    private var hasGl = false
    private var texType = AssTexType.BITMAP_ALPHA

    /** libass 上一次输出的那一帧，它说"没变"时就是这一帧。不确定时为 null。 */
    private var libassLast: SubtitleFrame? = null

    /** 第二个 libass 渲染器上一次输出的那一帧，和它正在画的轨道。 */
    private var secondaryLast: SubtitleFrame? = null
    private var secondaryTrack: AssTrack? = null

    /** 上一次拼好的帧和拼它用的材料：材料没变时还给同一个对象，显示线程就不用重画。 */
    private var composedLast: SubtitleFrame? = null
    private var composedKey: ComposeKey? = null

    private data class ComposeKey(val primary: SubtitleFrame, val secondary: SubtitleFrame, val shifts: SubtitleShifts)
    private var debugExtraMs = 0
    private var nextDebugCheckNs = 0L

    /** 每帧视频上屏前，由显示线程调用。 */
    fun onVideoFrame(ptsUs: Long) = lock.withLock {
        estimator.onFrame(ptsUs)
        latestVideoPtsUs = ptsUs
        workAvailable.signal()
    }

    /**
     * 取出 [ptsUs] 这一帧，引用交给调用方。还没画好时返回 null，并优先去画它，画好后调用 onFrameReady。
     * 由显示线程调用。线程已经停了的话返回空帧，屏幕上不留旧字幕。
     */
    fun take(ptsUs: Long): SubtitleFrame? = lock.withLock {
        if (!running) return SubtitleFrame.EMPTY
        val frame = queue.take(ptsUs, toleranceUsLocked())
        wantedPtsUs = if (frame == null) ptsUs else C.TIME_UNSET
        // 腾出了位置，或者有急着要的帧
        workAvailable.signal()
        frame
    }

    /** 字幕内容变了（换了字幕轨等），画好的都作废。 */
    fun flush() = lock.withLock {
        clearQueueLocked()
    }

    fun setOutputSize(width: Int, height: Int) = lock.withLock {
        outputWidth = width
        outputHeight = height
        levels.onOutputPixels(width.toLong() * height)
        stats.level = levels.level
        clearQueueLocked()
    }

    /** 有一帧视频到点了字幕还没画好。 */
    fun onMissed() = lock.withLock {
        if (levels.onMissed(System.nanoTime())) onLevelChangedLocked()
    }

    /** 调试日志里用的状态。 */
    fun describe(): String = lock.withLock {
        "level=${levels.level} queued=${queue.size} (${queue.bytes / 1024} KB) gl=$hasGl $texType"
    }

    /** 停止线程，最多等 [timeoutMs] 让它释放 GL 资源。 */
    fun shutdown(timeoutMs: Long) {
        lock.withLock {
            running = false
            workAvailable.signal()
        }
        join(timeoutMs)
    }

    override fun run() {
        initGl()
        try {
            while (true) {
                val task = lock.withLock { nextTaskLocked() } ?: break
                render(task)
            }
        } catch (e: Exception) {
            Log.e(TAG, "Subtitle prerendering stopped", e)
        } catch (e: OutOfMemoryError) {
            // 内存不够时只停字幕，片子接着放
            Log.e(TAG, "Out of memory, subtitle prerendering stopped", e)
        } finally {
            lock.withLock {
                running = false
                queue.clear()
            }
            setLibassLast(null)
            setSecondaryLast(null)
            setComposed(null, null)
            releaseGl()
            // 显示线程可能还在等，让它拿到空帧
            onFrameReady()
        }
    }

    private fun nextTaskLocked(): Task? {
        while (running) {
            val toleranceUs = toleranceUsLocked()
            val wanted = wantedPtsUs
            if (wanted != C.TIME_UNSET && outputWidth > 0) {
                queue.dropBefore(wanted - toleranceUs)
                if (!queue.headMatches(wanted, toleranceUs)) {
                    // 队列里有帧却没有要的那一帧：跳转了，或者预测的时间不准
                    if (queue.size > 0) onMispredictedLocked()
                    clearQueueLocked()
                    return newTaskLocked(wanted, urgent = true)
                }
            }
            val next = nextPredictedPtsLocked(toleranceUs)
            if (next != C.TIME_UNSET) return newTaskLocked(next, urgent = false)
            workAvailable.await()
        }
        return null
    }

    private fun newTaskLocked(ptsUs: Long, urgent: Boolean): Task {
        val intervalUs = estimator.intervalUs
        return Task(
            ptsUs = ptsUs,
            generation = generation,
            urgent = urgent,
            outputWidth = outputWidth,
            outputHeight = outputHeight,
            scale = levels.scale,
            halfRate = levels.halfRate && !urgent && intervalUs != C.TIME_UNSET,
            intervalUs = intervalUs,
        )
    }

    /** 下一帧该提前画的时间。不该画（还没摸清帧率、超出范围、队列满了）时为 [C.TIME_UNSET]。 */
    private fun nextPredictedPtsLocked(toleranceUs: Long): Long {
        if (outputWidth <= 0 || System.nanoTime() < predictionPausedUntilNs) return C.TIME_UNSET
        val intervalUs = estimator.intervalUs
        val base = latestVideoPtsUs
        if (intervalUs == C.TIME_UNSET || base == C.TIME_UNSET) return C.TIME_UNSET
        // 从最近一帧实际的时间往后数，跳过已经安排过的
        val last = lastScheduledPtsUs
        val framesAhead = if (last == C.TIME_UNSET || last < base) 1L else (last - base + toleranceUs) / intervalUs + 1
        val next = base + framesAhead * intervalUs
        if (next - base > config.lookaheadUs) return C.TIME_UNSET
        // 字幕要读到这一帧对应的字幕时间；字幕提前显示时要读得更远
        val buffered = bufferedPositionUs()
        val delayUs =
            subtitleDelays.primary.atUs(next).let {
                if (secondary.isActive) minOf(it, subtitleDelays.secondary.atUs(next)) else it
            }
        if (buffered == C.TIME_UNSET || next - delayUs > buffered) return C.TIME_UNSET
        if (queue.bytes >= config.maxQueueBytes || queue.size >= MAX_QUEUED_FRAMES) return C.TIME_UNSET
        return next
    }

    private fun render(task: Task) {
        val startNs = System.nanoTime()
        val frameWidth = maxOf(1, (task.outputWidth * task.scale).roundToInt())
        val frameHeight = maxOf(1, (task.outputHeight * task.scale).roundToInt())
        stats.setRenderSize(frameWidth, frameHeight)
        val frame = renderWithLibass(task.ptsUs, frameWidth, frameHeight)
        applyDebugLoad(task, frameWidth, frameHeight)
        val costNs = System.nanoTime() - startNs
        stats.recordLibass(costNs, task.urgent)
        publish(task, frame, costNs)
    }

    private fun renderWithLibass(ptsUs: Long, frameWidth: Int, frameHeight: Int): SubtitleFrame {
        // 延迟改了会清空队列，画到一半的帧作废，所以这里直接读当前的延迟
        val primary = renderPrimary(subtitleMillis(ptsUs, subtitleDelays.primary), frameWidth, frameHeight)
        if (!secondary.isActive) {
            setSecondaryLast(null)
            // 控制栏打开时，只有一条字幕也要移到控制栏上方
            if (secondary.bottomLimit >= SubtitlePlacement.NO_LIMIT) {
                setComposed(null, null)
                return primary
            }
            return place(primary, SubtitleFrame.EMPTY, frameHeight)
        }
        val second = renderSecondary(subtitleMillis(ptsUs, subtitleDelays.secondary), frameWidth, frameHeight)
        return place(primary, second, frameHeight)
    }

    private fun subtitleMillis(ptsUs: Long, delay: SubtitleDelay): Long =
        Math.floorDiv(ptsUs - delay.atUs(ptsUs), 1000L)

    /** 第一条字幕（libass-android 选中的那条），引用交给调用方。 */
    private fun renderPrimary(timeMs: Long, frameWidth: Int, frameHeight: Int): SubtitleFrame {
        val render = assHandler.render
        if (render == null) {
            setLibassLast(null)
            return SubtitleFrame.EMPTY
        }
        // 换字幕轨、视频尺寸变化时 libass-android 会自己改帧尺寸，所以每次都设一遍；尺寸没变时 libass 什么也不做
        setFrame(render, frameWidth, frameHeight)
        var assFrame = renderChecked(render, primaryOversized, assHandler.track, timeMs)
        if (assFrame != null && assFrame.changed == 0 && libassLast == null) {
            // libass 说和上次一样，可上次的结果不在手上（中间关过字幕之类），让它整张重新出图
            invalidate(render, frameWidth, frameHeight)
            assFrame = renderChecked(render, primaryOversized, assHandler.track, timeMs)
        }
        return when {
            assFrame == null -> {
                // 没有字幕，或者没调用 libass（字幕关了），分不清它上一次输出的是什么
                setLibassLast(null)
                SubtitleFrame.EMPTY
            }
            // 和上次一样时 libass 不给图片
            assFrame.changed == 0 -> libassLast?.also { it.retain() } ?: SubtitleFrame.EMPTY
            else -> {
                val frame = SubtitleFrame.from(assFrame, frameWidth, frameHeight, texType, uploadBitmaps = hasGl)
                // 显示线程在另一个上下文里用这些纹理，要等上传真正完成
                if (hasGl && frame !== SubtitleFrame.EMPTY) GLES20.glFinish()
                setLibassLast(frame)
                frame
            }
        }
    }

    /** 去掉 [track] 里大得离谱的句子再画。拿着 libass 的锁做完这两步，中间不会又读进来新的句子。 */
    private fun renderChecked(
        render: AssRender,
        oversized: OversizedSubtitles,
        track: AssTrack?,
        timeMs: Long,
    ): AssFrame? = assHandler.ass.lock.withLock {
        oversized.clear(track)
        render.renderFrame(timeMs, texType, secondary.videoColorSpace(track))
    }

    /**
     * 第二条字幕是 ASS 时用第二个 libass 渲染器画，引用交给调用方。外挂字幕选中后才读，读到之前是空帧。
     * 和 [renderPrimary] 一样，libass 说"没变"时沿用上一次的结果。
     */
    private fun renderSecondary(timeMs: Long, frameWidth: Int, frameHeight: Int): SubtitleFrame {
        val track = secondary.assTrack()
        if (track == null) {
            setSecondaryLast(null)
            return SubtitleFrame.EMPTY
        }
        return secondary.withRender { render ->
            if (track !== secondaryTrack) {
                render.setTrack(track)
                secondaryTrack = track
                setSecondaryLast(null)
            }
            // 第二条按第一条同样的视频尺寸和排版尺寸画，两条的字才一样大、位置对得上
            val videoSize = assHandler.videoSize
            if (videoSize.width > 0 && videoSize.height > 0) render.setStorageSize(videoSize.width, videoSize.height)
            setFrame(render, frameWidth, frameHeight)
            var assFrame = renderChecked(render, secondaryOversized, track, timeMs)
            if (assFrame != null && assFrame.changed == 0 && secondaryLast == null) {
                invalidate(render, frameWidth, frameHeight)
                assFrame = renderChecked(render, secondaryOversized, track, timeMs)
            }
            when {
                assFrame == null -> {
                    setSecondaryLast(null)
                    SubtitleFrame.EMPTY
                }
                assFrame.changed == 0 -> secondaryLast?.also { it.retain() } ?: SubtitleFrame.EMPTY
                else -> {
                    val frame = SubtitleFrame.from(assFrame, frameWidth, frameHeight, texType, uploadBitmaps = hasGl)
                    if (hasGl && frame !== SubtitleFrame.EMPTY) GLES20.glFinish()
                    setSecondaryLast(frame)
                    frame
                }
            }
        } ?: SubtitleFrame.EMPTY
    }

    /**
     * 按 [SecondarySubtitles.position] 摆两条字幕，并按 [SecondarySubtitles.bottomLimit] 让开控制栏，拼成一帧；
     * 接管 [primary] 和 [second] 的引用。有一条是 Media3 画的（SRT、PGS 等）时，用界面交来的它的范围来算；
     * 挪它由界面去挪。
     */
    private fun place(primary: SubtitleFrame, second: SubtitleFrame, frameHeight: Int): SubtitleFrame {
        val libass = SubtitleLayouts(primary.layout, second.layout)
        val cues = secondary.cueLayouts
        val shifts = SubtitlePlacement.shifts(
            libass.primary.union(cues.primary),
            libass.secondary.union(cues.secondary),
            secondary.position,
            secondary.bottomLimit,
        )
        val key = ComposeKey(primary, second, shifts)
        val last = composedLast
        val result = if (last != null && key == composedKey) {
            last.also { it.retain() }
        } else {
            val composed = SubtitleFrame.compose(
                listOf(
                    SubtitleFrame.Part(
                        primary,
                        pixels(shifts.primaryTop, frameHeight),
                        pixels(shifts.primaryBottom, frameHeight),
                    ),
                    SubtitleFrame.Part(
                        second,
                        pixels(shifts.secondaryTop, frameHeight),
                        pixels(shifts.secondaryBottom, frameHeight),
                    ),
                ),
                libass,
            )
            setComposed(composed, key)
            composed
        }
        primary.release()
        second.release()
        return result
    }

    private fun pixels(fraction: Float, frameHeight: Int): Int = (fraction * frameHeight).roundToInt()

    private fun setSecondaryLast(frame: SubtitleFrame?) {
        if (frame === secondaryLast) return
        frame?.retain()
        secondaryLast?.release()
        secondaryLast = frame
    }

    private fun setComposed(frame: SubtitleFrame?, key: ComposeKey?) {
        if (frame !== composedLast) {
            frame?.retain()
            composedLast?.release()
            composedLast = frame
        }
        composedKey = key
    }

    /** 画布尺寸，画面有一部分被裁掉时还有画面伸出画布多少，以及对白放大多少。 */
    private fun setFrame(render: AssRender, frameWidth: Int, frameHeight: Int) {
        render.setFrameSize(frameWidth, frameHeight)
        if (secondary.pictureCropped) {
            AssRendererSettings.setCrop(
                render,
                frameWidth,
                frameHeight,
                secondary.pictureCrop,
            )
        }
        if (secondary.dialogueScaled) AssRendererSettings.setDialogueScale(render, secondary.dialogueScale)
    }

    /** 改一次帧尺寸再改回来，libass 会重新配置，下一帧一定给出完整的图片。字形缓存也会清空，只在需要时用。 */
    private fun invalidate(render: AssRender, frameWidth: Int, frameHeight: Int) {
        render.setFrameSize(frameWidth, frameHeight + 2)
        render.setFrameSize(frameWidth, frameHeight)
    }

    private fun setLibassLast(frame: SubtitleFrame?) {
        if (frame === libassLast) return
        frame?.retain()
        libassLast?.release()
        libassLast = frame
    }

    private fun publish(task: Task, frame: SubtitleFrame, costNs: Long) {
        val notify = lock.withLock {
            val last = queue.lastPtsUs
            if (!running || task.generation != generation || (last != C.TIME_UNSET && task.ptsUs <= last)) {
                // 画的过程中队列被清空了，这帧作废
                frame.release()
                return@withLock false
            }
            if (task.intervalUs != C.TIME_UNSET) {
                val budgetNs = task.intervalUs * 1000 * (if (task.halfRate) 2 else 1)
                if (levels.onRendered(costNs, budgetNs, System.nanoTime())) onLevelChangedLocked()
            }
            queue.add(task.ptsUs, frame)
            lastScheduledPtsUs = task.ptsUs
            if (task.halfRate) {
                val heldPtsUs = task.ptsUs + task.intervalUs
                frame.retain()
                queue.add(heldPtsUs, frame)
                lastScheduledPtsUs = heldPtsUs
            }
            wantedPtsUs != C.TIME_UNSET
        }
        if (notify) onFrameReady()
    }

    private fun clearQueueLocked() {
        queue.clear()
        lastScheduledPtsUs = C.TIME_UNSET
        generation++
        workAvailable.signal()
    }

    /** 预测的时间老是对不上（可变帧率之类）时，先停一阵只按实际的帧画，免得反复白画。 */
    private fun onMispredictedLocked() {
        val nowNs = System.nanoTime()
        stats.countMispredicted()
        mispredictionTimesNs.addLast(nowNs)
        while (nowNs - mispredictionTimesNs.first() > MISPREDICTION_WINDOW_NS) mispredictionTimesNs.removeFirst()
        if (mispredictionTimesNs.size >= MISPREDICTIONS_TO_PAUSE) {
            mispredictionTimesNs.clear()
            predictionPausedUntilNs = nowNs + PREDICTION_PAUSE_NS
            if (logLevels) Log.d(TAG, "Frame times are unpredictable, prerendering paused")
        }
    }

    private fun onLevelChangedLocked() {
        stats.level = levels.level
        if (logLevels) {
            Log.d(
                TAG,
                "Subtitle level -> ${levels.level} (scale=${levels.scale}, halfRate=${levels.halfRate})",
            )
        }
    }

    /** 实际的帧时间和预测的相差多少以内算同一帧。字幕的起止时间一般对在两帧正中间，四分之一帧的误差不会算错。 */
    private fun toleranceUsLocked(): Long {
        val intervalUs = estimator.intervalUs
        return if (intervalUs == C.TIME_UNSET) DEFAULT_TOLERANCE_US else intervalUs / 4
    }

    /** 调试版模拟慢设备：文件里写一个毫秒数，每次渲染额外花这么久，按排版像素数折算。 */
    private fun applyDebugLoad(task: Task, frameWidth: Int, frameHeight: Int) {
        val file = debugLoadFile ?: return
        val nowNs = System.nanoTime()
        if (nowNs >= nextDebugCheckNs) {
            nextDebugCheckNs = nowNs + DEBUG_CHECK_INTERVAL_NS
            debugExtraMs = if (file.exists()) file.readText().trim().toIntOrNull() ?: 0 else 0
        }
        val fullPixels = task.outputWidth.toLong() * task.outputHeight
        if (debugExtraMs <= 0 || fullPixels <= 0) return
        sleep(debugExtraMs * (frameWidth.toLong() * frameHeight) / fullPixels)
    }

    private fun initGl() {
        try {
            eglDisplay = GlUtil.getDefaultEglDisplay()
            eglContext = GlUtil.createEglContext(sharedContext, eglDisplay, 2, GlUtil.EGL_CONFIG_ATTRIBUTES_RGBA_8888)
            eglSurface = GlUtil.createFocusedPlaceholderEglSurface(eglContext, eglDisplay)
            // libass 的位图一字节一像素，行宽不一定是 4 的倍数
            GLES20.glPixelStorei(GLES20.GL_UNPACK_ALIGNMENT, 1)
            // 有 GL_EXT_unpack_subimage 时 libass 直接建纹理，没有时（如 Mali-470、模拟器）先出位图再上传
            val extensions = GLES20.glGetString(GLES20.GL_EXTENSIONS).orEmpty()
            texType = if ("GL_EXT_unpack_subimage" in extensions) AssTexType.TEXTURE else AssTexType.BITMAP_ALPHA
            hasGl = true
        } catch (e: GlUtil.GlException) {
            Log.w(TAG, "No shared GL context, subtitle images will be uploaded on the display thread", e)
            releaseGl()
            hasGl = false
            texType = AssTexType.BITMAP_ALPHA
        }
    }

    private fun releaseGl() {
        if (eglDisplay == EGL14.EGL_NO_DISPLAY) return
        try {
            GlUtil.destroyEglSurface(eglDisplay, eglSurface)
            GlUtil.destroyEglContext(eglDisplay, eglContext)
        } catch (e: GlUtil.GlException) {
            Log.e(TAG, "Failed to release the prerender GL context", e)
        } finally {
            eglDisplay = EGL14.EGL_NO_DISPLAY
            eglContext = EGL14.EGL_NO_CONTEXT
            eglSurface = EGL14.EGL_NO_SURFACE
        }
    }

    private companion object {
        const val TAG = "KoiAssPrerender"
        const val DEFAULT_TOLERANCE_US = 1_000L
        const val MAX_QUEUED_FRAMES = 64
        const val MISPREDICTIONS_TO_PAUSE = 3
        const val MISPREDICTION_WINDOW_NS = 2_000_000_000L
        const val PREDICTION_PAUSE_NS = 5_000_000_000L
        const val DEBUG_CHECK_INTERVAL_NS = 1_000_000_000L
    }
}
