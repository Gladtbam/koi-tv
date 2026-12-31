package io.github.gladtbam.koi.core.ui

import android.view.KeyEvent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import io.github.gladtbam.koi.core.model.MediaItem
import io.github.gladtbam.koi.core.model.MediaType

/** 焦点在卡片上时按遥控器的播放键，用它直接播放那一部。为 null 时卡片不处理播放键：播放页有自己的用法，别的服务器上的不能直接播。 */
val LocalPlayItem = staticCompositionLocalOf<((MediaItem) -> Unit)?> { null }

/** 焦点在这里面时按遥控器的播放键调用 [onPlay]，按住只算一次。里面的卡片自己处理了的不会到这里。 */
fun Modifier.onPlayKey(onPlay: () -> Unit): Modifier = onKeyEvent { event ->
    val code = event.nativeKeyEvent.keyCode
    if (code != KeyEvent.KEYCODE_MEDIA_PLAY && code != KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE) return@onKeyEvent false
    if (event.type == KeyEventType.KeyDown && event.nativeKeyEvent.repeatCount == 0) onPlay()
    true
}

/** [item] 的卡片：能播放的按播放键直接播放，合集、文件夹这些不处理。 */
@Composable
internal fun Modifier.playsOnPlayKey(item: MediaItem): Modifier {
    val play = LocalPlayItem.current ?: return this
    return when (item.type) {
        MediaType.MOVIE, MediaType.SERIES, MediaType.SEASON, MediaType.EPISODE, MediaType.VIDEO ->
            onPlayKey { play(item) }
        MediaType.FOLDER, MediaType.OTHER -> this
    }
}
