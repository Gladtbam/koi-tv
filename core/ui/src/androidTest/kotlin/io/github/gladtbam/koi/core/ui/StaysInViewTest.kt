package io.github.gladtbam.koi.core.ui

import android.view.KeyEvent.KEYCODE_DPAD_RIGHT
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Button
import androidx.tv.material3.Text
import io.github.gladtbam.koi.core.uitest.KoiScreen
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class StaysInViewTest {

    @get:Rule
    val screen = KoiScreen()

    @Test
    fun 旁边多出按钮_自己变长时_有焦点的按钮都看得全() {
        var label by mutableStateOf("排序")
        var more by mutableStateOf(false)
        screen.show {
            val first = remember { FocusRequester() }
            LaunchedEffect(Unit) { first.requestFocus() }
            Row(Modifier.width(300.dp).horizontalScroll(rememberScrollState()).testTag("一排")) {
                for (text in listOfNotNull("分类", "一个很长的新按钮".takeIf { more })) {
                    Button(onClick = {}, modifier = if (text == "分类") Modifier.focusRequester(first) else Modifier) {
                        Text(text)
                    }
                }
                Button(onClick = {}, modifier = Modifier.staysInView().testTag("按钮")) { Text(label) }
                Button(onClick = {}) { Text("后面的另一个按钮") }
            }
        }
        screen.press(KEYCODE_DPAD_RIGHT)
        screen.assertFocused("排序")
        for (change in listOf({ more = true }, { label = "排序：按最近更新的时间" })) {
            screen.compose.runOnUiThread { change() }
            screen.compose.waitForIdle()
            val shown = screen.compose.onNodeWithTag("按钮").getUnclippedBoundsInRoot()
            assertTrue("有一截在外面：$shown", shown.left >= 0.dp && shown.right <= 300.5.dp)
        }
    }
}
