package io.github.gladtbam.koi.feature.player

import androidx.compose.foundation.layout.BoxScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.platform.LocalConfiguration
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.C
import androidx.media3.common.Player
import io.github.gladtbam.koi.core.data.PlaybackSettings
import io.github.gladtbam.koi.core.data.lan.LanPageState
import io.github.gladtbam.koi.core.model.LoadingDisplay
import io.github.gladtbam.koi.core.model.MediaType
import io.github.gladtbam.koi.feature.player.about.AboutPanel
import io.github.gladtbam.koi.feature.player.about.PersonWorksPanel
import io.github.gladtbam.koi.player.engine.AudioDecoding
import io.github.gladtbam.koi.player.engine.PlaybackDiagnostics
import kotlinx.coroutines.delay

/** 播放信息和右侧的面板，见 [PlayerOverlays.info] 和 [PlayerOverlays.panel]。 */
@Composable
internal fun BoxScope.PlayerPanels(
    state: PlayerUiState.Ready,
    player: Player,
    diagnostics: PlaybackDiagnostics,
    blackBars: BlackBarState,
    actions: PlayerActions,
    overlays: PlayerOverlays,
    scrubber: Scrubber,
    subtitlePage: LanPageState,
    screenshots: ScreenshotsState,
    onScreenshot: () -> Unit,
    /** 跳到指定时间面板里的“跳转”按钮。 */
    jumpFocus: FocusRequester,
    settings: PlaybackSettings,
) = OnVideoPanelTheme {
    if (overlays.info) {
        PlaybackInfoPanel(
            state = state,
            diagnostics = diagnostics,
            onUpload = actions::uploadDiagnostics,
            modifier = Modifier.align(Alignment.CenterStart),
        )
    }
    // 在线搜索字幕时默认按界面语言搜
    val defaultLanguage = SubtitleSearchLanguages.default(LocalConfiguration.current.locales[0])
    val end = Modifier.align(Alignment.CenterEnd)
    // 从里面一层返回时，焦点回到打开它的那一行；面板收起后重新算
    var returningFrom by remember(overlays.panel == null) { mutableStateOf<SidePanel?>(null) }
    fun openInner(panel: SidePanel) {
        overlays.fromMore = null
        returningFrom = panel
        overlays.panel = panel
    }
    LaunchedEffect(overlays.panel) { if (overlays.panel == SidePanel.More) actions.favorites.load() }
    when (overlays.panel) {
        SidePanel.Subtitles -> SubtitlePanel(
            state = state,
            showsHdr = diagnostics.showsHdr.collectAsStateWithLifecycle().value,
            onSelectSubtitle = actions::selectSubtitle,
            onSelectSecondarySubtitle = actions.subtitles::selectSecondary,
            onSubtitleDelayChange = actions.subtitles::updateDelay,
            onAlignSubtitles = actions.subtitles::align,
            onSubtitleLookChange = actions.adjust::updateSubtitleLook,
            onAddFromPhone = { overlays.panel = SidePanel.LocalSubtitles },
            onSearchOnline = {
                // 搜过的话保留上次的结果
                if (state.remoteSubtitles == null) actions.subtitles.search(defaultLanguage)
                overlays.panel = SidePanel.SubtitleSearch
            },
            modifier = end,
        )
        SidePanel.LocalSubtitles -> LocalSubtitlePanel(
            page = subtitlePage,
            subtitles = state.localSubtitles,
            onOpen = actions.subtitles::openPage,
            onClose = actions.subtitles::closePage,
            onDelete = actions.subtitles::delete,
            modifier = end,
        )
        SidePanel.SubtitleSearch -> SubtitleSearchPanel(
            search = state.remoteSubtitles,
            onPickLanguage = { overlays.panel = SidePanel.SubtitleLanguages },
            onRetry = { actions.subtitles.search(state.remoteSubtitles?.language ?: defaultLanguage) },
            onDownload = actions.subtitles::download,
            modifier = end,
        )
        SidePanel.SubtitleLanguages -> SubtitleLanguagePanel(
            selected = state.remoteSubtitles?.language,
            onSelect = {
                actions.subtitles.search(it)
                overlays.panel = SidePanel.SubtitleSearch
            },
            modifier = end,
        )
        SidePanel.Audio -> AudioPanel(
            state = state,
            onSelect = actions::selectAudio,
            onVolumeLevelingChange = actions.adjust::setVolumeLeveling,
            onNightModeChange = actions::setNightMode,
            onDialogueBoostChange = actions.adjust::setDialogueBoost,
            onStereoSideChange = actions.adjust::setStereoSide,
            onStepVolumeBoost = actions.adjust::stepVolumeBoost,
            onResetVolumeBoost = { actions.adjust.setVolumeBoost(0) },
            onAudioDelayChange = actions.adjust::updateAudioDelay,
            outputs = actions.adjust.soundOutputs,
            passthrough = rememberPassthrough(diagnostics),
            modifier = end,
        )
        SidePanel.JumpToTime -> JumpToTimePanel(
            typed = overlays.typedTime,
            onTypedChange = { overlays.typedTime = it },
            durationMillis = player.duration.takeIf { it != C.TIME_UNSET && it > 0 },
            confirmFocus = jumpFocus,
            onJump = {
                scrubber.seekTo(it)
                overlays.openControls()
            },
            modifier = end,
        )
        SidePanel.Quality -> QualityPanel(state = state, onSelect = actions.sources::selectQuality, modifier = end)
        SidePanel.Picture -> PicturePanel(
            state = state,
            blackBars = blackBars,
            onSelectSize = actions.adjust::setPictureSize,
            onBrightnessChange = actions.adjust::setPictureBrightness,
            onSelectDecoding = actions.sources::selectDecoding,
            modifier = end,
        )
        SidePanel.Speed -> SpeedPanel(speed = state.playbackSpeed, actions = actions.speed, modifier = end)
        SidePanel.SleepTimer -> SleepTimerPanel(
            timer = state.sleepTimer,
            isEpisode = state.item.type == MediaType.EPISODE,
            onSelect = actions.sleep::set,
            modifier = end,
        )
        SidePanel.More -> MorePanel(
            item = state.item,
            favorites = state.favoriteMarks,
            onFavoriteChange = actions.favorites::set,
            screenshots = screenshots,
            buttons = settings.controlBar.available(state, onBar = false),
            onOpen = overlays::openFromMore,
            from = returningFrom,
            fromButton = overlays.fromMore,
            onOpenAbout = { openInner(SidePanel.About) },
            onOpenHandover = { if (actions.handover.open()) openInner(SidePanel.Handover) },
            onFrameStep = { if (actions.frames.open()) overlays.openFrameStep() },
            onScreenshot = onScreenshot,
            onScreenshotSubtitlesChange = actions.screenshots::setWithSubtitles,
            onChildLock = actions::lockForChild,
            onOpenScreenshots = { openInner(SidePanel.Screenshots) },
            loadingDisplay = settings.loadingDisplay,
            onOpenLoadingDisplay = { openInner(SidePanel.LoadingDisplay) },
            modifier = end,
        )
        SidePanel.LoadingDisplay -> LoadingDisplayPanel(settings.loadingDisplay, actions.adjust::setLoadingDisplay, end)
        SidePanel.Handover -> HandoverPanel(actions.handover, recorded = state.recorded, modifier = end)
        SidePanel.Screenshots -> ScreenshotsPanel(
            page = screenshots.page,
            count = screenshots.count,
            onOpen = actions.screenshots::openPage,
            onClose = actions.screenshots::closePage,
            modifier = end,
        )
        SidePanel.About -> AboutPanel(
            item = state.item,
            overview = state.overview,
            returning = returningFrom == SidePanel.PersonWorks,
            onOpenPerson = { openInner(SidePanel.PersonWorks) },
            modifier = end,
        )
        SidePanel.PersonWorks -> PersonWorksPanel(modifier = end)
        null -> Unit
    }
}

/** 当前音轨是不是直通给功放的。换音轨、插拔功放后过一会儿才变，面板开着时隔一会儿看一眼。 */
@Composable
private fun rememberPassthrough(diagnostics: PlaybackDiagnostics): Boolean {
    fun check() = diagnostics.snapshot().audio?.decoding is AudioDecoding.Passthrough
    val passthrough by produceState(remember(diagnostics) { check() }, diagnostics) {
        while (true) {
            delay(PASSTHROUGH_CHECK_MS)
            value = check()
        }
    }
    return passthrough
}

private const val PASSTHROUGH_CHECK_MS = 1_000L
