package io.github.gladtbam.koi.feature.player

import io.github.gladtbam.koi.core.model.SyncPlayCommand
import kotlin.math.abs

/** 跟着组播放时，怎么执行组的指令。纯计算，方便测试。 */
internal object GroupSync {
    /** 本地位置和组差这么多以内不跳：跳一次要重新缓冲，比这点差距更打扰。 */
    const val SEEK_TOLERANCE_MS = 400L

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

    /** 和上一条指令是不是同一条（服务器有时会重发）。 */
    fun isDuplicate(command: SyncPlayCommand, previous: SyncPlayCommand?): Boolean = previous != null &&
        command.type == previous.type &&
        command.at.toEpochMilli() == previous.at.toEpochMilli() &&
        command.positionMillis == previous.positionMillis &&
        command.playlistItemId == previous.playlistItemId
}
