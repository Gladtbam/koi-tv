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
) : PlaybackDevice {
    /** 调试版把字幕层每帧的耗时定期写进日志。 */
    private val isDebuggable = context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0

    private val decoderSupport = DeviceDecoderSupport(slowSoftwareDecoding)

    private val debugVideoDecodeLoad = if (isDebuggable) {
        DebugLoadFile(File(context.filesDir, DEBUG_VIDEO_DECODE_FILE))
    } else {
        null
    }

    // 账号不能让服务器转码视频时，软解跟不上也只能在本机播
    private val decoderSupportIgnoringSlow = DeviceDecoderSupport()

    private val toneMapping = ToneMappingSupport()
    private val displayHdr = DisplayHdr(context)
    private val outputs = SoundOutputs(context)

    /** 声音从哪个设备出来，所有播放器共用。音画同步按正在用的那个取值。 */
    val soundOutputs: SoundOutputChoice get() = outputs

    /** 按现在的设置和用户选的设备，声音能分开送到几个音箱。要问系统的音频服务，不要在主线程调用。 */
    fun speakerOutput(tuning: PlaybackTuning): SpeakerOutput = SpeakerOutput.of(context, tuning, outputs.chosenDevice)

    /** 第一次遇到 HDR 视频时要创建一次解码器来问它能不能转成 SDR，几十到上百毫秒。 */
    override fun hdrOutput(version: MediaVersion, mode: HdrVideoMode, serverAllowed: Boolean): HdrOutput {
        val video = version.video?.takeIf { it.dynamicRange.isHdr } ?: return HdrOutput.ORIGINAL
        // 原样播放时也问：播放信息里要写明解码器能不能转，画面发灰时好知道该怎么设置
        val converts =
            decoderSupport.deviceDecoder(video, displayHdr.supportsDolbyVision())?.let { (decoder, mimeType) ->
                toneMapping.supports(
                    ToneMappingQuery(
                        decoder = decoder,
                        mimeType = mimeType,
                        hlg = mimeType != MimeTypes.VIDEO_DOLBY_VISION &&
                            (
                                video.dynamicRange == DynamicRange.HLG ||
                                    video.dynamicRange == DynamicRange.DOLBY_VISION_HLG
                                ),
                        uhd = isUhd(video.width ?: 0, video.height ?: 0),
                    ),
                )
            } == true
        return HdrOutput.choose(mode, displayHdr.supportsHdr(), converts, serverAllowed)
    }

    /**
     * 不知道是不是 HDR 的视频（投屏来的），[create] 的 `convertHdr` 该给什么。给 true 也只转解码器转得了的 HDR 视频；
     * 没有服务器可以帮忙转码。
     */
    fun convertsUnknownHdr(mode: HdrVideoMode): Boolean =
        HdrOutput.choose(mode, displayHdr.supportsHdr(), decoderConverts = true, serverAllowed = false) ==
            HdrOutput.SDR_ON_DEVICE

    private fun support(options: DecodeOptions): DecoderSupport {
        val device = if (options.avoidSlowSoftware) decoderSupport else decoderSupportIgnoringSlow
        val base = when (options.decoding) {
            VideoDecoding.AUTO -> device
            VideoDecoding.SOFTWARE -> SoftwareOnlyDecoderSupport(device, device::softwareDecoding)
            VideoDecoding.SERVER -> ServerOnlyDecoderSupport(device)
        }
        return if (options.hdrToSdr) SdrOnlyDecoderSupport(base) else base
    }

    override fun softwareDecoding(version: MediaVersion): DecodingAbility =
        version.video?.let(decoderSupport::softwareDecoding) ?: DecodingAbility.UNSUPPORTED

    override fun videoDecoding(version: MediaVersion, chosen: VideoDecoding, serverAllowed: Boolean): VideoDecoding =
        when (chosen) {
            VideoDecoding.AUTO -> VideoDecoding.AUTO
            VideoDecoding.SOFTWARE ->
                if (softwareDecoding(version) == DecodingAbility.UNSUPPORTED) {
                    VideoDecoding.AUTO
                } else {
                    VideoDecoding.SOFTWARE
                }
            VideoDecoding.SERVER -> if (serverAllowed) VideoDecoding.SERVER else VideoDecoding.AUTO
        }

    override fun directPlayReason(
        version: MediaVersion,
        audioIndex: Int?,
        quality: StreamQuality,
        options: DecodeOptions,
    ): TranscodeReason? = DirectPlayCheck.reason(version, audioIndex, support(options), quality)

    /**
     * 这台设备怎么播 [version]，一部片有几个版本时用来挑。软解跟不上的不算能直接播放。
     * [chosen] 是为这部剧选的解码方式，[serverAllowed] 是账号能不能让服务器转码视频。不要在主线程调用。
     */
    fun versionSupport(
        version: MediaVersion,
        audioIndex: Int?,
        quality: StreamQuality,
        hdrMode: HdrVideoMode,
        chosen: VideoDecoding,
        serverAllowed: Boolean,
    ): VersionSupport {
        val hdr = hdrOutput(version, hdrMode, serverAllowed)
        val options = DecodeOptions(
            hdrToSdr = hdr == HdrOutput.SDR_ON_SERVER,
            decoding = videoDecoding(version, chosen, serverAllowed),
        )
        // 设置成不转换时，用户说了这台电视能显示 HDR，只是系统报得不对
        val showsHdr = hdr == HdrOutput.ORIGINAL && (hdrMode == HdrVideoMode.ORIGINAL || displayHdr.supportsHdr())
        return VersionSupport(
            direct = directPlayReason(version, audioIndex, quality, options) == null,
            reencodes = reencodesVideo(version, quality = quality, options = options),
            losesHdr = version.video?.dynamicRange?.isHdr == true && !showsHdr,
            software = options.decoding == VideoDecoding.SOFTWARE ||
                version.video?.let(decoderSupport::decodeBy) == DecoderKind.FFMPEG,
        )
    }

    override fun reencodesVideo(
        version: MediaVersion,
        failedVideo: Boolean,
        quality: StreamQuality,
        options: DecodeOptions,
    ): Boolean = DirectPlayCheck.reencodesVideo(version, support(options), failedVideo, quality)

    override fun transcodeRequest(
        version: MediaVersion,
        audioIndex: Int?,
        failedVideo: Boolean,
        failedAudio: Boolean,
        quality: StreamQuality,
        options: DecodeOptions,
        avoidHevc: Boolean,
    ): TranscodeRequest = DirectPlayCheck.transcodeRequest(
        version,
        audioIndex,
        support(options),
        failedVideo,
        failedAudio,
        quality,
        avoidHevc,
    )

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
                videoPreloader(httpDataSource(serverUrl, httpHeaders, serverRoutes, READ_TIMEOUT_MS)).load(url, bytes)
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
        val assHandler = AssHandler(AssRenderType.OVERLAY_OPEN_GL, assConfig(subtitleRenderConfig.maxPixels))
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
        val hdrConverter = HdrConverter(toneMapping, enabled = convertHdr)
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

        // 外层再包一层，本地文件和 content:// 地址也能播
        fun DataSource.Factory.withLocalFiles() = if (networkOnly) this else DefaultDataSource.Factory(context, this)
        val downloadSpeed = DownloadSpeed()
        val networkRecovery = NetworkRecovery(onDownloaded = downloadSpeed::add)
        // 别的设备给的地址不带用户给服务器填的请求头、不走代理，哪怕正好指着那台服务器
        val routes = if (networkOnly) PlainRoutes(serverRoutes) else serverRoutes
        val videoSource = httpDataSource(serverUrl, httpHeaders, routes, READ_TIMEOUT_MS, networkRecovery, networkOnly)
        val memoryClass = context.getSystemService(ActivityManager::class.java).memoryClass
        val bufferBytes = deviceTier.totalBufferMegabytes(tuning.bufferSize, memoryClass) * MIB
        val parallel = if (loading.parallel) ParallelLoading(ParallelLimits.of(deviceTier, memoryClass)) else null
        val storage = if (loading.toStorage) StorageBuffering(StorageBuffering.directory(context)) else null
        val serverSource = parallel?.let { ParallelDataSource.Factory(videoSource, it) } ?: videoSource
        val dataSource =
            (storage?.let { DiskBufferDataSource.Factory(serverSource, it) } ?: serverSource).withLocalFiles()
        // 服务器第一次取片子里的字幕、字体，要先读一遍整个文件才开始返回，等得久一些
        val attachmentSource =
            httpDataSource(serverUrl, httpHeaders, routes, SUBTITLE_READ_TIMEOUT_MS, refusesThisDevice = networkOnly)
        val subtitleDataSource = attachmentSource.withLocalFiles()
        // 直接交给 libass，它自己有锁。经过 AssHandler 的话，建第一条字幕轨之前都先放在 Java 内存里，换播放内容时还会清掉
        val playbackFonts = PlaybackFonts(assHandler.ass::addFont, PlaybackFonts.maxKeptBytes(memoryClass))
        val fontHeapBytes = SubtitleFontLoader.heapBytes(memoryClass)
        val fontLoader = SubtitleFontLoader(
            fonts,
            carriedFonts,
            playbackFonts,
            fontHeapBytes,
            ServerFontDownload(attachmentSource, fontHeapBytes),
        ).also { it.start() }
        // MKV 里的 ASS 字幕和附件字体交给 libass，zlib 压缩的图形字幕先解压；外挂的 ASS 字幕也由 libass 解析，
        // 服务器返回的是 MKS 时连同里面的字体
        val cueTimeline = CueTimeline()
        val lineSource =
            httpDataSource(serverUrl, httpHeaders, routes, READ_TIMEOUT_MS, refusesThisDevice = networkOnly)
        val earlierLines = EarlierLines(
            connect = { HttpPieceReader(lineSource, it) },
            delayUs = { track, positionUs ->
                val isSecondary = trackSelector.isSecondary(track.toString())
                (if (isSecondary) subtitleDelays.secondary else subtitleDelays.primary).atUs(positionUs)
            },
        )
        val extractorsFactory = KoiMatroskaExtractor.extractorsFactory(
            assParserFactory,
            assHandler,
            playbackFonts,
            earlierLines,
        )
            .recordingCues(cueTimeline)
            .withDolbyVisionBaseLayer { decoderSupport.playsDolbyVision(context, it, displayHdr.supportsDolbyVision()) }
        val mediaSourceFactory = KoiMediaSourceFactory(
            videoDataSourceFactory = preloaded?.let { PreloadedDataSource.Factory(dataSource, it) } ?: dataSource,
            subtitleDataSourceFactory = subtitleDataSource,
            extractorsFactory = extractorsFactory,
            subtitleParserFactory = assParserFactory,
            assHandler = assHandler,
            fonts = playbackFonts,
            cueTimeline = cueTimeline,
            earlierLines = earlierLines,
            subtitleDelay = { id ->
                if (trackSelector.isSecondary(id)) subtitleDelays.secondary else subtitleDelays.primary
            },
            beforeSubtitleLoad = fontLoader::awaitLoaded,
            onSubtitleLoaded = secondary::onSubtitleLoaded,
            bufferBytes = bufferBytes,
        ).setLoadErrorHandlingPolicy(networkRecovery)

        val player = ExoPlayer.Builder(context)
            .setRenderersFactory(renderersFactory)
            .setTrackSelector(trackSelector)
            .setLoadControl(loadControl(tuning.bufferSize, bufferBytes, memoryClass))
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
        speedControl.attach(player)
        val outputFollower = SoundOutputFollower(outputs) {
            player.setPreferredAudioDevice(it)
            trackSelector.reselect()
        }
        outputFollower.start()
        networkRecovery.attach(player)
        // libass-android 按第一个选中的 ASS 轨道定当前字幕，第二条字幕也被播放器标成选中，
        // 所以不让它直接听播放器，由这里转一手，轨道里去掉第二条。它听的就是下面这几个回调
        player.removeListener(assHandler)
        player.addListener(
            object : Player.Listener {
                override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) =
                    assHandler.onMediaItemTransition(mediaItem, reason)

                override fun onTracksChanged(tracks: Tracks) = assHandler.select(
                    trackSelector.withoutSecondary(tracks, player.trackSelectionParameters),
                    assParserFactory,
                )

                override fun onSurfaceSizeChanged(width: Int, height: Int) =
                    assHandler.onSurfaceSizeChanged(width, height)

                override fun onVideoSizeChanged(videoSize: VideoSize) = assHandler.onVideoSizeChanged(videoSize)
            },
        )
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
            fontLoader = fontLoader,
            playbackFonts = playbackFonts,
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
            cueTimeline = cueTimeline,
            speedControl = speedControl,
            outputFollower = outputFollower,
            audioEffects = audioEffects,
            audioDelay = audioDelay,
            frames = FrameStepper(frameAdvancer, ExoSteppedPlayer(player, frameAdvancer)),
            dolbyDigital = dolbyDigitalOutput,
            hdrConverter = hdrConverter,
            displayHdr = displayHdr,
            bufferingMeter = BufferingMeter(player, downloadSpeed),
            parallelLoading = parallel,
            storage = storage,
            reconnecting = networkRecovery.reconnecting,
        )
    }

    /** 让 libass-android 换成 [tracks] 里选中的字幕。 */
    private fun AssHandler.select(tracks: Tracks, assTracks: KoiAssSubtitleParserFactory) {
        // 它在这里遍历轨道表，读字幕的线程正好往里加时会抛异常；加一条只是一瞬间，再来一次就好
        for (attempt in 1..SELECT_ATTEMPTS) {
            try {
                onTracksChanged(tracks)
                break
            } catch (e: ConcurrentModificationException) {
                if (attempt == SELECT_ATTEMPTS) throw e
            }
        }
        // 和它的选法一致：第一组选中的 ASS 字幕
        val selected = tracks.groups.firstOrNull { group ->
            group.isSelected && (0 until group.length).any { group.getTrackFormat(it).isAss }
        }
        assTracks.select(selected?.getTrackFormat(0)?.id)
    }

    /** [headers] 是登录请求头，只发给 [serverUrl] 这台服务器。 */
    private fun httpDataSource(
        serverUrl: String?,
        headers: Map<String, String>,
        routes: ServerRoutes,
        readTimeoutMs: Int,
        listener: TransferListener? = null,
        refusesThisDevice: Boolean = false,
    ) = ServerHttpDataSource.Factory(
        serverUrl = serverUrl,
        credentials = headers,
        serverRoutes = routes,
        userAgent = Util.getUserAgent(context, USER_AGENT_NAME),
        connectTimeoutMs = CONNECT_TIMEOUT_MS,
        readTimeoutMs = readTimeoutMs,
        listener = listener,
        refusesThisDevice = refusesThisDevice,
    )

    /**
     * libass 的位图缓存默认 128 MB，对 1–2 GB 内存的盒子太大。
     * 缓存只看档位，不跟着渲染分辨率加：设备的内存没有变多。分辨率选高了，缓存里放得下的特效少一些，
     * 重画多了跟不上时由 [SubtitleLevelController] 降级。
     */
    private fun assConfig(maxPixels: Int): AssHandlerConfig {
        val cacheMegabytes = when (deviceTier) {
            DeviceTier.HIGH -> 128
            DeviceTier.MID -> 64
            DeviceTier.LOW -> 32
        }
        return AssHandlerConfig(cacheSize = cacheMegabytes, maxRenderPixels = maxPixels)
    }

    /** Media3 默认最多缓冲 50 秒，5 Mbps 的片子只要三十来 MB，缓冲再大也用不上。选了更大的缓冲时把时长一起放宽。 */
    private fun loadControl(chosen: BufferSize, bytes: Int, memoryClass: Int): KoiLoadControl {
        val limit = deviceTier.overflowMegabytes(chosen, memoryClass) * MIB
        return when (chosen.takeIf { it in deviceTier.bufferSizes(memoryClass) } ?: BufferSize.AUTO) {
            BufferSize.AUTO -> KoiLoadControl(bytes, limit)
            BufferSize.LARGE -> KoiLoadControl(bytes, limit, LARGE_BUFFER_MS)
            BufferSize.MAX -> KoiLoadControl(bytes, limit, MAX_BUFFER_MS)
        }
    }

    private companion object {
        const val TAG = "KoiPlayerFactory"
        const val MIB = 1024 * 1024

        /** 提前读这么长时间的画面，另加文件头。 */
        const val PRELOAD_SECONDS = 4
        const val PRELOAD_HEADER_BYTES = 1L * MIB
        const val USER_AGENT_NAME = "Koi"
        const val SELECT_ATTEMPTS = 5
        const val CONNECT_TIMEOUT_MS = 15_000
        const val READ_TIMEOUT_MS = 30_000
        const val SUBTITLE_READ_TIMEOUT_MS = 120_000
        const val SEEK_INCREMENT_MS = 10_000L
        const val LARGE_BUFFER_MS = 120_000
        const val MAX_BUFFER_MS = 300_000
        const val DEBUG_SUBTITLE_LOAD_FILE = "debug/subtitle-extra-ms"
        const val DEBUG_VIDEO_DECODE_FILE = "debug/video-decode-extra-ms"
    }
}
