package io.github.gladtbam.koi.ui

import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.navigation3.rememberViewModelStoreNavEntryDecorator
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.runtime.rememberNavBackStack
import androidx.navigation3.runtime.rememberSaveableStateHolderNavEntryDecorator
import androidx.navigation3.ui.NavDisplay
import androidx.tv.material3.Surface
import io.github.gladtbam.koi.AuthState
import io.github.gladtbam.koi.MainViewModel
import io.github.gladtbam.koi.core.model.BrowseKind
import io.github.gladtbam.koi.core.model.MediaItem
import io.github.gladtbam.koi.core.model.MediaLibrary
import io.github.gladtbam.koi.core.model.MediaType
import io.github.gladtbam.koi.core.model.browseKind
import io.github.gladtbam.koi.feature.detail.DetailScreen
import io.github.gladtbam.koi.feature.home.HomeScreen
import io.github.gladtbam.koi.feature.library.LibraryScreen
import io.github.gladtbam.koi.feature.login.LoginScreen
import io.github.gladtbam.koi.feature.login.ServerSelectScreen
import io.github.gladtbam.koi.feature.player.PlayerActivity
import io.github.gladtbam.koi.navigation.HomeKey
import io.github.gladtbam.koi.navigation.ItemDetailKey
import io.github.gladtbam.koi.navigation.LibraryKey
import io.github.gladtbam.koi.navigation.LoginKey
import io.github.gladtbam.koi.navigation.ServerSelectKey

// 低端设备上过渡动画越短越好，只用淡入淡出
private const val TRANSITION_MILLIS = 150

@Composable
fun KoiApp(viewModel: MainViewModel = hiltViewModel()) {
    val authState by viewModel.authState.collectAsStateWithLifecycle()
    val root: NavKey? = when (authState) {
        AuthState.LOADING -> null
        AuthState.LOGGED_OUT -> ServerSelectKey
        AuthState.LOGGED_IN -> HomeKey
    }
    if (root == null) {
        // 读取会话只要几十毫秒，先显示空白背景，避免闪一下登录页
        Surface(modifier = Modifier.fillMaxSize()) {}
    } else {
        // 登录前后必须是同一处调用，返回栈才会原地替换；分开调用会整个重建导航，旧页面的状态清理不干净
        KoiNavigation(root = root)
    }
}

/**
 * 打开条目详情。这个条目已经在返回栈里时退回到那一页，而不是再开一页：
 * 比如剧集 → 单集 → 前往剧集，按返回键不会在两页之间来回绕。
 * 同一个页面在返回栈里出现两次也会让页面状态互相覆盖。
 */
private fun MutableList<NavKey>.openItem(itemId: String) {
    val key = ItemDetailKey(itemId)
    val existing = indexOf(key)
    if (existing < 0) {
        add(key)
    } else {
        while (lastIndex > existing) removeAt(lastIndex)
    }
}

/** 打开媒体库页。Koi 浏览不了的媒体库首页不会列出来，这里再防一次。 */
private fun MutableList<NavKey>.openLibrary(library: MediaLibrary) {
    val kind = library.type.browseKind ?: return
    add(LibraryKey(library.id, library.name, kind, landscape = library.type.prefersLandscapeCards))
}

/** 媒体库页里点了一项：合集和文件夹进下一层媒体库页，卡片样式跟着上一层；其他的打开详情。 */
private fun MutableList<NavKey>.openLibraryItem(from: LibraryKey, item: MediaItem) {
    if (item.type == MediaType.FOLDER) {
        add(LibraryKey(item.id, item.name, BrowseKind.FOLDER, landscape = from.landscape))
    } else {
        openItem(item.id)
    }
}

@Composable
private fun KoiNavigation(root: NavKey) {
    val backStack = rememberNavBackStack(root)
    val context = LocalContext.current

    // 登录或退出登录后整个返回栈换成新的起点，按返回键不会回到登录页或已退出的页面
    LaunchedEffect(root) {
        if (backStack.firstOrNull() != root) {
            Snapshot.withMutableSnapshot {
                backStack.clear()
                backStack.add(root)
            }
        }
    }

    NavDisplay(
        backStack = backStack,
        onBack = { backStack.removeLastOrNull() },
        entryDecorators = listOf(
            rememberSaveableStateHolderNavEntryDecorator(),
            rememberViewModelStoreNavEntryDecorator(),
        ),
        transitionSpec = { fadeIn(tween(TRANSITION_MILLIS)) togetherWith fadeOut(tween(TRANSITION_MILLIS)) },
        popTransitionSpec = { fadeIn(tween(TRANSITION_MILLIS)) togetherWith fadeOut(tween(TRANSITION_MILLIS)) },
        entryProvider = entryProvider {
            entry<ServerSelectKey> {
                ServerSelectScreen(onServerConnected = { server -> backStack.add(LoginKey(server)) })
            }
            entry<LoginKey> { key -> LoginScreen(server = key.server) }
            entry<HomeKey> {
                HomeScreen(onItemClick = { backStack.openItem(it.id) }, onLibraryClick = { backStack.openLibrary(it) })
            }
            entry<LibraryKey> { key ->
                LibraryScreen(
                    parentId = key.parentId,
                    kind = key.kind,
                    title = key.name,
                    landscape = key.landscape,
                    onItemClick = { backStack.openLibraryItem(key, it) },
                )
            }
            entry<ItemDetailKey> { key ->
                DetailScreen(
                    itemId = key.itemId,
                    onPlay = { request -> context.startActivity(PlayerActivity.intent(context, request)) },
                    onOpenItem = { backStack.openItem(it) },
                )
            }
        },
    )
}
