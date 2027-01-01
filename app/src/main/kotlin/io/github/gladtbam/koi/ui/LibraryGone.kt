package io.github.gladtbam.koi.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.snapshotFlow
import androidx.navigation3.runtime.NavKey
import io.github.gladtbam.koi.core.model.MediaLibrary
import io.github.gladtbam.koi.core.ui.LocalReconnections
import io.github.gladtbam.koi.navigation.LibraryKey
import kotlinx.coroutines.flow.collectLatest

/**
 * 正显示着的媒体库在服务器上没有了（删掉了，或者不再给这个账号看）时回到首页：打开 Koi 时进入的那一页是存下来的，
 * 显示时还不知道它在不在。换了账号（[root]）、服务器重新连得上时再看一次。
 */
@Composable
internal fun LibraryGoneEffect(root: NavKey, backStack: MutableList<NavKey>, viewModel: NavigationViewModel) {
    LaunchedEffect(root, LocalReconnections.current) { leaveGoneLibraries(backStack, viewModel::isLibraryGone) }
}

/** 每显示一个媒体库就看一次；看的时候已经去了别的页面就不管了。 */
internal suspend fun leaveGoneLibraries(backStack: MutableList<NavKey>, isGone: suspend (id: String) -> Boolean) {
    snapshotFlow { backStack.shownLibrary() }.collectLatest { shown ->
        if (shown != null && isGone(shown.parentId) && backStack.shownLibrary() == shown) backStack.openTopLevel(null)
    }
}

private fun List<NavKey>.shownLibrary(): LibraryKey? = (lastOrNull() as? LibraryKey)?.takeIf { it.topLevel }

/** 媒体库页的标题：用服务器上现在的名字，打开 Koi 时进入的那一页存下来的可能是改名以前的。 */
internal fun List<MediaLibrary>.nameOf(key: LibraryKey): String =
    firstOrNull { key.topLevel && it.id == key.parentId }?.name ?: key.name
