package io.github.gladtbam.koi.feature.player

import android.os.SystemClock
import androidx.media3.common.Player
import io.github.gladtbam.koi.core.data.syncplay.GroupPlayerEvent
import io.github.gladtbam.koi.core.data.syncplay.SyncPlay
import io.github.gladtbam.koi.core.data.syncplay.SyncPlayState
import io.github.gladtbam.koi.core.model.PlaybackRequest
import io.github.gladtbam.koi.core.model.SyncPlayCommand
import io.github.gladtbam.koi.core.model.SyncPlayCommandType
import io.github.gladtbam.koi.core.model.SyncPlayGroupState
import io.github.gladtbam.koi.core.model.SyncPlayQueueItem
import kotlin.math.abs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/** 跟着组播放时，怎么执行组的指令。纯计算，方便测试。 */
internal object GroupSync {
    /** 本地位置和组差这么多以内不跳：跳一次要重新缓冲，比这点差距更打扰。 */
    const val SEEK_TOLERANCE_MS = 400L

    /** 播放中差这么多才跳过去追上（用户选的“差距大时跳转”）。 */
    const val DRIFT_CORRECTION_MS = 1_000L

    /** 两次追赶之间至少隔这么久，弱设备跳一次要缓冲一会儿。 */
    const val CORRECTION_COOLDOWN_MS = 5_000L

    /** 播放中卡住超过这么久才告诉组（组会暂停等这台设备），短暂的卡顿不打扰别人。 */
    const val BUFFERING_REPORT_DELAY_MS = 3_000L

    const val DRIFT_CHECK_INTERVAL_MS = 1_500L

    /** 播完后让组换到下一项，这么久还没换就当作换不了。 */
    const val NEXT_TIMEOUT_MS = 10_000L

    /** 开始播放：[seekTo] 不为 null 时先跳过去，过 [playAfterMillis] 再播放。 */
    data class UnpausePlan(val seekTo: Long?, val playAfterMillis: Long)

    /**
     * 组让大家在 [millisUntil] 之后从 [targetMillis] 开始播放，本地现在在 [localMillis]。
     * 还没到时间：本地超前太多才先跳回去（落后的话到时间一播放就差不多了），到时间再播。
     * 已经晚了：直接播，位置按晚了多久往后推，差得多才跳。
     */
    fun unpause(millisUntil: Long, targetMillis: Long, localMillis: Long): UnpausePlan = if (millisUntil > 0) {
        UnpausePlan(
            seekTo = targetMillis.takeIf { localMillis - it > SEEK_TOLERANCE_MS },
            playAfterMillis = millisUntil,
        )
    } else {
        val expected = targetMillis - millisUntil
        UnpausePlan(seekTo = expected.takeIf { abs(it - localMillis) > SEEK_TOLERANCE_MS }, playAfterMillis = 0)
    }

    /** 播放中组应该在的位置。 */
    fun expectedPosition(command: SyncPlayCommand, millisSinceCommand: Long): Long =
        command.positionMillis + millisSinceCommand.coerceAtLeast(0)

    /** 播放中要不要跳过去追上组，要的话返回跳到哪。 */
    fun correction(expectedMillis: Long, localMillis: Long, millisSinceLastCorrection: Long): Long? =
        expectedMillis.takeIf {
            abs(it - localMillis) >= DRIFT_CORRECTION_MS && millisSinceLastCorrection >= CORRECTION_COOLDOWN_MS
        }

    /** 和上一条指令是不是同一条（服务器有时会重发）。 */
    fun isDuplicate(command: SyncPlayCommand, previous: SyncPlayCommand?): Boolean = previous != null &&
        command.type == previous.type &&
        command.at.toEpochMilli() == previous.at.toEpochMilli() &&
        command.positionMillis == previous.positionMillis &&
        command.playlistItemId == previous.playlistItemId
}

/**
 * 播放页跟着一起看的组播放。加载组的一项时先不播放，缓冲好告诉组“准备好了”，等服务器让大家同时开始；
 * 用户的播放、暂停、跳转、换集都先告诉组，由组让每个人同时执行。
 *
 * 不在组里，或者播的不是组的那一项时，[following] 为 false，播放页照常自己播放。
 */
