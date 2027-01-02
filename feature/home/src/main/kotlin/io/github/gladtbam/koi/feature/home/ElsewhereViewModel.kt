package io.github.gladtbam.koi.feature.home

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.gladtbam.koi.core.data.SessionRepository
import io.github.gladtbam.koi.core.model.MediaItem
import io.github.gladtbam.koi.core.model.MediaLibraryService
import io.github.gladtbam.koi.core.model.PlaybackRequest
import io.github.gladtbam.koi.core.model.PlayingElsewhere
import io.github.gladtbam.koi.core.model.RemoteControlService
import io.github.gladtbam.koi.core.model.ServerResult
import io.github.gladtbam.koi.core.model.Session
import io.github.gladtbam.koi.core.model.orNull
import javax.inject.Inject
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.withTimeoutOrNull

/** 正在别的设备上看的一部；[item] 用来显示片名。 */
@Immutable
data class ElsewhereItem(val playing: PlayingElsewhere, val item: MediaItem)

/**
 * 同一个账号正在手机、网页或者另一台电视上看的，显示在首页右上角，按一下在这台电视上接着看。
 * 服务器不会通知别的设备开始播放了，所以首页显示着的时候隔一会儿问一次。
 */
@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class ElsewhereViewModel @Inject constructor(
    private val sessionRepository: SessionRepository,
    private val remote: RemoteControlService,
    private val library: MediaLibraryService,
) : ViewModel() {

    val items: StateFlow<List<ElsewhereItem>> = sessionRepository.activeSession
        .flatMapLatest { session -> if (session == null) flowOf(emptyList()) else watch(session) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(), emptyList())

    private fun watch(session: Session): Flow<List<ElsewhereItem>> = flow {
        var known = emptyMap<String, MediaItem>()
        while (true) {
            val result = remote.playingElsewhere(session)
            val playing = result.orNull().orEmpty().take(MAX_DEVICES)
            val missing = playing.map { it.itemId }.distinct() - known.keys
            if (missing.isNotEmpty()) {
                (library.itemsByIds(session, missing) as? ServerResult.Success)?.let { found ->
                    known = known + found.value.associateBy { it.id }
                }
            }
            // 这次没问到时照原来的显示，免得网络一抖就闪一下
            if (result is ServerResult.Success) {
                emit(playing.mapNotNull { one -> known[one.itemId]?.let { ElsewhereItem(one, it) } })
            }
            delay(POLL_INTERVAL_MS)
        }
    }

    /**
     * 让那台设备停下，返回在这台电视上接着看的请求。重新问一次它在播什么：[shown] 可能是十几秒以前的，
     * 之后它也许已经接着放下一集了，那就从下一集接着看。服务器回得慢时不等，按显示着的播放。
     */
    suspend fun takeOver(shown: PlayingElsewhere): PlaybackRequest {
        val session = sessionRepository.activeSession.first()
        val latest = session?.let { withTimeoutOrNull(TAKE_OVER_WAIT_MS) { remote.playingElsewhere(it) } }
        val now = if (latest is ServerResult.Success) {
            latest.value.firstOrNull { it.sessionId == shown.sessionId }
        } else {
            shown
        }
        // 已经自己停了的不用再让它停
        if (session != null && now?.canStop == true) {
            withTimeoutOrNull(TAKE_OVER_WAIT_MS) { remote.stopElsewhere(session, now) }
        }
        val playing = now ?: shown
        // 版本由 Koi 按这台电视能播的选，不跟着手机
        return PlaybackRequest(playing.itemId, startPositionMillis = playing.positionMillis)
    }

    private companion object {
        /** 一家人共用一个账号时可能有几台，首页上放得下这么多。 */
        const val MAX_DEVICES = 2
        const val POLL_INTERVAL_MS = 15_000L
        const val TAKE_OVER_WAIT_MS = 2_000L
    }
}
