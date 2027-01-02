package io.github.gladtbam.koi.core.ui

import android.view.KeyEvent.KEYCODE_DPAD_DOWN
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Shadow
import androidx.tv.material3.LocalTextStyle
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.ProvideTextStyle
import androidx.tv.material3.Text
import io.github.gladtbam.koi.core.designsystem.theme.OnVideoTextShadow
import io.github.gladtbam.koi.core.designsystem.theme.withShadow
import io.github.gladtbam.koi.core.uitest.KoiScreen
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class TextShadowTest {

    @get:Rule
    val screen = KoiScreen()

    @Test
    fun 画面上的面板里_有焦点的一行变成浅底深字时去掉阴影() {
        val shadows = mutableMapOf<String, Shadow?>()
        screen.show {
            val memory = rememberFocusMemory()
            RestoreFocusEffect(memory, Unit)
            MaterialTheme(typography = MaterialTheme.typography.withShadow(OnVideoTextShadow)) {
                // 面板里外层的文字样式也带着阴影
                ProvideTextStyle(MaterialTheme.typography.bodyLarge) {
                    Column {
                        for (row in listOf("甲", "乙")) {
                            ActionListItem(
                                onClick = {},
                                headlineContent = {
                                    val shadow = LocalTextStyle.current.shadow
                                    SideEffect { shadows[row] = shadow }
                                    Text(row)
                                },
                                modifier = Modifier.restorableFocus(memory, key = row, isDefault = row == "甲"),
                            )
                        }
                    }
                }
            }
        }
        screen.assertFocused("甲")
        assertEquals(mapOf("甲" to Shadow.None, "乙" to OnVideoTextShadow), shadows)
        screen.press(KEYCODE_DPAD_DOWN)
        screen.assertFocused("乙")
        assertEquals(mapOf("甲" to OnVideoTextShadow, "乙" to Shadow.None), shadows)
    }
}