internal class GroupFollower(
    private val syncPlay: SyncPlay,
    private val scope: CoroutineScope,
    private val player: () -> Player?,
    /** 换成播组的另一项：不播放，加载好了等组的指令。toNext 是往后换了一项，不是往回换、另外选了一集。 */
    private val load: (PlaybackRequest, toNext: Boolean) -> Unit,
    /** 组让大家停止播放，或者播完了却换不到下一项。 */
    private val finish: () -> Unit,
    /** 屏幕正在换显示模式，黑着：这时还不算准备好，不然组一开始，这台电视上看不到开头。换好后要再调一次 [onReady]。 */
    private val isScreenBlank: () -> Boolean = { false },
    private val elapsedRealtime: () -> Long = SystemClock::elapsedRealtime,
) : GroupControl,
    GroupItems {
    /** 正在播的组的那一项；不跟着组时为 null。放在 StateFlow 里，不跟着组了 [waiting] 也马上跟着变。 */
    private val followed = MutableStateFlow<SyncPlayQueueItem?>(null)
    private var item: SyncPlayQueueItem?
        get() = followed.value
        set(value) {
            followed.value = value
        }

    /** 下一次加载时要跟着的一项（组让换一项时先记下）。 */
    private var pendingItem: SyncPlayQueueItem? = null
    private var lastCommand: SyncPlayCommand? = null
    private var commandJob: Job? = null
    private var bufferingJob: Job? = null
    private var endedJob: Job? = null

    /** 播放器下次缓冲好时告诉组“准备好了”：刚加载、换了播放方式、组让跳转之后。 */
    private var awaitingReady = false
    private var reportedBuffering = false

    /** 放不了，告诉过组不用等这台设备。 */
    private var gaveUp = false
    private var lastCorrectionAt = Long.MIN_VALUE / 2

    override val following: Boolean get() = item != null && syncPlay.state.value is SyncPlayState.InGroup

    /** 跟着组、组正在等有人缓冲好时为 true，播放页提示一下，免得以为卡住了。 */
    override val waiting: StateFlow<Boolean> = combine(syncPlay.state, followed) { state, current ->
        current != null && state is SyncPlayState.InGroup && state.group.state == SyncPlayGroupState.WAITING
    }.stateIn(scope, SharingStarted.Eagerly, false)

    /** 开始跟着组。取消返回的任务后不再接收组发来的，由应用另开一页。 */
    fun attach(): Job {
        scope.launch { syncPlay.state.collect { if (it !is SyncPlayState.InGroup) stopFollowing() } }
        scope.launch {
            while (isActive) {
                delay(GroupSync.DRIFT_CHECK_INTERVAL_MS)
                correctDrift()
            }
        }
        return scope.launch { syncPlay.playerEvents().collect(::onEvent) }
    }

    /** 离开组，见 [SyncPlay.leaveNow]。 */
    override fun leave() = syncPlay.leaveNow()

    /**
     * 开始加载 [itemId] 时调用：是组正在播的那一项就跟着组（加载好了不自己播放），返回 true。
     */
    fun beginLoad(itemId: String): Boolean {
        val groupItem = pendingItem?.takeIf { it.itemId == itemId }
            ?: ((syncPlay.state.value as? SyncPlayState.InGroup)?.queue?.current?.takeIf { it.itemId == itemId })
        pendingItem = null
        commandJob?.cancel()
        bufferingJob?.cancel()
        endedJob?.cancel()
        lastCommand = null
        reportedBuffering = false
        gaveUp = false
        val wasFollowing = following
        item = groupItem
        awaitingReady = groupItem != null
        if (groupItem != null) {
            syncPlay.setIgnoreWait(false)
        } else if (wasFollowing) {
            // 自己去看别的了（比如手机单独投来一个片子），组不用再等这台设备
            syncPlay.setIgnoreWait(true)
        }
        return groupItem != null
    }

    /** 播放器换了一个（换播放方式、重试）：缓冲好后重新告诉组，组会让它跟上。 */
    fun onPlayerCreated() {
        if (!following) return
        awaitingReady = true
        if (gaveUp) syncPlay.setIgnoreWait(false)
        gaveUp = false
    }

    /** 放不了，停在错误页上：组不用等这台设备。重试、组换到别的时再跟上。 */
    fun onFailed() {
        if (!following || gaveUp) return
        gaveUp = true
        syncPlay.setIgnoreWait(true)
    }

    fun onReady() {
        val current = item ?: return
        if (!following || isScreenBlank()) return
        bufferingJob?.cancel()
        if (awaitingReady || reportedBuffering) {
            awaitingReady = false
            reportedBuffering = false
            val p = player() ?: return
            syncPlay.ready(current.playlistItemId, p.currentPosition, isPlaying = p.playWhenReady)
        }
    }

    fun onBuffering() {
        val current = item ?: return
        if (!following || awaitingReady || bufferingJob?.isActive == true) return
        bufferingJob = scope.launch {
            delay(GroupSync.BUFFERING_REPORT_DELAY_MS)
            val p = player() ?: return@launch
            if (p.playbackState != Player.STATE_BUFFERING) return@launch
            reportedBuffering = true
            syncPlay.buffering(current.playlistItemId, p.currentPosition, isPlaying = p.playWhenReady)
        }
    }

    /** 退出播放页时还在组里：组不用再等这台设备。 */
    fun onClosed() {
        if (following) syncPlay.setIgnoreWait(true)
    }

    // ---- 用户的操作：跟着组时交给组 ----

    override fun play(): Boolean {
        if (!following) return false
        syncPlay.unpause()
        return true
    }

    /** 暂停在本地立即生效，按下去马上有反应。 */
    override fun pause(): Boolean {
        if (!following) return false
        player()?.pause()
        syncPlay.pause()
        return true
    }

    override fun seekTo(positionMillis: Long): Boolean {
        if (!following) return false
        syncPlay.seek(positionMillis)
        return true
    }

    override fun next(): Boolean? = if (following) syncPlay.next() else null

    override fun previous(): Boolean? = if (following) syncPlay.previous() else null

    /**
     * 这一项播完了：同 [next]，每个人都会发，服务器只换一次。发了却没有换（断了网、服务器没理）时，
     * 过一会儿 [finish]，不一直停在最后一帧。
     */
    override fun ended(): Boolean? {
        val moved = next()
        if (moved == true) {
            val ended = player()
            endedJob?.cancel()
            endedJob = scope.launch {
                delay(GroupSync.NEXT_TIMEOUT_MS)
                if (player() === ended && ended?.playbackState == Player.STATE_ENDED) finish()
            }
        }
        return moved
    }

    override fun playItem(request: PlaybackRequest): Boolean = following && syncPlay.playInGroup(request)

    // ---- 组的指令 ----

    private fun onEvent(event: GroupPlayerEvent) {
        when (event) {
            is GroupPlayerEvent.Load -> {
                pendingItem = event.item
                load(
                    PlaybackRequest(
                        itemId = event.item.itemId,
                        startPositionMillis = event.startPositionMillis,
                        exactPosition = true,
                    ),
                    event.toNext,
                )
            }
            is GroupPlayerEvent.Command -> apply(event.command)
        }
    }

    private fun apply(command: SyncPlayCommand) {
        if (!following) return
        if (command.type != SyncPlayCommandType.STOP && command.playlistItemId != item?.playlistItemId) return
        val p = player() ?: return
        // 重发的同一条：还没到时间就等原来那次，过了时间就照样再执行一遍，纠正本地状态
        if (GroupSync.isDuplicate(command, lastCommand) && syncPlay.clock.millisUntil(command.at) > 0) return
        lastCommand = command
        commandJob?.cancel()
        when (command.type) {
            SyncPlayCommandType.UNPAUSE -> {
                val plan =
                    GroupSync.unpause(syncPlay.clock.millisUntil(command.at), command.positionMillis, p.currentPosition)
                plan.seekTo?.let(p::seekTo)
                if (plan.playAfterMillis <= 0) {
                    p.play()
                } else {
                    commandJob = scope.launch {
                        delay(plan.playAfterMillis)
                        player()?.play()
                    }
                }
                lastCorrectionAt = elapsedRealtime()
            }
            SyncPlayCommandType.PAUSE -> {
                p.pause()
                if (abs(p.currentPosition - command.positionMillis) > GroupSync.SEEK_TOLERANCE_MS) {
                    p.seekTo(command.positionMillis)
                }
            }
            SyncPlayCommandType.SEEK -> {
                p.pause()
                p.seekTo(command.positionMillis)
                awaitingReady = true
            }
            SyncPlayCommandType.STOP -> {
                stopFollowing()
                finish()
            }
        }
    }

    /** 播放中和组差得多时跳过去追上；跳转引起的短暂缓冲不告诉组。 */
    private fun correctDrift() {
        val command = lastCommand ?: return
        if (!following || command.type != SyncPlayCommandType.UNPAUSE) return
        val p = player() ?: return
        if (!p.isPlaying || p.playbackState != Player.STATE_READY) return
        val expected = GroupSync.expectedPosition(command, -syncPlay.clock.millisUntil(command.at))
        val now = elapsedRealtime()
        GroupSync.correction(expected, p.currentPosition, now - lastCorrectionAt)?.let {
            lastCorrectionAt = now
            p.seekTo(it)
        }
    }

    private fun stopFollowing() {
        item = null
        pendingItem = null
        lastCommand = null
        commandJob?.cancel()
        bufferingJob?.cancel()
        awaitingReady = false
        reportedBuffering = false
    }
}
