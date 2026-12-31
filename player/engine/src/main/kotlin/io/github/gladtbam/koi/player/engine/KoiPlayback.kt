package io.github.gladtbam.koi.player.engine

import android.content.Context
import android.os.Handler
import android.view.View
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.common.Tracks
import androidx.media3.common.text.Cue
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import io.github.gladtbam.koi.core.model.AudioDelays
import io.github.gladtbam.koi.core.model.DialogueBoost
import io.github.gladtbam.koi.core.model.Loudness
import io.github.gladtbam.koi.core.model.SecondarySubtitlePosition
import io.github.gladtbam.koi.core.model.StereoSide
import io.github.gladtbam.koi.core.model.SubtitleLook
import io.github.gladtbam.koi.core.model.SubtitleTiming
import io.github.peerless2012.ass.media.AssHandler
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext

/** 一次播放用的播放器，以及它的 ASS 字幕渲染。用完调用 [release]。 */
class KoiPlayback internal constructor(
    val player: ExoPlayer,
    private val assHandler: AssHandler,
    private val fontLoader: SubtitleFontLoader,
    private val playbackFonts: PlaybackFonts,
    private val subtitleRenderConfig: SubtitleRenderConfig,
    private val logSubtitleStats: Boolean,
    private val subtitleDebugLoadFile: File?,
    private val fontLog: AssFontLog?,
    deviceTier: DeviceTier,
    private val subtitleDelays: SubtitleDelays,
    private val trackSelector: KoiTrackSelector,
    private val secondary: SecondarySubtitles,
    private val assTracks: KoiAssSubtitleParserFactory,
    private val cueTimeline: CueTimeline,
    private val speedControl: PlaybackSpeedControl,
    private val outputFollower: SoundOutputFollower,
    private val audioEffects: AudioEffects,
    private val audioDelay: AudioDelay,
    /** 暂停时一帧一帧地前进、后退。 */
    val frames: FrameStepper,
    dolbyDigital: DolbyDigitalOutput,
    hdrConverter: HdrConverter,
    displayHdr: DisplayHdr,
    private val bufferingMeter: BufferingMeter,
    /** 播放中断网、正在重新连接，见 [NetworkRecovery]。画面不一定停了：缓冲够时还在播。 */
    val reconnecting: StateFlow<Boolean>,
    /** 用户为这台服务器打开了多连接加载时才有。 */
    private val parallelLoading: ParallelLoading? = null,
    /** 提前下载到存储空间里时才有。 */
    private val storage: StorageBuffering? = null,
) {
    private val overlayStats = OverlayFrameStats()

    /** 看到了哪里。逐帧往前走时画面比播放器的位置靠前，这时按画面上的那一帧。在主线程上读。 */
    val positionMillis: Long get() = frames.aheadMillis ?: player.currentPosition

    /** 内存里缓冲好的后面，存储空间里还有多长。按整个文件的平均码率估算。在主线程上读。 */
    val storedMillis: Long
        get() {
            val duration = player.duration.takeIf { it > 0 } ?: return 0
            return storage?.millisAhead(duration) ?: 0
        }

    /** FFmpeg 软解跟不上时调用，参数见 [SoftwareDecodeKey]，每个播放器最多一次。在主线程上调用。 */
    var onSoftwareDecodeTooSlow: ((key: String) -> Unit)? = null

    /** 服务器拒绝了多开的连接，已经改回一个。在主线程上调用。 */
    var onConnectionsRefused: (() -> Unit)? = null

    private val connectionMonitor = parallelLoading?.let { loading ->
        val handler = Handler(player.applicationLooper)
        loading.onRefused = { handler.post { onConnectionsRefused?.invoke() } }
        ConnectionMonitor(player, loading.planner).also { it.start() }
    }

    private val decodeWatch =
        SoftwareDecodeWatch(player, onTooSlow = { onSoftwareDecodeTooSlow?.invoke(it) }).also { it.start() }

    init {
        player.addListener(AudioTrackChanges(audioEffects::relevel))
    }

    /** 解码器、音频输出、丢帧、字幕渲染和替代字体，播放信息里显示。 */
    val diagnostics = PlaybackDiagnostics(
        player, assHandler, overlayStats, fontLog, deviceTier, dolbyDigital, hdrConverter, displayHdr,
        connections = { parallelLoading?.connections ?: 1 },
        storedMillis = { storedMillis },
        leveledDb = { audioEffects.leveledDb },
    ) {
        primaryTracks(player.currentTracks)
    }

    /**
     * [tracks] 里去掉第二条字幕的选中标记：播放器把同时显示的两条字幕都标成选中，
     * 认"当前字幕"时只该看第一条。在主线程上调用。
     */
    @androidx.annotation.OptIn(UnstableApi::class)
    fun primaryTracks(tracks: Tracks): Tracks = trackSelector.withoutSecondary(tracks, player.trackSelectionParameters)

    /**
     * 叠在视频上的 ASS 字幕层，每次调用都新建一个，同一时间只能有一个在界面上。
     * 要放在和视频画面看得见的部分一样大的位置：libass 按这个 View 的尺寸排版，字幕的位置和大小才和画面对得上。
     * 画面放大、有一部分在屏幕外时，还要设 [pictureCrop]。
     * 字幕按每一帧视频的时间戳提前渲染，和这一帧在同一次屏幕刷新时显示；设备跟不上时自动降低字幕的分辨率和动画帧率。
     */
    fun createAssSubtitleView(context: Context): View = AssOverlayView(
        context,
        player,
        assHandler,
        subtitleRenderConfig,
        overlayStats,
        logSubtitleStats,
        subtitleDebugLoadFile,
        subtitleDelays,
        secondary,
    )

    /**
     * 同时显示的第二条字幕；null 时只显示第一条。在主线程上调用，[track] 要是当前片子里的字幕轨，并且不是第一条。
     * ASS 由 libass 按原样式画在字幕层里，其余格式的字幕从 [secondarySubtitleCues] 出来，由界面去画。
     */
    @androidx.annotation.OptIn(UnstableApi::class)
    fun selectSecondarySubtitle(track: PlayerTrack?) {
        val group = track?.let { player.currentTracks.groups.getOrNull(it.groupIndex) }
        val format = group?.getTrackFormat(0)
        // ASS 也交给第二个字幕渲染器：外挂的 ASS 要有渲染器选中才会下载，下载后交给 libass，渲染器本身不出字幕
        trackSelector.setSecondaryTextGroup(group?.mediaTrackGroup)
        secondary.select(active = group != null, assFormatId = format?.takeIf { it.isAss }?.id)
    }

    /** 第二条字幕放在哪，见 [SecondarySubtitlePosition]。在主线程上设置。 */
    var secondarySubtitlePosition: SecondarySubtitlePosition
        get() = secondary.position
        set(value) = secondary.setPosition(value)

    /**
     * 下半字幕的底边最低能到哪，按 [createAssSubtitleView] 那一层高度的比例：控制栏打开时设成控制栏上边缘的位置，
     * 对白移到控制栏上方；收起时设回 [SubtitlePlacement.NO_LIMIT]。在主线程上设置，暂停时也会重画。
     */
    var subtitleBottomLimit: Float
        get() = secondary.bottomLimit
        set(value) = secondary.setBottomLimit(value)

    /** 画面放大后裁掉了多少，ASS 字幕据此摆：特效字跟着画面，对白留在看得见的范围里。在主线程上设置。 */
    var pictureCrop: PictureCrop
        get() = secondary.pictureCrop
        set(value) = secondary.setPictureCrop(value)

    /**
     * 字幕的大小和亮度，对 libass 画的两条字幕都生效；界面画的字幕（SRT、PGS 等）由界面自己调暗。
     * 在主线程上设置，马上生效，暂停时也会重画。
     */
    var subtitleLook: SubtitleLook = SubtitleLook()
        private set(value) {
            if (value == field) return
            field = value
            secondary.setLook(value.assSizePercent / 100f, value.brightnessPercent / 100f)
        }

    /** 停下来缓冲时到了哪一步，见 [BufferingState]；没在缓冲时为 null。在主线程上读。 */
    fun buffering(): BufferingState? =
        if (player.playbackState == Player.STATE_BUFFERING) bufferingMeter.state() else null

    /** 换上设置里播放中也能改的几项。在主线程上调用，没变的不动。 */
    fun adjust(adjustments: PlaybackAdjustments) {
        volumeLeveling = adjustments.volumeLeveling
        nightMode = adjustments.nightMode
        dialogueBoost = adjustments.dialogueBoost
        subtitleLook = adjustments.subtitleLook
        setAudioDelays(adjustments.audioDelays)
    }

    /** 第二条字幕不是 ASS 时，它此刻要显示的字幕。 */
    val secondarySubtitleCues: StateFlow<List<Cue>> get() = secondary.cues

    /** 字幕层里 libass 画的两条字幕此刻没挪之前的范围，界面摆它画的字幕时要避开。 */
    val libassSubtitleLayouts: StateFlow<SubtitleLayouts> get() = secondary.libassLayouts

    /** 界面画的两条字幕（SRT、PGS 等）没挪之前的范围，libass 画的字幕按它避开。在主线程上设置。 */
    fun setCueSubtitleLayouts(layouts: SubtitleLayouts) = secondary.setCueLayouts(layouts)

    /**
     * 第一条字幕相对视频错开多少，[secondary] 是同时显示的第二条的。在主线程上调用，马上生效，暂停时也会重画。
     */
    fun setSubtitleTimings(primary: SubtitleTiming, secondary: SubtitleTiming) {
        val position = player.currentPosition
        fun laterUs(delay: SubtitleDelay, timing: SubtitleTiming) =
            timing.delayUsAt(position * 1000) - delay.atUs(position * 1000)
        // 第二条还没显示出来的不算
        val laterUs = maxOf(
            laterUs(subtitleDelays.primary, primary),
            if (this.secondary.isActive) laterUs(subtitleDelays.secondary, secondary) else 0,
        )
        subtitleDelays.primary.set(primary)
        subtitleDelays.secondary.set(secondary)
        // 一下子往后挪很多（比如取消校正）时，该重新显示的那几句渲染器已经丢掉了，从当前位置重新读
        if (laterUs > RELOAD_SUBTITLES_US && player.playbackState != Player.STATE_IDLE) player.seekTo(position)
    }

    /**
     * 当前字幕（第一条）的上一句或下一句（[next]）开始时视频播到哪，略微提前一点。上一句是用来重听的：
     * 这句已经说了一会儿时就是这句。没有显示字幕、附近没有别的句子、或者那里还没读到时返回 null。
     * ASS 只看对白，不算特效字。在主线程上调用，在后台线程上找。
     */
    @androidx.annotation.OptIn(UnstableApi::class)
    suspend fun subtitleLinePosition(next: Boolean): Long? {
        val group = primaryTracks(player.currentTracks).groups.firstOrNull {
            it.type == C.TRACK_TYPE_TEXT && it.isSelected
        } ?: return null
        val formatId = group.getTrackFormat(0).id
        val timing = subtitleDelays.primary.timing
        val position = timing.subtitleUsAt(player.currentPosition * 1000) / 1000
        return withContext(Dispatchers.Default) {
            val lines = subtitleLines(formatId)
            val start = if (next) lines?.next(position) else lines?.previous(position)
            start?.let { (timing.videoUsAt(it * 1000) / 1000 - LINE_LEAD_MILLIS).coerceAtLeast(0) }
        }
    }

    /** ID 为 [formatId] 的字幕已经读到的句子。服务器说是 ASS、给的却是 SUP 时 libass 里是空的，所以先看 Media3 解析出来的。 */
    private fun subtitleLines(formatId: String?): SubtitleLines? =
        cueTimeline.lines(formatId) ?: assTracks.track(formatId)?.let(AssDialogue::lines)

    private val comparison = SubtitleComparison { subtitleLines(it)?.starts }

    /**
     * 当前字幕（第一条）是外挂的时，要怎么错开才和片子里的内封字幕对得上。当前字幕不是外挂的、片子里没有字幕、
     * 读到的还不够多或者看不准时返回 null。只用已经读到的，不另外向服务器要。在主线程上调用，在后台线程上算。
     */
    @androidx.annotation.OptIn(UnstableApi::class)
    suspend fun timingOfEmbedded(): SubtitleTiming? {
        val ids = { tracks: Tracks, selected: Boolean ->
            tracks.groups.filter {
                it.type == C.TRACK_TYPE_TEXT && (!selected || it.isSelected)
            }.mapNotNull { it.getTrackFormat(0).id }
        }
        val shown =
            ids(primaryTracks(player.currentTracks), true).firstOrNull()?.takeIf(TrackMatcher::isExternal)
                ?: return null
        val embedded = ids(player.currentTracks, false).filterNot(TrackMatcher::isExternal).ifEmpty { return null }
        // 往回跳过的话，后面还有读过的句子，不看
        val window = player.currentPosition - SubtitleComparison.WINDOW_MS..player.bufferedPosition
        return withContext(Dispatchers.Default) { comparison.fit(shown, embedded, window) }
    }

    /**
     * 播放速度，1 是正常速度。在主线程上设置。直通给功放的压缩音频（杜比、DTS 等）不能变速，
     * 速度不是 1 时改由 FFmpeg 解码，换解码方式时声音会停顿一下，改回 1 时恢复直通。
     * 实际速度看 `player.playbackParameters`：这条音轨解不了、只能直通时会停在 1。
     */
    var playbackSpeed: Float
        get() = speedControl.requested
        set(value) = speedControl.set(value)

    /**
     * 夜间模式：压低响的、抬高轻的，音量起伏变小。马上生效，几十毫秒内渐变过去。
     * 只对本机解码的音频有效，直通给功放的杜比、DTS 不受影响。
     */
    var nightMode: Boolean
        get() = audioEffects.nightMode
        private set(value) {
            audioEffects.nightMode = value
        }

    /** 对白增强的档位，马上生效。只对本机解码、有中置声道的音频有效，直通给功放的杜比、DTS 和立体声不受影响。 */
    var dialogueBoost: DialogueBoost
        get() = audioEffects.dialogueBoost
        private set(value) {
            audioEffects.dialogueBoost = value
        }

    /** 立体声音轨听左右哪一边，见 [StereoSide]。只对本机解码的音频有效，马上生效。 */
    var stereoSide: StereoSide
        get() = audioEffects.stereoSide
        set(value) {
            audioEffects.stereoSide = value
        }

    /**
     * 音量提高几分贝，0 是原来的音量。提高后的峰值会压住，不破音；几十毫秒内渐变过去。
     * 只对本机解码的音频有效，直通给功放的杜比、DTS 不受影响。
     */
    var volumeBoostDb: Int
        get() = audioEffects.volumeBoostDb
        set(value) {
            audioEffects.volumeBoostDb = value
        }

    /**
     * 统一各片音量，见 [VolumeLeveler]：边播边量响度，慢慢调到同一个水平，片内的强弱对比不变。
     * 只对本机解码的音频有效，直通给功放的杜比、DTS 不受影响。
     */
    var volumeLeveling: Boolean
        get() = audioEffects.volumeLeveling
        private set(value) {
            audioEffects.volumeLeveling = value
        }

    /** 这部片子或这部剧以前量到的响度，没量过为 null。在开始播放前设，一开始就按它调。 */
    var knownLoudness: Loudness?
        get() = audioEffects.knownLoudness
        set(value) {
            audioEffects.knownLoudness = value
        }

    /** 边播边记这一集的声音，认出片头片尾，见 [EpisodeSound]。在开始播放前设，换播放器时把同一个交给新的。 */
    var episodeSound: EpisodeSound?
        get() = audioEffects.episodeSound
        set(value) {
            audioEffects.episodeSound = value
        }

    /** 到现在为止认为有多响；没打开统一音量、直通时为 null。要在 [release] 之前取。 */
    val measuredLoudness: Loudness? get() = audioEffects.measuredLoudness

    /**
     * 音画同步，按声音正在用的设备取值，直通给功放的音频也有效。
     * 在主线程上设置，马上生效；字幕跟着画面走。
     */
    private fun setAudioDelays(delays: AudioDelays) {
        val before = audioDelay.delayUs
        audioDelay.delays = delays
        // 往后调时画面会跳过一小段，这时丢的帧不算软解跟不上
        if (audioDelay.delayUs != before) decodeWatch.restart()
    }

    /**
     * 交给过 libass 的字体（片子里的附件，或者转码时下载的），同一个片子换播放器时交给 [KoiPlayerFactory.create]，
     * 不用再下载。要在 [release] 之前取。
     */
    fun loadedFonts(): List<LoadedFont> = playbackFonts.snapshot()

    /** 到现在为止字幕用了哪些替代字体；看不到替代情况时（libkoiass.so 没加载上）为空。在主线程上调用，要在 [release] 之前取。 */
    fun fontSubstitutions(): List<FontSubstitution> = fontLog?.substitutions().orEmpty()

    fun release() {
        fontLoader.cancel()
        playbackFonts.clear()
        diagnostics.release()
        decodeWatch.release()
        bufferingMeter.release()
        connectionMonitor?.release()
        speedControl.release()
        outputFollower.release()
        // 释放时 Media3 会把没派发完的事件再派发一次。那时还在播的话，它的卡住检测会重新排一个延时消息，
        // 到这一集剩下的时长过完才放开播放器和整个播放页；先暂停就不会排
        player.playWhenReady = false
        // 先停播放器，字幕渲染不再收到新的时间，再释放 libass
        player.release()
        storage?.close()
        secondary.release()
        assHandler.release()
    }

    private companion object {
        /** 跳到一句字幕时提前这么多，免得第一个字听不全。 */
        const val LINE_LEAD_MILLIS = 150L

        const val RELOAD_SUBTITLES_US = 2_000_000L
    }
}
