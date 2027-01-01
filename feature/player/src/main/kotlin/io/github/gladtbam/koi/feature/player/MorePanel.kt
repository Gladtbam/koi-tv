package io.github.gladtbam.koi.feature.player

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.tv.material3.LocalTextStyle
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import io.github.gladtbam.koi.core.data.lan.LanPageState
import io.github.gladtbam.koi.core.designsystem.theme.withoutShadowOnDarkContent
import io.github.gladtbam.koi.core.model.ControlButton
import io.github.gladtbam.koi.core.model.LoadingDisplay
import io.github.gladtbam.koi.core.model.MediaItem
import io.github.gladtbam.koi.core.ui.ActionListItem
import io.github.gladtbam.koi.core.ui.R as UiR
import io.github.gladtbam.koi.core.ui.controlButtonText
import io.github.gladtbam.koi.core.ui.loadingDisplayText
import io.github.gladtbam.koi.core.ui.positionText
import io.github.gladtbam.koi.core.ui.spokenList
import io.github.gladtbam.koi.core.ui.spokenNow
import java.util.Locale
import kotlinx.coroutines.delay

/** 右侧的“更多”面板：不常用、不值得在控制栏上各占一个按钮的几项。[from] 或 [fromButton] 是刚从哪一页返回，焦点回到打开它的那一行。 */
@Composable
internal fun MorePanel(
    item: MediaItem,
    favorites: FavoriteMarks,
    onFavoriteChange: (favorite: Boolean, wholeSeries: Boolean) -> Unit,
    screenshots: ScreenshotsState,
    /** 从控制栏收进来的按钮，排在最前面。 */
    buttons: List<ControlButton>,
    onOpen: (ControlButton) -> Unit,
    from: SidePanel?,
    fromButton: ControlButton?,
    onOpenAbout: () -> Unit,
    onOpenHandover: () -> Unit,
    onFrameStep: () -> Unit,
    onScreenshot: () -> Unit,
    onScreenshotSubtitlesChange: (Boolean) -> Unit,
    onChildLock: () -> Unit,
    onOpenScreenshots: () -> Unit,
    loadingDisplay: LoadingDisplay,
    onOpenLoadingDisplay: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val initialFocus = remember { FocusRequester() }
    val firstFocus = remember { FocusRequester() }
    FocusOnOpen(initialFocus, firstFocus)
    // 两个都有时先看按钮；那个按钮现在没有了（比如没有画质可选了），就当作刚打开
    val button = buttons.indexOf(fromButton)
    val opener = from?.takeIf { it in OPENED_FROM_MORE && button < 0 }
    fun focusedAfter(panel: SidePanel?) =
        if (panel == opener && button < 0) Modifier.focusRequester(initialFocus) else Modifier
    val title = stringResource(R.string.player_more)
    val row = if (button < 0) rowOf(opener, item.seriesId != null, buttons.size) else 1 + button
    PanelColumn(title, modifier, rememberPanelListState(row)) {
        item(key = "title") { SectionTitle(title) }
        val first = focusedAfter(null).focusRequester(firstFocus)
        buttons.forEachIndexed { index, it ->
            val modifier = (if (index == 0) first else Modifier)
                .then(if (index == button) Modifier.focusRequester(initialFocus) else Modifier)
            actionItem("button/${it.name}", controlButtonText(it), { onOpen(it) }, modifier)
        }
        val about = focusedAfter(SidePanel.About).then(if (buttons.isEmpty()) first else Modifier)
        actionItem("about", R.string.player_about, onOpenAbout, about) {
            stringResource(R.string.player_about_detail)
        }
        favoriteItems(item, favorites, onFavoriteChange)
        actionItem("handover", R.string.player_handover, onOpenHandover, focusedAfter(SidePanel.Handover)) {
            stringResource(R.string.player_handover_detail)
        }
        actionItem("frame-step", R.string.player_frame_step, onFrameStep) {
            stringResource(R.string.player_frame_step_detail)
        }
        actionItem("screenshot", R.string.player_screenshot, onScreenshot) {
            stringResource(
                if (screenshots.withSubtitles) {
                    R.string.player_screenshot_detail
                } else {
                    R.string.player_screenshot_detail_no_subtitles
                },
            )
        }
        item(key = "screenshot-subtitles") {
            PanelSwitchItem(
                checked = screenshots.withSubtitles,
                title = stringResource(R.string.player_screenshot_subtitles),
                hint = stringResource(R.string.player_screenshot_subtitles_hint),
                onChange = onScreenshotSubtitlesChange,
            )
        }
        actionItem("screenshots", R.string.player_screenshots, onOpenScreenshots, focusedAfter(SidePanel.Screenshots)) {
            screenshotCountText(screenshots.count)
        }
        val loading = focusedAfter(SidePanel.LoadingDisplay)
        actionItem("loading-display", UiR.string.ui_loading_display, onOpenLoadingDisplay, loading) {
            stringResource(loadingDisplayText(loadingDisplay).first)
        }
        actionItem("child-lock", R.string.player_child_lock, onChildLock) {
            stringResource(R.string.player_child_lock_detail)
        }
    }
}

/** 从“更多”里打开的几页，返回时焦点回到打开它的那一行。 */
private val OPENED_FROM_MORE =
    setOf(SidePanel.About, SidePanel.Handover, SidePanel.Screenshots, SidePanel.LoadingDisplay)

