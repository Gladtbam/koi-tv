package io.github.gladtbam.koi.feature.player

import androidx.media3.common.Player
import io.github.gladtbam.koi.player.engine.KoiPlayback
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
    /** 快进快退到那里时真正要去哪，见 [KoiPlayback.nearbyPosition]。 */
    private val nearby: (positionMillis: Long) -> Long = { stage.playback.value?.nearbyPosition(it) ?: it },
    private val onSeek: () -> Unit,
) : JumpActions {
    private var forgetJob: Job? = null

    /** 交给组去跳、播放器还没动时要去的位置。 */
    private var heading: Long? = null
    private var headingJob: Job? = null

    private val position: Long? get() = heading ?: player()?.currentPosition

    /** 用户自己跳到 [positionMillis]。 */
    fun seekTo(positionMillis: Long) = seek(positionMillis.coerceAtLeast(0), target = positionMillis.coerceAtLeast(0))

    /** 用户要去 [asked]，实际跳到附近的 [target]。算不算跳得远看用户要去哪。 */
    private fun seek(asked: Long, target: Long) {
        val from = position
        jump(target)
        if (from == null) return
        val offered = stage.ready?.jumpedFrom?.takeIf { it.offered }
        when {
            // 自己找回去了，不用再提示；键仍然能回到刚才的地方
            offered != null && abs(target - offered.positionMillis) <= NEAR_MS -> remember(from, offer = false)
            // 上一次的提示还在：连着跳了几次，要回的是最开始的地方
            abs(asked - from) > FAR_MS -> remember(offered?.positionMillis ?: from, offer = true)
        }
    }

    /** 快进快退、拖动进度条到 [positionMillis]，停在附近就行。跟着组时照原样：大家要跳到同一个地方。 */
    fun seekNear(positionMillis: Long) {
        val asked = positionMillis.coerceAtLeast(0)
        seek(asked, target = if (group.following) asked else nearby(asked))
    }

    /** 播放页替用户跳到 [positionMillis]，比如跳过片头：有自己的撤销，不记位置。 */
    fun jump(positionMillis: Long) {
        onSeek()
        val target = positionMillis.coerceAtLeast(0)
        headingJob?.cancel()
        heading = target.takeIf { group.seekTo(it) }
        if (heading == null) {
            player()?.seekTo(target)
        } else {
            headingJob = scope.launch {
                delay(GROUP_SEEK_MS)
                heading = null
            }
        }
    }

    override fun goBack() {
        val origin = stage.ready?.jumpedFrom ?: return
        val from = position ?: return
        jump(origin.positionMillis)
        remember(from, offer = false)
    }

    override fun expire() = stage.update { it.copy(jumpedFrom = it.jumpedFrom?.copy(offered = false)) }

    private fun remember(origin: Long, offer: Boolean) {
        stage.update { it.copy(jumpedFrom = JumpOrigin(origin, offered = offer)) }
        forgetJob?.cancel()
        if (!offer) return
        forgetJob = scope.launch {
            // 控制栏、面板一直盖着时提示显示不出来，隔久了再冒出来就不知道说的是哪次了
            delay(OFFER_MS)
            expire()
        }
    }

    companion object {
        /** 比这更远才提示：快进快退最多一次 60 秒，不算跳错。多出的 5 秒是按键到真的跳过去之间又播过的。 */
        const val FAR_MS = 65_000L

        /** 离要回的地方不到这么远，就算已经回去了。 */
        const val NEAR_MS = 15_000L

        /** 跳完以后最多过这么久还提示。读屏开着时控制栏要 20 秒才收起，得比它久。 */
        const val OFFER_MS = 30_000L

        /** 组里跳转要等服务器发话，一般用不了这么久。 */
        const val GROUP_SEEK_MS = 5_000L
    }
}
