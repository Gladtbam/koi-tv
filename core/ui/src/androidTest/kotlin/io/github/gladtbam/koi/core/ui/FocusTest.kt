package io.github.gladtbam.koi.core.ui

import android.view.KeyEvent.KEYCODE_DPAD_DOWN
import android.view.KeyEvent.KEYCODE_DPAD_LEFT
import android.view.KeyEvent.KEYCODE_DPAD_RIGHT
import android.view.KeyEvent.KEYCODE_DPAD_UP
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Text
import io.github.gladtbam.koi.core.uitest.KoiScreen
import org.junit.Rule
import org.junit.Test

/** 换行、回到页面、内容变了以后，焦点落在哪。 */
class FocusTest {

    @get:Rule
    val screen = KoiScreen()

    @Test
    fun 回到一行时停在上次那一项_点过的也算() {
        screen.show {
            val memory = rememberFocusMemory()
            RestoreFocusEffect(memory, Unit)
            Column {
                for (row in listOf("甲", "乙")) {
                    FocusRestoringRow { items(6) { Card(memory, "$row$it", isDefault = row == "甲" && it == 0) } }
                }
            }
        }
        screen.assertFocused("甲0")
        screen.press(KEYCODE_DPAD_RIGHT, KEYCODE_DPAD_RIGHT, KEYCODE_DPAD_DOWN, KEYCODE_DPAD_UP)
        screen.assertFocused("甲2")
        // 点的是哪一项焦点就在哪一项，不会被改回上次那一项
        screen.tap("乙3")
        screen.press(KEYCODE_DPAD_LEFT, KEYCODE_DPAD_RIGHT)
        screen.press(KEYCODE_DPAD_UP)
        screen.assertFocused("甲2")
        screen.press(KEYCODE_DPAD_DOWN)
        screen.assertFocused("乙3")
    }

    @Test
    fun 从下一页回来时焦点还在原来那一项() {
        var next by mutableStateOf(false)
        screen.show {
            val states = rememberSaveableStateHolder()
            states.SaveableStateProvider(next) {
                val memory = rememberFocusMemory()
                RestoreFocusEffect(memory, Unit)
                Row { repeat(4) { Card(memory, if (next) "下一页$it" else "首页$it", isDefault = it == 0) } }
            }
        }
        screen.press(KEYCODE_DPAD_RIGHT, KEYCODE_DPAD_RIGHT)
        screen.assertFocused("首页2")
        screen.compose.runOnUiThread { next = true }
        screen.compose.waitForIdle()
        screen.assertFocused("下一页0")
        screen.compose.runOnUiThread { next = false }
        screen.compose.waitForIdle()
        screen.assertFocused("首页2")
    }

    @Test
    fun 指定焦点从哪一项开始时_不知道它在第几行也滚过去() {
        var start by mutableStateOf("第45项")
        screen.show {
            key(start) {
                val memory = rememberFocusMemory(start)
                val listState = rememberLazyListState()
                RestoreFocusEffect(memory, Unit) { listState.scrollToRestored(memory) }
                LazyColumn(state = listState) { repeat(60) { item { Card(memory, "第${it}项", isDefault = it == 0) } } }
            }
        }
        screen.assertFocused("第45项")
        // 一屏的边上、下一屏和最后一项
        for (item in listOf("第10项", "第11项", "第21项", "第59项")) {
            screen.compose.runOnUiThread { start = item }
            screen.compose.waitForIdle()
            screen.assertFocused(item)
        }
        // 没有这一项时回到顶上，焦点在默认的那一项
        screen.compose.runOnUiThread { start = "没有这一项" }
        screen.compose.waitForIdle()
        screen.assertFocused("第0项")
    }

    @Test
    fun 指定的焦点在一组按钮里时_不会落到那一组默认的按钮上() {
        screen.show {
            val memory = rememberFocusMemory("退出账号")
            val first = remember { FocusRequester() }
            RestoreFocusEffect(memory, Unit)
            Column {
                Card(memory, "当前账号", isDefault = true)
                Row(Modifier.focusRestorer(first).focusGroup()) {
                    Box(Modifier.focusRequester(first)) { Card(memory, "添加账号") }
                    Card(memory, "退出账号")
                }
            }
        }
        screen.assertFocused("退出账号")
    }

    @Test
    fun 有焦点的那一项没了_焦点到补上来的那一项() {
        var names by mutableStateOf(listOf("甲", "乙", "丙", "丁"))
        screen.show {
            val memory = rememberFocusMemory()
            RestoreFocusEffect(memory, Unit)
            val shown = names
            LazyColumn(
                Modifier
                    .refocusWhenGone(memory, replacement = { gone -> shown.getOrNull(1).takeIf { gone !in shown } })
                    .returnFocusOnEnter(memory),
            ) { items(shown, key = { it }) { Card(memory, it, isDefault = it == "甲") } }
        }
        screen.press(KEYCODE_DPAD_DOWN)
        screen.assertFocused("乙")
        screen.compose.runOnUiThread { names = names - "乙" }
        screen.compose.waitForIdle()
        screen.assertFocused("丙")
    }

    @Test
    fun 列表自己记着上次停在哪时_有焦点的那一项没了也到补上来的那一项() {
        var names by mutableStateOf(listOf("甲", "乙", "丙", "丁"))
        screen.show {
            val memory = rememberFocusMemory()
            val lastKey = rememberSaveable { mutableStateOf<String?>(null) }
            RestoreFocusEffect(memory, Unit)
            val shown = names
            Column {
                Card(memory, "按钮")
                LazyColumn(
                    Modifier
                        .refocusWhenGone(
                            memory,
                            replacement = { gone -> shown.getOrNull(2).takeIf { gone !in shown && gone != "按钮" } },
                            lastKey = lastKey,
                        )
                        .returnFocusToLast(lastKey),
                ) { items(shown, key = { it }) { Card(memory, it, isDefault = it == "甲") } }
            }
        }
        screen.press(KEYCODE_DPAD_DOWN, KEYCODE_DPAD_DOWN)
        screen.assertFocused("丙")
        screen.compose.runOnUiThread { names = names - "丙" }
        screen.compose.waitForIdle()
        screen.assertFocused("丁")
    }

    @Composable
    private fun Card(memory: FocusMemory, name: String, isDefault: Boolean = false) = ActionListItem(
        onClick = {},
        headlineContent = { Text(name) },
        modifier = Modifier.width(140.dp).restorableFocus(memory, name, isDefault),
    )
}
