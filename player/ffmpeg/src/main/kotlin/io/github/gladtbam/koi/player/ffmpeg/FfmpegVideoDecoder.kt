package io.github.gladtbam.koi.player.ffmpeg

import android.os.Process
import android.os.SystemClock
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.decoder.Decoder
import androidx.media3.decoder.DecoderException
import androidx.media3.decoder.DecoderInputBuffer
import androidx.media3.decoder.DecoderOutputBuffer
import androidx.media3.decoder.VideoDecoderOutputBuffer
import androidx.media3.decoder.ffmpeg.FfmpegLibrary
import java.nio.ByteBuffer
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executor
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

class FfmpegVideoDecoderException(message: String, cause: Throwable? = null) : DecoderException(message, cause)

/**
 * 解好的一帧：8 位 YUV 平面，按 `initForYuvFrame` 的布局紧密排列（行宽就是画面宽度）。
 *
 * 画面放在原生内存里，用完由 [FfmpegVideoDecoder] 调 [free]。`ByteBuffer.allocateDirect` 占的是 Java 内存：1080p 一帧约
 * 3 MB，8 帧加上播放缓冲，在每个应用只能用 96 MB 的盒子上就快满了。
 */
internal class FfmpegVideoOutputBuffer(owner: DecoderOutputBuffer.Owner<VideoDecoderOutputBuffer>) :
    VideoDecoderOutputBuffer(owner) {
    /** 解出来的画面尺寸，纹理按它上传。[width] 换成了按像素宽高比算出的显示宽度，播放器按它报告画面大小。 */
    var frameWidth = 0
    var frameHeight = 0

    /** 显示时顺时针转多少度，见 [FrameRotation]。[width] 和 [height] 已经是转过来的。 */
    var rotationDegrees = 0
    var conversion = YuvColor.conversionOf(0, 0, 0, 0)

    /** 已经交给上屏线程，由它归还。 */
    @Volatile
    var presenting = false

    /** 让 [data] 至少有 [size] 字节，之后 `initForYuvFrame` 直接用它。 */
    fun ensureCapacity(size: Int) {
        if ((data?.capacity() ?: 0) >= size) return
        free()
        data = nativeAllocate(size) ?: throw OutOfMemoryError("$size bytes for a video frame")
    }

    fun free() {
        data?.let(::nativeFree)
        data = null
        yuvPlanes = null
    }

    private external fun nativeAllocate(size: Int): ByteBuffer?

    private external fun nativeFree(buffer: ByteBuffer)
}

/**
 * 用 FFmpeg 软解视频，给 [FfmpegVideoRenderer] 用。
 *
 * 没有用 Media3 的 SimpleDecoder：它默认送进一包就出一帧，流结束时也不让解码器把压着的帧交出来。
 * FFmpeg 按帧并行解码时手里会压着几帧，用 SimpleDecoder 的话每集最后几帧都会丢。这里按 FFmpeg 的
 * 送包、取帧接口在自己的线程上解：有空的输出缓冲区就取帧，取不到再送包；流结束时送一个空包，把剩下的帧取完。
 *
 * 解好的帧转成 8 位 YUV（高位深的加有序抖动），由 [VideoGlPresenter] 上传显示。
 * 所有 FFmpeg 调用都在解码线程上，包括创建和释放。
 */
