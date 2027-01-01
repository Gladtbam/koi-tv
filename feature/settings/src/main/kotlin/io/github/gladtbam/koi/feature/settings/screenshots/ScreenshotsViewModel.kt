package io.github.gladtbam.koi.feature.settings.screenshots

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.android.components.ViewModelComponent
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.gladtbam.koi.core.data.screenshots.Screenshot
import io.github.gladtbam.koi.core.data.screenshots.ScreenshotAlbum
import io.github.gladtbam.koi.core.data.screenshots.Screenshots
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class ScreenshotsUiState(
    /** 新的在前面；还没读出来时为 null。 */
    val shots: List<Screenshot>? = null,
    /** 正在放大看的。 */
    val viewing: Screenshot? = null,
    /** 最后放大看过的，回到列表时焦点放在它上面。 */
    val lastViewed: Screenshot? = null,
)

@HiltViewModel
class ScreenshotsViewModel @Inject constructor(private val album: ScreenshotAlbum) : ViewModel() {

    private val _uiState = MutableStateFlow(ScreenshotsUiState())
    val uiState: StateFlow<ScreenshotsUiState> = _uiState.asStateFlow()

    /** 重新读一遍：离开的这段时间里可能过期了，或者在存储占用里清掉了。 */
    fun refresh() {
        viewModelScope.launch { show(album.all()) }
    }

    fun view(screenshot: Screenshot) = _uiState.update { it.copy(viewing = screenshot, lastViewed = screenshot) }

    /** 换成旁边的一张，到头了绕到另一头。[forward] 是往列表后面，也就是更早截的。 */
    fun move(forward: Boolean) {
        val state = _uiState.value
        val shots = state.shots.orEmpty()
        val index = shots.indexOf(state.viewing ?: return)
        if (index >= 0) view(shots[(index + if (forward) 1 else -1).mod(shots.size)])
    }

    /** 回到列表。 */
    fun close() = _uiState.update { it.copy(viewing = null) }

    /** 删掉正在看的，接着看下一张；最后一张删掉后看前一张，都删完了回到列表。 */
    fun delete() {
        val viewing = _uiState.value.viewing ?: return
        viewModelScope.launch {
            album.delete(viewing)
            show(album.all())
        }
    }

    private fun show(shots: List<Screenshot>) = _uiState.update { state ->
        state.copy(
            shots = shots,
            viewing = state.viewing?.let { it.orNeighbour(state.shots, shots) },
            lastViewed = state.lastViewed?.let { it.orNeighbour(state.shots, shots) },
        )
    }

    /** 它不在 [now] 里了的话，换成原来排在它后面、现在还在的第一张，后面没有了就换成前面的。 */
    private fun Screenshot.orNeighbour(before: List<Screenshot>?, now: List<Screenshot>): Screenshot? {
        if (this in now) return this
        val index = before.orEmpty().indexOf(this)
        return before.orEmpty().drop(index + 1).firstOrNull { it in now } ?: now.lastOrNull()
    }
}

@Module
@InstallIn(ViewModelComponent::class)
internal abstract class ScreenshotsModule {
    @Binds
    abstract fun album(screenshots: Screenshots): ScreenshotAlbum
}
