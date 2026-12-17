package io.github.gladtbam.koi.core.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged

/**
 * 记住页面上最后获得焦点的控件。页面重新显示时（比如从下一页返回），焦点回到那个控件；
 * 第一次进入页面，或者那个控件已经不在了，焦点放到默认控件上。
 *
 * 用法：可以获得焦点的控件加上 [restorableFocus]，内容显示出来后调用 [RestoreFocusEffect]。
 * 页面的外层容器加上 [focusMemoryContainer]，内容刷新时焦点还在页面上就不去动它。
 */
@Stable
class FocusMemory internal constructor(private val saved: MutableState<String?>) {

    /** 这次进入页面时要恢复的控件。进入时就定下来，之后焦点移动不改变它，免得焦点请求器在控件之间来回挂。 */
    val restoreKey: String? = saved.value
    internal val restoreRequester = FocusRequester()
    internal val defaultRequester = FocusRequester()

    /** 这次进入页面后已经恢复过一次焦点。 */
    internal var restored = false

    /** 焦点在页面的外层容器里；页面没有用 [focusMemoryContainer] 时一直是 false。 */
    internal var containerHasFocus = false

    internal fun onFocused(key: String) {
        saved.value = key
    }

    /** 焦点放回上次的控件，那个控件不在时放到默认控件上。 */
    fun restore() {
        if (restoreKey != null && restoreRequester.tryRequestFocus()) return
        defaultRequester.tryRequestFocus()
    }
}

/** 页面级的焦点记忆，跟着页面的状态保存，返回这个页面时还在。 */
@Composable
fun rememberFocusMemory(): FocusMemory {
    val saved = rememberSaveable { mutableStateOf<String?>(null) }
    return remember { FocusMemory(saved) }
}

/**
 * 让这个控件参与焦点记忆。[key] 在页面里要唯一且稳定，比如条目 ID；
 * [isDefault] 的控件在没有记录可恢复时获得焦点，页面里只应有一个。
 */
fun Modifier.restorableFocus(memory: FocusMemory, key: String, isDefault: Boolean = false): Modifier =
    this
        .then(if (key == memory.restoreKey) Modifier.focusRequester(memory.restoreRequester) else Modifier)
        .then(if (isDefault) Modifier.focusRequester(memory.defaultRequester) else Modifier)
        .onFocusChanged { if (it.isFocused) memory.onFocused(key) }

/** 标出页面的外层容器，让 [RestoreFocusEffect] 知道焦点是否还在页面上。 */
fun Modifier.focusMemoryContainer(memory: FocusMemory): Modifier =
    onFocusChanged { memory.containerHasFocus = it.hasFocus }

/**
 * 内容显示出来后恢复焦点。[key] 变化时（比如重新加载后内容换了一批）再恢复一次，
 * 但焦点还在页面上时不动，免得用户正在看的地方被抢走焦点。
 *
 * 记住的控件在滚动列表里、还没显示出来时请求不到焦点，[beforeRestore] 先把它滚到屏幕上。
 */
@Composable
fun RestoreFocusEffect(memory: FocusMemory, key: Any?, beforeRestore: suspend () -> Unit = {}) {
    val currentBeforeRestore by rememberUpdatedState(beforeRestore)
    LaunchedEffect(memory, key) {
        if (memory.restored && memory.containerHasFocus) return@LaunchedEffect
        currentBeforeRestore()
        // 等一帧，让控件先排好版、挂上焦点请求器
        withFrameNanos { }
        memory.restore()
        memory.restored = true
    }
}

/** 没挂到任何控件上的请求器会抛异常，当作请求失败。 */
fun FocusRequester.tryRequestFocus(): Boolean =
    try {
        requestFocus()
    } catch (_: IllegalStateException) {
        false
    }
