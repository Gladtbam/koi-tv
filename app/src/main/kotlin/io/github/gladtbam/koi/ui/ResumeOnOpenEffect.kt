package io.github.gladtbam.koi.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import androidx.navigation3.runtime.NavKey
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.gladtbam.koi.core.data.ResumeOnOpen
import io.github.gladtbam.koi.core.model.PlaybackRequest
import io.github.gladtbam.koi.navigation.HomeKey
import javax.inject.Inject

@HiltViewModel
class ResumeOnOpenViewModel @Inject constructor(private val resumeOnOpen: ResumeOnOpen) : ViewModel() {
    suspend fun next(account: String): PlaybackRequest? = resumeOnOpen.next(account)
}

/**
 * 打开 Koi、进了首页后接着上次看的播放，见 [ResumeOnOpen]。[page] 取现在打开着的页面：等服务器回应时用户已经去了别的页面，
 * 就不播了。
 */
@Composable
internal fun ResumeOnOpenEffect(
    root: NavKey,
    page: () -> NavKey?,
    viewModel: ResumeOnOpenViewModel = hiltViewModel(),
    onPlay: (PlaybackRequest) -> Unit,
) {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val currentPage by rememberUpdatedState(page)
    val play by rememberUpdatedState(onPlay)
    LaunchedEffect(root, lifecycle) {
        val account = (root as? HomeKey)?.account ?: return@LaunchedEffect
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            val before = currentPage()
            val request = viewModel.next(account)
            if (request != null && currentPage() == before) play(request)
        }
    }
}
