package io.github.gladtbam.koi.feature.player

/** 睡眠定时：到时间后停止播放、退出播放页。这次观看内有效，换集也不变。 */
sealed interface SleepTimer {
    /** 定的 [minutes] 分钟到 [endsAtMillis]（System.currentTimeMillis 的时间）时停止。 */
    data class At(val minutes: Int, val endsAtMillis: Long) : SleepTimer

    /** 这一集播完后停止，不接着播下一集。 */
    data object EndOfEpisode : SleepTimer
}

/** 睡眠定时面板里的选项。[minutes] 为 null 的是“关闭”和“本集结束”。 */
enum class SleepTimerOption(val minutes: Int?) {
    OFF(null),
    MIN_15(15),
    MIN_30(30),
    MIN_60(60),
    MIN_90(90),
    END_OF_EPISODE(null),
    ;

    /** [timer] 对应的选项。 */
    companion object {
        fun of(timer: SleepTimer?): SleepTimerOption = when (timer) {
            null -> OFF
            SleepTimer.EndOfEpisode -> END_OF_EPISODE
            is SleepTimer.At -> entries.firstOrNull { it.minutes == timer.minutes } ?: OFF
        }
    }
}

internal object SleepTimers {
    /** 到时间前先提示这么多秒，没人按键才停止。 */
    const val PROMPT_SECONDS = 30

    /** 还剩几分钟，不足一分钟算一分钟，到了是 0。 */
    fun minutesLeft(endsAtMillis: Long, nowMillis: Long): Int {
        val left = endsAtMillis - nowMillis
        return if (left <= 0) 0 else ((left + MINUTE_MS - 1) / MINUTE_MS).toInt()
    }

    /** 这一集算不算看完了，和服务器默认的“看过”一样按 90% 算。时长未知时是负数，不算。 */
    fun isEpisodeOver(positionMillis: Long, durationMillis: Long): Boolean =
        durationMillis > 0 && positionMillis >= durationMillis * 9 / 10

    private const val MINUTE_MS = 60_000L
}
