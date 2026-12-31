package io.github.gladtbam.koi.feature.player.soundtest

import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import androidx.annotation.OptIn
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import io.github.gladtbam.koi.core.data.ApplicationScope
import io.github.gladtbam.koi.core.data.PlaybackSettingsRepository
import io.github.gladtbam.koi.core.model.AudioDelays
import io.github.gladtbam.koi.core.model.DialogueBoost
import io.github.gladtbam.koi.core.model.SoundOutput
import io.github.gladtbam.koi.core.model.SubtitleLook
import io.github.gladtbam.koi.feature.player.AudioSync
import io.github.gladtbam.koi.feature.player.R
import io.github.gladtbam.koi.feature.player.toTuning
import io.github.gladtbam.koi.player.engine.KoiPlayback
import io.github.gladtbam.koi.player.engine.KoiPlayerFactory
import io.github.gladtbam.koi.player.engine.PlaybackAdjustments
import io.github.gladtbam.koi.player.engine.SpeakerOutput
import java.io.File
import java.io.IOException
import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** 正在测什么。 */
internal sealed interface SoundTest {
    /** 依次让 [speakers] 出声，现在是第 [index] 个。 */
    data class Speakers(val speakers: List<Speaker>, val index: Int = 0) : SoundTest {
        val current: Speaker get() = speakers[index]
    }

    /** 循环放一闪一响的短片。 */
    data object Sync : SoundTest
}

internal data class SoundTestUiState(
    /** 还没问到时为 null。 */
    val speakerOutput: SpeakerOutput? = null,
    /** 声音从哪个设备出来，放过声音才知道。 */
    val output: SoundOutput = SoundOutput.UNKNOWN,
    val delays: AudioDelays = AudioDelays(),
    val test: SoundTest? = null,
    /** 刚才那次放不出来。 */
    val failed: Boolean = false,
) {
    val delayMillis: Long get() = delays.of(output)
}

/**
 * 设置里的“声音测试”：逐个测试音箱，校准音画同步。
 * 声音和平时播放时走同一条路（直通、转成杜比数字、声道数、按设备记的延迟都一样），测出来的才作数；
 * 对白增强、夜间模式这些会改变声音的不加。
 */
@OptIn(UnstableApi::class)
@HiltViewModel
class SoundTestViewModel @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val playerFactory: KoiPlayerFactory,
    private val playbackSettings: PlaybackSettingsRepository,
    @ApplicationScope applicationScope: CoroutineScope,
) : ViewModel() {
    private val audioSync = AudioSync(playbackSettings, applicationScope)
    private var startJob: Job? = null

    private val _uiState = MutableStateFlow(SoundTestUiState())
    internal val uiState: StateFlow<SoundTestUiState> = _uiState.asStateFlow()

    private val _playback = MutableStateFlow<KoiPlayback?>(null)

    /** 正在放的；短片的画面要显示出来。 */
    internal val playback: StateFlow<KoiPlayback?> = _playback.asStateFlow()

    private val listener = object : Player.Listener {
        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            val index = _playback.value?.player?.currentMediaItemIndex ?: return
            _uiState.update { state ->
                val test = state.test as? SoundTest.Speakers ?: return@update state
                state.copy(test = test.copy(index = index.coerceIn(test.speakers.indices)))
            }
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            if (playbackState == Player.STATE_ENDED) stop()
        }

        /** 别的应用要放声音，或者耳机断开了：播放器自己停了下来，页面上也要跟着停。 */
        override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
            if (!playWhenReady && reason != Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST) stop()
        }

        override fun onPlayerError(error: PlaybackException) = fail()
    }

    init {
        viewModelScope.launch {
            val settings = playbackSettings.settings.first()
            val speakerOutput = withContext(Dispatchers.Default) { playerFactory.speakerOutput(settings.toTuning()) }
            _uiState.update { it.copy(speakerOutput = speakerOutput, delays = audioSync.current(settings.audioDelays)) }
        }
        viewModelScope.launch {
            playerFactory.soundOutputs.current.collect { output -> _uiState.update { it.copy(output = output) } }
        }
    }

    internal fun play(speakers: List<Speaker>) {
        val channels = _uiState.value.speakerOutput?.channels ?: return
        start(SoundTest.Speakers(speakers)) {
            withContext(Dispatchers.IO) {
                speakers.mapIndexed { index, speaker ->
                    ensureActive()
                    MediaItem.fromUri(Uri.fromFile(tone(speaker, channels, first = index == 0)))
                }
            }
        }
    }

    internal fun startSync() = start(SoundTest.Sync) {
        listOf(
            MediaItem.fromUri(
                Uri.Builder()
                    .scheme(ContentResolver.SCHEME_ANDROID_RESOURCE)
                    .authority(context.packageName)
                    .path(R.raw.sound_sync_test.toString())
                    .build(),
            ),
        )
    }

    /** 停下来。离开页面时也调它。 */
    fun stop() {
        startJob?.cancel()
        release()
        _uiState.update { it.copy(test = null) }
    }

    /** 正在放短片时才能调：放出声音才知道调的是哪个设备的。 */
    internal fun updateDelay(transform: (Long) -> Long) {
        val state = _uiState.value
        val delays = audioSync.change(state.delays, state.output, transform) ?: return
        _uiState.update { it.copy(delays = delays) }
        _playback.value?.adjust(adjustments(delays))
    }

    private fun start(test: SoundTest, items: suspend () -> List<MediaItem>) {
        stop()
        _uiState.update { it.copy(test = test, failed = false) }
        startJob = viewModelScope.launch {
            val media = try {
                items()
            } catch (_: IOException) {
                fail()
                return@launch
            }
            val playback = playerFactory.create(tuning = playbackSettings.settings.first().toTuning())
            playback.adjust(adjustments(_uiState.value.delays))
            val player = playback.player
            player.addListener(listener)
            player.setMediaItems(media)
            if (test == SoundTest.Sync) player.repeatMode = Player.REPEAT_MODE_ONE
            player.playWhenReady = true
            player.prepare()
            _playback.value = playback
        }
    }

    private fun adjustments(delays: AudioDelays) = PlaybackAdjustments(
        volumeLeveling = false,
        nightMode = false,
        dialogueBoost = DialogueBoost.OFF,
        subtitleLook = SubtitleLook(),
        audioDelays = delays,
    )

    /** 内容总是一样的，写过就不再写：上一次的播放器可能还在读它。 */
    private fun tone(speaker: Speaker, channels: Int, first: Boolean): File {
        val folder = File(context.cacheDir, TONES).apply { mkdirs() }
        val file = File(folder, "$channels-${speaker.name}${if (first) "-first" else ""}.wav")
        if (file.exists()) return file
        val temp = File.createTempFile("tone", null, folder)
        temp.writeBytes(SpeakerTones.wav(speaker, channels, leadIn = first))
        if (!temp.renameTo(file)) throw IOException("写不了测试声音")
        return file
    }

    private fun fail() {
        stop()
        _uiState.update { it.copy(failed = true) }
    }

    private fun release() {
        val playback = _playback.value ?: return
        _playback.value = null
        playback.player.removeListener(listener)
        playback.release()
    }

    override fun onCleared() {
        release()
        File(context.cacheDir, TONES).deleteRecursively()
    }

    private companion object {
        const val TONES = "sound-test"
    }
}