/** 选什么时候显示网速和缓冲。 */
@Composable
internal fun LoadingDisplayPanel(
    selected: LoadingDisplay,
    onSelect: (LoadingDisplay) -> Unit,
    modifier: Modifier = Modifier,
) = SingleChoicePanel(
    title = stringResource(UiR.string.ui_loading_display),
    options = LoadingDisplay.entries,
    selected = selected,
    onSelect = onSelect,
    headline = { stringResource(loadingDisplayText(it).first) },
    modifier = modifier,
    supporting = { stringResource(loadingDisplayText(it).second) },
)

/** 打开 [opener] 的是面板里的第几行。界面调大时后面几行一开始不在屏幕上，要先滚到那里，焦点才放得过去。 */
private fun rowOf(opener: SidePanel?, isEpisode: Boolean, buttons: Int): Int {
    val favorites = buttons + if (isEpisode) 2 else 1
    return when (opener) {
        SidePanel.Handover -> 2 + favorites
        SidePanel.Screenshots -> 6 + favorites
        SidePanel.LoadingDisplay -> 7 + favorites
        SidePanel.About -> 1 + buttons
        else -> 1
    }
}

/** 收藏这一集、整部剧；电影和视频只有一项。 */
private fun LazyListScope.favoriteItems(
    item: MediaItem,
    marks: FavoriteMarks,
    onChange: (favorite: Boolean, wholeSeries: Boolean) -> Unit,
) {
    val isEpisode = item.seriesId != null
    item(key = "favorite") {
        PanelSwitchItem(
            checked = marks.item,
            title = stringResource(if (isEpisode) R.string.player_favorite_episode else R.string.player_favorite),
            hint = stringResource(R.string.player_favorite_detail),
            onChange = { onChange(it, false) },
        )
    }
    if (!isEpisode) return
    item(key = "favorite-series") {
        PanelSwitchItem(
            checked = marks.series == true,
            title = stringResource(R.string.player_favorite_series),
            hint = item.seriesName ?: stringResource(R.string.player_favorite_detail),
            onChange = { onChange(it, true) },
        )
    }
}

private fun LazyListScope.actionItem(
    key: String,
    title: Int,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    detail: (@Composable () -> String)? = null,
) = item(key = key) {
    ActionListItem(
        onClick = onClick,
        modifier = modifier,
        // 有焦点时底色变浅，文字不要阴影
        headlineContent = { Text(stringResource(title), style = LocalTextStyle.current.withoutShadowOnDarkContent()) },
        supportingContent = detail?.let {
            { Text(it(), style = LocalTextStyle.current.withoutShadowOnDarkContent()) }
        },
    )
}

@Composable
private fun screenshotCountText(count: Int): String = if (count == 0) {
    stringResource(R.string.player_screenshots_none)
} else {
    pluralStringResource(
        R.plurals.player_screenshots_count,
        count,
        count,
    )
}

/** “在手机上查看截图”：显示时开着给手机看的网页（[onOpen]），收起或离开 Koi 时关掉（[onClose]）。 */
@Composable
internal fun ScreenshotsPanel(
    page: LanPageState,
    count: Int,
    onOpen: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    LifecycleStartEffect(Unit) {
        onOpen()
        onStopOrDispose { onClose() }
    }
    val initialFocus = remember { FocusRequester() }
    FocusOnOpen(initialFocus)
    val title = stringResource(R.string.player_screenshots)
    PanelColumn(title, modifier) {
        item(key = "title") { SectionTitle(title) }
        item(key = "address") {
            ActionListItem(
                onClick = {},
                modifier = Modifier.focusRequester(initialFocus),
                headlineContent = {
                    LanPageAddress(page, failed = stringResource(R.string.player_screenshots_page_failed))
                },
                supportingContent = {
                    Text(screenshotCountText(count), style = LocalTextStyle.current.withoutShadowOnDarkContent())
                },
            )
        }
        item(key = "note") {
            Text(
                text = stringResource(R.string.player_screenshots_note),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
            )
        }
    }
}

/** 童锁开着时按了键，提示一会儿怎么解锁，读屏也会念。[hints] 每次要提示时都变，重新计时。 */
@Composable
internal fun ChildLockHint(hints: Int, modifier: Modifier = Modifier) {
    var visible by remember { mutableStateOf(true) }
    LaunchedEffect(hints) {
        visible = true
        delay(CHILD_LOCK_HINT_MS)
        visible = false
    }
    if (visible) PlayerHint(stringResource(R.string.player_child_lock_hint), modifier)
}

/**
 * 逐帧看时画面顶上的小提示：一直显示这一帧的时间，按键说明过一会儿收起，免得挡住要看的画面。
 * 读屏只在开始时念一次按键。
 */
@Composable
internal fun FrameStepHint(positionMillis: Long?, modifier: Modifier = Modifier) {
    var showKeys by remember { mutableStateOf(true) }
    LaunchedEffect(Unit) {
        delay(FRAME_STEP_KEYS_MS)
        showKeys = false
    }
    val keys = stringResource(R.string.player_frame_step_hint)
    HintCard(modifier.spokenNow(spokenList(stringResource(R.string.player_frame_step), keys))) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(positionMillis?.let(::frameTimeText).orEmpty(), style = MaterialTheme.typography.bodyLarge)
            if (showKeys) Text(keys, style = MaterialTheme.typography.bodyMedium)
        }
    }
}

/** 一帧的时间，精确到毫秒，比如 12:34.567。 */
internal fun frameTimeText(positionMillis: Long): String =
    positionText(positionMillis) + String.format(Locale.ROOT, ".%03d", positionMillis % 1000)

private const val FRAME_STEP_KEYS_MS = 5_000L

/** 看得完，也来得及照着按。 */
private const val CHILD_LOCK_HINT_MS = 5_000L
