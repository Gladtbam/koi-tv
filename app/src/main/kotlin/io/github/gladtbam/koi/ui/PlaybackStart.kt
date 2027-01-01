package io.github.gladtbam.koi.ui

import android.content.Intent
import android.widget.Toast
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import io.github.gladtbam.koi.R
import io.github.gladtbam.koi.core.data.syncplay.SyncPlayState
import io.github.gladtbam.koi.core.model.PlaybackRequest
import io.github.gladtbam.koi.feature.player.PlayerActivity

/** 从首页、详情页、卡片菜单等处开始播放。 */
internal class PlaybackStart(
    private val isInGroup: () -> Boolean,
    /** 让整个组播，不在组里时返回 false。 */
    private val playInGroup: (PlaybackRequest) -> Boolean,
    private val openPlayer: (PlaybackRequest) -> Unit,
    private val onAlwaysRecorded: () -> Unit,
) {
    /** 在一起看的组里时让整个组一起播，组开始播时应用会打开播放页。组里各人的进度都要报给服务器，不能不记录。 */
    fun play(request: PlaybackRequest) {
        when {
            !request.recorded && isInGroup() -> onAlwaysRecorded()
            !playInGroup(request) -> openPlayer(request)
        }
    }
}

@Composable
internal fun rememberPlaybackStart(syncPlay: SyncPlayViewModel): PlaybackStart {
    val context = LocalContext.current
    return remember(context, syncPlay) {
        PlaybackStart(
            isInGroup = { syncPlay.state.value is SyncPlayState.InGroup },
            playInGroup = syncPlay::playInGroup,
            openPlayer = { request ->
                // 很快地按两下时只打开一个播放页
                val intent = PlayerActivity.intent(context, request).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP)
                context.startActivity(intent)
            },
            onAlwaysRecorded = {
                Toast.makeText(context, R.string.syncplay_always_recorded, Toast.LENGTH_LONG).show()
            },
        )
    }
}
