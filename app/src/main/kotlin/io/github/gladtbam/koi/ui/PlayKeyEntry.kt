package io.github.gladtbam.koi.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.navigation3.runtime.NavEntryDecorator
import androidx.navigation3.runtime.NavKey
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.gladtbam.koi.core.data.NextToPlay
import io.github.gladtbam.koi.core.model.MediaItem
import io.github.gladtbam.koi.core.model.PlaybackRequest
import io.github.gladtbam.koi.core.ui.LocalPlayItem
import javax.inject.Inject
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

@HiltViewModel
class PlayKeyViewModel @Inject constructor(private val nextToPlay: NextToPlay) : ViewModel() {
    suspend fun request(item: MediaItem): PlaybackRequest? =
        nextToPlay.of(item)?.let { PlaybackRequest(it.id, startPositionMillis = it.resumePositionMillis ?: 0) }
}

/**
 * 每一页里的卡片都能用遥控器的播放键直接播放（[LocalPlayItem]）。剧集要先问服务器该放哪一集，读不到时打开它的详情页。
 * [page] 取现在打开着的页面：等的时候去了别的页面、打开了菜单，就不播了。
 */
@Composable
internal fun rememberPlayKeyDecorator(
    page: () -> NavKey?,
    onPlay: (PlaybackRequest) -> Unit,
    onOpenItem: (MediaItem) -> Unit,
    viewModel: PlayKeyViewModel = hiltViewModel(),
): NavEntryDecorator<NavKey> {
    val scope = rememberCoroutineScope()
    val window = LocalWindowInfo.current
    val currentPage by rememberUpdatedState(page)
    val play by rememberUpdatedState(onPlay)
    val open by rememberUpdatedState(onOpenItem)
    return remember(viewModel, scope, window) {
        var asking: Job? = null
        var asked: MediaItem? = null
        val playItem = { item: MediaItem ->
            // 服务器慢的时候又按一下同一部，不从头再问
            if (asking?.isActive != true || asked?.id != item.id) {
                asking?.cancel()
                asked = item
                asking = scope.launch {
                    val before = currentPage()
                    val request = viewModel.request(item)
                    if (!window.isWindowFocused || currentPage() != before) return@launch
                    if (request == null) open(item) else play(request)
                }
            }
        }
        NavEntryDecorator { entry ->
            CompositionLocalProvider(LocalPlayItem provides playItem) { entry.Content() }
        }
    }
}
