package io.github.gladtbam.koi.feature.player

import android.content.Context
import androidx.compose.ui.graphics.ImageBitmap
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import dagger.assisted.Assisted
import dagger.assisted.AssistedFactory
import dagger.assisted.AssistedInject
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import io.github.gladtbam.koi.core.data.AfterPlay
import io.github.gladtbam.koi.core.data.ApplicationScope
import io.github.gladtbam.koi.core.data.CollectionIndex
import io.github.gladtbam.koi.core.data.FontRulesRepository
import io.github.gladtbam.koi.core.data.KeyBindings
import io.github.gladtbam.koi.core.data.ParallelLoadingSetting
import io.github.gladtbam.koi.core.data.PlaybackMemoryRepository
import io.github.gladtbam.koi.core.data.PlaybackPrefetch
import io.github.gladtbam.koi.core.data.PlaybackSettingsRepository
import io.github.gladtbam.koi.core.data.PlayerKeyHelp
import io.github.gladtbam.koi.core.data.RemoteKeyBindings
import io.github.gladtbam.koi.core.data.SeriesSoundsRepository
import io.github.gladtbam.koi.core.data.SessionRepository
import io.github.gladtbam.koi.core.data.VersionChooser
import io.github.gladtbam.koi.core.data.dlna.CastReceiver
import io.github.gladtbam.koi.core.data.lan.LanPageController
import io.github.gladtbam.koi.core.data.lan.LanPageState
import io.github.gladtbam.koi.core.data.network.LocalNetworkAccess
import io.github.gladtbam.koi.core.data.remote.RemoteControl
import io.github.gladtbam.koi.core.data.subtitles.LocalSubtitles
import io.github.gladtbam.koi.core.data.subtitles.SubtitleItem
import io.github.gladtbam.koi.core.data.subtitles.SubtitleUploadServer
import io.github.gladtbam.koi.core.data.syncplay.SyncPlay
import io.github.gladtbam.koi.core.model.ItemDetail
import io.github.gladtbam.koi.core.model.MediaItem
import io.github.gladtbam.koi.core.model.MediaLibraryService
import io.github.gladtbam.koi.core.model.MediaVersion
import io.github.gladtbam.koi.core.model.PlaybackIssueKind
import io.github.gladtbam.koi.core.model.PlaybackRequest
import io.github.gladtbam.koi.core.model.PlaybackService
import io.github.gladtbam.koi.core.model.PlaybackSource
import io.github.gladtbam.koi.core.model.RepeatedSound
import io.github.gladtbam.koi.core.model.SeekSeconds
import io.github.gladtbam.koi.core.model.ServerError
import io.github.gladtbam.koi.core.model.Session
import io.github.gladtbam.koi.core.model.StreamQuality
import io.github.gladtbam.koi.core.model.Telemetry
import io.github.gladtbam.koi.core.model.qualityOptions
import io.github.gladtbam.koi.player.engine.KoiPlayback
import io.github.gladtbam.koi.player.engine.KoiPlayerFactory
import io.github.gladtbam.koi.player.engine.PlayerTrack
import io.github.gladtbam.koi.player.engine.PreloadedVideo
import io.github.gladtbam.koi.player.engine.selectAudioTrack
import io.github.gladtbam.koi.player.engine.selectSubtitleTrack
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * 播放一个条目：设备能解就从服务器直接拉原文件，解不了就请服务器转码，按请求选好音轨和字幕，并向服务器报告播放进度。
 * 转码时字幕不烧进画面，仍由 Koi 渲染。剧集的一集播完后，设置里开着自动播放下一集时直接播下一集，音轨和字幕照着这一集的选。
 * 用户在播放中选的音轨和字幕按剧记下，下次没指定时照着选；调过的字幕延迟按文件记下。
 *
 * 播放器跟着 ViewModel 走，页面重建时不会中断；退出时在应用级作用域里报告播放结束，
 * 页面已经关闭也能报告完。
 */
