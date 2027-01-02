package io.github.gladtbam.koi.core.ui

import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.FocusState
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.focus.requestFocus
import androidx.compose.ui.platform.LocalWindowInfo
import io.github.gladtbam.koi.core.designsystem.theme.KoiTheme
import kotlinx.coroutines.launch

/**
 * 记住页面上最后获得焦点的控件。页面重新显示时（比如从下一页返回），焦点回到那个控件；
 * 第一次进入页面，或者那个控件已经不在了，焦点放到默认控件上。
 *
 * 用法：可以获得焦点的控件加上 [restorableFocus]，内容显示出来后调用 [RestoreFocusEffect]。
 * 页面的外层容器加上 [focusMemoryContainer]，内容刷新时焦点还在页面上就不去动它。
 */
@Stable
class FocusMemory internal constructor(
    internal val saved: MutableState<String?>,
    private val isWindowFocused: () -> Boolean,
) {

    /** 这次进入页面时要恢复的控件。进入时就定下来，之后焦点移动不改变它，免得焦点请求器在控件之间来回挂。 */
    val restoreKey: String? = saved.value
    internal val restoreRequester = FocusRequester()
    internal val defaultRequester = FocusRequester()

    /** [restoreKey] 的控件，排出来了才有。 */
    private var restoreItem: RowFocusItemNode? = null

    /** [restoreKey] 的控件现在排出来了，能拿到焦点。 */
    internal val restoreAttached: Boolean get() = restoreItem != null

    internal fun onAttached(item: RowFocusItemNode) {
        if (item.key == restoreKey) restoreItem = item
    }

    internal fun onDetached(item: RowFocusItemNode) {
        if (restoreItem === item) restoreItem = null
    }

    /** 这次进入页面后已经恢复过一次焦点。 */
    internal var restored = false

    /** 焦点在页面的外层容器里；页面没有用 [focusMemoryContainer] 时一直是 false。 */
    internal var containerHasFocus = false
        private set

    /** 每次用同一个回调：每次新建的话修饰符就都不相等，用它的控件每次都要重组。 */
    internal val onContainerFocusChanged: (FocusState) -> Unit = { containerHasFocus = it.hasFocus }

    /** 第一次恢复之前，焦点已经被移到了页面里的某个控件上（比如内容还在读时用户按了方向键）。 */
    internal var placedBeforeRestore = false

    /** 焦点还在页面上：恢复过了，或者第一次恢复之前用户已经自己移到了页面里的某个控件上，都不去动它。 */
    internal val keepsFocus: Boolean get() = containerHasFocus && (restored || placedBeforeRestore)

    /** 正在由 [restore] 放焦点，这时获得焦点不算用户移过去的。 */
    private var restoring = false

    private var lastFocused: RowFocusItemNode? = null

    internal fun onFocused(item: RowFocusItemNode) {
        saved.value = item.key
        lastFocused = item
        // Android 11 及更早的系统在窗口第一次排版时，自己把焦点放到第一个控件上，不算；这时窗口还没有焦点，收不到按键
        if (!restored && !restoring && isWindowFocused()) placedBeforeRestore = true
    }

    /** 焦点放回上次的控件，那个控件不在时放到默认控件上。两个都没能放上时返回 false。 */
    fun restore(): Boolean {
        restoring = true
        try {
            // 控件在一组用了 `focusRestorer` 的按钮里时，第一次只会进到那一组，焦点在它自己选的按钮上；已经在里面了，再要一次才到
            if (restoreKey != null && restoreRequester.tryRequestFocus()) return restoreRequester.tryRequestFocus()
            return defaultRequester.tryRequestFocus()
        } finally {
            restoring = false
        }
    }

    /** 焦点放回刚才的控件。它不在了，或者已经拿去显示别的内容时，同 [restore]。 */
    internal fun refocus() {
        val last = lastFocused?.takeIf { it.isAttached && it.key == saved.value }
        if (last?.requestFocus() != true) restore()
    }
}

