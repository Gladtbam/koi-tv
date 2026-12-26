package io.github.gladtbam.koi.feature.player

import io.github.gladtbam.koi.core.data.PlaybackSettingsRepository
import io.github.gladtbam.koi.core.model.AudioDelays
import io.github.gladtbam.koi.core.model.SoundOutput
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** 在播放页调音画同步：调的是声音正在用的设备的，停下来一会儿后存进设置，以后所有视频都用它。 */
internal class AudioSync(
    private val settings: PlaybackSettingsRepository,
    /** 应用级的：调完马上退出播放也能存上。 */
    private val scope: CoroutineScope,
) {
    private var saveJob: Job? = null

    /** 调过、还没存好的，键是 [SoundOutput.key]。一秒里换了设备接着调时有两个。 */
    private var pending = emptyMap<String, Long>()

    /** 设置里存着的 [saved]，正在连着调、还没存好的以调的为准。 */
    fun current(saved: AudioDelays): AudioDelays = if (saveJob?.isActive == true) saved.with(pending) else saved

    /** 在 [delays] 上改 [output] 的，返回改完的；没变时返回 null。 */
    fun change(delays: AudioDelays, output: SoundOutput, transform: (Long) -> Long): AudioDelays? {
        val before = delays.of(output)
        val value = AudioDelays.inRange(transform(before))
        if (value == before) return null
        if (saveJob?.isActive != true) pending = emptyMap()
        saveJob?.cancel()
        val changed = pending + (output.key to value)
        pending = changed
        saveJob = scope.launch {
            delay(SAVE_DELAY_MS)
            settings.update { it.withAudioDelays(it.audioDelays.with(changed)) }
        }
        return delays.with(changed)
    }

    private companion object {
        const val SAVE_DELAY_MS = 1_000L
    }
}
