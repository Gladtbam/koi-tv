package io.github.gladtbam.koi.player.engine

import android.content.Context
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.util.Util
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory

/** 按设备档位创建 ExoPlayer。 */
class KoiPlayerFactory(
    private val context: Context,
    private val deviceTier: DeviceTier,
) {
    /** [httpHeaders] 会加在每个网络请求上，包括视频和外挂字幕，用来带上登录令牌。 */
    fun create(httpHeaders: Map<String, String> = emptyMap()): ExoPlayer {
        val renderersFactory = DefaultRenderersFactory(context)
            // 首选硬解初始化失败时，回退到下一个可用解码器
            .setEnableDecoderFallback(true)

        val httpDataSource = DefaultHttpDataSource.Factory()
            .setUserAgent(Util.getUserAgent(context, USER_AGENT_NAME))
            .setDefaultRequestProperties(httpHeaders)
            // 反向代理常把 http 跳到 https
            .setAllowCrossProtocolRedirects(true)
            .setConnectTimeoutMs(CONNECT_TIMEOUT_MS)
            .setReadTimeoutMs(READ_TIMEOUT_MS)
        // 外层再包一层，本地文件和 content:// 地址也能播
        val dataSource = DefaultDataSource.Factory(context, httpDataSource)

        return ExoPlayer.Builder(context)
            .setRenderersFactory(renderersFactory)
            .setLoadControl(loadControl())
            .setMediaSourceFactory(DefaultMediaSourceFactory(dataSource))
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(C.USAGE_MEDIA)
                    .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
                    .build(),
                // 其他应用开始播放声音时暂停
                true,
            )
            .setSeekBackIncrementMs(SEEK_INCREMENT_MS)
            .setSeekForwardIncrementMs(SEEK_INCREMENT_MS)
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
        const val USER_AGENT_NAME = "Koi"
        const val CONNECT_TIMEOUT_MS = 15_000
        const val READ_TIMEOUT_MS = 30_000
        const val SEEK_INCREMENT_MS = 10_000L
    }
}
