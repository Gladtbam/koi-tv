package io.github.gladtbam.koi.feature.settings.subtitles

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.gladtbam.koi.core.data.PlaybackSettingsRepository
import io.github.gladtbam.koi.core.model.TextSubtitleStyle
import javax.inject.Inject
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** 文字字幕样式页：读出和保存设置里的样式，下次开始播放时用上。 */
@HiltViewModel
class TextSubtitleStyleViewModel @Inject constructor(
    private val playbackSettings: PlaybackSettingsRepository,
    fontChoices: SubtitleFontChoices,
) : ViewModel() {

    val style: StateFlow<TextSubtitleStyle> = playbackSettings.settings
        .map { it.textSubtitleStyle }
        .stateIn(viewModelScope, SharingStarted.Eagerly, TextSubtitleStyle())

    /** 可以选的字体，见 [SubtitleFontChoices]；还没读出来时为 null。 */
    val fonts: StateFlow<List<String>?> = fontChoices.families.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    fun update(transform: (TextSubtitleStyle) -> TextSubtitleStyle) {
        viewModelScope.launch {
            playbackSettings.update { it.copy(textSubtitleStyle = transform(it.textSubtitleStyle)) }
        }
    }

    fun reset() = update { TextSubtitleStyle() }
}
