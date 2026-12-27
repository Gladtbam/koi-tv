package io.github.gladtbam.koi.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import androidx.navigation3.runtime.NavKey
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.gladtbam.koi.core.data.ResumeOnOpen
import io.github.gladtbam.koi.core.model.PlaybackRequest
import io.github.gladtbam.koi.navigation.HomeKey
import javax.inject.Inject
import kotlinx.coroutines.flow.first

@HiltViewModel
class ResumeOnOpenViewModel @Inject constructor(private val resumeOnOpen: ResumeOnOpen) : ViewModel() {
    suspend fun next(account: String): PlaybackRequest? = resumeOnOpen.next(account)

    fun onLeftPage() = resumeOnOpen.onLeftPage()
}

/**
 * 打开 Koi、进了首页后接着上次看的播放，见 [ResumeOnOpen]。[page] 取现在打开着的页面：等服务器回应时用户已经去了别的页面，
 * 就不播了。有弹窗时（启动时的提示、打开了卡片菜单）也不播，不然盖住弹窗，按键也按到播放页上；一开始就有的弹窗等它关掉。
 */
@Composable
internal fun ResumeOnOpenEffect(
    root: NavKey,
    page: () -> NavKey?,
    viewModel: ResumeOnOpenViewModel = hiltViewModel(),
    onPlay: (PlaybackRequest) -> Unit,
) {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val window = LocalWindowInfo.current
    val currentPage by rememberUpdatedState(page)
    val play by rememberUpdatedState(onPlay)
    LaunchedEffect(root, lifecycle) {
        val account = (root as? HomeKey)?.account ?: return@LaunchedEffect
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            snapshotFlow { window.isWindowFocused }.first { it }
            val before = currentPage()
            val request = viewModel.next(account)
            if (request != null && window.isWindowFocused && currentPage() == before) play(request)
        }
    }
    LifecycleEventEffect(Lifecycle.Event.ON_PAUSE) { viewModel.onLeftPage() }
}
