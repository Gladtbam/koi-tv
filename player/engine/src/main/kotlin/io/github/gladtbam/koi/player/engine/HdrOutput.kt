package io.github.gladtbam.koi.player.engine

import android.content.Context
import android.hardware.display.DisplayManager
import android.view.Display
import io.github.gladtbam.koi.core.model.HdrVideoMode

/** 这次播放 HDR 视频的做法。视频不是 HDR 时是 [ORIGINAL]。 */
enum class HdrOutput {
    /** 原样交给系统显示；电视不支持 HDR 时由系统转。 */
    ORIGINAL,

    /** 让解码器直接输出 SDR，见 [ToneMappingSupport]。 */
    SDR_ON_DEVICE,

    /** 请服务器转码成 SDR。 */
    SDR_ON_SERVER,
    ;

    internal companion object {
        /**
         * [displaySupportsHdr] 是系统报告的电视能力；[decoderConverts] 是解码器能不能输出 SDR；
         * [serverAllowed] 是账号能不能让服务器转码视频，不能时 [HdrVideoMode.SDR_ON_SERVER] 当作自动。
         */
        fun choose(
            mode: HdrVideoMode,
            displaySupportsHdr: Boolean,
            decoderConverts: Boolean,
            serverAllowed: Boolean,
        ): HdrOutput = when (mode) {
            HdrVideoMode.ORIGINAL -> ORIGINAL
            HdrVideoMode.SDR_ON_DEVICE -> when {
                decoderConverts -> SDR_ON_DEVICE
                serverAllowed -> SDR_ON_SERVER
                else -> ORIGINAL
            }
            HdrVideoMode.SDR_ON_SERVER if serverAllowed -> SDR_ON_SERVER
            HdrVideoMode.SDR_ON_SERVER, HdrVideoMode.AUTO ->
                if (!displaySupportsHdr && decoderConverts) SDR_ON_DEVICE else ORIGINAL
        }
    }
}

/** 接的电视支持哪些 HDR，按系统报告的来。有些盒子报得不准，所以设置里可以不看它。 */
internal class DisplayHdr(context: Context) {
    private val displayManager = context.getSystemService(DisplayManager::class.java)

    /** 支持的 HDR 类型，从常见到少见；一种都不支持时为空。 */
    fun types(): List<Int> {
        // 新系统推荐按显示模式查，但那里不管用户在系统设置里关掉的类型，这里要的是实际能用的
        @Suppress("DEPRECATION")
        val supported =
            displayManager?.getDisplay(Display.DEFAULT_DISPLAY)?.hdrCapabilities?.supportedHdrTypes
                ?: return emptyList()
        return ORDER.filter { it in supported }
    }

    fun supportsHdr(): Boolean = types().isNotEmpty()

    fun supportsDolbyVision(): Boolean = Display.HdrCapabilities.HDR_TYPE_DOLBY_VISION in types()

    companion object {
        private const val HDR10_PLUS = 4 // Display.HdrCapabilities.HDR_TYPE_HDR10_PLUS，Android 10 起才有
        private val ORDER = listOf(
            Display.HdrCapabilities.HDR_TYPE_HDR10,
            HDR10_PLUS,
            Display.HdrCapabilities.HDR_TYPE_HLG,
            Display.HdrCapabilities.HDR_TYPE_DOLBY_VISION,
        )

        fun label(type: Int): String = when (type) {
            Display.HdrCapabilities.HDR_TYPE_HDR10 -> "HDR10"
            HDR10_PLUS -> "HDR10+"
            Display.HdrCapabilities.HDR_TYPE_HLG -> "HLG"
            else -> "Dolby Vision"
        }
    }
}
