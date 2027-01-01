package io.github.gladtbam.koi.feature.settings.category

import io.github.gladtbam.koi.core.model.BufferVolume
import io.github.gladtbam.koi.player.engine.ConnectedVolume
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** 换到 U 盘之前测写入速度，测到哪一步了。 */
internal sealed interface PlaceTest {
    data object Running : PlaceTest

    /** 换过去了。 */
    data class Passed(val bytesPerSecond: Long) : PlaceTest

    /** 太慢，没有换。 */
    data class TooSlow(val bytesPerSecond: Long) : PlaceTest

    /** 写不进去，没有换。 */
    data object Failed : PlaceTest
}

/** 视频缓冲放在哪：自带的存储空间，或者插着的 U 盘、存储卡（[volumes]，查出来之前为 null）。太慢的盘还不如不用，所以先测一下。 */
internal class BufferPlaces(
    private val scope: CoroutineScope,
    val volumes: StateFlow<List<ConnectedVolume>?>,
    /** 每秒能写多少字节，写不进去时为 null。 */
    private val measure: suspend (id: String) -> Long?,
) {
    private val _test = MutableStateFlow<PlaceTest?>(null)

    /** 最近一次换的结果；这次打开设置还没换过时为 null。 */
    val test: StateFlow<PlaceTest?> = _test.asStateFlow()

    private var testing: Job? = null

    /** 换到 [volume]，null 是自带的。测过能用才调用 [save]；中途又选了别的，前面的不算。 */
    fun choose(volume: BufferVolume?, save: (BufferVolume?) -> Unit) {
        testing?.cancel()
        if (volume == null) {
            _test.value = null
            save(null)
            return
        }
        _test.value = PlaceTest.Running
        testing = scope.launch {
            val speed = measure(volume.id)
            _test.value = when {
                speed == null -> PlaceTest.Failed
                speed < MIN_BYTES_PER_SECOND -> PlaceTest.TooSlow(speed)
                else -> PlaceTest.Passed(speed).also { save(volume) }
            }
        }
    }

    companion object {
        /** 比这还慢时，连 1080p 原盘都跟不上，只会拖慢播放。 */
        const val MIN_BYTES_PER_SECOND = 5_000_000L
    }
}
