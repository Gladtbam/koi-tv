package io.github.gladtbam.koi.feature.player

import androidx.media3.common.Player
import kotlin.math.abs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * 跳得很远之前播到哪。[offered] 时右下角提示按返回键回去；提示收起后，设了“回到跳转前的位置”的键仍然能回去。
 */
data class JumpOrigin(val positionMillis: Long, val offered: Boolean)

/** 按错章节键、拖错进度条之后回到原来的地方。 */
interface JumpActions {
    /** 回到跳转前的位置。再调用一次又回到刚才的地方，可以来回对比。没有跳远过时什么都不做。 */
    fun goBack()

    /** 提示了一会儿没人理，收起。 */
    fun expire()
}

/** 跳转。跟着一起看的组时交给组，让大家一起跳。用户自己跳得很远时记下跳之前的位置。只在主线程上用。 */
internal class Seeking(
    private val stage: PlayerStage,
    private val scope: CoroutineScope,
    private val player: () -> Player?,
    private val group: GroupControl,
    private val onSeek: () -> Unit,
) : JumpActions {
    private var forgetJob: Job? = null

    /** 用户自己跳到 [positionMillis]。 */
    fun seekTo(positionMillis: Long) {
        val from = player()?.currentPosition
        jump(positionMillis)
        if (from != null && abs(positionMillis.coerceAtLeast(0) - from) > FAR_MS) offer(from)
    }

    /** 播放页替用户跳到 [positionMillis]，比如跳过片头：有自己的撤销，不记位置。 */
    fun jump(positionMillis: Long) {
        onSeek()
        val target = positionMillis.coerceAtLeast(0)
        if (!group.seekTo(target)) player()?.seekTo(target)
    }

    override fun goBack() {
        val origin = stage.ready?.jumpedFrom ?: return
        val from = player()?.currentPosition ?: return
        forgetJob?.cancel()
        jump(origin.positionMillis)
        stage.update { it.copy(jumpedFrom = JumpOrigin(from, offered = false)) }
    }

    override fun expire() = stage.update { it.copy(jumpedFrom = it.jumpedFrom?.copy(offered = false)) }

    private fun offer(from: Long) {
        // 上一次的提示还在：连着跳了几次，要回的是最开始的地方
        val origin = stage.ready?.jumpedFrom?.takeIf { it.offered }?.positionMillis ?: from
        stage.update { it.copy(jumpedFrom = JumpOrigin(origin, offered = true)) }
        forgetJob?.cancel()
        forgetJob = scope.launch {
            // 控制栏、面板一直盖着时提示显示不出来，隔久了再冒出来就不知道说的是哪次了
            delay(OFFER_MS)
            expire()
        }
    }

    companion object {
        /** 比这更远才提示：快进快退最多一次 60 秒，不算跳错。 */
        const val FAR_MS = 60_000L

        /** 跳完以后最多过这么久还提示。 */
        const val OFFER_MS = 20_000L
    }
}
