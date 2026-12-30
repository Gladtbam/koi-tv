package io.github.gladtbam.koi.core.ui

import androidx.compose.foundation.lazy.LazyListLayoutInfo
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusEventModifierNode
import androidx.compose.ui.focus.FocusRequesterModifierNode
import androidx.compose.ui.focus.FocusState
import androidx.compose.ui.focus.requestFocus
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.KeyInputModifierNode
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.node.CompositionLocalConsumerModifierNode
import androidx.compose.ui.node.DelegatableNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.TraversableNode
import androidx.compose.ui.node.TraversableNode.Companion.TraverseDescendantsAction
import androidx.compose.ui.node.currentValueOf
import androidx.compose.ui.node.requireLayoutCoordinates
import androidx.compose.ui.node.traverseDescendants
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.unit.toSize
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** 页面左边是侧栏：焦点在一行的第一项时再按左要打开它，不绕到最后一项。 */
val LocalSideBarOnLeft = staticCompositionLocalOf { false }

/**
 * 循环滚动：焦点在一行的最后一项时再按右，回到第一项；在第一项时再按左，到最后一项。
 * 按住不放时到头就停，松开再按才绕过去，免得一直转圈。
 *
 * 能获得焦点的每一项要加上 [restorableFocus] 或 [loopItem]。可以滚动的一行传 [list]。
 * 按钮排成几行时，在同一行里循环。
 */
fun Modifier.loopsAround(list: LazyListState? = null): Modifier = this then RowLoopElement(list)

/** [loopsAround] 的一行里的一项，没有用 [restorableFocus] 的才要加。 */
fun Modifier.loopItem(): Modifier = this then LoopItemElement

/** 循环滚动的一行里能获得焦点的一项。 */
internal interface LoopStop : DelegatableNode {
    val hasFocus: Boolean

    /** 没能获得焦点时返回 false。 */
    fun focus(): Boolean
}

private data class RowLoopElement(private val list: LazyListState?) : ModifierNodeElement<RowLoopNode>() {
    override fun create() = RowLoopNode(list)

    override fun update(node: RowLoopNode) {
        node.list = list
    }

    override fun InspectorInfo.inspectableProperties() {
        name = "loopsAround"
    }
}

private class RowLoopNode(var list: LazyListState?) :
    Modifier.Node(),
    KeyInputModifierNode,
    CompositionLocalConsumerModifierNode {

    private var going: Job? = null

    override fun onPreKeyEvent(event: KeyEvent): Boolean = false

    override fun onKeyEvent(event: KeyEvent): Boolean {
        val left = event.key == Key.DirectionLeft
        if (event.type != KeyEventType.KeyDown || (!left && event.key != Key.DirectionRight)) return false
        if (going?.isActive == true) return true
        if (left && currentValueOf(LocalSideBarOnLeft)) return false
        if (!isAtEnd(left)) return false
        if (event.nativeKeyEvent.repeatCount == 0) goToOtherEnd(left)
        return true
    }

    /** 焦点是不是在最左边（[left]）或最右边的那一项上，并且不止一项。 */
    private fun isAtEnd(left: Boolean): Boolean {
        val line = line()
        val edge = if (left) line.firstOrNull() else line.lastOrNull()
        if (edge == null || !edge.hasFocus) return false
        val layout = list?.layoutInfo ?: return line.size > 1
        // 另外的那些可能滚出了屏幕，没有排出来
        val visible = layout.visibleItemsInfo
        val reached = if (left) visible.firstOrNull()?.index == 0 else visible.lastOrNull()?.index == layout.lastIndex
        return reached && layout.totalItemsCount > 1
    }

    private fun goToOtherEnd(left: Boolean) {
        val scrolled = list
        if (scrolled == null) {
            focusEnd(last = left)
            return
        }
        going = coroutineScope.launch {
            scrolled.scrollToItem(if (left) scrolled.layoutInfo.lastIndex else 0)
            // 等一帧，那一头的几项才排好位置
            withFrameNanos { }
            focusEnd(last = left)
        }
    }

    private fun focusEnd(last: Boolean) {
        val line = line()
        (if (last) line.asReversed() else line).firstOrNull { it.focus() }
    }

    /** 和焦点在同一行的各项，从左到右。 */
    private fun line(): List<LoopStop> {
        val stops = mutableListOf<Pair<LoopStop, Rect>>()
        for (key in STOP_KEYS) {
            traverseDescendants(key) {
                if (it is LoopStop) stops += it to it.bounds()
                TraverseDescendantsAction.ContinueTraversal
            }
        }
        val focused = stops.firstOrNull { it.first.hasFocus }?.second ?: return emptyList()
        return stops.filter { focused.center.y in it.second.top..it.second.bottom }
            .sortedBy { it.second.left }
            .map { it.first }
    }

    /** 不按屏幕裁剪的位置：滚到屏幕外面的那几项也要排得出先后。 */
    private fun DelegatableNode.bounds(): Rect {
        val coordinates = requireLayoutCoordinates()
        return Rect(coordinates.positionInRoot(), coordinates.size.toSize())
    }

    private companion object {
        val STOP_KEYS = listOf(RowFocusItemNode::class, LoopItemNode::class)
    }
}

private val LazyListLayoutInfo.lastIndex: Int get() = totalItemsCount - 1

private data object LoopItemElement : ModifierNodeElement<LoopItemNode>() {
    override fun create() = LoopItemNode()

    override fun update(node: LoopItemNode) = Unit

    override fun InspectorInfo.inspectableProperties() {
        name = "loopItem"
    }
}

private class LoopItemNode :
    Modifier.Node(),
    LoopStop,
    TraversableNode,
    FocusEventModifierNode,
    FocusRequesterModifierNode {

    override val traverseKey: Any get() = LoopItemNode::class

    override var hasFocus = false
        private set

    override fun onFocusEvent(focusState: FocusState) {
        hasFocus = focusState.hasFocus
    }

    override fun focus(): Boolean = requestFocus()
}
