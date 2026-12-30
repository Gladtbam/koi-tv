package io.github.gladtbam.koi.core.ui

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusTargetModifierNode
import androidx.compose.ui.focus.Focusability
import androidx.compose.ui.node.CompositionLocalConsumerModifierNode
import androidx.compose.ui.node.DelegatingNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.currentValueOf
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.platform.LocalFocusManager

/**
 * 页面上不满一行的按钮放在里面，按上下键时就和占满一行的各项一样，按远近一行一行地走。
 *
 * Compose 找上面、下面的控件时，左右偏了多少也算进距离：从占满一行的一项往下，会跳过靠左的窄按钮；
 * 从输入框往下（按光标的位置算），会越过下一个输入框，先到更下面的按钮。所以让整行先接住焦点，再交给里面的第一个。
 */
fun Modifier.focusLine(): Modifier = fillMaxWidth().then(FocusLineElement)

private data object FocusLineElement : ModifierNodeElement<FocusLineNode>() {
    override fun create() = FocusLineNode()

    override fun update(node: FocusLineNode) = Unit

    override fun InspectorInfo.inspectableProperties() {
        name = "focusLine"
    }
}

private class FocusLineNode :
    DelegatingNode(),
    CompositionLocalConsumerModifierNode {

    init {
        delegate(
            FocusTargetModifierNode(focusability = Focusability.SystemDefined) { _, now ->
                if (now.isFocused) currentValueOf(LocalFocusManager).moveFocus(FocusDirection.Enter)
            },
        )
    }
}
