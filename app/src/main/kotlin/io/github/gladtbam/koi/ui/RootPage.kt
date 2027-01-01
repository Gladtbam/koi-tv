package io.github.gladtbam.koi.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.navigation3.runtime.NavKey
import io.github.gladtbam.koi.core.model.MediaItem
import io.github.gladtbam.koi.navigation.HomeKey
import kotlinx.coroutines.delay

/** 换账号最多等这么久。 */
private const val SWITCH_ACCOUNT_TIMEOUT_MS = 10_000L

/** 搜索时选了另一台服务器上的条目：换到那个账号以后打开它。 */
@Stable
internal class OtherAccountItem {
    private var waiting by mutableStateOf<Pair<String, MediaItem>?>(null)

    fun open(account: String, item: MediaItem) {
        waiting = account to item
    }

    /** 已经换到那个账号的首页 [root] 了就取出来；换到别的起点的也作废。 */
    fun take(root: NavKey): MediaItem? {
        val item = waiting?.takeIf { (account, _) -> root == HomeKey(account) }?.second
        waiting = null
        return item
    }

    /** 没换过去（账号刚被删掉或上了锁）就作废，不然以后换到那个账号时会突然打开它。 */
    @Composable
    fun ExpiryEffect() {
        LaunchedEffect(waiting) {
            if (waiting != null) {
                delay(SWITCH_ACCOUNT_TIMEOUT_MS)
                waiting = null
            }
        }
    }
}

/**
 * 登录、换账号或退出登录后，整个返回栈换成新的起点 [root]，按返回键不会回到登录页或已退出的页面。
 * 起点上面接着打开搜索时选的那一项，没有时打开 [startPage]。
 */
@Composable
internal fun rememberRootPage(root: NavKey, startPage: NavKey?, backStack: MutableList<NavKey>): OtherAccountItem {
    val otherItem = remember { OtherAccountItem() }
    otherItem.ExpiryEffect()
    LaunchedEffect(root) {
        if (backStack.firstOrNull() != root) backStack.startOver(root, otherItem.take(root), startPage)
    }
    return otherItem
}

internal fun MutableList<NavKey>.startOver(root: NavKey, item: MediaItem?, startPage: NavKey?) {
    Snapshot.withMutableSnapshot {
        clear()
        add(root)
        if (item != null) openMediaItem(item) else startPage?.let(::add)
    }
}
