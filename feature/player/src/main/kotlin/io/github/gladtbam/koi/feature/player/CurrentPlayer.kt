package io.github.gladtbam.koi.feature.player

import androidx.media3.common.Player
import io.github.gladtbam.koi.core.data.PlaybackSettings
import io.github.gladtbam.koi.core.data.cjkVariant
import io.github.gladtbam.koi.core.fonts.SubstituteRules
import io.github.gladtbam.koi.core.model.PlaybackSource
import io.github.gladtbam.koi.player.engine.KoiPlayback
import io.github.gladtbam.koi.player.engine.KoiPlayerFactory
import io.github.gladtbam.koi.player.engine.LoadedFont
import io.github.gladtbam.koi.player.engine.PreloadedVideo

/** 现在的播放器：新建、换一个、放掉。低端盒子的硬件解码器很少，总是先放掉旧的再建新的。只在主线程上用。 */
internal class CurrentPlayer(
    private val stage: PlayerStage,
    private val factory: KoiPlayerFactory,
    private val playPause: PlayPause,
    private val group: GroupFollower,
    private val display: DisplaySwitching,
    private val tracks: SelectedTracks,
    private val reporting: PlaybackReporting,
    private val events: Player.Listener,
    private val host: Host,
) {
    interface Host {
        /** 刚断开了耳机或者关了电视，新的播放器要停着开始。每建一个问一次。 */
        fun soundWasLost(): Boolean

        /** 建好了，还没开始读：设上声音、速度这些。 */
        fun onCreated(playback: KoiPlayback, playing: PlayingItem, source: PlaybackSource)

        /** 开始读了，界面也换成了 [playback]。 */
        fun onStarted(playback: KoiPlayback)

        /** 马上要放掉 [playback]。 */
        fun onDisposing(playback: KoiPlayback)
    }

    /** 每一集开始播放时从设置里读，之后换播放器也不变。 */
    private var settings = PlaybackSettings()
    private var substituteRules = SubstituteRules()

    /** 让本机的解码器把 HDR 转成 SDR，见 [SourceChoice.Ready.convertHdr]。 */
    private var convertHdr = false

    /** 现在的播放器先用 FFmpeg 软解视频。 */
    var softwareVideo = false
        private set

    /** 要开始播新的一集了，之后建的播放器都按 [settings]，缺字体时按 [substituteRules] 替代。 */
    fun prepare(settings: PlaybackSettings, substituteRules: SubstituteRules) {
        this.settings = settings
        this.substituteRules = substituteRules
    }

    /** 换成 [choice]。旧的播放器要先放掉，这次播放的标识跟着换：转码时用服务器给的，服务器靠它找到转码任务。 */
    fun use(choice: SourceChoice.Ready) {
        stage.source = choice.source
        convertHdr = choice.convertHdr
        softwareVideo = choice.softwareVideo
        reporting.useSession(choice.source.playSessionId)
    }

    /** 新建播放器，按 [PlayerStage.source] 从 [positionMillis] 开始加载。用哪几条轨道见 [SelectedTracks.want]。 */
    fun start(
        playing: PlayingItem,
        positionMillis: Long,
        preloaded: PreloadedVideo? = null,
        carriedFonts: List<LoadedFont> = emptyList(),
        paused: Boolean = false,
    ) {
        val source = checkNotNull(stage.source)
        val tuning = settings.toTuning()
        playPause.onNewPlayer(paused, soundLost = host.soundWasLost())
        tracks.onNewPlayer()
        // ASS 字幕缺字体时的字形在这里定，播放中换字幕不变
        val subtitleVariant = playing.version.subtitleTracks.firstOrNull { it.index == tracks.subtitle }?.cjkVariant()
        val playback = factory.create(
            tuning = tuning.inGroup(group.following),
            serverUrl = playing.session.server.baseUrl,
            httpHeaders = source.headers,
            subtitleVariant = subtitleVariant,
            fonts = source.fonts,
            carriedFonts = carriedFonts,
            serverId = playing.session.server.id,
            substituteRules = substituteRules,
            convertHdr = convertHdr,
            softwareVideo = softwareVideo,
            preloaded = preloaded,
            loading = playing.loading(source.method, toStorage = tuning.bufferToStorage),
        )
        host.onCreated(playback, playing, source)
        playback.secondarySubtitlePosition = settings.secondarySubtitlePosition
        val player = playback.player
        player.addListener(events)
        player.setMediaItem(source.toMedia3Item(playing.id, playing.localSubtitles.files), positionMillis)
        player.prepare()
        group.onPlayerCreated()
        player.playWhenReady = playPause.startsRightAway
        stage.playback.value = playback
        host.onStarted(playback)
        playPause.show()
    }

    /**
     * 出错后从出错的位置接着播 [playing]。不在原来的播放器上重新准备：那样会把整个文件头重读一遍，
     * libass 里的字幕轨道和片源字体会再加载一份，旧的不释放。
     */
    fun restart(old: KoiPlayback, playing: PlayingItem) {
        val position = old.positionMillis
        tracks.wantCurrent()
        // 已经下载好的片源字体交给新的播放器，不用再下载一遍
        val carriedFonts = old.loadedFonts()
        if (old.player.isPlaying) reporting.onMoved()
        dispose(old)
        stage.update { it.copy(error = null, isBuffering = true) }
        start(playing, position, carriedFonts = carriedFonts)
    }

    /**
     * 从当前位置（还没有播放器时是 [startPosition]）按 [choice] 接着播 [playing]，见 [SourceSwitcher.Host.replacePlayer]。
     * 换了画质，视频大小可能跟着变，屏幕要换成 [displayTarget]。
     */
    fun replace(
        playing: PlayingItem,
        choice: SourceChoice.Ready,
        startPosition: Long,
        displayTarget: DisplayTarget?,
        audioIndex: Int?,
        subtitle: () -> Int?,
        secondary: () -> Int?,
    ) {
        val old = stage.playback.value
        val paused = playPause.staysPaused
        val position = old?.positionMillis ?: startPosition
        // 同一个片子，字体不变：交给新的播放器，不用再下载（重新下载时字体多就要等一两分钟才有字幕）
        val carriedFonts = old?.loadedFonts().orEmpty()
        val newSubtitle = subtitle()
        val newSecondary = secondary()
        release()
        val switchDisplay = display.prepareChange(displayTarget)
        tracks.want(audioIndex, newSubtitle, newSecondary)
        use(choice)
        start(playing, position, carriedFonts = carriedFonts, paused = paused)
        if (switchDisplay) display.begin(displayTarget)
    }

    /** 结束这一集：放掉播放器，报告看到了哪里。 */
    fun release() {
        reporting.finish {
            stage.playback.value?.let(::dispose)
            stage.playback.value = null
        }
    }

    private fun dispose(playback: KoiPlayback) {
        playback.player.removeListener(events)
        host.onDisposing(playback)
        playback.release()
    }
}
