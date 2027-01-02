package io.github.gladtbam.koi.core.designsystem.theme

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * 页面离屏幕四周多远。默认是电视的安全区，约 5%。
 *
 * [isAdjusted]：用户对着屏幕调过，边距外面可能看不到，什么都不能放。没调过时边距里还能放一点次要的东西（媒体库右边的跳转栏）。
 */
@Immutable
data class ScreenMargins(val horizontal: Dp = 48.dp, val vertical: Dp = 27.dp, val isAdjusted: Boolean = false) {
    companion object {
        /** 左右再小也要留这么多：列表的一行、侧栏的一项拿到焦点时，底色往外多占 16dp。 */
        val MinHorizontal = 16.dp
    }
}

/** 设置里可以调，由 core:ui 的 ProvideInterfaceEffects 传进来。 */
val LocalScreenMargins = staticCompositionLocalOf { ScreenMargins() }

/** 页面边距和常用间距。 */
object KoiDimens {
    /** 贴着屏幕边的内容都要让出这么多，不能写死：电视可能把画面四周裁掉一圈，裁多少各不相同。 */
    val SafeAreaHorizontal: Dp
        @Composable
        @ReadOnlyComposable
        get() = LocalScreenMargins.current.horizontal

    val SafeAreaVertical: Dp
        @Composable
        @ReadOnlyComposable
        get() = LocalScreenMargins.current.vertical

    /** 贴着屏幕右边的面板要加宽、内容往左让出多少。里面的文字本来就离右边 32dp，边距调得比它大才要让。 */
    val PanelInset: Dp
        @Composable
        @ReadOnlyComposable
        get() = LocalScreenMargins.current.run { if (isAdjusted) (horizontal - 32.dp).coerceAtLeast(0.dp) else 0.dp }

    /** 并排的两栏之间。 */
    val ColumnGap = 48.dp
}
