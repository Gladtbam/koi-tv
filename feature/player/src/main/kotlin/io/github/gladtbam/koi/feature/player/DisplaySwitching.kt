package io.github.gladtbam.koi.feature.player

import io.github.gladtbam.koi.core.data.PlaybackSettings
import io.github.gladtbam.koi.core.model.MediaVersion
import io.github.gladtbam.koi.core.model.StreamQuality
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * 开始播放前请播放页把屏幕换成适合片源的刷新率和分辨率，换好（或者不用换、换不了）再开始播放。
 * 换的时候电视要黑屏一两秒，这期间播放器照样加载，不会白等。播放页一直没回应时也照常开始。
 */
internal class DisplaySwitching(
    private val scope: CoroutineScope,
    /** 可以开始播放了。换回播放前的显示模式时，参数为 null。 */
    private val onSettled: (FrameRateSwitch?) -> Unit,
) {
    private val _request = MutableStateFlow<DisplayModeRequest?>(null)

    /** 要播放页切换的显示模式，见 [DisplayModeRequest]。 */
    val request: StateFlow<DisplayModeRequest?> = _request.asStateFlow()

    /** 等屏幕切换时先不开始播放。 */
    var holding = false
        private set

    /** 上次请播放页换显示模式时要的；没换过，或者已经换回播放前的时为 null。 */
    private var current: DisplayTarget? = null
    private var job: Job? = null

    /**
     * 开始播一个新的，要什么样的显示模式：[target]。返回要不要换；要换时先停着，等播放器建好再调 [begin]。
     * 上一个片子换过显示模式时，这一个不用换也要换回播放前的。
     */
    fun prepare(target: DisplayTarget?): Boolean {
        job?.cancel()
        holding = target != null || current != null
        return holding
    }

    /** 播放中换了画质，视频大小可能跟着变。和现在的一样时返回 false，不动。 */
    fun prepareChange(target: DisplayTarget?): Boolean {
        if (target == current) return false
        holding = true
        return true
    }

    /** 开始换成 [target]，为 null 时换回播放前的。 */
    fun begin(target: DisplayTarget?) {
        val request = DisplayModeRequest(target)
        current = target
        job?.cancel()
        job = scope.launch {
            _request.value = request
            val result = withTimeoutOrNull(TIMEOUT_MS) { request.result.await() }
                ?: FrameRateSwitch.NotApplied(refreshRate = null)
            holding = false
            onSettled(result.takeIf { target != null })
        }
    }

    companion object {
        /** 播放页切换刷新率最多等这么久（等系统换好约 5 秒，再等电视出画面）。 */
        const val TIMEOUT_MS = 8_000L

        /** 按 [quality] 播 [version] 要什么样的显示模式；设置里都关着、或者服务器没给视频信息时为 null。 */
        fun targetFor(version: MediaVersion, settings: PlaybackSettings, quality: StreamQuality): DisplayTarget? {
            // 选了较低的画质时，服务器转出来的画面不超过它的上限
            val size = version.video?.takeIf { settings.matchResolution }
            val target = DisplayTarget(
                frameRate = version.video?.frameRate?.takeIf {
                    settings.autoFrameRate && it in RefreshRateMatcher.FRAME_RATE_RANGE
                },
                width = size?.width?.let { minOf(it, quality.maxWidth ?: it) },
                height = size?.height?.let { minOf(it, quality.maxHeight ?: it) },
            )
            return target.takeIf { it.frameRate != null || it.width != null }
        }

        /** 刚开始播放、屏幕还没换好时，播放信息里写的。 */
        fun startingSwitch(target: DisplayTarget?, settings: PlaybackSettings): FrameRateSwitch = when {
            target != null -> FrameRateSwitch.Pending
            settings.autoFrameRate -> FrameRateSwitch.UnknownFrameRate
            else -> FrameRateSwitch.Disabled
        }
    }
}
