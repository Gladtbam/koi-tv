package io.github.gladtbam.koi.core.ui

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import io.github.gladtbam.koi.core.designsystem.theme.KoiDimens
import io.github.gladtbam.koi.core.model.ScreenMargin
import io.github.gladtbam.koi.core.uitest.KoiScreen
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/** 设置里调的边距按屏幕的百分比传给每个页面。 */
class ScreenMarginsTest {

    @get:Rule
    val screen = KoiScreen()

    private var window = IntSize.Zero
    private var margins = 0f to 0f

    private var panelInset = 0.dp
    private var horizontal = 0.dp

    private val effects = MutableStateFlow(InterfaceEffects())
    private var density by mutableStateOf<Float?>(null)

    private fun show() = screen.show {
        CompositionLocalProvider(LocalDensity provides (density?.let(::Density) ?: LocalDensity.current)) {
            ProvideInterfaceEffects(effects) {
                window = LocalWindowInfo.current.containerSize
                horizontal = KoiDimens.SafeAreaHorizontal
                panelInset = KoiDimens.PanelInset
                margins = with(LocalDensity.current) {
                    KoiDimens.SafeAreaHorizontal.toPx() to KoiDimens.SafeAreaVertical.toPx()
                }
            }
        }
    }

    private fun show(percent: Int) {
        effects.value = InterfaceEffects(screenMargin = percent)
        show()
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
    fun 界面再大也留得下焦点的底色() {
        // 列表的一行要从边距里减去 16dp，减成负数会崩溃
        show()
        for (percent in ScreenMargin.RANGE) {
            for (screenDensity in listOf(2f, 2.5f, 3.75f)) {
                density = screenDensity
                effects.value = InterfaceEffects(screenMargin = percent)
                screen.compose.waitForIdle()
                assertTrue("$percent% 时是 $horizontal", horizontal >= 16.dp)
                assertTrue("$percent% 时面板让出 $panelInset", panelInset >= 0.dp)
            }
        }
    }

    @Test
    fun 存着的值超出范围时用最近的() {
        show(50)
        assertMargins(ScreenMargin.RANGE.last)
    }
}
