package io.github.gladtbam.koi.core.ui

import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.snap
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.staticCompositionLocalOf
import kotlinx.coroutines.flow.Flow

/** 设置的“界面”里选的、每个页面都要照着做的几项。 */
@Immutable
data class InterfaceEffects(
    /** 换页面、打开面板、显示图片时的过渡。 */
    val animations: Boolean = true,
    /** 首页、媒体库这些页面的背景图，跟着焦点所在的卡片换。 */
    val backdropFollowsFocus: Boolean = true,
    /** 简洁界面：侧栏、详情页和控制栏只留最常用的，按住卡片也不打开菜单。 */
    val simple: Boolean = false,
    /** 选中的卡片用更醒目的边框，见 [cardFocusBorder]。 */
    val strongFocus: Boolean = false,
    /** 首页和媒体库的右上角显示时间，见 [HeaderClock]。 */
    val headerClock: Boolean = true,
    /** 详情页的强调色从海报里取，见 [rememberImageTint]。 */
    val posterColors: Boolean = true,
    /** 海报下面的年份旁边写评分。 */
    val posterRatings: Boolean = false,
)

val LocalInterfaceEffects = staticCompositionLocalOf { InterfaceEffects() }

/** 每个 Activity 都要用它把设置里选的传进来，刚打开、还没读到时按默认的来。 */
@Composable
fun ProvideInterfaceEffects(effects: Flow<InterfaceEffects>, content: @Composable () -> Unit) {
    val current by effects.collectAsState(InterfaceEffects())
    CompositionLocalProvider(LocalInterfaceEffects provides current, content = content)
}

/** 关掉了动画时直接到终点，没关时用 [spec]。 */
@Composable
fun <T> FiniteAnimationSpec<T>.unlessDisabled(): FiniteAnimationSpec<T> =
    if (LocalInterfaceEffects.current.animations) this else snap()
