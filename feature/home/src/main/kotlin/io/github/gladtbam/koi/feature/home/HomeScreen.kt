package io.github.gladtbam.koi.feature.home

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.res.stringResource
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Surface
import io.github.gladtbam.koi.core.data.CustomHomeRow
import io.github.gladtbam.koi.core.model.MediaItem
import io.github.gladtbam.koi.core.model.PlaybackRequest
import io.github.gladtbam.koi.core.model.PlayingElsewhere
import io.github.gladtbam.koi.core.ui.LoadErrorMessage
import io.github.gladtbam.koi.core.ui.LoadingFocus
import io.github.gladtbam.koi.core.ui.LocalInterfaceEffects
import io.github.gladtbam.koi.core.ui.PageFocus
import io.github.gladtbam.koi.core.ui.StatusAction
import io.github.gladtbam.koi.core.ui.StatusMessage
import io.github.gladtbam.koi.core.ui.announced
import kotlinx.coroutines.launch

@Composable
fun HomeScreen(
    onItemClick: (MediaItem) -> Unit,
    onItemMenu: (item: MediaItem, inResumeRow: Boolean, inNextUp: Boolean) -> Unit,
    onOpenRow: (CustomHomeRow) -> Unit,
    onPlay: (PlaybackRequest) -> Unit,
    /** 退出账号之前要经过的一步：设置上了锁时先输入 PIN。 */
    guardSignOut: (signOut: () -> Unit) -> Unit,
    modifier: Modifier = Modifier,
    viewModel: HomeViewModel = hiltViewModel(),
    elsewhereViewModel: ElsewhereViewModel = hiltViewModel(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val elsewhere by elsewhereViewModel.items.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var takingOver by remember { mutableStateOf(false) }
    HomeScreenContent(
        uiState = uiState,
        onItemClick = onItemClick,
        onItemMenu = onItemMenu,
        onOpenRow = onOpenRow,
        elsewhere = elsewhere,
        onTakeOver = { playing ->
            // 连按两下也只播一次
            if (!takingOver) {
                scope.launch {
                    takingOver = true
                    onPlay(elsewhereViewModel.takeOver(playing))
                    takingOver = false
                }
            }
        },
        onRetry = viewModel::retry,
        onLogout = { guardSignOut(viewModel::logout) },
        modifier = modifier,
    )
}

@Composable
internal fun HomeScreenContent(
    uiState: HomeUiState,
    onItemClick: (MediaItem) -> Unit,
    onItemMenu: (item: MediaItem, inResumeRow: Boolean, inNextUp: Boolean) -> Unit,
    onOpenRow: (CustomHomeRow) -> Unit,
    onRetry: () -> Unit,
    onLogout: () -> Unit,
    modifier: Modifier = Modifier,
    elsewhere: List<ElsewhereItem> = emptyList(),
    onTakeOver: (PlayingElsewhere) -> Unit = {},
) {
    val pageFocus = remember { PageFocus() }
    val takesFocus = pageFocus.takesFocus(uiState.content::class)
    // 简洁界面的侧栏里没有媒体库
    val simple = LocalInterfaceEffects.current.simple
    Surface(
        modifier = modifier.fillMaxSize().onFocusChanged {
            pageFocus.onChanged(it.hasFocus)
        }.announced(stringResource(R.string.home_title)),
    ) {
        val hasButtons = uiState.content != HomeContent.NothingToShow && uiState.content != HomeContent.AllRowsHidden
        LoadingFocus(pageFocus, uiState.content == HomeContent.Loading, takesFocus, holds = hasButtons)
        when (val content = uiState.content) {
            HomeContent.Loading -> HomeSkeleton(uiState.accountName, uiState.serverName)
            HomeContent.NothingToShow -> StatusMessage(
                text = stringResource(
                    if (simple) R.string.home_nothing_to_show_simple else R.string.home_nothing_to_show,
                ),
            )
            HomeContent.AllRowsHidden -> StatusMessage(
                text = stringResource(
                    if (simple) R.string.home_all_rows_hidden_simple else R.string.home_all_rows_hidden,
                ),
            )
            HomeContent.Empty -> StatusMessage(
                text = stringResource(R.string.home_empty),
                primaryAction = StatusAction(stringResource(logoutLabel(uiState.loggingOut)), onLogout),
                takesFocus = takesFocus,
            )
            is HomeContent.Error -> LoadErrorMessage(
                error = content.error,
                onRetry = onRetry,
                secondaryAction = StatusAction(stringResource(logoutLabel(uiState.loggingOut)), onLogout),
                takesFocus = takesFocus,
            )
            is HomeContent.Rows -> HomeRows(
                uiState = uiState,
                rows = content.rows,
                onItemClick = onItemClick,
                onItemMenu = onItemMenu,
                onOpenRow = onOpenRow,
                elsewhere = elsewhere,
                onTakeOver = onTakeOver,
                takesFocus = takesFocus,
            )
        }
    }
}

private fun logoutLabel(loggingOut: Boolean): Int = if (loggingOut) R.string.home_logging_out else R.string.home_logout
