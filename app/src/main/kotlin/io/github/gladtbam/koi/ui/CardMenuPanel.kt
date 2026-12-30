package io.github.gladtbam.koi.ui

import android.widget.Toast
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.gladtbam.koi.R
import io.github.gladtbam.koi.core.model.MediaType
import io.github.gladtbam.koi.core.model.PlaybackRequest
import io.github.gladtbam.koi.core.ui.ChoicePanel
import io.github.gladtbam.koi.core.ui.episodeCode
import io.github.gladtbam.koi.core.ui.joinWithDot
import io.github.gladtbam.koi.core.ui.positionText
import io.github.gladtbam.koi.core.ui.workTitle

/**
 * 按住确认键打开的卡片菜单，从右侧弹出。[target] 为 null 时不显示。
 * 播放和打开剧集交给 [onPlay]、[onOpenSeries]，其余的由 [viewModel] 存到服务器。
 */
@Composable
internal fun CardMenuPanel(
    target: CardMenuTarget?,
    viewModel: CardMenuViewModel,
    onPlay: (PlaybackRequest) -> Unit,
    onOpenSeries: (seriesId: String) -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val failedText = stringResource(R.string.card_menu_failed)
    // 存下时菜单已经收起了，没存上用系统的提示
    LaunchedEffect(viewModel) {
        viewModel.failed.collect { Toast.makeText(context, failedText, Toast.LENGTH_LONG).show() }
    }
    if (target == null) return
    val clearsProgress by viewModel.removingClearsProgress.collectAsStateWithLifecycle()
    val item = target.item
    ChoicePanel(
        title = workTitle(item),
        options = target.actions(),
        isSelected = { false },
        label = { action ->
            when (action) {
                CardAction.RESUME -> stringResource(
                    R.string.card_menu_resume,
                    positionText(item.resumePositionMillis ?: 0),
                )
                CardAction.PLAY -> stringResource(R.string.card_menu_play)
                CardAction.PLAY_FROM_START -> stringResource(R.string.card_menu_play_from_start)
                CardAction.PLAY_UNRECORDED -> stringResource(R.string.card_menu_play_unrecorded)
                CardAction.MARK_PLAYED -> stringResource(R.string.card_menu_mark_played)
                CardAction.MARK_UNPLAYED -> stringResource(R.string.card_menu_mark_unplayed)
                CardAction.MARK_PLAYED_UP_TO -> stringResource(R.string.card_menu_mark_played_up_to)
                CardAction.ADD_FAVORITE -> stringResource(R.string.card_menu_add_favorite)
                CardAction.REMOVE_FAVORITE -> stringResource(R.string.card_menu_remove_favorite)
                CardAction.OPEN_SERIES -> stringResource(R.string.card_menu_open_series)
                CardAction.STOP_REWATCHING -> stringResource(R.string.card_menu_stop_rewatching)
                CardAction.REMOVE_FROM_RESUME -> stringResource(R.string.card_menu_remove_from_resume)
                CardAction.DROP_SERIES -> stringResource(R.string.card_menu_drop_series)
            }
        },
        optionDetail = { action ->
            when (action) {
                CardAction.REMOVE_FROM_RESUME ->
                    if (clearsProgress) stringResource(R.string.card_menu_remove_clears_progress) else null
                CardAction.DROP_SERIES -> stringResource(R.string.card_menu_drop_series_detail)
                CardAction.PLAY_UNRECORDED -> stringResource(R.string.card_menu_play_unrecorded_detail)
                CardAction.MARK_PLAYED, CardAction.MARK_UNPLAYED -> when (item.type) {
                    MediaType.SERIES -> stringResource(R.string.card_menu_mark_whole_series)
                    MediaType.SEASON -> stringResource(R.string.card_menu_mark_whole_season)
                    else -> null
                }
                else -> null
            }
        },
        onSelect = { action ->
            when (action) {
                CardAction.RESUME, CardAction.PLAY -> onPlay(target.playRequest(fromStart = false))
                CardAction.PLAY_FROM_START -> onPlay(target.playRequest(fromStart = true))
                CardAction.PLAY_UNRECORDED -> onPlay(target.playRequest(fromStart = true, recorded = false))
                CardAction.OPEN_SERIES -> item.seriesId?.let(onOpenSeries)
                else -> viewModel.perform(target, action)
            }
        },
        onDismiss = onDismiss,
        description = when (item.type) {
            MediaType.EPISODE ->
                joinWithDot(listOfNotNull(episodeCode(item), item.name.ifBlank { null })).ifEmpty { null }
            // 标题写的是哪部剧
            MediaType.SEASON -> item.name.takeIf { it.isNotBlank() && it != workTitle(item) }
            else -> null
        },
        showSelection = false,
    )
}
