package io.github.gladtbam.koi.player.engine

import android.content.Context
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer

/** 按设备档位创建 ExoPlayer。 */
class KoiPlayerFactory(
    private val context: Context,
    private val deviceTier: DeviceTier,
) {
    fun create(): ExoPlayer {
        val renderersFactory = DefaultRenderersFactory(context)
            // 首选硬解初始化失败时，回退到下一个可用解码器
            .setEnableDecoderFallback(true)

        return ExoPlayer.Builder(context)
            .setRenderersFactory(renderersFactory)
            .setLoadControl(loadControl())
            .build()
    }

    /** 直连播放的高码率片源按字节限制缓冲，避免低内存设备被大缓冲撑爆。 */
    private fun loadControl(): DefaultLoadControl {
        val targetBufferBytes = when (deviceTier) {
            DeviceTier.HIGH -> 64 * MIB
            DeviceTier.MID -> 48 * MIB
            DeviceTier.LOW -> 32 * MIB
        }
        return DefaultLoadControl.Builder()
            .setTargetBufferBytes(targetBufferBytes)
            .setPrioritizeTimeOverSizeThresholds(false)
            .build()
    }

    private companion object {
        const val MIB = 1024 * 1024
    }
}
