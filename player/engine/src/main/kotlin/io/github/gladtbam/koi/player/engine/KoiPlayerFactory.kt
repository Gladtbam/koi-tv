package io.github.gladtbam.koi.player.engine

import android.content.Context
import android.content.pm.ApplicationInfo
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.util.Util
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.extractor.DefaultExtractorsFactory
import io.github.gladtbam.koi.core.fonts.BundledFonts
import io.github.gladtbam.koi.core.fonts.CjkVariant
import io.github.peerless2012.ass.media.AssHandler
import io.github.peerless2012.ass.media.AssHandlerConfig
import io.github.peerless2012.ass.media.kt.withAssMkvSupport
import io.github.peerless2012.ass.media.kt.withAssSupport
import io.github.peerless2012.ass.media.parser.AssSubtitleParserFactory
import io.github.peerless2012.ass.media.type.AssRenderType
import java.io.File

/** 按设备档位创建播放器。ASS 字幕交给 libass 渲染，叠在视频上，不经过视频画面的处理流程。 */
class KoiPlayerFactory(
    private val context: Context,
    private val deviceTier: DeviceTier,
) {
    /** 调试版把字幕层每帧的耗时定期写进日志。 */
    private val isDebuggable = context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0

    /** 准备字幕字体。第一次要复制约 19 MB，在后台线程调用，不调用的话第一次 [create] 时做。 */
    fun warmUp() {
        SubtitleFonts.prepare(context)
    }

    /**
     * [httpHeaders] 会加在每个网络请求上，包括视频和外挂字幕，用来带上登录令牌。
     * [subtitleVariant] 是 ASS 字幕缺字体时用的字形，按开始播放时选中的字幕定；null 时按系统语言。
     */
    fun create(httpHeaders: Map<String, String> = emptyMap(), subtitleVariant: CjkVariant? = null): KoiPlayback {
        SubtitleFonts.ensureConfigured(context, subtitleVariant ?: BundledFonts.defaultVariant(context))
        // 叠加层渲染：视频照样直接交给硬件合成，HDR 不受影响；字幕由 Koi 自己的字幕层按视频帧来画
        val assHandler = AssHandler(AssRenderType.OVERLAY_OPEN_GL, assConfig())
        val assParserFactory = AssSubtitleParserFactory(assHandler)

        // 能硬解就硬解，音频能直通就直通，设备解不了时用 FFmpeg
        val renderersFactory = KoiRenderersFactory(context, logVideoStats = isDebuggable)
            // 首选硬解初始化失败时，回退到下一个可用解码器
            .setEnableDecoderFallback(true)
            // 加一个把播放位置交给 libass 的渲染器
            .withAssSupport(assHandler)

        val httpDataSource = DefaultHttpDataSource.Factory()
            .setUserAgent(Util.getUserAgent(context, USER_AGENT_NAME))
            .setDefaultRequestProperties(httpHeaders)
            // 反向代理常把 http 跳到 https
            .setAllowCrossProtocolRedirects(true)
            .setConnectTimeoutMs(CONNECT_TIMEOUT_MS)
            .setReadTimeoutMs(READ_TIMEOUT_MS)
        // 外层再包一层，本地文件和 content:// 地址也能播
        val dataSource = DefaultDataSource.Factory(context, httpDataSource)
        // MKV 里的 ASS 字幕和附件字体交给 libass；外挂的 ASS 字幕也由它解析
        val extractorsFactory = DefaultExtractorsFactory().withAssMkvSupport(assParserFactory, assHandler)
        val mediaSourceFactory = DefaultMediaSourceFactory(dataSource, extractorsFactory)
            .setSubtitleParserFactory(assParserFactory)

        val player = ExoPlayer.Builder(context)
            .setRenderersFactory(renderersFactory)
            .setLoadControl(loadControl())
            .setMediaSourceFactory(mediaSourceFactory)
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
        assHandler.init(player)
        if (isDebuggable) player.addAnalyticsListener(DecoderLogger)
        return KoiPlayback(
            player = player,
            assHandler = assHandler,
            subtitlePrerenderConfig = SubtitlePrerenderConfig.forTier(deviceTier),
            logSubtitleStats = isDebuggable,
            // 调试版可以模拟慢设备：往这个文件里写一个毫秒数，字幕每帧额外花这么久
            subtitleDebugLoadFile = if (isDebuggable) File(context.filesDir, DEBUG_SUBTITLE_LOAD_FILE) else null,
        )
    }

    /**
     * libass 的位图缓存默认 128 MB，对 1–2 GB 内存的盒子太大。
     * 渲染分辨率也按档位封顶，画面再大由 GPU 放大，几乎不花时间。
     */
    private fun assConfig(): AssHandlerConfig = when (deviceTier) {
        DeviceTier.HIGH -> AssHandlerConfig(cacheSize = 128, maxRenderPixels = PIXELS_1080P)
        DeviceTier.MID -> AssHandlerConfig(cacheSize = 64, maxRenderPixels = PIXELS_1080P)
        DeviceTier.LOW -> AssHandlerConfig(cacheSize = 32, maxRenderPixels = PIXELS_720P)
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
        const val PIXELS_1080P = 1920 * 1080
        const val PIXELS_720P = 1280 * 720
        const val DEBUG_SUBTITLE_LOAD_FILE = "debug/subtitle-extra-ms"
    }
}
