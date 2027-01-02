package io.github.gladtbam.koi.core.ui

import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.IntSize
import io.github.gladtbam.koi.core.designsystem.theme.KoiDimens
import io.github.gladtbam.koi.core.model.ScreenMargin
import io.github.gladtbam.koi.core.uitest.KoiScreen
import kotlinx.coroutines.flow.flowOf
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

/** 设置里调的边距按屏幕的百分比传给每个页面。 */
class ScreenMarginsTest {

    @get:Rule
    val screen = KoiScreen()

    private var window = IntSize.Zero
    private var margins = 0f to 0f

    private fun show(percent: Int) = screen.show {
        ProvideInterfaceEffects(flowOf(InterfaceEffects(screenMargin = percent))) {
            window = LocalWindowInfo.current.containerSize
            margins = with(LocalDensity.current) {
                KoiDimens.SafeAreaHorizontal.toPx() to KoiDimens.SafeAreaVertical.toPx()
            }
        }
    }

    private fun assertMargins(percent: Int) {
        assertEquals(window.width * percent / 100f, margins.first, 1f)
        assertEquals(window.height * percent / 100f, margins.second, 1f)
    }

    @Test
    fun 边距是屏幕的百分之几() {
        show(8)
        assertMargins(8)
    }

    @Test
    fun 存着的值超出范围时用最近的() {
        show(50)
        assertMargins(ScreenMargin.RANGE.last)
    }
}