internal class FfmpegVideoDecoder(
    format: Format,
    threadCount: Int,
    /** 调试用，见 [FfmpegVideoRenderer]。在解码线程上调用。 */
    private val debugExtraMs: () -> Int = { 0 },
) : Decoder<DecoderInputBuffer, FfmpegVideoOutputBuffer, FfmpegVideoDecoderException> {

    private val codecName = checkNotNull(codecNameOf(format.sampleMimeType)) { "Unsupported ${format.sampleMimeType}" }

    /** 只在解码线程上用。 */
    private val timestamps =
        FrameTimestamps(FrameTimestamps.isDecodeOrder(format.sampleMimeType, format.containerMimeType))
    private val containerPixelRatio = format.pixelWidthHeightRatio
    private val rotationDegrees = format.rotationDegrees

    private val lock = ReentrantLock()
    private val stateChanged = lock.newCondition()
    private val availableInputs = ArrayDeque<DecoderInputBuffer>()
    private val queuedInputs = ArrayDeque<DecoderInputBuffer>()
    private val availableOutputs = ArrayDeque<FfmpegVideoOutputBuffer>()
    private val queuedOutputs = ArrayDeque<FfmpegVideoOutputBuffer>()

    /** 播放器取走、还没归还的帧。 */
    private val dequeuedOutputs = mutableSetOf<FfmpegVideoOutputBuffer>()
    private var dequeuedInput: DecoderInputBuffer? = null

    /** 送进 FFmpeg 时被退回（要先取帧）的那一包，下次再送。 */
    private var pendingInput: DecoderInputBuffer? = null
    private var exception: FfmpegVideoDecoderException? = null
    private var outputStartTimeUs = C.TIME_UNSET
    private var skippedOutputCount = 0
    private var callback: Decoder.Callback? = null
    private var callbackExecutor: Executor? = null
    private var released = false

    /** flush 后先让解码线程清空 FFmpeg 的状态。flush 期间解码线程手里的结果按 [generation] 判断是否作废。 */
    private var needsReset = false
    private var generation = 0

    // 以下由解码线程改，在锁里读写

    /** FFmpeg 里可能有解好的帧：送进新包后为 true，取帧得到“要更多数据”后为 false。 */
    private var mayHaveFrame = false

    /** FFmpeg 不收新包了，要先取帧。 */
    private var sendBlocked = false
    private var inputEnded = false
    private var outputEnded = false

    private val badPackets = BadPackets()

    @Volatile
    var outputMode = C.VIDEO_OUTPUT_MODE_NONE

    // 解码线程独用
    private var nativeContext = 0L
    private val frameInfo = LongArray(INFO_SIZE)

    private val thread: Thread

    init {
        if (!FfmpegLibrary.isAvailable()) throw FfmpegVideoDecoderException("Failed to load the FFmpeg library")
        repeat(INPUT_BUFFER_COUNT) {
            availableInputs += DecoderInputBuffer(DecoderInputBuffer.BUFFER_REPLACEMENT_MODE_DIRECT)
        }
        repeat(OUTPUT_BUFFER_COUNT) {
            availableOutputs += FfmpegVideoOutputBuffer(::releaseOutputBuffer)
        }
        val extraData = extraDataOf(format)
        val created = CountDownLatch(1)
        // FFmpeg 的解码线程从创建它的线程继承优先级，所以在这个线程上创建，不用播放线程的（那是音频级的高优先级）
        thread = Thread({
            Process.setThreadPriority(Process.THREAD_PRIORITY_DISPLAY)
            nativeContext = nativeCreate(codecName, extraData, threadCount, MAX_PIXELS)
            created.countDown()
            if (nativeContext != 0L) decodeLoop()
        }, "KoiFfmpegVideo")
        thread.start()
        awaitUninterruptibly(created)
        if (nativeContext == 0L) throw FfmpegVideoDecoderException("Failed to initialize the $codecName decoder")
    }

    override fun getName(): String = "ffmpeg${FfmpegLibrary.getVersion()}-$codecName"

    override fun setOutputStartTimeUs(outputStartTimeUs: Long) {
        lock.withLock { this.outputStartTimeUs = outputStartTimeUs }
    }

    override fun setCallback(callback: Decoder.Callback, executor: Executor) {
        lock.withLock {
            this.callback = callback
            this.callbackExecutor = executor
        }
    }

    override fun dequeueInputBuffer(): DecoderInputBuffer? = lock.withLock {
        maybeThrowException()
        check(dequeuedInput == null)
        availableInputs.removeFirstOrNull()?.also {
            it.clear()
            dequeuedInput = it
        }
    }

    override fun queueInputBuffer(inputBuffer: DecoderInputBuffer) {
        lock.withLock {
            maybeThrowException()
            require(inputBuffer === dequeuedInput)
            queuedInputs.addLast(inputBuffer)
            dequeuedInput = null
            stateChanged.signalAll()
        }
    }

    override fun dequeueOutputBuffer(): FfmpegVideoOutputBuffer? = lock.withLock {
        maybeThrowException()
        queuedOutputs.removeFirstOrNull()?.also { dequeuedOutputs += it }
    }

    override fun flush() {
        lock.withLock {
            needsReset = true
            generation++
            skippedOutputCount = 0
            dequeuedInput?.let(availableInputs::addLast)
            dequeuedInput = null
            pendingInput?.let(availableInputs::addLast)
            pendingInput = null
            while (queuedInputs.isNotEmpty()) availableInputs.addLast(queuedInputs.removeFirst())
            while (queuedOutputs.isNotEmpty()) queuedOutputs.removeFirst().release()
            stateChanged.signalAll()
        }
    }

    override fun release() {
        lock.withLock {
            released = true
            stateChanged.signalAll()
        }
        var interrupted = false
        while (thread.isAlive) {
            try {
                thread.join()
            } catch (_: InterruptedException) {
                interrupted = true
            }
        }
        if (interrupted) Thread.currentThread().interrupt()
        lock.withLock {
            availableOutputs.forEach { it.free() }
            queuedOutputs.forEach { it.free() }
            // 播放器手里等着上屏的那一帧：父类释放解码器时只是不要它了，不会还回来。
            // 已经交给上屏线程的可能还在用，等它还回来再释放
            dequeuedOutputs.filterNot { it.presenting }.forEach { it.free() }
            availableOutputs.clear()
            queuedOutputs.clear()
            dequeuedOutputs.clear()
        }
    }

    private fun releaseOutputBuffer(buffer: VideoDecoderOutputBuffer) {
        lock.withLock {
            buffer.clear()
            buffer as FfmpegVideoOutputBuffer
            buffer.presenting = false
            dequeuedOutputs -= buffer
            if (released) {
                buffer.free()
                return
            }
            availableOutputs.addLast(buffer)
            stateChanged.signalAll()
        }
    }

    private fun maybeThrowException() {
        exception?.let { throw it }
    }

    // ---- 解码线程 ----

    private fun decodeLoop() {
        try {
            var running = true
            while (running) running = step()
        } catch (e: OutOfMemoryError) {
            // 容器写的是 1080p，解出来却大得多：报错，由播放器换别的办法，不能让应用崩溃
            fail("Out of memory decoding $codecName", e)
        } finally {
            nativeRelease(nativeContext)
            nativeContext = 0L
        }
    }

    private fun fail(message: String, cause: Throwable? = null) {
        lock.withLock { if (exception == null) exception = FfmpegVideoDecoderException(message, cause) }
        // 播放器下次来取帧时就会看到错误
        notifyCallback { it.onOutputBufferAvailable() }
    }

    private fun canReceive() = mayHaveFrame && !outputEnded && availableOutputs.isNotEmpty()

    private fun canSend() = !sendBlocked && !inputEnded && (pendingInput != null || queuedInputs.isNotEmpty())

    /** 做一步：清空状态、取一帧或送一包。返回 false 表示解码器已释放。 */
    private fun step(): Boolean {
        var reset = false
        var output: FfmpegVideoOutputBuffer? = null
        var input: DecoderInputBuffer? = null
        val stepGeneration: Int
        val startTimeUs: Long
        lock.withLock {
            while (!released && !needsReset && (exception != null || (!canReceive() && !canSend()))) {
                stateChanged.await()
            }
            if (released) return false
            when {
                needsReset -> {
                    needsReset = false
                    reset = true
                    mayHaveFrame = false
                    sendBlocked = false
                    inputEnded = false
                    outputEnded = false
                    badPackets.onFlush()
                }
                canReceive() -> output = availableOutputs.removeFirst()
                else -> {
                    input = pendingInput ?: queuedInputs.removeFirst()
                    pendingInput = null
                }
            }
            stepGeneration = generation
            startTimeUs = outputStartTimeUs
        }
        when {
            reset -> {
                nativeFlush(nativeContext)
                timestamps.reset()
            }
            output != null -> receive(output, stepGeneration, startTimeUs)
            input != null -> send(input, stepGeneration)
        }
        return true
    }

    private fun send(input: DecoderInputBuffer, stepGeneration: Int) {
        val result = if (input.isEndOfStream) {
            nativeSendEndOfStream(nativeContext)
        } else {
            val data = input.data
            if (data == null || data.limit() == 0) {
                // 空包对 FFmpeg 来说是“送完了”，会报错；当成坏包跳过
                RESULT_INVALID_DATA
            } else {
                timestamps.onInput(input.timeUs)
                nativeSendPacket(
                    nativeContext,
                    data,
                    data.limit(),
                    input.timeUs,
                    input.isKeyFrame,
                    timestamps.decodeOrder,
                )
            }
        }
        var inputReleased = true
        lock.withLock {
            if (stepGeneration != generation) {
                availableInputs.addLast(input)
                return@withLock
            }
            when (result) {
                RESULT_OK -> {
                    if (input.isEndOfStream) inputEnded = true
                    mayHaveFrame = true
                    availableInputs.addLast(input)
                }
                RESULT_AGAIN -> {
                    // FFmpeg 手里有帧要先取，这一包留着下次再送
                    pendingInput = input
                    sendBlocked = true
                    mayHaveFrame = true
                    inputReleased = false
                }
                RESULT_INVALID_DATA -> {
                    // 坏包跳过，按少出一帧算，播放器那边的计数才对得上
                    skippedOutputCount++
                    availableInputs.addLast(input)
                    onInvalidDataLocked()
                }
                else -> {
                    skippedOutputCount++
                    availableInputs.addLast(input)
                    // 结尾的空包没送进去的话，等不到最后几帧
                    onErrorLocked(result, giveUp = input.isEndOfStream)
                }
            }
        }
        if (inputReleased) notifyCallback { it.onInputBufferAvailable() }
    }

    private fun receive(output: FfmpegVideoOutputBuffer, stepGeneration: Int, startTimeUs: Long) {
        var result = nativeReceiveFrame(nativeContext, frameInfo)
        var skip = false
        if (result == RESULT_OK) {
            debugExtraMs().let { if (it > 0) SystemClock.sleep(it.toLong()) }
            val timeUs = timestamps.onOutput(frameInfo[INFO_TIME_US], frameInfo[INFO_REORDER_DELAY].toInt())
            // 跳转后解码起点到目标位置之间的帧只解不显示，也不用转换
            skip = startTimeUs != C.TIME_UNSET && timeUs < startTimeUs
            if (!skip) result = fill(output, timeUs)
        }
        var queued = false
        lock.withLock {
            if (stepGeneration != generation) {
                output.clear()
                availableOutputs.addLast(output)
                return@withLock
            }
            when (result) {
                RESULT_OK -> {
                    sendBlocked = false
                    badPackets.onFrame()
                    if (skip) {
                        skippedOutputCount++
                        output.clear()
                        availableOutputs.addLast(output)
                    } else {
                        output.skippedOutputBufferCount = skippedOutputCount
                        skippedOutputCount = 0
                        queuedOutputs.addLast(output)
                        queued = true
                    }
                }
                RESULT_AGAIN -> {
                    mayHaveFrame = false
                    sendBlocked = false
                    availableOutputs.addLast(output)
                }
                RESULT_END -> {
                    outputEnded = true
                    mayHaveFrame = false
                    output.clear()
                    output.addFlag(C.BUFFER_FLAG_END_OF_STREAM)
                    queuedOutputs.addLast(output)
                    queued = true
                }
                RESULT_INVALID_DATA -> {
                    sendBlocked = false
                    skippedOutputCount++
                    output.clear()
                    availableOutputs.addLast(output)
                    onInvalidDataLocked()
                }
                RESULT_UNSUPPORTED_FORMAT -> {
                    exception = FfmpegVideoDecoderException("Unsupported pixel format from $codecName")
                    availableOutputs.addLast(output)
                }
                else -> {
                    sendBlocked = false
                    skippedOutputCount++
                    output.clear()
                    availableOutputs.addLast(output)
                    onErrorLocked(result, giveUp = false)
                }
            }
        }
        if (queued) notifyCallback { it.onOutputBufferAvailable() }
    }

    /** 一直解不出一帧（比如画面大得超过 [MAX_PIXELS]，FFmpeg 不肯解）就不再等下去。 */
    private fun onInvalidDataLocked() {
        if (badPackets.onInvalidData() && exception == null) {
            exception = FfmpegVideoDecoderException("No frame decoded from many packets of $codecName")
        }
    }

    private fun onErrorLocked(result: Int, giveUp: Boolean) {
        if ((badPackets.onOtherError() || giveUp) && exception == null) {
            exception = FfmpegVideoDecoderException("Failed to decode $codecName ($result)")
        }
    }

    /** 把刚取出的帧转成 8 位 YUV 写进 [output]。 */
    private fun fill(output: FfmpegVideoOutputBuffer, timeUs: Long): Int {
        val width = frameInfo[INFO_WIDTH].toInt()
        val height = frameInfo[INFO_HEIGHT].toInt()
        val conversion = YuvColor.conversionOf(
            frameInfo[INFO_COLORSPACE].toInt(),
            frameInfo[INFO_COLOR_RANGE].toInt(),
            width,
            height,
        )
        val mode = outputMode
        output.timeUs = timeUs
        output.mode = mode
        output.frameWidth = width
        output.frameHeight = height
        output.conversion = conversion
        // 没有输出（比如 Surface 刚销毁）时不用转换，播放器只按时间跳过这些帧
        val result = if (mode == C.VIDEO_OUTPUT_MODE_NONE) {
            output.width = width
            output.height = height
            RESULT_OK
        } else {
            val uvStride = (width + 1) / 2
            output.ensureCapacity(width * height + 2 * uvStride * ((height + 1) / 2))
            if (!output.initForYuvFrame(width, height, width, uvStride, conversion.standard.media3Colorspace)) {
                return RESULT_ERROR
            }
            nativeCopyFrame(nativeContext, checkNotNull(output.data), width, uvStride)
        }
        val displayWidth = YuvColor.displayWidth(
            width,
            containerPixelRatio,
            frameInfo[INFO_SAR_NUM],
            frameInfo[INFO_SAR_DEN],
        )
        val sideways = FrameRotation.isSideways(rotationDegrees)
        output.rotationDegrees = rotationDegrees
        output.width = if (sideways) height else displayWidth
        output.height = if (sideways) displayWidth else height
        return result
    }

    private inline fun notifyCallback(crossinline action: (Decoder.Callback) -> Unit) {
        val (callback, executor) = lock.withLock { callback to callbackExecutor }
        if (callback != null && executor != null) executor.execute { action(callback) }
    }

    private external fun nativeCreate(codecName: String, extraData: ByteArray?, threadCount: Int, maxPixels: Long): Long

    private external fun nativeSendPacket(
        context: Long,
        data: ByteBuffer,
        size: Int,
        timeUs: Long,
        keyFrame: Boolean,
        /** true 时 [timeUs] 当成解码时间送进去，见 [FrameTimestamps]。 */
        decodeOrder: Boolean,
    ): Int

    private external fun nativeSendEndOfStream(context: Long): Int

    private external fun nativeReceiveFrame(context: Long, info: LongArray): Int

    private external fun nativeCopyFrame(context: Long, output: ByteBuffer, yStride: Int, uvStride: Int): Int

    private external fun nativeFlush(context: Long)

    private external fun nativeRelease(context: Long)

    companion object {
        // 和 koi_ffmpeg_video.cc 对应
        private const val RESULT_OK = 0
        private const val RESULT_AGAIN = 1
        private const val RESULT_END = 2
        private const val RESULT_INVALID_DATA = 3
        private const val RESULT_ERROR = -1
        private const val RESULT_UNSUPPORTED_FORMAT = -2

        private const val INFO_TIME_US = 0
        private const val INFO_WIDTH = 1
        private const val INFO_HEIGHT = 2
        private const val INFO_COLORSPACE = 3
        private const val INFO_COLOR_RANGE = 4
        private const val INFO_SAR_NUM = 5
        private const val INFO_SAR_DEN = 6
        private const val INFO_REORDER_DELAY = 7
        private const val INFO_SIZE = 8

        /**
         * 比 4K 还大的画面不解：软解只用在 1080p 以下的片子上，但那是按容器写的大小判断的，写错或故意写错时
         * FFmpeg 会按实际大小占内存，一个 8K 的片子就要上 GB，系统会直接关掉 Koi。
         */
        private const val MAX_PIXELS = 4096L * 2304

        // 送完的包 FFmpeg 会自己复制，输入缓冲区很快就还回来，不用多
        private const val INPUT_BUFFER_COUNT = 8

        // 提前解好的帧，用来扛住关键帧这类解得慢的帧。1080p 一帧约 3 MB
        private const val OUTPUT_BUFFER_COUNT = 8

        /** Koi 编进 FFmpeg 的视频解码器，名字和 build-ffmpeg.sh 的 VIDEO_DECODERS 对应。 */
        fun codecNameOf(mimeType: String?): String? = when (mimeType) {
            MimeTypes.VIDEO_H264 -> "h264"
            MimeTypes.VIDEO_H265 -> "hevc"
            MimeTypes.VIDEO_VC1 -> "vc1"
            MimeTypes.VIDEO_MPEG2 -> "mpeg2video"
            MimeTypes.VIDEO_MP4V -> "mpeg4"
            else -> null
        }

        /**
         * FFmpeg 能不能软解这种视频。不用 [FfmpegLibrary.supportsFormat]：它是 Media3 原样复制来的，
         * 只认得 H.264 和 HEVC。
         */
        fun isSupported(mimeType: String?): Boolean {
            val codecName = codecNameOf(mimeType) ?: return false
            return FfmpegLibrary.isAvailable() && nativeHasDecoder(codecName)
        }

        @JvmStatic
        private external fun nativeHasDecoder(codecName: String): Boolean

        private fun awaitUninterruptibly(latch: CountDownLatch) {
            var interrupted = false
            while (true) {
                try {
                    latch.await()
                    break
                } catch (_: InterruptedException) {
                    interrupted = true
                }
            }
            if (interrupted) Thread.currentThread().interrupt()
        }

        /** H.264 的 SPS、PPS 在 Media3 里已经带上了起始码，按顺序拼起来就是 FFmpeg 认的 Annex B 格式。 */
        private fun extraDataOf(format: Format): ByteArray? {
            if (format.initializationData.isEmpty()) return null
            val size = format.initializationData.sumOf { it.size }
            val out = ByteArray(size)
            var offset = 0
            for (data in format.initializationData) {
                data.copyInto(out, offset)
                offset += data.size
            }
            return out
        }
    }
}
