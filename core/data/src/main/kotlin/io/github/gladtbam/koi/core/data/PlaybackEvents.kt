package io.github.gladtbam.koi.core.data

import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withTimeoutOrNull

/** 页面为什么要刷新。 */
enum class RefreshCause {
    /** 刚在这台电视上看完、收藏或者标记了什么。 */
    OWN_CHANGE,

    /** 服务器上的内容变了，用户可能正在看着这一页，也没在等它变：见 [io.github.gladtbam.koi.core.data.remote.ServerChanges]。 */
    SERVER_CHANGE,
}

/**
 * 观看记录或者服务器上的内容变了的应用内事件。
 *
 * 播放结束并且服务器已经记下进度后，或者用户收藏、标记看过并且服务器已经存下后发出，
 * 首页、媒体库和详情页收到后在后台刷新“继续观看”、进度条和收藏。
 * 从服务器删除影片以后也用它，页面要做的一样。
 * 等服务器存下以后再发，页面刷新时才不会拿到旧的数据。别处引起的变化由 ServerChanges 攒到合适的时候再发。
 */
@Singleton
class PlaybackEvents @Inject constructor() {

    /** [itemId] 为 null 时是服务器上的内容变了。 */
    private class Change(val itemId: String?)

    private val changes = MutableSharedFlow<Change>(extraBufferCapacity = 8)
    private val ownChanges = MutableStateFlow(0)

    /** 在这台电视上改了观看记录的条目 ID。 */
    val userDataChanged: Flow<String> = changes.mapNotNull { it.itemId }

    /** 该刷新了。页面用 [refreshOnChange]，它会看页面有没有显示着。 */
    val refreshes: Flow<RefreshCause> =
        changes.map { if (it.itemId == null) RefreshCause.SERVER_CHANGE else RefreshCause.OWN_CHANGE }

    /** 正在告诉服务器这台电视上改了什么，还没有结果。 */
    val changing: Flow<Boolean> = ownChanges.map { it > 0 }.distinctUntilChanged()

    /**
     * 要刷新时刷新一个页面，[state] 是它的界面状态。
     *
     * 页面正显示着（有人在收集 [state]）时马上调 [refresh]。盖在下面的页面：
     * - 在这台电视上改的，晚 [HIDDEN_DELAY_MS] 再刷新，或者一显示出来就刷新：播放刚结束时先让眼前的页面用网络，
     *   等返回到下面的页面时，它多半也已经是新的。
     * - 服务器上变了的，等显示出来再刷新：返回栈里可能有好几页，扫描媒体库时隔一阵就变一次，不值得每一页都重新读。
     *
     * 等的时候又变了的话只刷新一次；其中有这台电视上改的，就按这台电视上改的算，它要刷新得更全。
     */
    suspend fun refreshOnChange(state: MutableStateFlow<*>, refresh: (RefreshCause) -> Unit) {
        var ownPending = false
        refreshes.collectLatest { latest ->
            if (latest == RefreshCause.OWN_CHANGE) ownPending = true
            val cause = if (ownPending) RefreshCause.OWN_CHANGE else latest
            when (cause) {
                RefreshCause.OWN_CHANGE -> withTimeoutOrNull(HIDDEN_DELAY_MS) { state.awaitShown() }
                RefreshCause.SERVER_CHANGE -> state.awaitShown()
            }
            ownPending = false
            refresh(cause)
        }
    }

    private suspend fun MutableStateFlow<*>.awaitShown() {
        subscriptionCount.first { it > 0 }
    }

    /** 条目 [itemId] 的观看进度、收藏或看过的标记变了，服务器已经存下。 */
    fun onUserDataChanged(itemId: String) {
        changes.tryEmit(Change(itemId))
    }

    /** 服务器上的内容变了，页面该刷新了。 */
    fun onServerChanged() {
        changes.tryEmit(Change(null))
    }

    /**
     * 在 [block] 里把这台电视上的改动告诉服务器，成功后在里面调 [onUserDataChanged]。
     * 服务器会把同一个改动也发回来（[changing] 期间收到的），不用为它再刷新一次。
     */
    suspend fun <T> whileChanging(block: suspend () -> T): T {
        ownChanges.update { it + 1 }
        try {
            return block()
        } finally {
            ownChanges.update { it - 1 }
        }
    }

    companion object {
        /** 盖在下面的页面晚这么久刷新。 */
        const val HIDDEN_DELAY_MS = 3_000L
    }
}