/** 页面级的焦点记忆，跟着页面的状态保存，返回这个页面时还在。第一次进入时焦点放到 [startKey] 上，为 null 时放到默认控件上。 */
@Composable
fun rememberFocusMemory(startKey: String? = null): FocusMemory {
    val saved = rememberSaveable { mutableStateOf(startKey) }
    val windowInfo = LocalWindowInfo.current
    return remember { FocusMemory(saved) { windowInfo.isWindowFocused } }
}

/**
 * 让这个控件参与焦点记忆。[key] 在页面里要唯一且稳定，比如条目 ID；
 * [isDefault] 的控件在没有记录可恢复时获得焦点，页面里只应有一个。
 * 在 [FocusRestoringRow] 里时，那一行也靠它记住上次停留的是哪一项。
 */
fun Modifier.restorableFocus(memory: FocusMemory, key: String, isDefault: Boolean = false): Modifier = this
    .then(if (key == memory.restoreKey) Modifier.focusRequester(memory.restoreRequester) else Modifier)
    .then(if (isDefault) Modifier.focusRequester(memory.defaultRequester) else Modifier)
    .then(RowFocusItemElement(key, memory))

/**
 * 要恢复焦点的控件在列表里、但不知道是第几项时，一屏一屏往下滚到它排出来为止；已经排出来了就不滚。
 * 找不到时回到顶上，返回 false。
 */
suspend fun LazyListState.scrollToRestored(memory: FocusMemory): Boolean {
    var last = -1
    while (true) {
        withFrameNanos { }
        if (memory.restoreAttached) return true
        val next = layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: return false
        if (next <= last) break
        last = next
        scrollToItem(next)
    }
    scrollToItem(0)
    return false
}

/** 标出页面的外层容器，让 [RestoreFocusEffect] 知道焦点是否还在页面上。 */
fun Modifier.focusMemoryContainer(memory: FocusMemory): Modifier = onFocusChanged(memory.onContainerFocusChanged)

/**
 * 焦点从外面（比如左侧导航）进到这个滚动列表时，回到上次停留的控件。里面能获得焦点的控件都要加上 [restorableFocus]。
 *
 * 不用 Compose 的 `focusRestorer`：它分不清由同一段代码生成的几行，离开时在第二行，回来可能到了第一行。
 */
fun Modifier.returnFocusOnEnter(memory: FocusMemory): Modifier = then(RowFocusElement(memory.saved))

/**
 * 页面里的一块（比如搜索页左边的键盘）自己记住上次停留的控件，焦点从旁边回来时放回去。
 * 里面的控件照样用整页的 [restorableFocus]。
 *
 * [lastKey] 是上次停留的控件，要改变焦点回来时放到哪里（比如那一项没了）时传进来。
 */
@Composable
fun Modifier.returnFocusToLast(lastKey: MutableState<String?> = rememberSaveable { mutableStateOf(null) }): Modifier =
    then(RowFocusElement(lastKey)).focusGroup()

/**
 * 焦点所在的那一项没了（标记为看过、取消收藏、移出“继续观看”）时，把焦点放到 [replacement] 给出的那一项上。
 * 加在滚动列表上，排在 [returnFocusOnEnter] 前面。
 *
 * [replacement] 的参数和返回值都是 [restorableFocus] 的 key，按现在的内容判断：那一项还在时返回 null，
 * 说明焦点是用户自己移走的，不去动它。新的那一项可能还没排出来，[scrollTo] 先把它滚到屏幕上。
 * 列表里已经没有能获得焦点的控件时调用 [onEmpty]，由页面放到别处。
 *
 * 列表自己记着上次停留的是哪一项时（[returnFocusToLast]），把同一个 [lastKey] 传进来：那一项一没，
 * 系统马上会让焦点重新进到列表里，这时就要知道该放到哪。
 */
