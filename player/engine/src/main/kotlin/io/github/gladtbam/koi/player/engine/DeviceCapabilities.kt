package io.github.gladtbam.koi.player.engine

import android.app.ActivityManager
import android.content.Context
import android.hardware.display.DisplayManager
import android.view.Display
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.audio.AudioCapabilities
import io.github.gladtbam.koi.core.model.DynamicRange
import io.github.gladtbam.koi.core.model.VideoStream
import kotlin.math.roundToInt

/** 这台设备能播什么，给设置里的“设备能力”显示。和播放前判断能不能直接播放用的是同一套规则。 */
data class DeviceCapabilities(
    val tier: DeviceTier,
    /** 系统报告的总内存，比标称的小一些。 */
    val memoryBytes: Long,
    /** 屏幕现在的分辨率；读不到时为 null。 */
    val screen: ScreenMode?,
    /** 现在的分辨率下能切换的刷新率，从小到大。 */
    val refreshRates: List<Float>,
    /** 电视支持的 HDR 类型，一种都不支持时为空。 */
    val hdr: List<String>,
    val videos: List<VideoCapability>,
    /** 能原样输出给电视或功放的音频格式。 */
    val passthrough: List<String>,
    /** 解码后的 PCM 最多输出几个声道。 */
    val maxPcmChannels: Int,
) {
    data class ScreenMode(val width: Int, val height: Int)

    companion object {
        /** 要读系统的解码器列表，可能要几百毫秒，不要在主线程调用。 */
        @OptIn(UnstableApi::class)
        fun detect(context: Context, tier: DeviceTier): DeviceCapabilities {
            val memory = ActivityManager.MemoryInfo()
                .also(context.getSystemService(ActivityManager::class.java)::getMemoryInfo)
            val display = context.getSystemService(DisplayManager::class.java)?.getDisplay(Display.DEFAULT_DISPLAY)
            val mode = display?.mode
            val rates = display?.supportedModes.orEmpty()
                .filter { it.physicalWidth == mode?.physicalWidth && it.physicalHeight == mode.physicalHeight }
                .map { it.refreshRate }
                // 59.94 和 60 这类分开列，只去掉误差造成的重复
                .distinctBy { (it * 100).roundToInt() }
                .sorted()
            val audio = AudioCapabilities.getCapabilities(context, AudioAttributes.DEFAULT, null)
            val support = DeviceDecoderSupport()
            return DeviceCapabilities(
                tier = tier,
                memoryBytes = memory.totalMem,
                screen = mode?.let { ScreenMode(it.physicalWidth, it.physicalHeight) },
                refreshRates = rates,
                hdr = DisplayHdr(context).types().map(DisplayHdr::label),
                videos = VideoFormat.entries.map { it.capability(support::decodeBy) },
                passthrough = PASSTHROUGH.filter(audio::supportsEncoding).map(MediaLabels::audioEncoding),
                maxPcmChannels = maxPcmChannels(context),
            )
        }

        @OptIn(UnstableApi::class)
        private val PASSTHROUGH = listOf(
            C.ENCODING_AC3,
            C.ENCODING_E_AC3,
            C.ENCODING_E_AC3_JOC,
            C.ENCODING_DOLBY_TRUEHD,
            C.ENCODING_DTS,
            C.ENCODING_DTS_HD,
        )
    }
}

/**
 * 一种视频格式能播到多大。[limit] 是最高的分辨率和帧率，[decoder] 是用什么解码；
 * 都为 null 表示解不了，要请服务器转码。
 */
data class VideoCapability(val format: VideoFormat, val limit: VideoLimit?, val decoder: DecoderKind?)

/** 常见的分辨率和帧率组合，从高到低。 */
enum class VideoLimit(val label: String, val width: Int, val height: Int, val frameRate: Int) {
    UHD_8K_60("8K", 7680, 4320, 60),
    UHD_8K_30("8K", 7680, 4320, 30),
    UHD_60("4K", 3840, 2160, 60),
    UHD_30("4K", 3840, 2160, 30),
    FULL_HD_60("1080p", 1920, 1080, 60),
    FULL_HD_30("1080p", 1920, 1080, 30),
    HD_60("720p", 1280, 720, 60),
    HD_30("720p", 1280, 720, 30),
}

/** 列出来的视频格式。编码名不翻译；[tenBit] 的另外写上位深。 */
enum class VideoFormat(val label: String, private val codec: String, val tenBit: Boolean = false) {
    H264("H.264", "h264"),
    H264_10("H.264", "h264", tenBit = true),
    HEVC("HEVC", "hevc"),
    HEVC_10("HEVC", "hevc", tenBit = true),
    AV1("AV1", "av1"),
    AV1_10("AV1", "av1", tenBit = true),
    VP9("VP9", "vp9"),
    VP9_10("VP9", "vp9", tenBit = true),
    DOLBY_VISION("Dolby Vision", "hevc"),
    MPEG2("MPEG-2", "mpeg2video"),
    VC1("VC-1", "vc1"),
    MPEG4("MPEG-4", "mpeg4"),
    ;

    internal fun stream(limit: VideoLimit) = VideoStream(
        codec = codec,
        profile = null,
        width = limit.width,
        height = limit.height,
        bitDepth = if (tenBit) 10 else 8,
        frameRate = limit.frameRate.toFloat(),
        dynamicRange = if (this == DOLBY_VISION) DynamicRange.DOLBY_VISION else DynamicRange.SDR,
    )

    /** 从高到低找第一个解得了的。 */
    internal fun capability(decodeBy: (VideoStream) -> DecoderKind?): VideoCapability {
        for (limit in VideoLimit.entries) {
            decodeBy(stream(limit))?.let { return VideoCapability(this, limit, it) }
        }
        return VideoCapability(this, limit = null, decoder = null)
    }
}
