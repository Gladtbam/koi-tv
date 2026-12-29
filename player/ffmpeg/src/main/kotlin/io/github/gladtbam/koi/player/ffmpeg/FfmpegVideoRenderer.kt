package io.github.gladtbam.koi.player.ffmpeg

import android.content.Context
import android.os.Handler
import android.view.Surface
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.util.Util
import androidx.media3.decoder.CryptoConfig
import androidx.media3.decoder.Decoder
import androidx.media3.decoder.DecoderException
import androidx.media3.decoder.DecoderInputBuffer
import androidx.media3.decoder.VideoDecoderOutputBuffer
import androidx.media3.exoplayer.FormatHolder
import androidx.media3.exoplayer.Renderer
import androidx.media3.exoplayer.RendererCapabilities
import androidx.media3.exoplayer.video.DecoderVideoRenderer
import androidx.media3.exoplayer.video.VideoFrameMetadataListener
import androidx.media3.exoplayer.video.VideoFrameReleaseHelper
import androidx.media3.exoplayer.video.VideoRendererEventListener

/**
 * 用 FFmpeg 软解视频的渲染器，排在 MediaCodec 前面，只接 [accepts] 返回 true 的：设备的解码器解不了的，比如 Hi10P。
 *
 * Media3 自带的 DecoderVideoRenderer 只管什么时候出帧：离上屏不到 30 毫秒时交过来，告诉字幕层的上屏时间是“现在”。
 * 软解的画面直接贴到 Surface 上又没法指定上屏时间，视频和字幕就可能差一次屏幕刷新。这里改成和 MediaCodec
 * 那条路一样：用 [VideoFrameReleaseHelper] 算出对齐屏幕刷新的上屏时间，告诉字幕层，再让 [VideoGlPresenter]
 * 按这个时间提交。
 *
 * 对齐后的上屏时间会比按播放位置算的早：帧间距按第一帧摆匀，最多差 20 毫秒，还要再提前 80% 次刷新。
 * 父类离上屏 30 毫秒才交帧，算出来的时间常常已经过了，帧和字幕都赶不上原定的那次刷新。所以交给父类的播放位置
 * 往后挪 [HANDOFF_LEAD_US]，让帧提前 50～60 毫秒交出来（MediaCodec 那条路是 50 毫秒），丢帧的判断再挪回来。
 */
