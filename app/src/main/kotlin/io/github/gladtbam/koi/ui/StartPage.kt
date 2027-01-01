package io.github.gladtbam.koi.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.navigation3.runtime.NavKey
import io.github.gladtbam.koi.navigation.LibraryKey

/** 服务器上没有打开 Koi 时进入的媒体库了（删掉了，或者不再给这个账号看）：还停在那一页时回到首页。 */
@Composable
internal fun StartPageGoneEffect(startPage: NavKey?, backStack: MutableList<NavKey>, viewModel: NavigationViewModel) {
    LaunchedEffect(startPage) {
        val library = (startPage as? LibraryKey)?.parentId ?: return@LaunchedEffect
        if (viewModel.isLibraryGone(library) && backStack.lastOrNull() == startPage) backStack.openTopLevel(null)
    }
}
