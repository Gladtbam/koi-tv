package io.github.gladtbam.koi.core.ui

import android.view.KeyEvent.KEYCODE_DPAD_DOWN
import android.view.KeyEvent.KEYCODE_DPAD_RIGHT
import android.view.KeyEvent.KEYCODE_DPAD_UP
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Button
import androidx.tv.material3.Text
import io.github.gladtbam.koi.core.uitest.KoiScreen
import org.junit.Rule
import org.junit.Test

/** 占满一行的各项之间有窄的按钮时，上下键一行一行地走。 */
class FocusLineTest {

    @get:Rule
    val screen = KoiScreen()

    @Test
    fun 整行的两项中间的按钮不会被跳过_回来时停在上次那个() {
        screen.show {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                item { Item("上面") }
                item { Buttons("左", "右") }
                item { Item("下面") }
            }
        }
        // 刚显示时谁都没有焦点，第一下只用来到第一项上
        screen.press(KEYCODE_DPAD_DOWN)
        screen.assertFocused("上面")
        screen.press(KEYCODE_DPAD_DOWN)
        screen.assertFocused("左")
        screen.press(KEYCODE_DPAD_RIGHT)
        screen.assertFocused("右")
        screen.press(KEYCODE_DPAD_DOWN)
        screen.assertFocused("下面")
        screen.press(KEYCODE_DPAD_UP)
        screen.assertFocused("右")
        screen.press(KEYCODE_DPAD_UP)
        screen.assertFocused("上面")
    }

    @Test
    fun 代理页从空着的用户名往下先到密码() {
        var user = ""
        var password = ""
        var save = ""
        screen.show {
            user = stringResource(R.string.ui_proxy_user)
            password = stringResource(R.string.ui_proxy_password)
            save = stringResource(R.string.ui_proxy_save)
            ProxyPage(intro = "说明", state = ProxyUiState(loaded = true), onSave = {}, onRemove = {})
        }
        screen.press(KEYCODE_DPAD_DOWN, KEYCODE_DPAD_DOWN)
        screen.assertFocused(user)
        screen.press(KEYCODE_DPAD_DOWN)
        screen.assertFocused(password)
        screen.press(KEYCODE_DPAD_DOWN)
        screen.assertFocused(save)
    }

    @Composable
    private fun Buttons(first: String, second: String) {
        val start = remember { FocusRequester() }
        Row(Modifier.focusLine().focusRestorer(start).focusGroup(), Arrangement.spacedBy(12.dp)) {
            Button(onClick = {}, modifier = Modifier.focusRequester(start)) { Text(first) }
            Button(onClick = {}) { Text(second) }
        }
    }

    @Composable
    private fun Item(name: String) = ActionListItem(
        onClick = {},
        headlineContent = { Text(name) },
        supportingContent = { Text("说明") },
    )
}