@HiltViewModel(assistedFactory = PlayerViewModel.Factory::class)
class PlayerViewModel @AssistedInject constructor(
    @Assisted request: PlaybackRequest,
    @ApplicationContext context: Context,
    private val sessionRepository: SessionRepository,
    private val libraryService: MediaLibraryService,
    private val playbackService: PlaybackService,
    private val playerFactory: KoiPlayerFactory,
    private val playbackSettings: PlaybackSettingsRepository,
    private val playbackMemory: PlaybackMemoryRepository,
    seriesSounds: SeriesSoundsRepository,
    private val remoteControl: RemoteControl,
    private val playbackPrefetch: PlaybackPrefetch,
    private val fontRules: FontRulesRepository,
    private val localSubtitles: LocalSubtitles,
    private val subtitleUploads: SubtitleUploadServer,
    telemetry: Telemetry,
    private val versionChooser: VersionChooser,
    private val itemPreparer: ItemPreparer,
    private val collectionIndex: CollectionIndex,
    private val afterPlay: AfterPlay,
    private val keyHelp: PlayerKeyHelp,
    private val parallelLoading: ParallelLoadingSetting,
    playPlans: PlayPlans.Factory,
    playbackReporting: PlaybackReporting.Factory,
    screenshots: PlayerScreenshots.Factory,
    handovers: Handover.Factory,
    localNetwork: LocalNetworkAccess,
    syncPlay: SyncPlay,
    castReceiver: CastReceiver,
    @param:ApplicationScope private val applicationScope: CoroutineScope,
) : ViewModel(),
    PlayerActions {

    @AssistedFactory
    interface Factory {
        fun create(request: PlaybackRequest): PlayerViewModel
    }

    /** 界面状态、播放器和正在播的条目，和拆出去的各部分共用。 */
    private val stage = PlayerStage()
    val uiState: StateFlow<PlayerUiState> = stage.ui.asStateFlow()

    /** 开始播放前为 null。 */
    val playback: StateFlow<KoiPlayback?> = stage.playback.asStateFlow()

    /** 播放页遥控器按键对应的操作，设置里改了马上生效。 */
    val keyBindings: StateFlow<KeyBindings> = playbackSettings.settings
        .map { RemoteKeyBindings.resolveAll(it.remoteKeyBindings, it.remoteLongPressBindings) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, RemoteKeyBindings.resolveAll(emptyMap(), emptyMap()))

    /** 快退、快进一次走几秒，设置里改了马上生效。 */
    val seekSeconds: StateFlow<SeekSeconds> = playbackSettings.settings
        .map { it.seekSeconds }
        .stateIn(viewModelScope, SharingStarted.Eagerly, SeekSeconds())

    private val notices = NoticeBoard(viewModelScope) { notice -> stage.update { it.copy(notice = notice) } }

    /** 手机发来的消息；没有时为 null。 */
    val remoteMessage: StateFlow<RemoteMessage?> = notices.message

    private val display = DisplaySwitching(viewModelScope, ::onDisplaySettled)

    /** 开始播放前要播放页切换的显示模式，见 [DisplayModeRequest]。 */
    val displayModeRequest: StateFlow<DisplayModeRequest?> = display.request

    private val sourceChooser = SourceChooser(playerFactory, playbackService)

    private val exoPlayer: ExoPlayer? get() = stage.player

    /** 正在播的条目，见 [PlayerStage.playing]。 */
    private val playing: PlayingItem? get() = stage.playing

    private val plans = playPlans.create(stage)

    private val subtitlePage = LanPageController(subtitleUploads, localNetwork, viewModelScope)

    /** 收字幕的局域网网页，只在“从手机添加字幕”面板显示时开着。 */
    val subtitlePageState: StateFlow<LanPageState> = subtitlePage.state

    override val screenshots: ScreenshotActions get() = screenshotTaker
    private val screenshotTaker = screenshots.create(viewModelScope, notify = notices::show)

    /** 存着几张截图。 */
    val screenshotCount: StateFlow<Int> = screenshotTaker.count

    /** 给手机看截图的局域网网页，只在“在手机上查看截图”面板显示时开着。 */
    val screenshotPageState: StateFlow<LanPageState> = screenshotTaker.pageState

    override val frames: FrameStepActions get() = frameSteps
    private val frameSteps = FrameSteps(
        viewModelScope,
        object : FrameSteps.Host {
            override val hasPlayer get() = exoPlayer != null
            override val inGroup get() = group.following

            override fun onRefused() = notices.show(PlayerNotice.FRAME_STEP_IN_GROUP)

            override fun pause() = this@PlayerViewModel.pause()

            override suspend fun step(forward: Boolean) {
                stage.playback.value?.frames?.step(forward)
            }

            override fun sync() {
                stage.playback.value?.frames?.sync()
            }

            override fun onClosed() = reporting.progress()
        },
    )

    /** 童锁，这次观看内有效，换集也不变。 */
    internal val childLock = ChildLock()

    private val night = NightTime(playbackSettings)

    /** 播放中能改、马上生效的：字幕时间、声音、速度、画面比例。 */
    private val live = LiveSettings(
        stage,
        viewModelScope,
        applicationScope,
        playbackSettings,
        playbackMemory,
        night,
        soundOutput = { playerFactory.soundOutput.value },
        onNightChanged = { began ->
            notices.show(if (began) PlayerNotice.NIGHT_BEGAN else PlayerNotice.NIGHT_ENDED, NoticeBoard.LONG_NOTICE_MS)
        },
    )
    override val adjust: LiveAdjustments get() = live
    override val speed: SpeedActions get() = speedControl
    private val speedControl =
        SpeedControl(stage, { group.following }, { notices.show(PlayerNotice.SPEED_LOCKED_IN_GROUP) })
    private val offers =
        SubtitleOffers(stage, viewModelScope, live.subtitles, { playbackSettings.settings.first().alignSubtitles })
    override val subtitleOffers: SubtitleOfferActions get() = offers

    override val sleep: SleepActions get() = sleepCountdown

    /** 睡眠定时，这次观看内有效，换集也不变。 */
    private val sleepCountdown = SleepCountdown(
        viewModelScope,
        onChange = { timer, seconds -> stage.update { it.copy(sleepTimer = timer, sleepPromptSeconds = seconds) } },
        setVolume = { stage.player?.volume = it },
        onTimeUp = { ending.stopForSleep() },
    )

    private val upNext = UpNext(viewModelScope, libraryService, playbackSettings, collectionIndex::nextMovie)
    private val nextItemPreparer = NextItemPreparer(
        viewModelScope,
        libraryService,
        upNext,
        isTime = {
            // 睡眠定时选了“本集结束”就不会播下一集
            val player = exoPlayer
            player != null && !ending.endsHere &&
                NextEpisodePreload.isTime(player.currentPosition, player.bufferedPosition, player.duration)
        },
        preloadVideo = ::preloadVideo,
    )

    /** 换到别的条目都从这里走，播放队列也在里面。 */
    private val switcher: ItemSwitcher = ItemSwitcher(
        request,
        viewModelScope,
        libraryService,
        upNext,
        object : ItemSwitcher.Host {
            override val filmParts get() = stage.filmParts

            override fun groupNext() = ending.groupNext()

            override fun groupPrevious() = ending.groupPrevious()

            override fun release(watched: Boolean) {
                // 先放掉这一集的播放器：低端盒子的硬件解码器很少，两个播放器同时占着可能起不来
                if (watched) reporting.onSkippedToEnd()
                current.release()
            }

            override fun load(request: PlaybackRequest) = loader.load(request)

            override fun showNotice(notice: PlayerNotice) = notices.show(notice)

            override suspend fun expireSession() = this@PlayerViewModel.expireSession()
        },
    )
    private val queue: PlayQueue get() = switcher.queue

    private val reporting: PlaybackReporting =
        playbackReporting.create(stage, viewModelScope, switcher, ::playbackPosition)

    private val choices = TrackChoices(playbackMemory, localSubtitles, applicationScope)
    private val records = PlaybackRecords(fontRules, playbackMemory, seriesSounds, applicationScope)

    private val tracks: SelectedTracks = SelectedTracks(
        stage,
        choices,
        object : SelectedTracks.Engine {
            override fun selectAudio(track: PlayerTrack?) {
                exoPlayer?.selectAudioTrack(track)
            }

            override fun selectSubtitle(track: PlayerTrack?) {
                exoPlayer?.selectSubtitleTrack(track)
            }

            override fun selectSecondary(track: PlayerTrack?, index: Int?): Boolean {
                val playback = stage.playback.value ?: return false
                live.subtitles.onSecondaryChanging(index)
                playback.selectSecondarySubtitle(track)
                return true
            }
        },
        canSwitchViaServer = plans::canSwitchViaServer,
        onChanged = { subtitleChanged ->
            if (subtitleChanged) live.subtitles.onSubtitleChanged()
            reporting.progress()
        },
    )

    private val problems = PlaybackProblems(
        stage,
        viewModelScope,
        playbackService,
        telemetry,
        stopPlayer = {
            exoPlayer?.takeIf { it.playbackState != Player.STATE_IDLE }?.stop()
            group.onFailed()
        },
        expireSession = ::expireSession,
    )

    private val remoteSubtitles = RemoteSubtitleFetcher(
        viewModelScope,
        playbackService,
        libraryService,
        playbackPrefetch,
        onChange = { search -> stage.update { it.copy(remoteSubtitles = search) } },
        onSessionExpired = { expireSession() },
        onDownloaded = { version, track -> subtitleFiles.useDownloaded(version, track) },
    )

    private val subtitleFiles: SubtitleFiles = SubtitleFiles(
        stage,
        applicationScope,
        localSubtitles,
        remoteSubtitles,
        choices,
        notices,
        object : SubtitleFiles.Host {
            override fun currentAudio() = sourceSwitcher.pendingAudio ?: tracks.audio

            override fun currentSubtitle() = tracks.subtitle

            override fun currentSecondary() = tracks.secondary

            override fun selectNow(subtitle: Int?) = tracks.showSubtitle(subtitle)

            override fun closeSecondary() = tracks.closeSecondary()

            override fun rematchTracks() {
                exoPlayer?.let { events.onTracksChanged(it.currentTracks) }
            }

            override fun switchSource(
                audio: Int?,
                subtitle: Int,
                secondary: Int?,
                onSuccess: () -> Unit,
                onFailure: ((ServerError) -> Unit)?,
            ) = sourceSwitcher.switch(
                audio,
                { subtitle },
                { secondary },
                onSuccess,
                onFailure = onFailure ?: sourceSwitcher::showError,
            )
        },
    )

    override val sources: SourceActions get() = sourceSwitcher

    /** 播放中换画质、换解码方式、换要请服务器转的音轨，都从这里走。 */
    private val sourceSwitcher: SourceSwitcher = SourceSwitcher(
        stage,
        viewModelScope,
        applicationScope,
        playbackMemory,
        sourceChooser,
        plans,
        choices,
        notices,
        object : SourceSwitcher.Host {
            override val trackMatch get() = tracks.match

            override fun currentAudio() = tracks.audio

            override fun chosenAudio() = tracks.chosenAudio

            override fun currentSubtitle() = tracks.subtitle

            override fun currentSecondary() = tracks.secondary

            override fun applyAudio(index: Int?) = tracks.applyAudio(index)

            override suspend fun replacePlayer(
                choice: SourceChoice.Ready,
                audioIndex: Int?,
                subtitle: () -> Int?,
                secondary: () -> Int?,
            ) {
                val playing = playing ?: return
                val settings = playbackSettings.settings.first()
                val displayTarget = DisplaySwitching.targetFor(playing.version, settings, plans.currentQuality)
                val startPosition = loader.request.startPositionMillis
                current.replace(playing, choice, startPosition, displayTarget, audioIndex, subtitle, secondary)
            }

            override suspend fun expireSession() = this@PlayerViewModel.expireSession()
        },
    )

    /** 上次提示过的自动画质；接着播下一集时画质没变就不再提示。 */
    private var noticedAutoQuality: StreamQuality? = null

    override val subtitles: SubtitleActions get() = subtitleControls
    private val subtitleControls = SubtitleControls(
        stage,
        tracks,
        live.subtitles,
        remoteSubtitles,
        subtitleFiles,
        subtitlePage,
        SubtitleLineSeek(
            viewModelScope,
            object : SubtitleLineSeek.Host {
                override val player get() = stage.playback.value
                override val positionMillis get() = exoPlayer?.currentPosition ?: 0

                override suspend fun linePosition(next: Boolean) = stage.playback.value?.subtitleLinePosition(next)

                override fun seekTo(positionMillis: Long) = this@PlayerViewModel.seekTo(positionMillis)

                override fun onNone() = notices.show(PlayerNotice.NO_SUBTITLE_LINE)
            },
        ),
        positionMillis = { exoPlayer?.currentPosition },
    )

    private val extras = ItemExtras(stage, viewModelScope, playbackService, libraryService)

    override val skipping: SkipActions get() = skips
    private val skips = SegmentSkipping(
        stage,
        viewModelScope,
        object : SegmentSkipping.Host {
            override val positionMillis get() = exoPlayer?.currentPosition
            override val durationMillis get() = exoPlayer?.duration?.takeIf { it != C.TIME_UNSET }
            override val mayAutoSkip get() = !group.following && !switcher.isFindingPrevious

            override fun seekTo(positionMillis: Long) = seeking.jump(positionMillis)

            override fun skippedToEnd(otherwise: () -> Unit, onSwitched: () -> Unit) =
                ending.onSkippedToEnd(otherwise, onSwitched)

            override fun undoSkip(request: PlaybackRequest) = switcher.undoSkip(request)

            override fun onWrongSound(playing: PlayingItem, sound: RepeatedSound) = records.doubt(playing, sound)
        },
    )

    private val openings = OpeningFinder(stage, viewModelScope, seriesSounds) {
        if (exoPlayer?.isPlaying == true) skips.autoSkip(it)
    }

    /** 解不了视频时换一种方式接着播。 */
    private val rescue = DecodeRescue(
        stage,
        viewModelScope,
        applicationScope,
        playbackSettings,
        notices,
        object : DecodeRescue.Host {
            override val serverVideo get() = stage.source?.serverVideo
            override var avoidHevc by plans::avoidHevc
            override val softwareVideo get() = current.softwareVideo
            override val switching get() = sourceSwitcher.isSwitching
            override val canTranscodeVideo get() = plans.canTranscodeVideo

            override fun currentAudio() = tracks.audio

            override fun chosenAudio() = sourceSwitcher.chosenAudio

            override suspend fun softwareDecoding(version: MediaVersion) = sourceChooser.softwareDecoding(version)

            override fun switchSource(audioIndex: Int?, onFailure: () -> Unit) =
                sourceSwitcher.switch(audioIndex) { onFailure() }

            override fun showError(errorCode: Int) = problems.show(errorCode)

            override fun report(kind: PlaybackIssueKind, errorCode: Int?, extra: Map<String, String>) =
                problems.report(kind, errorCode, extra)
        },
    )

    private val remoteCommands = RemoteCommands(
        stage,
        actions = this,
        notices,
        object : RemoteCommands.Host {
            override val seekSeconds get() = this@PlayerViewModel.seekSeconds.value
            override val positionMillis get() = exoPlayer?.currentPosition
            override val following get() = group.following

            override fun play(request: PlaybackRequest) = switcher.play(request)

            override fun addToQueue(itemIds: List<String>, next: Boolean) =
                this@PlayerViewModel.addToQueue(itemIds, next)

            override fun stop() = finishPlayback()
        },
    )

    private val mediaSession = PlayerMediaSession(context, AttendedCommands(childLock, this, ::finishPlayback))

    /** 一起看：在组里、播的是组的那一项时跟着组播放。 */
    private val group = GroupFollower(
        syncPlay = syncPlay,
        scope = viewModelScope,
        player = { exoPlayer },
        load = { ending.onGroupMoved(it) },
        finish = ::finishPlayback,
        isScreenBlank = { display.holding },
    )

    private val playPause = PlayPause(stage, { exoPlayer }, group, display::holding)

    override val jumps: JumpActions get() = seeking
    private val seeking: Seeking = Seeking(stage, viewModelScope, { exoPlayer }, group) { switcher.onSeek() }

    override val handover: HandoverActions = handovers.create(
        stage, viewModelScope, playPause,
        inGroup = { group.following },
        upcoming = { switcher.queue.upcoming },
        positionMillis = { playbackPosition()?.millis },
        audio = { chosenAudio },
        notify = { notices.show(it, NoticeBoard.LONG_NOTICE_MS) },
        onMoved = ::finishPlayback,
    )

    private val soundLossPause =
        SoundLossPause(viewModelScope, playPause::phase, ::pause, { if (group.following) group.leave() }, notices)

    /** 放完了、换到别的条目时，一起看的组、睡眠定时和播放队列听谁的。 */
    private val ending: ItemEnding = ItemEnding(
        stage,
        { exoPlayer },
        sleepCountdown,
        group,
        switcher,
        notices,
        countAsWatched = reporting::onSkippedToEnd,
        onPlayedToEnd = { playing?.takeIf { upNext.isLast }?.let { afterPlay.onFinished(it.session, it.item) } },
        finish = ::finishPlayback,
    )

    private val events: PlayerEvents = PlayerEvents(
        stage, group, playPause, tracks, frameSteps, skips, reporting, notices, problems, rescue,
        onEnded = ending::onEnded,
    )

    private val current: CurrentPlayer = CurrentPlayer(
        stage, playerFactory, playPause, group, display, tracks, reporting, events,
        object : CurrentPlayer.Host {
            override fun soundWasLost() = soundLossPause.startsPaused()

            override fun onCreated(playback: KoiPlayback, playing: PlayingItem, source: PlaybackSource) {
                live.applyTo(playback, playing, tracks.audio, source.method)
                speedControl.applyTo(playback)
                playback.player.volume = sleepCountdown.volume
                playback.onSoftwareDecodeTooSlow = rescue::onSoftwareTooSlow
                playback.onConnectionsRefused = {
                    playing.parallelLoading = false
                    applicationScope.launch { parallelLoading.set(playing.session.server, enabled = false) }
                    notices.show(PlayerNotice.CONNECTIONS_REFUSED, NoticeBoard.LONG_NOTICE_MS)
                }
            }

            override fun onStarted(playback: KoiPlayback) {
                offers.start()
                mediaSession.player = playback.player
            }

            /** 记下播放中发现的事（见 [PlaybackRecords]）、字幕有没有降级。 */
            override fun onDisposing(playback: KoiPlayback) {
                frameSteps.reset()
                mediaSession.player = null
                stage.readyForCurrentItem?.let { ready ->
                    playing?.let {
                        records.keep(it, ready.recorded, playback.fontSubstitutions(), playback.measuredLoudness)
                    }
                }
                if (playback.diagnostics.snapshot().subtitleStruggled()) {
                    problems.report(PlaybackIssueKind.SUBTITLE_DEGRADED)
                }
            }
        },
    )

    private val loader: ItemLoader = ItemLoader(
        stage, viewModelScope, sessionRepository, libraryService, playbackPrefetch, itemPreparer, plans,
        nextItemPreparer,
        request,
        object : ItemLoader.Host {
            override val inGroup get() = group.following

            override fun onLoading(request: PlaybackRequest) {
                reporting.recorded = request.recorded
                switcher.onLoading()
                // 一起看时大家都按正常速度播
                if (group.beginLoad(request.itemId)) speedControl.reset()
                // 换播放方式的都停下，包括还在判断的：[playing] 加载好之前还是上一集，不停的话上一集又会播起来
                sourceSwitcher.cancel()
                rescue.cancel()
                remoteSubtitles.clear()
                nextItemPreparer.cancel()
                skips.onLoading()
            }

            override suspend fun start(item: LoadedItem) = this@PlayerViewModel.start(item)

            override fun skipUnplayable() = switcher.skipUnplayable()

            override fun onFailed() {
                switcher.onFailed()
                group.onFailed()
            }

            override suspend fun expireSession(session: Session) = this@PlayerViewModel.expireSession(session)
        },
    )

    /** 跟着一起看的组、组在等有人缓冲好时为 true。 */
    val groupWaiting: StateFlow<Boolean> = group.waiting

    /** 第一次播放时先暂停、显示按键说明，返回 true。一起看、开着童锁时不停下来，留到下次播放。 */
    override fun openKeyHelp(): Boolean {
        if (keyHelp.seen || group.following || childLock.active.value) return false
        pause()
        return true
    }

    /** 看过按键说明了，接着播放。 */
    override fun closeKeyHelp() {
        keyHelp.seen = true
        play()
    }

    /** 播放中断网、正在重新连接。 */
    @OptIn(ExperimentalCoroutinesApi::class)
    val reconnecting: StateFlow<Boolean> = stage.playback
        .flatMapLatest { it?.reconnecting ?: flowOf(false) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(), false)

    init {
        viewModelScope.launch { night.settings.collect(live::follow) }
        viewModelScope.launch {
            playerFactory.soundOutput.collect { output -> stage.update { it.copy(soundOutput = output) } }
        }
        viewModelScope.launch {
            // 出错了要能按“重试”“返回”，播放结束了锁也跟着没了
            stage.ui.collect { if (it.isStopped) childLock.unlock() }
        }
        viewModelScope.launch {
            // 出错时不提示：错误页自己会说
            childLock.active.drop(1).collect { locked ->
                if (!locked && stage.ready?.error == null) notices.show(PlayerNotice.CHILD_LOCK_OFF)
            }
        }
        // 播放结束到页面关掉之间还有一小会儿，这时手机、一起看的组发来的不再接：由应用另开一页来播，
        // 交给马上就没了的这一页，就等于丢了
        val commands =
            listOf(group.attach(), viewModelScope.launch { remoteControl.playerCommands().collect(remoteCommands::on) })
        viewModelScope.launch {
            stage.ui.first { it == PlayerUiState.Finished }
            commands.forEach { it.cancel() }
        }
        loader.load(request)
        viewModelScope.launch { subtitleUploads.uploads.collect(subtitleFiles::onUploaded) }
        // 手机投来了别的视频：停下让位，照常报告进度。播放器马上放掉，低端盒子的硬件解码器不够两个一起用
        viewModelScope.launch {
            castReceiver.arrivals.collect {
                finishPlayback()
                current.release()
            }
        }
    }

    // ---- 播放、暂停、跳转：跟着一起看的组时交给组 ----

    override fun play() = playPause.play(beforeResuming = frameSteps::close)

    override fun pause() = playPause.pause()

    fun onSoundLost(loss: SoundLoss) = soundLossPause.onLost(loss)

    override fun lockForChild() {
        if (stage.ready?.error != null) return
        childLock.lock()
        // 暂停着锁上的话，解锁之前谁也播不了。一起看时不带着整个组播放
        if (!group.following && !playPause.wantsToPlay) play()
    }

    /** 缓冲、断网重连时画面虽然停着，按一下也是暂停：不然缓冲好了会自己播起来。 */
    override fun togglePlay() {
        if (exoPlayer == null) return
        if (playPause.wantsToPlay) pause() else play()
    }

    override fun seekTo(positionMillis: Long) = seeking.seekTo(positionMillis)

    /** 离开了播放页，或者要停下：结束播放，播放器放掉时照常报告进度。 */
    fun finishPlayback() {
        // 正在换集、换播放方式的也停下，不然加载好了又会播起来
        switcher.cancel()
        loader.cancel()
        sourceSwitcher.cancel()
        rescue.cancel()
        nextItemPreparer.cancel()
        stage.ui.value = PlayerUiState.Finished
    }

    /** 手机加了要放的：队列变了，跟着改界面、重新准备下一个。 */
    private fun addToQueue(itemIds: List<String>, next: Boolean) {
        switcher.add(itemIds, next)
        // 正在加载时，加载好了自然按新的队列来
        val ready = stage.ready ?: return
        val session = playing?.session ?: return
        stage.update { it.copy(queuedPrevious = queue.hasPrevious, queuedNext = queue.hasNext) }
        mediaSession.show(ready.item, seekSeconds.value, queue)
        nextItemPreparer.watch(session)
        reporting.progress()
    }

    override fun retry() {
        val old = stage.playback.value
        val playing = playing
        if (old == null || playing == null) {
            loader.load(loader.request)
            return
        }
        if (sourceSwitcher.retriesWithNewSource(problems.wasInterrupted)) {
            playing.forgetTranscodeError()
            stage.update { it.copy(error = null, isBuffering = true) }
            sourceSwitcher.switch(tracks.audio) { problems.show(problems.lastErrorCode) }
            return
        }
        current.restart(old, playing)
    }

    override val chosenAudio: Int? get() = sourceSwitcher.chosenAudio

    override fun selectAudio(index: Int) = sourceSwitcher.selectAudio(index)

    override fun selectSubtitle(index: Int?) = tracks.selectSubtitle(index)

    override fun setNightMode(enabled: Boolean) = live.setNightMode(enabled)

    override fun uploadDiagnostics(report: String) = problems.uploadDiagnostics(report)

    override fun playNextEpisode() = switcher.next()

    override fun playPreviousEpisode() = switcher.previous()

    override fun playSeasonEpisode(episode: MediaItem) = ending.playEpisode(episode)

    /** 下一项 [detail] 能直接播放时，提前读它的视频开头。 */
    private suspend fun preloadVideo(session: Session, detail: ItemDetail): PreloadedVideo? {
        val version = versionChooser.choose(session, detail, plans.quality, plans.qualityPicked) ?: return null
        if (!sourceChooser.playsDirectly(plans.ahead(session, detail, version))) return null
        val source = playbackService.directPlaySource(session, detail.item.id, version)
        return playerFactory.preload(source.url, session.server.baseUrl, source.headers, version.bitrate)
    }

    private suspend fun start(item: LoadedItem) {
        val session = item.session
        val detail = item.detail
        val request = item.request
        // 从这时起手机传来的字幕加给这一集
        subtitleUploads.target = SubtitleUploadServer.Target(
            SubtitleItem(session.server.id, detail.item.id),
            uploadTitle(detail.item),
        )
        val prepared = itemPreparer.prepare(session, detail, request, plans, choices, previous = playing)
        if (prepared == null) {
            loader.fail(PlayerError.NoMedia)
            return
        }
        val playing = prepared.playing
        val picked = prepared.tracks
        val version = playing.version
        val settings = prepared.settings
        stage.playing = playing
        current.prepare(settings, prepared.substituteRules)
        tracks.want(picked.audio, picked.subtitle, picked.secondary)
        if (picked.audioPicked) picked.audio?.let { choices.audio(playing, it) }
        if (picked.subtitlePicked) choices.subtitle(playing, picked.subtitle)

        if (plans.quality == null) plans.quality = settings.defaultQuality
        live.follow(night.applied(settings))
        playing.autoQuality = AutoQuality.choose(version, item.bandwidth, plans.canTranscodeVideo)
        val choice = sourceChooser.start(playing, picked.audio, plans)
        if (choice == null) {
            expireSession()
            return
        }
        current.use(choice)
        openings.listen(playing, detail, settings)
        extras.loadThumbnails(session, playing.id, version)
        val displayTarget = DisplaySwitching.targetFor(version, settings, plans.currentQuality)
        val switchDisplay = display.prepare(displayTarget)
        mediaSession.show(detail.item, settings.seekSeconds, queue)
        val startPosition = if (request.exactPosition) {
            request.startPositionMillis
        } else {
            ResumeRewind.startPosition(request.startPositionMillis, settings.resumeRewindSeconds)
        }
        playPause.resumeRewindSeconds = settings.resumeRewindSeconds
        val softwareDecoding = sourceChooser.softwareDecoding(version)
        current.start(playing, startPosition, preloaded = item.video)
        val ready = prepared.startingState(detail, request).copy(
            wantsToPlay = playPause.wantsToPlay,
            audioOptions = tracks.audioOptions(version),
            subtitleOptions = subtitleOptions(version, tracks.match),
            serverStream = choice.serverStream,
            contentFrameRate = displayTarget?.frameRate,
            trickplay = extras.trickplay,
            queuedPrevious = queue.hasPrevious,
            queuedNext = queue.hasNext,
            playbackSpeed = speedControl.chosen,
            pictureBrightnessPercent = live.pictureBrightnessPercent,
            nightAdjusted = night.active,
            softwareDecoding = softwareDecoding,
            soundOutput = playerFactory.soundOutput.value,
            sleepTimer = sleepCountdown.timer,
            quality = plans.currentQuality,
            qualityOptions = plans.qualityOptions(version),
            bandwidth = item.bandwidth?.total,
            frameRateSwitch = when {
                displayTarget != null -> FrameRateSwitch.Pending
                settings.autoFrameRate -> FrameRateSwitch.UnknownFrameRate
                else -> FrameRateSwitch.Disabled
            },
        )
        stage.show(ready.withAdjustments(live.adjustments))
        if (switchDisplay) display.begin(displayTarget)
        val lowered = playing.autoQuality
        notices.whenStarted = when {
            queue.hasSkipped -> PlayerNotice.QUEUE_ITEM_SKIPPED
            lowered != null && lowered != noticedAutoQuality -> PlayerNotice.BANDWIDTH_LOWERED
            else -> null
        }
        noticedAutoQuality = lowered
        extras.load(session, detail)
        switcher.onStarted(session, detail.item)
        nextItemPreparer.watch(session)
        reporting.keepReporting()
    }

    private fun onDisplaySettled(result: FrameRateSwitch?) {
        playPause.show()
        if (exoPlayer?.playbackState == Player.STATE_READY) group.onReady()
        if (result != null) stage.update { it.copy(frameRateSwitch = result) }
        playPause.onDisplaySettled()
    }

    override suspend fun thumbnail(thumbnailIndex: Int): ImageBitmap? = extras.thumbnail(thumbnailIndex)

    /** 登录失效：删掉会话后退出播放，主页面会回到登录。 */
    private suspend fun expireSession(session: Session? = playing?.session) {
        session?.let { sessionRepository.expire(it) }
        stage.ui.value = PlayerUiState.Finished
    }

    private fun playbackPosition(): PlaybackPosition? = stage.playback.value?.let { playback ->
        val player = playback.player
        PlaybackPosition(
            millis = playback.positionMillis,
            durationMillis = player.duration.takeIf { it != C.TIME_UNSET },
            isPlaying = player.isPlaying,
            ended = player.playbackState == Player.STATE_ENDED,
        )
    }

    override fun onCleared() {
        group.onClosed()
        subtitlePage.stop()
        screenshotTaker.closePage()
        current.release()
        mediaSession.release()
    }
}
