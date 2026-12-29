package io.github.gladtbam.koi.feature.settings

import io.github.gladtbam.koi.core.model.TextSubtitleColor
import io.github.gladtbam.koi.core.model.TextSubtitleEdge
import io.github.gladtbam.koi.core.model.TextSubtitleSize
import io.github.gladtbam.koi.core.model.TextSubtitleStyle
import io.github.gladtbam.koi.core.testing.FakePlaybackSettingsRepository
import io.github.gladtbam.koi.core.testing.MainDispatcherRule
import io.github.gladtbam.koi.feature.settings.subtitles.SubtitleFontChoices
import io.github.gladtbam.koi.feature.settings.subtitles.TextSubtitleStyleViewModel
import kotlinx.coroutines.flow.flowOf
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class TextSubtitleStyleViewModelTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private val playbackSettings = FakePlaybackSettingsRepository()

    @Test
    fun `默认是标准字号、黑色描边的白字，改一项只动那一项`() {
        val viewModel =
            TextSubtitleStyleViewModel(playbackSettings, SubtitleFontChoices(flowOf(listOf("Noto Sans CJK"))))
        assertEquals(TextSubtitleStyle(), viewModel.style.value)
        viewModel.update { it.copy(size = TextSubtitleSize.LARGE) }
        viewModel.update { it.copy(color = TextSubtitleColor.YELLOW) }
        val expected = TextSubtitleStyle(size = TextSubtitleSize.LARGE, color = TextSubtitleColor.YELLOW)
        assertEquals(expected, playbackSettings.current.textSubtitleStyle)
        assertEquals(expected, viewModel.style.value)
    }

    @Test
    fun `恢复默认`() {
        val viewModel =
            TextSubtitleStyleViewModel(playbackSettings, SubtitleFontChoices(flowOf(listOf("Noto Sans CJK"))))
        viewModel.update { it.copy(edge = TextSubtitleEdge.BACKGROUND) }
        viewModel.reset()
        assertEquals(TextSubtitleStyle(), playbackSettings.current.textSubtitleStyle)
    }
}
