package io.github.gladtbam.koi.feature.player

import io.github.gladtbam.koi.core.data.PlaybackSettings
import io.github.gladtbam.koi.core.data.PlaybackSettingsRepository
import io.github.gladtbam.koi.core.model.NightSchedule
import java.time.LocalTime
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.transformLatest

/**
 * 设置里的“夜间自动调整”。夜里那段时间播放时，画面调暗、打开夜间模式，过了换回平时的设置。
 * 夜里在播放页上手动改的，只在这次观看、这段时间里有效，不改平时的设置。只在主线程上用。
 */
internal class NightTime(
    repository: PlaybackSettingsRepository,
    private val hour: () -> Int = { LocalTime.now().hour },
) {
    private data class ByHand(val brightness: Int? = null, val nightMode: Boolean? = null)

    private val byHand = MutableStateFlow(ByHand())

    /** 设置里的时段。 */
    private var plan: NightSchedule? = null

    /** 上次看时正在夜里那段时间。 */
    private var schedule: NightSchedule? = null

    /** 现在是夜里那段时间，上次给设置、手动改时看的。 */
    val active: Boolean get() = schedule != null

    /** 播放时实际用的设置。改了设置、手动改了、到了或过了夜里那段时间，都会再给一次。 */
    val settings: Flow<PlaybackSettings> =
        combine(repository.settings.eachMinute(), byHand) { saved, _ -> applied(saved) }

    /** 设置是 [saved] 时，现在播放实际用的。 */
    fun applied(saved: PlaybackSettings): PlaybackSettings {
        plan = saved.nightSchedule
        val now = look() ?: return saved
        val changed = byHand.value
        return saved.copy(
            pictureBrightnessPercent = changed.brightness ?: minOf(
                saved.pictureBrightnessPercent,
                now.brightnessPercent,
            ),
            nightMode = changed.nightMode ?: (saved.nightMode || now.nightMode),
        )
    }

    /** 看一眼现在是不是夜里。时段变了、到了、过了时，手动改的不再算。 */
    private fun look(): NightSchedule? {
        val now = plan?.takeIf { it.enabled && it.covers(hour()) }
        if (now != schedule) {
            schedule = now
            byHand.value = ByHand()
        }
        return now
    }

    /** 夜里手动改了亮度，这段时间里都用它。不是夜里时返回 false，要照常记进设置。 */
    fun setBrightness(percent: Int): Boolean {
        // 每分钟才看一次，这时可能刚好过了时段
        if (look() == null) return false
        byHand.value = byHand.value.copy(brightness = percent)
        return true
    }

    /** 同上，改的是夜间模式。 */
    fun setNightMode(enabled: Boolean): Boolean {
        if (look() == null) return false
        byHand.value = byHand.value.copy(nightMode = enabled)
        return true
    }

    /** 开着时每分钟再看一次几点了。 */
    @OptIn(ExperimentalCoroutinesApi::class)
    private fun Flow<PlaybackSettings>.eachMinute(): Flow<PlaybackSettings> = transformLatest { saved ->
        emit(saved)
        while (saved.nightSchedule.enabled) {
            delay(MINUTE_MS)
            emit(saved)
        }
    }

    companion object {
        const val MINUTE_MS = 60_000L
    }
}
