package io.github.gladtbam.koi.core.data

import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

/**
 * 观看记录变了的应用内事件。
 *
 * 播放结束并且服务器已经记下进度后，或者用户收藏、标记看过并且服务器已经存下后发出，
 * 首页、媒体库和详情页收到后在后台刷新“继续观看”、进度条和收藏。
 * 等服务器存下以后再发，页面刷新时才不会拿到旧的数据。
 */
@Singleton
class PlaybackEvents @Inject constructor() {

    private val changed = MutableSharedFlow<String>(extraBufferCapacity = 8)

    /** 观看记录变了的条目 ID。 */
    val userDataChanged: SharedFlow<String> = changed.asSharedFlow()

    /**
     * 观看记录变了时刷新一个页面，[state] 是它的界面状态。
     *
     * 页面正显示着（有人在收集 [state]）时马上调 [refresh]。盖在下面的页面晚 [HIDDEN_DELAY_MS] 再刷新，
     * 或者一显示出来就刷新：播放刚结束时先让眼前的页面用网络，等返回到下面的页面时，它多半也已经是新的。
     * 等的时候又变了的话只刷新一次。
     */
    suspend fun refreshOnChange(state: MutableStateFlow<*>, refresh: () -> Unit) {
        userDataChanged.collectLatest {
            withTimeoutOrNull(HIDDEN_DELAY_MS) { state.subscriptionCount.first { it > 0 } }
            refresh()
        }
    }

    /** 条目 [itemId] 的观看进度、收藏或看过的标记变了，服务器已经存下。 */
    fun onUserDataChanged(itemId: String) {
        changed.tryEmit(itemId)
    }

    companion object {
        /** 盖在下面的页面晚这么久刷新。 */
        const val HIDDEN_DELAY_MS = 3_000L
    }
}
