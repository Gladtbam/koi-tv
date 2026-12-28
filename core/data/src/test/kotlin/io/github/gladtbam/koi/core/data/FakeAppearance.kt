package io.github.gladtbam.koi.core.data

import io.github.gladtbam.koi.core.data.transfer.ThemeStore
import io.github.gladtbam.koi.core.model.PosterSize
import io.github.gladtbam.koi.core.model.ThemeSwitching
import io.github.gladtbam.koi.core.model.TitleDisplay
import io.github.gladtbam.koi.core.model.UiScale
import kotlinx.coroutines.flow.MutableStateFlow

/** 存在内存里的主题，只认得 [known]。 */
internal class FakeTheme(private val known: Set<String> = setOf("blue", "matcha")) : ThemeStore {
    override val themes = MutableStateFlow("blue")

    var value by themes::value

    override fun current() = value

    override fun isKnown(theme: String) = theme in known

    override fun set(theme: String) {
        if (isKnown(theme)) value = theme
    }

    override val switchings = MutableStateFlow(ThemeSwitching())

    override fun currentSwitching() = switchings.value

    override fun isKnownMode(mode: String) = mode in setOf("fixed", "time", "system")

    override fun setSwitching(switching: ThemeSwitching) {
        switchings.value = switching
    }

    override fun reset() {
        value = "blue"
        switchings.value = ThemeSwitching()
    }
}

internal class FakePosterSize : PosterSizeSetting {
    override val size = MutableStateFlow(PosterSize.MEDIUM)

    override fun set(size: PosterSize) {
        this.size.value = size
    }
}

internal class FakeTitleDisplay : TitleDisplaySetting {
    override val display = MutableStateFlow(TitleDisplay.TRANSLATED)

    override fun set(display: TitleDisplay) {
        this.display.value = display
    }
}

internal class FakeUiScale : UiScaleSetting {
    override val scale = MutableStateFlow(UiScale.STANDARD)

    override fun set(scale: UiScale) {
        this.scale.value = scale
    }
}
