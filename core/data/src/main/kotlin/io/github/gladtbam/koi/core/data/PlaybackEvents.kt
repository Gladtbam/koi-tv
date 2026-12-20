package io.github.gladtbam.koi.core.data

import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow

/**
 * 观看记录变了的应用内事件。
 *
 * 播放结束并且服务器已经记下进度后，或者用户收藏、标记看过并且服务器已经存下后发出，
 * 首页、媒体库和详情页收到后在后台刷新“继续观看”、进度条和收藏。
 * 等服务器存下以后再发，页面刷新时才不会拿到旧的数据。
 */
@Singleton
class PlaybackEvents @Inject constructor() {

    private val stopped = MutableSharedFlow<String>(extraBufferCapacity = 8)

    /** 观看记录变了的条目 ID。 */
    val userDataChanged: SharedFlow<String> = stopped.asSharedFlow()

    fun onPlaybackStopped(itemId: String) {
        stopped.tryEmit(itemId)
    }

    /** 收藏或看过的标记改了。 */
    fun onUserDataChanged(itemId: String) {
        stopped.tryEmit(itemId)
    }
}
