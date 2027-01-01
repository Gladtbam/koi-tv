package io.github.gladtbam.koi.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation3.runtime.NavKey
import io.github.gladtbam.koi.R
import io.github.gladtbam.koi.core.data.syncplay.SyncPlayState
import io.github.gladtbam.koi.core.model.SyncPlayAccess
import io.github.gladtbam.koi.core.ui.LocalSideBarOnLeft

/** 左侧导航，以及从它打开、盖在页面上的两个面板：换账号和一起看。 */
@Stable
internal class SideNavigation(
    private val navigation: NavigationViewModel,
    private val accountSwitch: AccountSwitchViewModel,
    private val syncPlay: SyncPlayViewModel,
    private val onSelect: (TopLevel) -> Unit,
) {
    private var accountPanelOpen by mutableStateOf(false)
    private var syncPlayPanelOpen by mutableStateOf(false)

    fun closePanels() {
        accountPanelOpen = false
        syncPlayPanelOpen = false
    }

    /** 左边有导航的一页。 */
    @Composable
    fun Page(selected: TopLevel, content: @Composable () -> Unit) {
        val items by navigation.sideItems.collectAsStateWithLifecycle()
        val accounts by accountSwitch.accounts.collectAsStateWithLifecycle()
        val group by syncPlay.state.collectAsStateWithLifecycle()
        KoiDrawerScaffold(
            selected = selected,
            items = items,
            onSelect = onSelect,
            onOpen = navigation::reloadIfFailed,
            content = { CompositionLocalProvider(LocalSideBarOnLeft provides true, content) },
            // 只有一个账号时没有
            account = accounts.firstOrNull { it.isActive },
            onSwitchAccount = { accountPanelOpen = true },
            syncPlayLabel = syncPlayLabel(),
            inSyncPlayGroup = group is SyncPlayState.InGroup,
            syncPlayPanelOpen = syncPlayPanelOpen,
            onOpenSyncPlay = { syncPlayPanelOpen = true },
        )
    }

    @Composable
    fun Panels() {
        val accounts by accountSwitch.accounts.collectAsStateWithLifecycle()
        if (accountPanelOpen && accounts.isNotEmpty()) {
            AccountPanel(viewModel = accountSwitch, onDismiss = { accountPanelOpen = false })
        }
        // 不看账号现在能不能用一起看：电视刚从后台回来时还没问到，面板不能关掉又自己打开
        if (syncPlayPanelOpen) {
            SyncPlayPanel(viewModel = syncPlay, onDismiss = { syncPlayPanelOpen = false })
        }
    }

    /** 账号不能用一起看时为 null。 */
    @Composable
    private fun syncPlayLabel(): String? {
        val access by syncPlay.access.collectAsStateWithLifecycle()
        val state by syncPlay.state.collectAsStateWithLifecycle()
        val inGroup = state as? SyncPlayState.InGroup
        return when {
            access == SyncPlayAccess.NONE -> null
            inGroup != null -> stringResource(R.string.nav_syncplay_in_group, inGroup.group.name)
            else -> stringResource(R.string.nav_syncplay)
        }
    }
}

/** 换了起点 [root]（换账号、回到选账号）时，开着的面板收起。 */
@Composable
internal fun rememberSideNavigation(
    root: NavKey,
    navigation: NavigationViewModel,
    syncPlay: SyncPlayViewModel,
    accountSwitch: AccountSwitchViewModel = hiltViewModel(),
    onSelect: (TopLevel) -> Unit,
): SideNavigation {
    val select by rememberUpdatedState(onSelect)
    return remember(root, navigation, accountSwitch, syncPlay) {
        SideNavigation(navigation, accountSwitch, syncPlay) { select(it) }
    }
}