class FfmpegVideoRenderer(
    context: Context,
    allowedJoiningTimeMs: Long,
    eventHandler: Handler?,
    eventListener: VideoRendererEventListener?,
    maxDroppedFramesToNotify: Int,
    logStats: Boolean,
    /** 要不要由它来解。返回 false 时当作不支持，留给 MediaCodec。 */
    private val accepts: (Format) -> Boolean = { true },
    /** 调试用：每解出一帧额外等这么多毫秒，模拟软解跟不上的慢设备。 */
    private val debugExtraDecodeMs: () -> Int = { 0 },
) : DecoderVideoRenderer(allowedJoiningTimeMs, eventHandler, eventListener, maxDroppedFramesToNotify) {

    private val releaseHelper = VideoFrameReleaseHelper(context)
    private val presenter = VideoGlPresenter(logStats)

    private var decoder: FfmpegVideoDecoder? = null
    private var outputMode = C.VIDEO_OUTPUT_MODE_NONE
    private var outputSurface: Surface? = null
    private var frameMetadataListener: VideoFrameMetadataListener? = null

    // 最近一次 render 调用时的播放位置，算上屏时间用
    private var renderPositionUs = 0L
    private var renderElapsedRealtimeUs = 0L
    private var playbackSpeed = 1f
    private var frameDurationNs = C.TIME_UNSET
    private var frameIndex = 0L

    /** 最后交去显示的一帧，按解码器的时间；跳转后还没出过帧时为 [C.TIME_UNSET]。 */
    private var lastFrameTimeUs = C.TIME_UNSET

    /** 正在挪到后面一点的位置，解码器里已经有的帧都留着，见 [supportsResetPositionWithoutKeyFrameReset]。 */
    private var keepDecoder = false

    // renderOutputBuffer 传进来、renderOutputBufferToSurface 要用的
    private var renderingPresentationTimeUs = 0L
    private var renderingFormat: Format? = null

    override fun getName(): String = "KoiFfmpegVideoRenderer"

    override fun supportsFormat(format: Format): Int {
        val mimeType = format.sampleMimeType
        if (!MimeTypes.isVideo(mimeType)) return RendererCapabilities.create(C.FORMAT_UNSUPPORTED_TYPE)
        if (!FfmpegVideoDecoder.isSupported(mimeType) || !accepts(format)) {
            return RendererCapabilities.create(C.FORMAT_UNSUPPORTED_SUBTYPE)
        }
        if (format.cryptoType != C.CRYPTO_TYPE_NONE) return RendererCapabilities.create(C.FORMAT_UNSUPPORTED_DRM)
        return RendererCapabilities.create(
            C.FORMAT_HANDLED,
            RendererCapabilities.ADAPTIVE_NOT_SEAMLESS,
            RendererCapabilities.TUNNELING_NOT_SUPPORTED,
        )
    }

    override fun createDecoder(
        format: Format,
        cryptoConfig: CryptoConfig?,
    ): Decoder<DecoderInputBuffer, out VideoDecoderOutputBuffer, out DecoderException> {
        val threads = Runtime.getRuntime().availableProcessors().coerceIn(1, MAX_THREADS)
        return FfmpegVideoDecoder(format, threads, debugExtraDecodeMs).also {
            it.outputMode = outputMode
            decoder = it
        }
    }

    override fun releaseDecoder() {
        decoder = null
        super.releaseDecoder()
    }

    override fun setDecoderOutputMode(outputMode: Int) {
        this.outputMode = outputMode
        decoder?.outputMode = outputMode
    }

    override fun render(positionUs: Long, elapsedRealtimeUs: Long) {
        renderPositionUs = positionUs
        renderElapsedRealtimeUs = elapsedRealtimeUs
        // 解码出来、交给上屏线程后又来不及画的帧，父类只当作画出来了。记进丢帧数，
        // 播放信息里的丢帧和“软解跟不上”的判断才看得到上屏这一步卡住的情况
        val droppedOnScreen = presenter.takeDropped()
        if (droppedOnScreen > 0) updateDroppedBufferCounters(0, droppedOnScreen)
        try {
            super.render(positionUs + HANDOFF_LEAD_US, elapsedRealtimeUs)
        } catch (e: OutOfMemoryError) {
            // 这里没接住的话播放线程会让整个应用崩溃。按解码失败报，播放器会换别的办法或显示错误
            val cause = FfmpegVideoDecoderException("Out of memory", e)
            throw createRendererException(cause, renderingFormat, PlaybackException.ERROR_CODE_DECODING_FAILED)
        }
    }

    // 父类拿到的 earlyUs 少了 HANDOFF_LEAD_US，加回来再判断，丢帧还是按真实的早晚

    override fun shouldDropOutputBuffer(earlyUs: Long, elapsedRealtimeUs: Long): Boolean =
        super.shouldDropOutputBuffer(earlyUs + HANDOFF_LEAD_US, elapsedRealtimeUs)

    override fun shouldDropBuffersToKeyframe(earlyUs: Long, elapsedRealtimeUs: Long): Boolean =
        super.shouldDropBuffersToKeyframe(earlyUs + HANDOFF_LEAD_US, elapsedRealtimeUs)

    override fun shouldForceRenderOutputBuffer(earlyUs: Long, elapsedSinceLastRenderUs: Long): Boolean =
        super.shouldForceRenderOutputBuffer(earlyUs + HANDOFF_LEAD_US, elapsedSinceLastRenderUs)

    override fun maybeDropBuffersToKeyframe(positionUs: Long): Boolean =
        super.maybeDropBuffersToKeyframe(positionUs - HANDOFF_LEAD_US)

    override fun renderOutputBuffer(
        outputBuffer: VideoDecoderOutputBuffer,
        presentationTimeUs: Long,
        outputFormat: Format,
    ) {
        renderingPresentationTimeUs = presentationTimeUs
        renderingFormat = outputFormat
        super.renderOutputBuffer(outputBuffer, presentationTimeUs, outputFormat)
    }

    override fun renderOutputBufferToSurface(outputBuffer: VideoDecoderOutputBuffer, surface: Surface) {
        presenter.failure?.let {
            outputBuffer.release()
            throw FfmpegVideoDecoderException("Failed to render the video", it)
        }
        lastFrameTimeUs = outputBuffer.timeUs
        val releaseTimeNs = releaseTimeNs(outputBuffer.timeUs, renderingPresentationTimeUs)
        renderingFormat?.let {
            frameMetadataListener?.onVideoFrameAboutToBeRendered(renderingPresentationTimeUs, releaseTimeNs, it, null)
        }
        presenter.present(outputBuffer as FfmpegVideoOutputBuffer, surface, releaseTimeNs)
    }

    /** 和 MediaCodecVideoRenderer（VideoFrameReleaseControl）一样的算法：先按播放位置推算，再对齐到屏幕刷新。 */
    private fun releaseTimeNs(bufferTimeUs: Long, presentationTimeUs: Long): Long {
        val clock = clock
        val nowNs = clock.nanoTime()
        // 暂停时（比如跳转后的第一帧）马上显示
        if (state != Renderer.STATE_STARTED) return nowNs
        val elapsedSinceRenderUs = Util.msToUs(clock.elapsedRealtime()) - renderElapsedRealtimeUs
        val earlyUs = ((bufferTimeUs - renderPositionUs) / playbackSpeed).toLong() - elapsedSinceRenderUs
        return releaseHelper.adjustReleaseTime(
            nowNs + earlyUs * 1_000,
            presentationTimeUs,
            frameDurationNs,
            frameIndex++,
        )
    }

    override fun handleMessage(messageType: Int, message: Any?) {
        when (messageType) {
            // 自己拿着：由 renderOutputBufferToSurface 带着真正的上屏时间通知，不让父类报“现在”
            Renderer.MSG_SET_VIDEO_FRAME_METADATA_LISTENER ->
                frameMetadataListener = message as VideoFrameMetadataListener?
            Renderer.MSG_SET_CHANGE_FRAME_RATE_STRATEGY -> {
                releaseHelper.setChangeFrameRateStrategy(message as Int)
                super.handleMessage(messageType, message)
            }
            Renderer.MSG_SET_VIDEO_OUTPUT -> {
                val surface = message as? Surface
                if (surface !== outputSurface) {
                    // 旧 Surface 可能马上就要销毁，先断开 GL
                    presenter.detachBlocking()
                    outputSurface = surface
                    releaseHelper.onSurfaceChanged(surface)
                }
                super.handleMessage(messageType, message)
            }
            else -> super.handleMessage(messageType, message)
        }
    }

    override fun onInputFormatChanged(formatHolder: FormatHolder) {
        super.onInputFormatChanged(formatHolder)
        val frameRate = formatHolder.format?.frameRate ?: Format.NO_VALUE.toFloat()
        releaseHelper.setSurfaceMediaFrameRate(frameRate)
        frameDurationNs = if (frameRate > 0f) (1_000_000_000.0 / frameRate).toLong() else C.TIME_UNSET
    }

    override fun setPlaybackSpeed(currentPlaybackSpeed: Float, targetPlaybackSpeed: Float) {
        super.setPlaybackSpeed(currentPlaybackSpeed, targetPlaybackSpeed)
        playbackSpeed = currentPlaybackSpeed
        releaseHelper.onPlaybackSpeed(currentPlaybackSpeed)
    }

    override fun onStarted() {
        super.onStarted()
        releaseHelper.onStarted()
    }

    override fun onStopped() {
        releaseHelper.onStopped()
        super.onStopped()
    }

    /**
     * 逐帧前进时位置只往后挪一点，解码器接着往下解就行。父类不管这个参数，每次都清空解码器，
     * 要从上一个关键帧重新解一遍，软解一帧要等上好几秒。
     */
    override fun supportsResetPositionWithoutKeyFrameReset(positionUs: Long): Boolean =
        decoder != null && lastFrameTimeUs != C.TIME_UNSET && positionUs > lastFrameTimeUs

    override fun flushDecoder() {
        if (!keepDecoder) super.flushDecoder()
    }

    override fun onPositionReset(positionUs: Long, joining: Boolean, sampleStreamIsResetToKeyFrame: Boolean) {
        keepDecoder = !sampleStreamIsResetToKeyFrame
        super.onPositionReset(positionUs, joining, sampleStreamIsResetToKeyFrame)
        keepDecoder = false
        if (sampleStreamIsResetToKeyFrame) lastFrameTimeUs = C.TIME_UNSET
        releaseHelper.onPositionReset()
        frameIndex = 0
    }

    override fun onDisabled() {
        // 停用后 Surface 可能交给 MediaCodec，先断开 GL，再释放解码器
        presenter.detachBlocking()
        super.onDisabled()
    }

    override fun onRelease() {
        presenter.releaseBlocking()
        super.onRelease()
    }

    companion object {
        /** Koi 编进 FFmpeg 的解码器能不能软解这种视频。 */
        fun supportsMimeType(mimeType: String?): Boolean = FfmpegVideoDecoder.isSupported(mimeType)

        // FFmpeg 按帧并行的线程数，超过 8 个核也不再多开
        private const val MAX_THREADS = 8

        // 比父类早多少把帧交出来，见类说明
        private const val HANDOFF_LEAD_US = 30_000L
    }
}
