package io.github.gladtbam.koi.player.engine

import android.app.ActivityManager
import android.content.Context
import android.content.pm.ApplicationInfo
import android.util.Log
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.Player
import androidx.media3.common.Tracks
import androidx.media3.common.VideoSize
import androidx.media3.common.util.Util
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.TransferListener
import androidx.media3.exoplayer.ExoPlayer
import io.github.gladtbam.koi.core.fonts.BundledFonts
import io.github.gladtbam.koi.core.fonts.CjkVariant
import io.github.gladtbam.koi.core.fonts.FontDirs
import io.github.gladtbam.koi.core.fonts.SubstituteRules
import io.github.gladtbam.koi.core.model.BufferSize
import io.github.gladtbam.koi.core.model.DynamicRange
import io.github.gladtbam.koi.core.model.FontAttachment
import io.github.gladtbam.koi.core.model.HdrVideoMode
import io.github.gladtbam.koi.core.model.MediaVersion
import io.github.gladtbam.koi.core.model.PlainRoutes
import io.github.gladtbam.koi.core.model.ServerRoutes
import io.github.gladtbam.koi.core.model.StreamQuality
import io.github.gladtbam.koi.core.model.TranscodeRequest
import io.github.gladtbam.koi.core.model.VersionSupport
import io.github.gladtbam.koi.core.model.VideoDecoding
import io.github.gladtbam.koi.core.model.isHdr
import io.github.gladtbam.koi.player.engine.CueRecording.recordingCues
import io.github.gladtbam.koi.player.engine.DolbyVisionBaseLayer.withDolbyVisionBaseLayer
import io.github.peerless2012.ass.media.AssHandler
import io.github.peerless2012.ass.media.AssHandlerConfig
import io.github.peerless2012.ass.media.kt.withAssSupport
import io.github.peerless2012.ass.media.type.AssRenderType
import java.io.File
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.runInterruptible

