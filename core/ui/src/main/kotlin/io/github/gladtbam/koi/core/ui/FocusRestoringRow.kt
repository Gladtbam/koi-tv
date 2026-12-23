package io.github.gladtbam.koi.core.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusEventModifierNode
import androidx.compose.ui.focus.FocusProperties
import androidx.compose.ui.focus.FocusPropertiesModifierNode
import androidx.compose.ui.focus.FocusRequesterModifierNode
import androidx.compose.ui.focus.FocusState
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.requestFocus
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.TraversableNode
import androidx.compose.ui.node.TraversableNode.Companion.TraverseDescendantsAction
import androidx.compose.ui.node.traverseAncestors
import androidx.compose.ui.node.traverseDescendants
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.relocation.bringIntoView
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.gladtbam.koi.core.designsystem.theme.KoiDimens
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * 横向的一行，离开再回来时，焦点回到上次停留的那一项。里面可以获得焦点的控件要加上 [restorableFocus]。
 *
 * 不用 Compose 的 `focusRestorer`：这一行滚出屏幕再滚回来时，Compose 从后往前复用原来的卡片，
 * `focusRestorer` 会认错，离开时在第一张，回来就到了屏幕上的最后一张。这里按 [restorableFocus] 的 key 认。
 */
@Composable
fun FocusRestoringRow(
    modifier: Modifier = Modifier,
    // 上下留出空间，卡片获得焦点放大时不会被裁掉
    contentPadding: PaddingValues = PaddingValues(horizontal = KoiDimens.SafeAreaHorizontal, vertical = 8.dp),
    spacing: Dp = 16.dp,
    state: LazyListState = rememberLazyListState(),
    /** 上次停留的那一项的 key，焦点进来时放到它上面。要指定第一次进来时放到哪里时传进来。 */
    lastFocused: MutableState<String?> = rememberSaveable { mutableStateOf(null) },
    content: LazyListScope.() -> Unit,
) {
    LazyRow(
        modifier = modifier
            .fillMaxWidth()
            .then(RowFocusElement(lastFocused)),
        state = state,
        contentPadding = contentPadding,
        horizontalArrangement = Arrangement.spacedBy(spacing),
        content = content,
    )
}

/** 记着这一行（或整个列表，见 [returnFocusOnEnter]）里上次停留的是哪一项，焦点从外面进来时放回去。 */
internal data class RowFocusElement(private val lastKey: MutableState<String?>) : ModifierNodeElement<RowFocusNode>() {
    override fun create() = RowFocusNode(lastKey)

    override fun update(node: RowFocusNode) {
        node.lastKey = lastKey
    }

    override fun InspectorInfo.inspectableProperties() {
        name = "rowFocus"
    }
}

internal class RowFocusNode(var lastKey: MutableState<String?>) : Modifier.Node(), TraversableNode, FocusPropertiesModifierNode {
    override val traverseKey: Any get() = RowFocusNode::class

    override fun applyFocusProperties(focusProperties: FocusProperties) {
        // 没有上次，或者那一项不在了时什么也不做，由 Compose 按方向挑一项
        focusProperties.onEnter = {
            val key = lastKey.value
            if (key != null) {
                traverseDescendants(RowFocusItemNode::class) { item ->
                    val found = (item as RowFocusItemNode).key == key
                    if (found) item.requestFocus()
                    if (found) TraverseDescendantsAction.CancelTraversal else TraverseDescendantsAction.ContinueTraversal
                }
            }
        }
    }
}

/** 标出 [FocusRestoringRow] 或 [returnFocusOnEnter] 的列表里的一项，由 [restorableFocus] 加上；不在那样的一行或列表里时什么也不做。 */
internal data class RowFocusItemElement(private val key: String) : ModifierNodeElement<RowFocusItemNode>() {
    override fun create() = RowFocusItemNode(key)

    override fun update(node: RowFocusItemNode) {
        // 卡片被复用去显示另一项
        node.key = key
    }

    override fun InspectorInfo.inspectableProperties() {
        name = "rowFocusItem"
        properties["key"] = key
    }
}

internal class RowFocusItemNode(var key: String) :
    Modifier.Node(),
    TraversableNode,
    FocusEventModifierNode,
    FocusRequesterModifierNode {

    override val traverseKey: Any get() = RowFocusItemNode::class

    private var settleJob: Job? = null

    override fun onFocusEvent(focusState: FocusState) {
        settleJob?.cancel()
        if (!focusState.isFocused) return
        // 列表里的一行：行和整个列表都记下，从旁边回到列表时才能回到原来那一行
        var inRow = false
        traverseAncestors(RowFocusNode::class) { row ->
            (row as RowFocusNode).lastKey.value = key
            inRow = true
            true
        }
        if (!inRow) return
        // 按住方向键、盒子又慢时，一帧里焦点会连着移动几次。上一次滚动正好收尾时，Compose 会丢掉新来的滚动请求，
        // 焦点就留在屏幕外面。停稳以后再请求几次，已经滚到位时什么也不会发生
        settleJob = coroutineScope.launch {
            repeat(SETTLE_CHECKS) {
                delay(SETTLE_MS)
                bringIntoView()
            }
        }
    }

    private companion object {
        /** 比按住方向键时两次按键的间隔（50 毫秒左右）长，移动途中不会触发。 */
        const val SETTLE_MS = 200L
        const val SETTLE_CHECKS = 3
    }
}
