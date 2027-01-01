package io.github.gladtbam.koi.player.engine

import androidx.media3.common.C
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.LoadControl
import androidx.media3.exoplayer.upstream.DefaultAllocator
import io.github.gladtbam.koi.core.model.BufferSize

/**
 * 直连播放的高码率片源按字节限制缓冲（[targetBytes]），避免低内存设备被大缓冲撑爆；时长最多 [durationMs]。
 * 上限和下限照 Media3 的默认设成一样：缓冲一直补满，不会先放空一截再一口气下载。
 *
 * 有些文件的音频和视频离得很远，例如同一秒的音频排在视频后面几十秒的地方：读到要用的音频之前，内存先被还用不到的
 * 视频占满，Media3 就不再读了，播放停住。所以快要放完（不到 [NEARLY_EMPTY_US]）时占满了也接着读，最多到 [limitBytes]；
 * 还不够时播放器报错，换成服务器重新封装的，见 [decodeFailure]。
 */
internal class KoiLoadControl(
    targetBytes: Int,
    private val limitBytes: Int,
    durationMs: Int = DEFAULT_MAX_BUFFER_MS,
    private val allocator: DefaultAllocator = DefaultAllocator(true, C.DEFAULT_BUFFER_SEGMENT_SIZE),
    /** 播放器现在要不要接着读，见 [DownloadSpeed.onWanted]。 */
    private val onWanted: (Boolean) -> Unit = {},
) : DefaultLoadControl(
    allocator,
    // 网络上的和本地文件用一样的数
    durationMs,
    durationMs,
    durationMs,
    durationMs,
    DEFAULT_BUFFER_FOR_PLAYBACK_MS,
    DEFAULT_BUFFER_FOR_PLAYBACK_MS,
    DEFAULT_BUFFER_FOR_PLAYBACK_AFTER_REBUFFER_MS,
    DEFAULT_BUFFER_FOR_PLAYBACK_AFTER_REBUFFER_MS,
    targetBytes,
    false,
    false,
    DEFAULT_BACK_BUFFER_DURATION_MS,
    DEFAULT_RETAIN_BACK_BUFFER_FROM_KEYFRAME,
) {
    override fun shouldContinueLoading(parameters: LoadControl.Parameters): Boolean {
        val nearlyEmpty =
            parameters.bufferedDurationUs < NEARLY_EMPTY_US && allocator.totalBytesAllocated < limitBytes
        return (nearlyEmpty || super.shouldContinueLoading(parameters)).also(onWanted)
    }

    private companion object {
        /** 卡住后要攒够 2 秒才接着播，见 [DEFAULT_BUFFER_FOR_PLAYBACK_AFTER_REBUFFER_MS]。 */
        const val NEARLY_EMPTY_US = 2_000_000L
    }
}

/** Media3 默认最多缓冲 50 秒，5 Mbps 的片子只要三十来 MB，缓冲再大也用不上。选了更大的缓冲时把时长一起放宽。 */
internal fun loadControl(
    deviceTier: DeviceTier,
    chosen: BufferSize,
    bytes: Int,
    memoryClass: Int,
    onWanted: (Boolean) -> Unit,
): KoiLoadControl {
    val limit = deviceTier.overflowMegabytes(chosen, memoryClass) * 1024 * 1024
    return when (chosen.takeIf { it in deviceTier.bufferSizes(memoryClass) } ?: BufferSize.AUTO) {
        BufferSize.AUTO -> KoiLoadControl(bytes, limit, onWanted = onWanted)
        BufferSize.LARGE -> KoiLoadControl(bytes, limit, LARGE_BUFFER_MS, onWanted = onWanted)
        BufferSize.MAX -> KoiLoadControl(bytes, limit, MAX_BUFFER_MS, onWanted = onWanted)
    }
}

private const val LARGE_BUFFER_MS = 120_000
private const val MAX_BUFFER_MS = 300_000
