package io.github.gladtbam.koi.core.model

import kotlinx.serialization.Serializable

/** 能直通给电视或功放的压缩音频。 */
enum class PassthroughFormat { AC3, E_AC3, DTS, DTS_HD, TRUEHD }

@Serializable
enum class PassthroughMode {
    /** 电视或功放报告支持的都直通。 */
    AUTO,

    /** 都不直通，由 Koi 解码。 */
    OFF,

    /** 按格式选，见 [AudioPassthrough]。 */
    CUSTOM,
}

/**
 * 杜比、DTS 音频要不要直通。有的盒子报告的能力不对，直通后没有声音，要能关掉。
 * 下面几项只在 [PassthroughMode.CUSTOM] 时起作用；打开的也要设备报告支持才直通。
 */
@Serializable
data class AudioPassthrough(
    val mode: PassthroughMode = PassthroughMode.AUTO,
    val ac3: Boolean = true,
    /** 包括带全景声的。 */
    val eAc3: Boolean = true,
    val dts: Boolean = true,
    val dtsHd: Boolean = true,
    val trueHd: Boolean = true,
) {
    /** 按格式选时 [format] 有没有打开，不看 [mode]。 */
    fun isSelected(format: PassthroughFormat): Boolean = when (format) {
        PassthroughFormat.AC3 -> ac3
        PassthroughFormat.E_AC3 -> eAc3
        PassthroughFormat.DTS -> dts
        PassthroughFormat.DTS_HD -> dtsHd
        PassthroughFormat.TRUEHD -> trueHd
    }

    fun withSelected(format: PassthroughFormat, selected: Boolean): AudioPassthrough = when (format) {
        PassthroughFormat.AC3 -> copy(ac3 = selected)
        PassthroughFormat.E_AC3 -> copy(eAc3 = selected)
        PassthroughFormat.DTS -> copy(dts = selected)
        PassthroughFormat.DTS_HD -> copy(dtsHd = selected)
        PassthroughFormat.TRUEHD -> copy(trueHd = selected)
    }

    /** 能不能直通 [format]；为 null 是上面没列出的格式（比如 AC-4），只有全部关掉时才不直通。 */
    fun allows(format: PassthroughFormat?): Boolean = when (mode) {
        PassthroughMode.AUTO -> true
        PassthroughMode.OFF -> false
        PassthroughMode.CUSTOM -> format == null || isSelected(format)
    }
}
