package io.github.gladtbam.koi.feature.home

import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.tv.material3.MaterialTheme
import io.github.gladtbam.koi.core.designsystem.theme.KoiDimens
import io.github.gladtbam.koi.core.designsystem.theme.KoiTheme
import io.github.gladtbam.koi.core.ui.CardRow
import io.github.gladtbam.koi.core.ui.PosterHeight
import io.github.gladtbam.koi.core.ui.PosterWidth
import io.github.gladtbam.koi.core.ui.R as UiR
import io.github.gladtbam.koi.core.ui.ThumbHeight
import io.github.gladtbam.koi.core.ui.ThumbWidth
import io.github.gladtbam.koi.core.ui.notSpoken
import io.github.gladtbam.koi.core.ui.spokenAs
import io.github.gladtbam.koi.core.ui.tryRequestFocus

private const val SKELETON_CARDS = 8
private val SkeletonTitleWidth = 120.dp
private val SkeletonTitleHeight = 18.dp

/** 首页还在读取时的占位：和读完以后一样的排版，卡片的位置先放灰色块，换成真内容时页面不跳。 */
@Composable
internal fun HomeSkeleton(accountName: String, serverName: String) {
    Column(
        // 读屏念 LoadingFocus 上的
        modifier = Modifier.fillMaxSize().notSpoken(),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        HomeHeader(accountName = accountName, serverName = serverName)
        SkeletonRow(width = ThumbWidth, height = ThumbHeight)
        SkeletonRow(width = PosterWidth, height = PosterHeight)
        SkeletonRow(width = PosterWidth, height = PosterHeight)
    }
}

@Composable
private fun SkeletonRow(width: Dp, height: Dp) {
    val color = MaterialTheme.colorScheme.surfaceVariant
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Box(
            modifier = Modifier
                .padding(horizontal = KoiDimens.SafeAreaHorizontal)
                .size(SkeletonTitleWidth, SkeletonTitleHeight)
                .background(color, RoundedCornerShape(4.dp)),
        )
        // 和 CardRow 一样的边距和间隔。这一排按实际宽度排开（比屏幕宽），超出屏幕的部分裁掉
        Box(modifier = Modifier.fillMaxWidth().clipToBounds()) {
            Row(
                modifier = Modifier
                    .wrapContentWidth(Alignment.Start, unbounded = true)
                    .padding(horizontal = KoiDimens.SafeAreaHorizontal, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                repeat(SKELETON_CARDS) {
                    Box(modifier = Modifier.size(width, height).background(color, RoundedCornerShape(8.dp)))
                }
            }
        }
    }
}

/** 首页上有没有焦点。不是界面状态，变了不用重组。 */
internal class PageFocus {
    private var hasFocus = false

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

    /**
     * 显示的内容换了一种（[content]）、换了主题（页面重新挂上去，焦点会丢）时，新的内容要不要去要焦点：
     * 用户等的时候已经移到左侧导航上了，就不能抢过来。
     */
    @Composable
    fun takesFocus(content: HomeContent): Boolean {
        val theme = KoiTheme.style
        val takesFocus = remember(content::class, theme) {
            swapping = true
            !left
        }
        LaunchedEffect(content::class, theme) {
            withFrameNanos { }
            swapping = false
        }
        return takesFocus
    }
}

/**
 * 首页还在读取时焦点放在这里：不然看不出用户是还在等，还是已经移到左侧导航上了。
 *
 * 读到 [content] 以后还留着焦点，等它自己移到卡片或者按钮上：有焦点的控件突然没了的话，
 * 系统会先把焦点放到左侧导航上，再由页面拿回来，左侧导航会展开一下。
 * [takesFocus] 为 false 时用户已经移到左侧导航上了，不去要焦点。
 */
@Composable
internal fun LoadingFocus(content: HomeContent, takesFocus: Boolean) {
    val requester = remember { FocusRequester() }
    var focused by remember { mutableStateOf(false) }
    val loading = content == HomeContent.Loading
    // 页面上没有能获得焦点的控件时不留着，焦点照常到左侧导航上
    val held = focused && content != HomeContent.NothingToShow && content != HomeContent.AllRowsHidden
    LaunchedEffect(loading, KoiTheme.style) {
        if (!loading || !takesFocus) return@LaunchedEffect
        withFrameNanos { }
        requester.tryRequestFocus()
    }
    // 焦点移走以后就去掉，不然读屏会停在一个什么都没有的地方
    if (!loading && !held) return
    val description = stringResource(UiR.string.ui_loading)
    Box(
        modifier = Modifier
            .fillMaxSize()
            .focusRequester(requester)
            .onFocusChanged { focused = it.isFocused }
            .focusable()
            .then(if (loading) Modifier.spokenAs(description) else Modifier),
    )
}
