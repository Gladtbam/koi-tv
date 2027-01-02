package io.github.gladtbam.koi.feature.player

import io.github.gladtbam.koi.core.data.PlaybackSettings
import io.github.gladtbam.koi.core.model.StreamQuality

/**
 * 开始播放读好的条目：准备好版本、轨道和设置，判断直接播放还是请服务器转码，建播放器，再把界面换成播放中的。
 * 换画质、换解码方式见 [SourceSwitcher]。只在主线程上用。
 */
internal class ItemStarter(
    private val stage: PlayerStage,
    private val preparer: ItemPreparer,
    private val plans: PlayPlans,
    private val choices: TrackChoices,
    private val tracks: SelectedTracks,
    private val sources: SourceChooser,
    private val current: CurrentPlayer,
    private val playPause: PlayPause,
    private val display: DisplaySwitching,
    private val live: LiveSettings,
    private val night: NightTime,
    private val extras: ItemExtras,
    private val openings: OpeningFinder,
    private val notices: NoticeBoard,
    private val switcher: ItemSwitcher,
    private val host: Host,
) {
    interface Host {
        /** 换集也不变的：速度、睡眠定时，还有声音从哪里出来。 */
        fun PlayerUiState.Ready.withLasting(): PlayerUiState.Ready

        /** 要开始播 [item] 了，还没准备好。 */
        fun onStarting(item: LoadedItem)

        /** 播放方式定了，马上建播放器。 */
        fun onPrepared(item: LoadedItem, settings: PlaybackSettings)

        /** 播放器建好了，界面也换好了。 */
        fun onStarted(item: LoadedItem)

        /** 没有能播的版本。 */
        fun onNoMedia()

        suspend fun expireSession()
    }

    private val startNotices = StartNotices()

    suspend fun start(item: LoadedItem) {
        val session = item.session
        val detail = item.detail
        host.onStarting(item)
        val prepared = preparer.prepare(session, detail, item.request, plans, choices, previous = stage.playing)
        if (prepared == null) {
            host.onNoMedia()
            return
        }
        val playing = prepared.playing
        val version = playing.version
        val settings = prepared.settings
        stage.playing = playing
        current.prepare(settings, prepared.substituteRules)
        useTracks(playing, prepared.tracks)

        plans.quality = plans.qualityFor(session)
        live.follow(night.applied(settings))
        playing.autoQuality = AutoQuality.choose(version, item.bandwidth, plans.canTranscodeVideo)
        val choice = sources.start(playing, prepared.tracks.audio, plans)
        if (choice == null) {
            host.expireSession()
            return
        }
        current.use(choice)
        openings.listen(playing, detail, settings)
        extras.loadThumbnails(session, playing.id, version)
        val displayTarget = DisplaySwitching.targetFor(version, settings, plans.currentQuality)
        val switchDisplay = display.prepare(displayTarget)
        host.onPrepared(item, settings)
        playPause.resumeRewindSeconds = settings.resumeRewindSeconds
        val softwareDecoding = sources.softwareDecoding(version)
        val startPosition = ResumeRewind.startPosition(item.request, settings.resumeRewindSeconds)
        current.start(playing, startPosition, preloaded = item.video)
        val ready = prepared.startingState(detail, item.request).copy(
            wantsToPlay = playPause.wantsToPlay,
            audioOptions = tracks.audioOptions(playing),
            subtitleOptions = playing.subtitleOptions(tracks.match),
            serverStream = choice.serverStream,
            contentFrameRate = displayTarget?.frameRate,
            trickplay = extras.trickplay,
            queuedPrevious = switcher.queue.hasPrevious,
            queuedNext = switcher.queue.hasNext,
            pictureBrightnessPercent = live.pictureBrightnessPercent,
            nightAdjusted = night.active,
            softwareDecoding = softwareDecoding,
            quality = plans.currentQuality,
            qualityOptions = plans.qualityOptions(version),
            bandwidth = item.bandwidth?.total,
            frameRateSwitch = DisplaySwitching.startingSwitch(displayTarget, settings),
        )
        stage.show(with(host) { ready.withLasting() }.withAdjustments(live.adjustments))
        if (switchDisplay) display.begin(displayTarget)
        notices.titleWhenStarted = switcher.arrivedUnseen && settings.newEpisodeTitle
        notices.whenStarted = startNotices.next(switcher.queue.hasSkipped, playing.autoQuality)
        extras.load(session, detail)
        switcher.onStarted(session, detail.item)
        host.onStarted(item)
    }

    /** 播放器先用 [picked] 这几条；是用户自己选的就按剧记下。 */
    private fun useTracks(playing: PlayingItem, picked: StartingTracks) {
        tracks.begin(playing, picked.remembered)
        tracks.want(picked.audio, picked.subtitle, picked.secondary)
        if (picked.audioPicked) picked.audio?.let { choices.audio(playing, it) }
        if (picked.subtitlePicked) choices.subtitle(playing, picked.subtitle)
    }
}

/** 一开始播放就要说的事。 */
internal class StartNotices {
    /** 上次开始播放时的自动画质；接着播下一集时画质没变就不再提示。 */
    private var lastLowered: StreamQuality? = null

    /** [queueSkipped] 是播放队列里有放不了、跳过去了的；[lowered] 是因为网速不足改用的画质，没有改时为 null。 */
    fun next(queueSkipped: Boolean, lowered: StreamQuality?): PlayerNotice? {
        val notice = when {
            queueSkipped -> PlayerNotice.QUEUE_ITEM_SKIPPED
            lowered != null && lowered != lastLowered -> PlayerNotice.BANDWIDTH_LOWERED
            else -> null
        }
        lastLowered = lowered
        return notice
    }
}
