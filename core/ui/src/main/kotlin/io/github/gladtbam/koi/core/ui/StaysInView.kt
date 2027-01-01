package io.github.gladtbam.koi.core.ui

import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.round
import androidx.compose.ui.unit.toIntRect

/**
 * 横着滚动的一排里的按钮：有焦点时旁边多出了别的按钮、自己的字变长了，也跟着滚。
 * 系统只在焦点移过来时滚一次，之后被挤到外面的那一截就看不见了。
 */
@Composable
fun Modifier.staysInView(): Modifier {
    val requester = remember { BringIntoViewRequester() }
    var focused by remember { mutableStateOf(false) }
    var place by remember { mutableStateOf(IntRect.Zero) }
    LaunchedEffect(focused, place) { if (focused) requester.bringIntoView() }
    return bringIntoViewRequester(requester)
        .onFocusChanged { focused = it.hasFocus }
        .onPlaced { place = it.size.toIntRect().translate(it.positionInParent().round()) }
}
