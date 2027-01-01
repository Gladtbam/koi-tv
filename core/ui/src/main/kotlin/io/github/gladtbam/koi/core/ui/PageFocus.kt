package io.github.gladtbam.koi.core.ui

import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.res.stringResource
import io.github.gladtbam.koi.core.designsystem.theme.KoiTheme

/**
 * 左边有导航的页面上有没有焦点：还在读取时用户可能已经移到导航上了，读到以后不能抢过来。
 * 不是界面状态，变了不用重组。
 *
 * 用法：页面最外层的 `onFocusChanged` 里调用 [onChanged]，放一个 [LoadingFocus]，
 * 内容显示出来要焦点之前看 [takesFocus]。
 */
class PageFocus {
    internal var hasFocus = false
        private set

    /** 用户已经移到左侧导航上了。 */
    private var left = false

    /** 正在换内容、换主题：有焦点的控件没了，不是用户移走的。 */
    private var swapping = false

    fun onChanged(hasFocus: Boolean) {
        if (hasFocus) {
            left = false
        } else if (this.hasFocus) {
            left = !swapping
        }
        this.hasFocus = hasFocus
    }

    /** 页面上没有能获得焦点的控件，焦点已经到左侧导航上了：以后有了内容也不抢过来。 */
    internal fun onNothingFocusable() {
        if (!hasFocus) left = true
    }

    /**
     * 显示的内容换了一种（[shown] 变了，比如从“正在读”到“读到了”）、换了主题（页面重新挂上去，焦点会丢）时，
     * 新的内容要不要去要焦点：用户等的时候已经移到左侧导航上了，就不能抢过来。
     */
    @Composable
    fun takesFocus(shown: Any): Boolean {
        val theme = KoiTheme.style
        val takesFocus = remember(shown, theme) {
            swapping = true
            !left
        }
        LaunchedEffect(shown, theme) {
            withFrameNanos { }
            swapping = false
        }
        return takesFocus
    }
}

/**
 * 页面还在读取（[loading]）时焦点放在这里：不然看不出用户是还在等，还是已经移到左侧导航上了。
 * 放在页面 [page] 的最下面一层，和内容并列。
 *
 * 读到以后还留着焦点，等它自己移到卡片或者按钮上：有焦点的控件突然没了的话，
 * 系统会先把焦点放到左侧导航上，再由页面拿回来，左侧导航会展开一下。
 * 读到的页面上没有能获得焦点的控件时 [holds] 为 false，不留着，焦点照常到左侧导航上。
 * [takesFocus] 为 false 时用户已经移到左侧导航上了，不去要焦点。
 */
@Composable
fun LoadingFocus(page: PageFocus, loading: Boolean, takesFocus: Boolean, holds: Boolean = true) {
    val requester = remember { FocusRequester() }
    var focused by remember { mutableStateOf(false) }
    LaunchedEffect(loading, holds, KoiTheme.style) {
        withFrameNanos { }
        when {
            // 焦点还在页面别的控件上（比如换了排序，在排序按钮上）时不动它
            loading -> if (takesFocus && !page.hasFocus) requester.tryRequestFocus()
            !holds -> page.onNothingFocusable()
        }
    }
    // 焦点移走以后就去掉，不然读屏会停在一个什么都没有的地方
    if (!loading && !(focused && holds)) return
    val description = stringResource(R.string.ui_loading)
    Box(
        modifier = Modifier
            .fillMaxSize()
            .focusRequester(requester)
            .onFocusChanged { focused = it.isFocused }
            .focusable()
            .then(if (loading) Modifier.spokenAs(description) else Modifier),
    )
}
