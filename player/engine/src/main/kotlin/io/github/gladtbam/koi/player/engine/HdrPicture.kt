package io.github.gladtbam.koi.player.engine

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DecoderReuseEvaluation
import androidx.media3.exoplayer.analytics.AnalyticsListener
import io.github.gladtbam.koi.core.model.SubtitleLook
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** 视频是哪种 HDR，按视频数据里写的来；不是 HDR 时为 null。 */
@OptIn(UnstableApi::class)
internal fun Format.hdrName(): String? = when {
    sampleMimeType == MimeTypes.VIDEO_DOLBY_VISION -> "Dolby Vision"
    colorInfo?.colorTransfer == C.COLOR_TRANSFER_ST2084 -> "HDR10"
    colorInfo?.colorTransfer == C.COLOR_TRANSFER_HLG -> "HLG"
    else -> null
}

/**
 * 画面是不是按 HDR 显示的：视频是 HDR，也没有转成 SDR（[converting] 说解码器有没有在转；服务器转过的本来就不是 HDR）。
 * 换了视频格式或解码器时重新看。在主线程上用。
 */
@OptIn(UnstableApi::class)
internal class HdrPicture(private val converting: () -> Boolean) : AnalyticsListener {
    private val _shown = MutableStateFlow(false)
    val shown: StateFlow<Boolean> = _shown.asStateFlow()

    /** [shown] 变了。 */
    var onChanged: (() -> Unit)? = null

    private var hdr = false

    override fun onVideoInputFormatChanged(
        eventTime: AnalyticsListener.EventTime,
        format: Format,
        decoderReuseEvaluation: DecoderReuseEvaluation?,
    ) = onFormat(format)

    override fun onVideoDecoderInitialized(
        eventTime: AnalyticsListener.EventTime,
        decoderName: String,
        initializedTimestampMs: Long,
        initializationDurationMs: Long,
    ) = onDecoder()

    fun onFormat(format: Format) {
        hdr = format.hdrName() != null
        onDecoder()
    }

    /** 解码器换了，可能开始或不再转成 SDR。 */
    fun onDecoder() {
        val now = hdr && !converting()
        if (now == _shown.value) return
        _shown.value = now
        onChanged?.invoke()
    }
}

/** 把字幕面板里调的大小和亮度交给画 libass 字幕的 [secondary]，HDR 画面用 HDR 的亮度。界面画的字幕由界面自己调。在主线程上用。 */
internal class AssSubtitleLook(private val hdrPicture: HdrPicture, private val secondary: SecondarySubtitles) {
    var look: SubtitleLook = SubtitleLook()
        set(value) {
            field = value
            apply()
        }

    init {
        hdrPicture.onChanged = ::apply
    }

    private fun apply() = secondary.setLook(look.assSizePercent / 100f, look.brightness(hdrPicture.shown.value) / 100f)
}
