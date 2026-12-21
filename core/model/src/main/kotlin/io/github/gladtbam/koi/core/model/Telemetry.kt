package io.github.gladtbam.koi.core.model

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** 用户对错误报告的选择。默认没问过，第一次打开 Koi 时询问。 */
enum class TelemetryConsent { UNASKED, ENABLED, DISABLED }

/**
 * 发给开发者的错误报告：崩溃、卡死和播放问题。默认关闭，用户同意后才发；
 * 没同意时崩溃只记在电视上，下次打开时问要不要发这一份。内容见 docs/legal/privacy.zh.md。
 *
 * 无遥测版的安装包里没有发送报告的代码，用 [NoTelemetry]。
 */
interface Telemetry {

    /** 这个安装包能不能发报告。无遥测版，或构建时没有配置接收地址时为 false，界面上不询问、不显示开关。 */
    val available: Boolean

    val consent: StateFlow<TelemetryConsent>

    /** 没同意时记在电视上的上一次崩溃，等用户决定发不发；没有时为 null。 */
    val pendingCrash: StateFlow<PendingCrash?>

    /** 应用启动时调用一次：用户同意过就开始收集，否则只在电视上记下崩溃。 */
    fun start()

    /** 用户开启或关闭错误报告。关闭时删掉电视上还没发出的报告。 */
    fun setConsent(enabled: Boolean)

    /** 报告一次播放问题；用户没开错误报告时什么都不做。 */
    fun reportPlaybackIssue(issue: PlaybackIssue)

    /**
     * 发出 [pendingCrash] 这一份，不管成没成功都从电视上删掉。返回是否交给了发送：
     * 等不到网络时这一份可能发不出去（没开错误报告时不留到下次再发）。
     */
    suspend fun sendPendingCrash(): Boolean

    /** 不发，删掉 [pendingCrash]。 */
    fun discardPendingCrash()
}

/** 电视上记下的一次崩溃。[summary] 是出错的异常和信息，已经去掉网址和令牌。 */
data class PendingCrash(val timeMillis: Long, val summary: String)

/**
 * 一次播放问题。不带片名、文件路径、服务器地址这类信息，只带格式和设备情况，比如
 * `video.codec`、`video.decoder`、`audio.codec`、`subtitle.level`。
 */
data class PlaybackIssue(
    val kind: PlaybackIssueKind,
    /** direct（直接播放）、remux（服务器转封装）或 transcode（服务器转码）。 */
    val method: String,
    /** Media3 的错误名，比如 ERROR_CODE_DECODING_FAILED；不是出错时为 null。 */
    val errorCode: String? = null,
    val details: Map<String, String> = emptyMap(),
)

enum class PlaybackIssueKind(val id: String) {
    /** 直接播放解码失败，改由服务器转码。 */
    DECODE_FALLBACK("decode_fallback"),

    /** FFmpeg 软件解码跟不上。 */
    SOFTWARE_DECODE_TOO_SLOW("software_decode_too_slow"),

    /** 播放出错停下（网络错误除外）。 */
    PLAYBACK_ERROR("playback_error"),

    /** ASS 字幕来不及渲染，降低了字幕质量或漏了帧。 */
    SUBTITLE_DEGRADED("subtitle_degraded"),
}

/** 无遥测版：什么都不收集、不发送。 */
object NoTelemetry : Telemetry {
    override val available = false
    override val consent: StateFlow<TelemetryConsent> = MutableStateFlow(TelemetryConsent.DISABLED).asStateFlow()
    override val pendingCrash: StateFlow<PendingCrash?> = MutableStateFlow<PendingCrash?>(null).asStateFlow()
    override fun start() = Unit
    override fun setConsent(enabled: Boolean) = Unit
    override fun reportPlaybackIssue(issue: PlaybackIssue) = Unit
    override suspend fun sendPendingCrash() = false
    override fun discardPendingCrash() = Unit
}
