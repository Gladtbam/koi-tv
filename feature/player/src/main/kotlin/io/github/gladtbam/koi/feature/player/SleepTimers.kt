package io.github.gladtbam.koi.feature.player

import kotlin.math.pow
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** 睡眠定时：到时间后停止播放、退出播放页。这次观看内有效，换集也不变。 */
sealed interface SleepTimer {
    /** 定的 [minutes] 分钟到 [endsAtMillis]（System.currentTimeMillis 的时间）时停止。 */
    data class At(val minutes: Int, val endsAtMillis: Long) : SleepTimer

    /** 这一集播完后再放 [more] 集就停止；0 是播完这一集就停。 */
    data class AfterEpisodes(val more: Int) : SleepTimer
}

/** 睡眠定时面板里的选项。按时间的有 [minutes]，按集数的有 [moreEpisodes]，“关闭”两样都没有。 */
enum class SleepTimerOption(val minutes: Int? = null, val moreEpisodes: Int? = null) {
    OFF,
    MIN_15(15),
    MIN_30(30),
    MIN_60(60),
    MIN_90(90),
    END_OF_EPISODE(moreEpisodes = 0),
    ONE_MORE(moreEpisodes = 1),
    TWO_MORE(moreEpisodes = 2),
    ;

    companion object {
        /** [timer] 对应的选项。 */
        fun of(timer: SleepTimer?): SleepTimerOption = when (timer) {
            null -> OFF
            is SleepTimer.AfterEpisodes -> entries.firstOrNull { it.moreEpisodes == timer.more } ?: OFF
            is SleepTimer.At -> entries.firstOrNull { it.minutes == timer.minutes } ?: OFF
        }
    }
}

internal object SleepTimers {
    /** 到时间前先提示这么多秒，声音同时慢慢变小，没人按键才停止。 */
    const val PROMPT_SECONDS = 60

    /** 停止前变小到这么多分贝，几乎听不见。 */
    private const val QUIETEST_DB = -40f

    /** 还有 [seconds] 秒停止时的音量，1 是原来的。按分贝均匀变小，听起来才均匀，每秒变一次听不出一级一级的。 */
    fun volume(seconds: Int): Float = 10f.pow(QUIETEST_DB * (PROMPT_SECONDS - seconds) / PROMPT_SECONDS / 20f)

    /** 还剩几分钟，不足一分钟算一分钟，到了是 0。 */
    fun minutesLeft(endsAtMillis: Long, nowMillis: Long): Int {
        val left = endsAtMillis - nowMillis
        return if (left <= 0) 0 else ((left + MINUTE_MS - 1) / MINUTE_MS).toInt()
    }

    /** 这一集算不算看完了，和服务器默认的“看过”一样按 90% 算。时长未知时是负数，不算。 */
    fun isEpisodeOver(positionMillis: Long, durationMillis: Long): Boolean =
        durationMillis > 0 && positionMillis >= durationMillis * 9 / 10

    const val MINUTE_MS = 60_000L
}

/**
 * 睡眠定时的倒计时：到时间前 [SleepTimers.PROMPT_SECONDS] 秒开始提示，声音慢慢变小，没人按键就停止播放。
 * 突然安静下来会把人弄醒。直通给功放的声音调不了音量，仍是直接停。
 * 用的是实际经过的时间，暂停时也在走。“本集结束”由播放页在播完时看 [timer]。
 */
internal class SleepCountdown(
    private val scope: CoroutineScope,
    /** 定时变了，或者提示的秒数变了；不在提示时秒数为 null。 */
    private val onChange: (timer: SleepTimer?, promptSeconds: Int?) -> Unit,
    /** 播放器的音量，1 是原来的。每秒设一次。 */
    private val setVolume: (Float) -> Unit,
    /** 到时间了，没人取消。 */
    private val onTimeUp: () -> Unit,
    private val now: () -> Long = System::currentTimeMillis,
) : SleepActions,
    EpisodesToGo {
    var timer: SleepTimer? = null
        private set
    private var job: Job? = null
    private var prompting = false

    /** 现在的音量。中途换了集或者换了播放方式，新的播放器从这个音量开始，不会突然变响。 */
    var volume = 1f
        private set

    override fun set(option: SleepTimerOption) {
        job?.cancel()
        job = null
        if (prompting) fadeTo(1f)
        prompting = false
        val minutes = option.minutes
        timer = when {
            option.moreEpisodes != null -> SleepTimer.AfterEpisodes(option.moreEpisodes)
            minutes != null -> SleepTimer.At(minutes, now() + minutes * SleepTimers.MINUTE_MS)
            else -> null
        }
        onChange(timer, null)
        if (minutes == null) return
        job = scope.launch {
            delay(minutes * SleepTimers.MINUTE_MS - SleepTimers.PROMPT_SECONDS * 1_000L)
            prompting = true
            for (seconds in SleepTimers.PROMPT_SECONDS downTo 1) {
                onChange(timer, seconds)
                fadeTo(SleepTimers.volume(seconds))
                delay(1_000)
            }
            // 马上就要停了，正在放的不调回原来的音量
            prompting = false
            volume = 1f
            timer = null
            job = null
            onTimeUp()
        }
    }

    private fun fadeTo(volume: Float) {
        this.volume = volume
        setVolume(volume)
    }

    override fun dismissPrompt() {
        if (prompting) set(SleepTimerOption.OFF)
    }

    /** 选了“本集结束”。 */
    val endsWithEpisode: Boolean get() = timer == SleepTimer.AfterEpisodes(0)

    override val playsOn: Boolean get() = (timer as? SleepTimer.AfterEpisodes)?.let { it.more > 0 } == true

    override fun movedOn(episodes: Int) {
        val current = timer as? SleepTimer.AfterEpisodes ?: return
        timer = SleepTimer.AfterEpisodes((current.more - episodes).coerceAtLeast(0))
        onChange(timer, null)
    }
}

/** 睡眠定时选了“再播几集”时，还要放几集。换集由 [ItemSwitcher] 做，换了就在这里数。 */
internal interface EpisodesToGo {
    /** 还要接着放：不管设置里有没有打开自动播放下一集。 */
    val playsOn: Boolean

    /** 往后换了 [episodes] 集；撤销时是负数。 */
    fun movedOn(episodes: Int)
}
