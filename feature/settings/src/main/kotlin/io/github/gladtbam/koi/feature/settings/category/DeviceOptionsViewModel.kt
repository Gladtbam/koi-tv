package io.github.gladtbam.koi.feature.settings.category

import androidx.lifecycle.ViewModel
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.gladtbam.koi.core.model.SubtitleResolution
import io.github.gladtbam.koi.player.engine.DeviceTier
import io.github.gladtbam.koi.player.engine.autoSubtitleResolution
import io.github.gladtbam.koi.player.engine.subtitleResolutions
import javax.inject.Inject

/** 随设备不同的播放设置在这台设备上能选哪些，以及选自动时实际是多少。 */
@HiltViewModel
class DeviceOptionsViewModel @Inject constructor(tier: DeviceTier) : ViewModel() {

    internal val subtitleResolutions: List<SubtitleResolution> = tier.subtitleResolutions
    internal val autoSubtitleResolution: SubtitleResolution = tier.autoSubtitleResolution
}