@Composable
fun Modifier.refocusWhenGone(
    memory: FocusMemory,
    replacement: (gone: String) -> String?,
    scrollTo: suspend (key: String) -> Unit = {},
    lastKey: MutableState<String?>? = null,
    onEmpty: () -> Unit = {},
): Modifier {
    val scope = rememberCoroutineScope()
    val requester = remember { FocusRequester() }
    val currentReplacement by rememberUpdatedState(replacement)
    val currentScrollTo by rememberUpdatedState(scrollTo)
    val currentOnEmpty by rememberUpdatedState(onEmpty)
    var hadFocus by remember { mutableStateOf(false) }
    return this
        .focusRequester(requester)
        .onFocusChanged { state ->
            val lost = hadFocus && !state.hasFocus
            hadFocus = state.hasFocus
            if (!lost) return@onFocusChanged
            val next = memory.saved.value?.let { currentReplacement(it) } ?: return@onFocusChanged
            memory.saved.value = next
            lastKey?.value = next
            scope.launch {
                currentScrollTo(next)
                // 等新的内容排好版
                withFrameNanos { }
                withFrameNanos { }
                // 焦点进到列表时放到 [next] 上，见 [returnFocusOnEnter]
                if (!hadFocus && !requester.tryRequestFocus()) currentOnEmpty()
            }
        }
}

/**
 * 内容显示出来后恢复焦点。[key] 变化时（比如重新加载后内容换了一批）再恢复一次，
 * 但焦点还在页面上时不动，免得用户正在看的地方被抢走焦点。
 *
 * 记住的控件在滚动列表里、还没显示出来时请求不到焦点，[beforeRestore] 先把它滚到屏幕上。
 *
 * 换主题时整个页面重新挂到新的主题下，焦点会丢，也在这里放回刚才的控件：同步设置时主题可能在任何一页上变。
 *
 * [takesFocus] 为 false 时内容显示出来、换了主题都不动焦点：用户已经自己移到页面外面（左侧导航）了。
 */
@Composable
fun RestoreFocusEffect(
    memory: FocusMemory,
    key: Any?,
    /** 记住的控件和默认控件都没能拿到焦点时（比如记住的卡片没了、默认的第一张又滚出了屏幕）调用。 */
    onNotRestored: () -> Unit = {},
    takesFocus: Boolean = true,
    beforeRestore: suspend () -> Unit = {},
) {
    val currentBeforeRestore by rememberUpdatedState(beforeRestore)
    val currentOnNotRestored by rememberUpdatedState(onNotRestored)
    LaunchedEffect(memory, key) {
        if (takesFocus && !memory.keepsFocus) {
            currentBeforeRestore()
            // 等一帧，让控件先排好版、挂上焦点请求器
            withFrameNanos { }
            // 准备的这一会儿里用户可能已经自己移了焦点
            if (!memory.keepsFocus && !memory.restore()) currentOnNotRestored()
        }
        memory.restored = true
    }
    val themeStyle = KoiTheme.style
    var shownTheme by remember { mutableStateOf(themeStyle) }
    LaunchedEffect(themeStyle) {
        if (themeStyle == shownTheme) return@LaunchedEffect
        shownTheme = themeStyle
        if (!takesFocus) return@LaunchedEffect
        withFrameNanos { }
        memory.refocus()
    }
}

/** 打开时放焦点用的请求器，[keys] 变了再放一次。等一帧再要焦点：控件排好版、挂上它以后才要得到。 */
@Composable
fun rememberInitialFocus(vararg keys: Any?): FocusRequester {
    val focus = remember { FocusRequester() }
    LaunchedEffect(*keys) {
        withFrameNanos { }
        focus.tryRequestFocus()
    }
    return focus
}

/** 没挂到任何控件上的请求器会抛异常，当作请求失败。 */
fun FocusRequester.tryRequestFocus(): Boolean = try {
    requestFocus()
} catch (_: IllegalStateException) {
    false
}
