package io.github.gladtbam.koi.feature.settings.category

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import io.github.gladtbam.koi.core.model.BufferSize
import io.github.gladtbam.koi.core.model.SubtitleResolution
import io.github.gladtbam.koi.player.engine.BufferVolumes
import io.github.gladtbam.koi.player.engine.DeviceTier
import io.github.gladtbam.koi.player.engine.autoSubtitleResolution
import io.github.gladtbam.koi.player.engine.bufferSizes
import io.github.gladtbam.koi.player.engine.maxPcmChannels
import io.github.gladtbam.koi.player.engine.storageBufferBytes
import io.github.gladtbam.koi.player.engine.subtitleResolutions
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.withContext

/** 随设备不同的播放设置在这台设备上能选哪些，以及选自动时实际是多少。 */
@HiltViewModel
class DeviceOptionsViewModel @Inject constructor(@ApplicationContext context: Context, tier: DeviceTier) :
    ViewModel() {

    internal val subtitleResolutions: List<SubtitleResolution> = tier.subtitleResolutions
    internal val autoSubtitleResolution: SubtitleResolution = tier.autoSubtitleResolution

    /** 每一档缓冲多少 MB；只有自动时没得选。 */
    internal val bufferSizes: Map<BufferSize, Int> = tier.bufferSizes(context)

    /** “缓冲到存储空间”最多占多少字节，0 是可用空间太少、用不了；算出来之前为 null。每次打开设置都重新算。 */
    internal val storageBufferBytes: StateFlow<Long?> = flow { emit(storageBufferBytes(context)) }
        .flowOn(Dispatchers.IO)
        .stateIn(viewModelScope, SharingStarted.Lazily, null)

    /** 视频缓冲放在哪，插拔 U 盘时跟着变。 */
    internal val bufferPlaces = BufferPlaces(
        viewModelScope,
        BufferVolumes.changes(context).stateIn(viewModelScope, SharingStarted.WhileSubscribed(), null),
        measure = { id -> withContext(Dispatchers.IO) { BufferVolumes.measureWrite(context, id) } },
    )

    /** 设备报告的 PCM 声道数，问到之前为 null。每次打开设置都重新问：可能刚换了电视或功放。 */
    internal val maxPcmChannels: StateFlow<Int?> = flow { emit(maxPcmChannels(context)) }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.Lazily, null)
}
