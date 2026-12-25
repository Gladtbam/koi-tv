package io.github.gladtbam.koi.feature.settings.category

import android.content.Context
import androidx.lifecycle.ViewModel
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import io.github.gladtbam.koi.core.model.BufferSize
import io.github.gladtbam.koi.core.model.SubtitleResolution
import io.github.gladtbam.koi.player.engine.DeviceTier
import io.github.gladtbam.koi.player.engine.autoSubtitleResolution
import io.github.gladtbam.koi.player.engine.bufferSizes
import io.github.gladtbam.koi.player.engine.subtitleResolutions
import javax.inject.Inject

/** 随设备不同的播放设置在这台设备上能选哪些，以及选自动时实际是多少。 */
@HiltViewModel
class DeviceOptionsViewModel @Inject constructor(
    @ApplicationContext context: Context,
    tier: DeviceTier,
) : ViewModel() {

    internal val subtitleResolutions: List<SubtitleResolution> = tier.subtitleResolutions
    internal val autoSubtitleResolution: SubtitleResolution = tier.autoSubtitleResolution

    /** 每一档缓冲多少 MB；只有自动时没得选。 */
    internal val bufferSizes: Map<BufferSize, Int> = tier.bufferSizes(context)
}
