package io.github.gladtbam.koi.feature.settings.connection

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.gladtbam.koi.core.data.ConnectionResult
import io.github.gladtbam.koi.core.data.ConnectionTest
import io.github.gladtbam.koi.core.model.ServerInfo
import io.github.gladtbam.koi.core.model.USABLE_BANDWIDTH_SHARE
import javax.inject.Inject
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** 常见的原画和大致的码率，动作多、画面杂的片子会更高。 */
internal enum class TypicalOriginal(val bitsPerSecond: Long) {
    P1080(10_000_000),
    P1080_BLURAY(35_000_000),
    P2160(25_000_000),
    P2160_BLURAY(80_000_000),
}

/** 网速够不够直接播放。 */
internal enum class Playability {
    SMOOTH,

    /** 平均够用，但余量不到三成，网速一波动就可能缓冲。 */
    MAY_STUTTER,
    TOO_SLOW,
    ;

    companion object {
        /** 和自动选画质一样，只算网速的 [USABLE_BANDWIDTH_SHARE]。 */
        fun of(original: TypicalOriginal, bandwidth: Long): Playability = when {
            original.bitsPerSecond <= bandwidth * USABLE_BANDWIDTH_SHARE -> SMOOTH
            original.bitsPerSecond <= bandwidth -> MAY_STUTTER
            else -> TOO_SLOW
        }
    }
}

internal data class ConnectionUiState(
    val server: ServerInfo? = null,
    val testing: Boolean = true,
    val result: ConnectionResult = ConnectionResult(),
) {
    /** 测完了却没有网速：连不上，或者中途断了。 */
    val failed: Boolean get() = !testing && result.bitsPerSecond == null

    /** 测完了，这个网速放不了所有的原画。 */
    val slow: Boolean
        get() = failed || result.bitsPerSecond?.let { speed ->
            TypicalOriginal.entries.any { Playability.of(it, speed) != Playability.SMOOTH }
        } == true
}

/** 打开页面就测一次，之后按“重新测试”再测。 */
@HiltViewModel
class ConnectionViewModel @Inject constructor(private val test: ConnectionTest) : ViewModel() {

    private data class Progress(val testing: Boolean, val result: ConnectionResult)

    private val progress = MutableStateFlow(Progress(testing = true, ConnectionResult()))
    private var job: Job? = null

    internal val uiState: StateFlow<ConnectionUiState> = combine(test.server, progress) { server, progress ->
        ConnectionUiState(server, progress.testing, progress.result)
    }.stateIn(viewModelScope, SharingStarted.Eagerly, ConnectionUiState())

    init {
        start()
    }

    /** 正在测时不重复开始。 */
    fun start() {
        if (job?.isActive == true) return
        job = viewModelScope.launch {
            progress.value = Progress(testing = true, ConnectionResult())
            test.run().collect { result -> progress.update { it.copy(result = result) } }
            progress.update { it.copy(testing = false) }
        }
    }
}
