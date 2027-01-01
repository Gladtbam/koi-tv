package io.github.gladtbam.koi.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.navigation3.runtime.NavKey
import io.github.gladtbam.koi.core.ui.LocalReconnections
import io.github.gladtbam.koi.navigation.LibraryKey

/**
 * 服务器上没有打开 Koi 时进入的媒体库了（删掉了，或者不再给这个账号看）：还停在那一页时回到首页。
 * 换了账号（[root]）、服务器重新连得上时再看一次。
 */
@Composable
internal fun StartPageGoneEffect(
    root: NavKey,
    startPage: NavKey?,
    backStack: MutableList<NavKey>,
    viewModel: NavigationViewModel,
) {
    LaunchedEffect(root, startPage, LocalReconnections.current) {
        val library = (startPage as? LibraryKey)?.parentId ?: return@LaunchedEffect
        val shown = backStack.lastOrNull() as? LibraryKey
        if (viewModel.isLibraryGone(library) && shown != null && shown.topLevel && shown.parentId == library) {
            backStack.openTopLevel(null)
        }
    }
}
