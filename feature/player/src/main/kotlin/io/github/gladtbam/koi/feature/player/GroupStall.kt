package io.github.gladtbam.koi.feature.player

import androidx.media3.common.Player
import io.github.gladtbam.koi.core.data.syncplay.SyncPlay
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** 跟着组播放时卡住了：过一会儿还没好就告诉组，让大家停下来等；好了以后还要知道组到底有没有在等。 */
internal class GroupStall(
    private val syncPlay: SyncPlay,
    private val scope: CoroutineScope,
    private val player: () -> Player?,
) {
    private var waiting: Job? = null

    /** 告诉组的这一次，结果是 true 表示送到了。 */
    private var report: Deferred<Boolean>? = null

    /** 告诉过组，还没说已经好了。 */
    val isReported: Boolean get() = report != null

    /** 断线又连上时正在缓冲，没能再说一次准备好了：缓冲好后补上。 */
    var owesReady = false

    fun begin(playlistItemId: String) {
        if (isReported || waiting?.isActive == true) return
        waiting = scope.launch {
            delay(GroupSync.BUFFERING_REPORT_DELAY_MS)
            val p = player() ?: return@launch
            if (p.playbackState != Player.STATE_BUFFERING) return@launch
            report = syncPlay.buffering(playlistItemId, p.currentPosition, isPlaying = p.playWhenReady)
        }
    }

    /**
     * 缓冲好了。告诉过组的，等知道送没送到再叫 [onRecovered]，也免得“准备好了”比“卡住了”先到；
     * 等的时候又卡住了的，这一次还没完。
     */
    fun end(onRecovered: (player: Player, groupWaited: Boolean) -> Unit) {
        waiting?.cancel()
        val report = report ?: return
        scope.launch {
            val groupWaited = report.await()
            val p = player() ?: return@launch
            if (this@GroupStall.report !== report || p.playbackState != Player.STATE_READY) return@launch
            reset()
            onRecovered(p, groupWaited)
        }
    }

    fun reset() {
        waiting?.cancel()
        report = null
        owesReady = false
    }
}