/** 按设备档位创建播放器。ASS 字幕交给 libass 渲染，叠在视频上，不经过视频画面的处理流程。 */
class KoiPlayerFactory(
    private val context: Context,
    private val deviceTier: DeviceTier,
    private val serverRoutes: ServerRoutes,
    /** 这台设备 FFmpeg 软解跟不上的视频（见 [SoftwareDecodeKey]），判断能不能直接播放时不再软解它们。 */
    slowSoftwareDecoding: () -> Set<String> = { emptySet() },
) {
    /** 这台设备能播什么。 */
    val device = DevicePlayback(context, slowSoftwareDecoding)

    /** 调试版把字幕层每帧的耗时定期写进日志。 */
    private val isDebuggable = context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0

    private val debugVideoDecodeLoad = if (isDebuggable) {
        DebugLoadFile(File(context.filesDir, DEBUG_VIDEO_DECODE_FILE))
    } else {
        null
    }

    private val outputs = SoundOutputs(context)

    /** 声音从哪个设备出来，所有播放器共用。音画同步按正在用的那个取值。 */
    val soundOutputs: SoundOutputChoice get() = outputs

    /** 按现在的设置和用户选的设备，声音能分开送到几个音箱。要问系统的音频服务，不要在主线程调用。 */
    fun speakerOutput(tuning: PlaybackTuning): SpeakerOutput = SpeakerOutput.of(context, tuning, outputs.chosenDevice)

    /**
     * 提前读 [url] 这个视频的开头（约 [PRELOAD_SECONDS] 秒，按码率 [bitrate] 算）和跳转索引，开始播放时给 [create] 用。
     * 低档设备内存小，不读；空闲内存不够、读取失败时也返回 null，播放时照常从服务器读。
     */
    suspend fun preload(
        url: String,
        serverUrl: String,
        httpHeaders: Map<String, String>,
        bitrate: Int?,
    ): PreloadedVideo? {
        val limit = when (deviceTier) {
            DeviceTier.HIGH -> 12 * MIB
            DeviceTier.MID -> 8 * MIB
            DeviceTier.LOW -> return null
        }
        val wanted = (bitrate ?: 0).toLong() / 8 * PRELOAD_SECONDS + PRELOAD_HEADER_BYTES
        val bytes = wanted.coerceIn(2L * MIB, limit.toLong()).toInt()
        if (freeJavaMemory() < bytes * 4L) return null
        return try {
            runInterruptible(Dispatchers.IO) {
                videoPreloader(HttpSources(context, serverRoutes, serverUrl, httpHeaders).video()).load(url, bytes)
            }
        } catch (e: IOException) {
            // 不用再读了、中断的时候也是 IOException
            currentCoroutineContext().ensureActive()
            // 异常信息里可能有服务器地址，只记类型
            Log.i(TAG, "preload failed: ${e.javaClass.simpleName}")
            null
        }?.also { if (isDebuggable) Log.i(TAG, "preloaded ${it.sizeBytes / 1024} KiB") }
    }

    /** 准备字幕字体。第一次要复制约 19 MB，在后台线程调用，不调用的话第一次 [create] 时做。 */
    fun warmUp() {
        SubtitleFonts.prepare(context)
    }

    /**
     * [httpHeaders] 会加在每个网络请求上，包括视频和外挂字幕，用来带上登录令牌。
     * [subtitleVariant] 是 ASS 字幕缺字体时用的字形，按开始播放时选中的字幕定；null 时按界面和系统语言。
     * [fonts] 是服务器转码时单独取的字体，字幕开始读之前下载好交给 libass；直接播放时字体从文件里读，不用给。
     * 同一个片子换播放方式时，[carriedFonts] 给上一个播放器的 [KoiPlayback.loadedFonts]，[fonts] 里对得上的就不用再下载。
     * [serverId] 是片子所在的服务器，用它同步下来的后备字体。
     * [substituteRules] 是用户在设置里选的缺字体替代规则。
     * [convertHdr] 为 true 时让解码器把 HDR 转成 SDR 输出，见 [HdrOutput.SDR_ON_DEVICE]。
     * [softwareVideo] 为 true 时 FFmpeg 能解的视频都软解，不用设备的解码器。
     * [tuning] 是设置里替设备档位做的决定，和声音怎么输出。
     * [preloaded] 是用 [preload] 提前读好的，和要播的不是同一个视频时不起作用。
     * [networkOnly] 为 true 时只能读 http 和 https 地址，播别的设备给的地址时用：HLS 列表里可以写任意地址，
     * 不能让它读到电视上的文件。
     * [loading] 是怎么从服务器读视频。
     */
    fun create(
        tuning: PlaybackTuning,
        serverUrl: String? = null,
        httpHeaders: Map<String, String> = emptyMap(),
        subtitleVariant: CjkVariant? = null,
        fonts: List<FontAttachment> = emptyList(),
        carriedFonts: List<LoadedFont> = emptyList(),
        serverId: String? = null,
        substituteRules: SubstituteRules = SubstituteRules(),
        convertHdr: Boolean = false,
        softwareVideo: Boolean = false,
        preloaded: PreloadedVideo? = null,
        networkOnly: Boolean = false,
        loading: VideoLoading = VideoLoading(),
    ): KoiPlayback {
        SubtitleFonts.ensureConfigured(
            context,
            subtitleVariant ?: BundledFonts.defaultVariant(),
            serverId?.let { FontDirs.fallback(context, it) },
            substituteRules,
        )
        val subtitleRenderConfig = SubtitleRenderConfig.of(deviceTier, tuning.subtitleResolution)
        // 叠加层渲染：视频照样直接交给硬件合成，HDR 不受影响；字幕由 Koi 自己的字幕层按视频帧来画
        val assHandler = AssHandler(AssRenderType.OVERLAY_OPEN_GL, deviceTier.assConfig(subtitleRenderConfig.maxPixels))
        // 换上 Koi 的 libass 消息回调，记下选字体的结果，播放信息里列出替代字体。要在渲染字幕之前装好，
        // 所以这里就创建 libass，不等读到 ASS 轨道；没有 ASS 字幕时多加载一个库，开销很小
        val fontLog = AssFontLog.install(assHandler.ass, substituteRules)
        val assParserFactory = KoiAssSubtitleParserFactory(assHandler)
        val subtitleDelays = SubtitleDelays()
        val secondary = SecondarySubtitles(assHandler, assParserFactory)
        val trackSelector = KoiTrackSelector(context)
        val speedControl = PlaybackSpeedControl(trackSelector)
        val audioEffects = AudioEffects(tuning.pcmChannels.maxChannels, outputChannels = {
            maxPcmChannels(context, outputs.chosenDevice)
        })
        // 打开、关掉音效时可能要换一条输出
        audioEffects.onAlteringChanged = trackSelector::reselect
        val fullDepth = FullDepthAudio(
            audioEffects,
            maxChannels = tuning.pcmChannels.maxChannels,
            normalSpeed = speedControl::passthroughAllowed,
            deviceTakesIt = { takesFullDepth(context, outputs.chosenDevice, outputs.forcedDevice != null, it) },
            refusals = outputs.fullDepthRefusals,
        ).takeIf { tuning.fullDepthAudio }
        val dolbyDigitalOutput = DolbyDigitalOutput(enabled = tuning.dolbyDigital)
        val audioDelay = AudioDelay(outputs.current)
        val hdrConverter = HdrConverter(device.toneMapping, enabled = convertHdr)
        val frameAdvancer = FrameAdvancer()

        // 视频能硬解就硬解，解不了时用 FFmpeg（[softwareVideo] 时先用 FFmpeg）；音频能直通就直通，其余一律用 FFmpeg 软解
        val renderersFactory = KoiRenderersFactory(
            context,
            logVideoStats = isDebuggable,
            subtitleDelays = subtitleDelays,
            secondaryOutput = { cueGroup -> secondary.onCues(cueGroup.cues) },
            passthroughAllowed = {
                speedControl.passthroughAllowed && tuning.passthrough.allowsMimeType(it) &&
                    outputs.allowsPassthrough(it)
            },
            effects = audioEffects,
            fullDepth = fullDepth,
            dolbyDigital = dolbyDigitalOutput,
            audioDelay = audioDelay,
            leadingSilenceMillis = tuning.leadingSilence.millis,
            soundOutputs = outputs,
            hdrConverter = hdrConverter,
            frameAdvancer = frameAdvancer,
            preferSoftwareVideo = softwareVideo,
            // 调试版可以模拟软解跟不上：往这个文件里写一个毫秒数，FFmpeg 每解出一帧额外等这么久
            debugExtraDecodeMs = debugVideoDecodeLoad?.let { it::extraMs } ?: { 0 },
        )
            // 首选硬解初始化失败时，回退到下一个可用解码器
            .setEnableDecoderFallback(true)
            // 加一个把播放位置交给 libass 的渲染器
            .withAssSupport(assHandler)

        val memoryClass = context.getSystemService(ActivityManager::class.java).memoryClass
        val bufferBytes = deviceTier.totalBufferMegabytes(tuning.bufferSize, memoryClass) * MIB
        val http = HttpSources(context, serverRoutes, serverUrl, httpHeaders, networkOnly)
        val video = VideoSources(context, http, loading, deviceTier, memoryClass)
        val subtitles = SubtitleSources(
            http,
            assHandler,
            assParserFactory,
            trackSelector,
            subtitleDelays,
            secondary,
            fonts,
            carriedFonts,
            memoryClass,
        )
        val mediaSources = subtitles.mediaSources(
            video = preloaded?.let { PreloadedDataSource.Factory(video.factory, it) } ?: video.factory,
            bufferBytes = bufferBytes,
            playsDolbyVision = { device.playsDolbyVision(context, it) },
        ).setLoadErrorHandlingPolicy(video.recovery)

        val player = ExoPlayer.Builder(context)
            .setRenderersFactory(renderersFactory)
            .setTrackSelector(trackSelector)
            .setLoadControl(video.loadControl(tuning.bufferSize, bufferBytes))
            .setMediaSourceFactory(mediaSources)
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
        speedControl.attach(player)
        val outputFollower = SoundOutputFollower(outputs) {
            player.setPreferredAudioDevice(it)
            trackSelector.reselect()
        }
        outputFollower.start()
        video.recovery.attach(player, frameAdvancer.hold)
        AssTrackRelay(player, assHandler, trackSelector, assParserFactory).start()
        if (isDebuggable) player.addAnalyticsListener(DecoderLogger)
        if (preloaded != null) {
            player.addListener(
                object : Player.Listener {
                    override fun onPlaybackStateChanged(playbackState: Int) {
                        if (playbackState != Player.STATE_READY) return
                        preloaded.clear()
                        player.removeListener(this)
                    }
                },
            )
        }
        return KoiPlayback(
            player = player,
            assHandler = assHandler,
            fontLoader = subtitles.fontLoader,
            playbackFonts = subtitles.playbackFonts,
            subtitleRenderConfig = subtitleRenderConfig,
            logSubtitleStats = isDebuggable,
            // 调试版可以模拟慢设备：往这个文件里写一个毫秒数，字幕每帧额外花这么久
            subtitleDebugLoadFile = if (isDebuggable) File(context.filesDir, DEBUG_SUBTITLE_LOAD_FILE) else null,
            fontLog = fontLog,
            deviceTier = deviceTier,
            subtitleDelays = subtitleDelays,
            trackSelector = trackSelector,
            secondary = secondary,
            assTracks = assParserFactory,
            cueTimeline = subtitles.cueTimeline,
            speedControl = speedControl,
            outputFollower = outputFollower,
            audioEffects = audioEffects,
            audioDelay = audioDelay,
            frames = FrameStepper(frameAdvancer, ExoSteppedPlayer(player, frameAdvancer)),
            dolbyDigital = dolbyDigitalOutput,
            hdrConverter = hdrConverter,
            displayHdr = device.displayHdr,
            bufferingMeter = video.meter(player, frameAdvancer.hold, longerRebuffer = tuning.longerRebuffer),
            parallelLoading = video.parallel,
            storage = video.storage,
            reconnecting = video.recovery.reconnecting,
        )
    }

    private companion object {
        const val TAG = "KoiPlayerFactory"
        const val MIB = 1024 * 1024

        /** 提前读这么长时间的画面，另加文件头。 */
        const val PRELOAD_SECONDS = 4
        const val PRELOAD_HEADER_BYTES = 1L * MIB
        const val SEEK_INCREMENT_MS = 10_000L
        const val DEBUG_SUBTITLE_LOAD_FILE = "debug/subtitle-extra-ms"
        const val DEBUG_VIDEO_DECODE_FILE = "debug/video-decode-extra-ms"
    }
}
