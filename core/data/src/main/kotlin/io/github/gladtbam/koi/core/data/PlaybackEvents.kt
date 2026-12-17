package io.github.gladtbam.koi.core.data

import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow

/**
 * 播放相关的应用内事件。
 *
 * 播放结束并且服务器已经记下进度后发出，首页和详情页收到后刷新“继续观看”和进度条。
 * 等服务器记下以后再发，页面刷新时才不会拿到旧的进度。
 */
@Singleton
class PlaybackEvents @Inject constructor() {

    private val stopped = MutableSharedFlow<String>(extraBufferCapacity = 8)

    /** 播放结束的条目 ID。 */
    val playbackStopped: SharedFlow<String> = stopped.asSharedFlow()

    fun onPlaybackStopped(itemId: String) {
        stopped.tryEmit(itemId)
    }
}
