package io.github.gladtbam.koi.core.data

import io.github.gladtbam.koi.core.data.transfer.ThemeStore
import io.github.gladtbam.koi.core.model.PosterSize
import io.github.gladtbam.koi.core.model.TitleDisplay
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
