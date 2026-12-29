package io.github.gladtbam.koi.ui

import android.content.Context
import android.widget.Toast
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.EnterExitState
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.navigation3.rememberViewModelStoreNavEntryDecorator
import androidx.navigation3.runtime.EntryProviderScope
import androidx.navigation3.runtime.NavEntryDecorator
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.runtime.rememberNavBackStack
import androidx.navigation3.runtime.rememberSaveableStateHolderNavEntryDecorator
import androidx.navigation3.ui.LocalNavAnimatedContentScope
import androidx.navigation3.ui.NavDisplay
import io.github.gladtbam.koi.R
import io.github.gladtbam.koi.core.data.syncplay.SyncPlayState
import io.github.gladtbam.koi.core.model.MediaItem
import io.github.gladtbam.koi.core.model.PlaybackRequest
import io.github.gladtbam.koi.core.model.RemotePage
import io.github.gladtbam.koi.core.model.SyncPlayAccess
import io.github.gladtbam.koi.core.ui.LocalInterfaceEffects
import io.github.gladtbam.koi.core.ui.joinWithDot
import io.github.gladtbam.koi.feature.detail.DetailScreen
import io.github.gladtbam.koi.feature.detail.PersonScreen
import io.github.gladtbam.koi.feature.home.HomeScreen
import io.github.gladtbam.koi.feature.library.FacetsScreen
import io.github.gladtbam.koi.feature.library.LibraryScreen
import io.github.gladtbam.koi.feature.library.UpcomingScreen
import io.github.gladtbam.koi.feature.library.WatchHistoryScreen
import io.github.gladtbam.koi.feature.login.AccountChooserScreen
import io.github.gladtbam.koi.feature.login.LoginHeadersScreen
import io.github.gladtbam.koi.feature.login.LoginProxyScreen
import io.github.gladtbam.koi.feature.login.LoginScreen
import io.github.gladtbam.koi.feature.login.PhoneLoginScreen
import io.github.gladtbam.koi.feature.login.ServerSelectScreen
import io.github.gladtbam.koi.feature.player.PlayerActivity
import io.github.gladtbam.koi.feature.player.soundtest.SoundTestScreen
import io.github.gladtbam.koi.feature.search.SearchScreen
import io.github.gladtbam.koi.feature.settings.SettingsCategoryScreen
import io.github.gladtbam.koi.feature.settings.SettingsScreen
import io.github.gladtbam.koi.feature.settings.account.AccountNamesScreen
import io.github.gladtbam.koi.feature.settings.connection.ConnectionScreen
import io.github.gladtbam.koi.feature.settings.device.DeviceCapabilitiesScreen
import io.github.gladtbam.koi.feature.settings.fonts.FontsScreen
import io.github.gladtbam.koi.feature.settings.home.HomeLayoutScreen
import io.github.gladtbam.koi.feature.settings.keys.RemoteKeysScreen
import io.github.gladtbam.koi.feature.settings.legal.LegalDocument
import io.github.gladtbam.koi.feature.settings.legal.LegalDocumentScreen
import io.github.gladtbam.koi.feature.settings.licenses.LicenseTextScreen
import io.github.gladtbam.koi.feature.settings.licenses.LicensesScreen
import io.github.gladtbam.koi.feature.settings.screensaver.ScreensaverSettingsScreen
import io.github.gladtbam.koi.feature.settings.search.SettingsSearchScreen
import io.github.gladtbam.koi.feature.settings.server.CertificatePrompt
import io.github.gladtbam.koi.feature.settings.server.CustomHeadersScreen
import io.github.gladtbam.koi.feature.settings.server.ServerAddressesScreen
import io.github.gladtbam.koi.feature.settings.server.ServerProxyScreen
import io.github.gladtbam.koi.feature.settings.server.ServerWakeScreen
import io.github.gladtbam.koi.feature.settings.startup.StartupPrompt
import io.github.gladtbam.koi.feature.settings.storage.StorageScreen
import io.github.gladtbam.koi.feature.settings.subtitles.TextSubtitleStyleScreen
import io.github.gladtbam.koi.feature.settings.transfer.SettingsTransferScreen
import io.github.gladtbam.koi.feature.settings.update.MirrorScreen
import io.github.gladtbam.koi.navigation.AccountChooserKey
import io.github.gladtbam.koi.navigation.AccountNamesKey
import io.github.gladtbam.koi.navigation.ConnectionKey
import io.github.gladtbam.koi.navigation.CustomHeadersKey
import io.github.gladtbam.koi.navigation.DeviceCapabilitiesKey
import io.github.gladtbam.koi.navigation.DownloadMirrorKey
import io.github.gladtbam.koi.navigation.FacetsKey
import io.github.gladtbam.koi.navigation.FontsKey
import io.github.gladtbam.koi.navigation.HomeKey
import io.github.gladtbam.koi.navigation.HomeLayoutKey
import io.github.gladtbam.koi.navigation.ItemDetailKey
import io.github.gladtbam.koi.navigation.LegalDocumentKey
import io.github.gladtbam.koi.navigation.LibraryKey
import io.github.gladtbam.koi.navigation.LicenseKey
import io.github.gladtbam.koi.navigation.LicensesKey
import io.github.gladtbam.koi.navigation.LoginHeadersKey
import io.github.gladtbam.koi.navigation.LoginKey
import io.github.gladtbam.koi.navigation.LoginProxyKey
import io.github.gladtbam.koi.navigation.PersonKey
import io.github.gladtbam.koi.navigation.PhoneLoginKey
import io.github.gladtbam.koi.navigation.RemoteKeysKey
import io.github.gladtbam.koi.navigation.ScreensaverSettingsKey
import io.github.gladtbam.koi.navigation.SearchKey
import io.github.gladtbam.koi.navigation.ServerAddressesKey
import io.github.gladtbam.koi.navigation.ServerProxyKey
import io.github.gladtbam.koi.navigation.ServerSelectKey
import io.github.gladtbam.koi.navigation.ServerWakeKey
import io.github.gladtbam.koi.navigation.SettingsCategoryKey
import io.github.gladtbam.koi.navigation.SettingsKey
import io.github.gladtbam.koi.navigation.SettingsSearchKey
import io.github.gladtbam.koi.navigation.SettingsTransferKey
import io.github.gladtbam.koi.navigation.SoundTestKey
import io.github.gladtbam.koi.navigation.StorageKey
import io.github.gladtbam.koi.navigation.TextSubtitleStyleKey
import io.github.gladtbam.koi.navigation.UpcomingKey
import io.github.gladtbam.koi.navigation.WatchHistoryKey
import io.github.gladtbam.koi.screensaver.ScreensaverPreviewActivity
import kotlinx.coroutines.delay

/** 换账号最多等这么久。 */
private const val SWITCH_ACCOUNT_TIMEOUT_MS = 10_000L

/** 低端设备上过渡动画越短越好，只用淡入淡出。 */
private const val TRANSITION_MILLIS = 150

@Composable
internal fun KoiNavigation(root: NavKey, onCertificateTrusted: () -> Unit, promptsSuppressed: Boolean) {
    val backStack = rememberNavBackStack(root)
    val context = LocalContext.current
    val currentRoot by rememberUpdatedState(root)

    /** 登录成功。添加账号时登录的就是当前账号：起点不变，页面不会自己切换，退出登录流程回到设置。 */
    fun leaveLogin(account: String) {
        if (currentRoot == HomeKey(account)) {
            backStack.removeAll {
                it is ServerSelectKey || it is LoginHeadersKey || it is LoginProxyKey || it is LoginKey ||
                    it is PhoneLoginKey
            }
        }
    }
    val settingsGuard = rememberSettingsGuard(root, backStack)
    // 导航里的媒体库整个应用共用一份，不跟着页面走
    val navigationViewModel: NavigationViewModel = hiltViewModel()
    val libraries by navigationViewModel.libraries.collectAsStateWithLifecycle()
    // 一起看：入口在导航里，面板盖在页面上
    val syncPlayViewModel: SyncPlayViewModel = hiltViewModel()
    val syncPlayAccess by syncPlayViewModel.access.collectAsStateWithLifecycle()
    val syncPlayState by syncPlayViewModel.state.collectAsStateWithLifecycle()
    // 换了起点（换账号、回到选账号）时收起
    var syncPlayPanelOpen by remember(root) { mutableStateOf(false) }
    val inGroup = syncPlayState as? SyncPlayState.InGroup
    // 换账号：入口也在导航里，只有一个账号时没有
    val accountSwitchViewModel: AccountSwitchViewModel = hiltViewModel()
    val accounts by accountSwitchViewModel.accounts.collectAsStateWithLifecycle()
    var accountPanelOpen by remember(root) { mutableStateOf(false) }
    // 按住确认键打开的卡片菜单，首页、媒体库和搜索共用
    val cardMenuViewModel: CardMenuViewModel = hiltViewModel()
    var cardMenu by remember(root) { mutableStateOf<CardMenuTarget?>(null) }
    val effects = LocalInterfaceEffects.current
    fun openCardMenu(
        item: MediaItem,
        inResumeRow: Boolean = false,
        inNextUp: Boolean = false,
        inHistory: Boolean = false,
    ) {
        val rewatching = item.id in cardMenuViewModel.rewatchedEpisodes.value
        cardMenu = CardMenuTarget(item, inResumeRow, inNextUp, inHistory, rewatching)
            .takeIf { !effects.simple && it.actions().isNotEmpty() }
    }
    // 在一起看的组里时让整个组一起播，组开始播时应用会打开播放页。组里各人的进度都要报给服务器，不能不记录
    val recordedInGroup = stringResource(R.string.syncplay_always_recorded)
    fun play(request: PlaybackRequest) {
        if (!request.recorded && inGroup != null) {
            Toast.makeText(context, recordedInGroup, Toast.LENGTH_LONG).show()
            return
        }
        if (!syncPlayViewModel.playInGroup(request)) context.startActivity(PlayerActivity.intent(context, request))
    }
    val syncPlayLabel = when {
        syncPlayAccess == SyncPlayAccess.NONE -> null
        inGroup != null -> stringResource(R.string.nav_syncplay_in_group, inGroup.group.name)
        else -> stringResource(R.string.nav_syncplay)
    }

    @Composable
    fun WithDrawer(selected: TopLevel, content: @Composable () -> Unit) {
        KoiDrawerScaffold(
            selected = selected,
            libraries = libraries,
            onSelect = { target ->
                when (target) {
                    TopLevel.Search -> backStack.openTopLevel(SearchKey)
                    TopLevel.Home -> backStack.openTopLevel(null)
                    TopLevel.History -> backStack.openTopLevel(WatchHistoryKey)
                    TopLevel.Settings -> settingsGuard.open { backStack.openTopLevel(SettingsKey) }
                    is TopLevel.Library -> libraries.firstOrNull { it.id == target.id }
                        ?.let { backStack.openLibrary(it) }
                }
            },
            onOpen = navigationViewModel::reloadIfFailed,
            content = content,
            account = accounts.firstOrNull { it.isActive },
            onSwitchAccount = { accountPanelOpen = true },
            syncPlayLabel = syncPlayLabel,
            inSyncPlayGroup = inGroup != null,
            onOpenSyncPlay = { syncPlayPanelOpen = true },
        )
    }

    // 搜索时选了另一台服务器上的条目：换到那个账号以后打开它
    var pendingItem by remember { mutableStateOf<Pair<String, MediaItem>?>(null) }
    LaunchedEffect(pendingItem) {
        // 没换过去（账号刚被删掉或上了锁）就作废，不然以后换到那个账号时会突然打开它
        if (pendingItem != null) {
            delay(SWITCH_ACCOUNT_TIMEOUT_MS)
            pendingItem = null
        }
    }
    // 登录或退出登录后整个返回栈换成新的起点，按返回键不会回到登录页或已退出的页面
    LaunchedEffect(root) {
        if (backStack.firstOrNull() != root) {
            Snapshot.withMutableSnapshot {
                backStack.clear()
                backStack.add(root)
                pendingItem?.let { (account, item) -> if (root == HomeKey(account)) backStack.openMediaItem(item) }
                pendingItem = null
            }
        }
    }

    ResumeOnOpenEffect(root, page = { backStack.lastOrNull() }) { request ->
        // 在一起看的组里时不自己开始播，不然整个组都跟着换
        if (inGroup == null) {
            backStack.openTopLevel(null)
            play(request)
        }
    }
    // 手机上按了首页、搜索或设置。没登录时不会收到
    LaunchedEffect(root) {
        navigationViewModel.openRequests.collect { page ->
            syncPlayPanelOpen = false
            accountPanelOpen = false
            cardMenu = null
            settingsGuard.dismiss()
            when (page) {
                RemotePage.HOME -> backStack.openTopLevel(null)
                RemotePage.SEARCH -> backStack.openTopLevel(SearchKey)
                RemotePage.SETTINGS -> settingsGuard.open { backStack.openTopLevel(SettingsKey) }
            }
        }
    }
    ExitPrompt(atRoot = backStack.size <= 1)
    NavDisplay(
        backStack = backStack,
        // 卡顿时连按的几次返回会在同一帧里处理，这时页面还没更新，会多弹一次；第一页不能弹掉，NavDisplay 会崩溃
        onBack = { if (backStack.size > 1) backStack.removeLastOrNull() },
        entryDecorators = listOf(
            rememberSaveableStateHolderNavEntryDecorator(),
            rememberViewModelStoreNavEntryDecorator(),
            remember { leavingPageHiddenFromScreenReader() },
        ),
        transitionSpec = { pageTransition(effects.animations) },
        popTransitionSpec = { pageTransition(effects.animations) },
        entryProvider = entryProvider {
            loginEntries(
                backStack,
                onAddAccount = { settingsGuard.open { backStack.openOnce(ServerSelectKey) } },
                onSignedIn = ::leaveLogin,
            )
            entry<HomeKey> {
                WithDrawer(TopLevel.Home) {
                    HomeScreen(
                        onItemClick = { backStack.openMediaItem(it) },
                        onItemMenu = ::openCardMenu,
                        onOpenRow = { backStack.openRow(it) },
                        onPlay = ::play,
                        guardSignOut = settingsGuard::open,
                    )
                }
            }
            entry<LibraryKey> { key ->
                val screen = @Composable {
                    LibraryScreen(
                        parentId = key.parentId,
                        kind = key.kind,
                        title = key.name,
                        landscape = key.landscape,
                        facet = key.facet,
                        opened = key.opened,
                        listName = key.listName ?: key.name,
                        canAddToHome = !key.topLevel,
                        onItemClick = { backStack.openLibraryItem(key, it) },
                        onItemMenu = { openCardMenu(it) },
                        onOpenUpcoming = { backStack.openOnce(UpcomingKey(key.parentId, key.name)) },
                        onOpenFacets = { backStack.openOnce(FacetsKey(key.parentId, key.name, key.kind)) },
                    )
                }
                if (key.topLevel) WithDrawer(TopLevel.Library(key.parentId), screen) else screen()
            }
            entry<FacetsKey> { key ->
                val resources = LocalResources.current
                FacetsScreen(
                    libraryId = key.libraryId,
                    libraryName = key.libraryName,
                    kind = key.kind,
                    onOpenFacet = {
                        backStack.openLibraryFacet(key, it, resources.joinWithDot(listOf(it.name, key.libraryName)))
                    },
                )
            }
            entry<UpcomingKey> { key ->
                UpcomingScreen(
                    libraryId = key.libraryId,
                    libraryName = key.libraryName,
                    onOpenItem = { backStack.openItem(it) },
                )
            }
            entry<WatchHistoryKey> {
                WithDrawer(TopLevel.History) {
                    WatchHistoryScreen(
                        onOpenItem = { backStack.openItem(it) },
                        onItemMenu = { openCardMenu(it, inHistory = true) },
                    )
                }
            }
            entry<SearchKey> {
                WithDrawer(TopLevel.Search) {
                    SearchScreen(
                        onItemClick = { backStack.openMediaItem(it) },
                        onItemMenu = { openCardMenu(it) },
                        onOtherItemClick = { account, item -> pendingItem = account to item },
                        onOpenPerson = { backStack.openPerson(it) },
                    )
                }
            }
            entry<SettingsKey> {
                WithDrawer(TopLevel.Settings) {
                    SettingsScreen(
                        onOpenCategory = { backStack.openOnce(SettingsCategoryKey(it)) },
                        onSearch = { backStack.openOnce(SettingsSearchKey) },
                    )
                }
            }
            entry<ItemDetailKey> { key ->
                DetailScreen(
                    itemId = key.itemId,
                    onPlay = ::play,
                    onOpenItem = { backStack.openItem(it) },
                    onOpenPerson = { backStack.openPerson(it) },
                    onOpenFacet = { backStack.openFacet(it) },
                    onItemMenu = { openCardMenu(it) },
                    onDeleted = { backStack.remove(key) },
                )
            }
            entry<PersonKey> { key ->
                PersonScreen(personId = key.personId, onOpenItem = { backStack.openItem(it) })
            }
            settingsEntries(backStack, context)
        },
    )

    CardMenuPanel(
        target = cardMenu,
        viewModel = cardMenuViewModel,
        onPlay = ::play,
        onOpenSeries = { backStack.openItem(it) },
        onDismiss = { cardMenu = null },
    )

    if (accountPanelOpen && accounts.isNotEmpty()) {
        AccountPanel(viewModel = accountSwitchViewModel, onDismiss = { accountPanelOpen = false })
    }
    if (syncPlayPanelOpen && syncPlayLabel != null) {
        SyncPlayPanel(viewModel = syncPlayViewModel, onDismiss = { syncPlayPanelOpen = false })
    }

    // 第一次打开时的说明页（有错误报告功能时带开关）；没开错误报告时崩溃过，问这一份发不发。从说明页打开隐私政策或使用条款时先不显示
    StartupPrompt(
        onOpenPrivacyPolicy = { backStack.openOnce(LegalDocumentKey(LegalDocument.PRIVACY)) },
        onOpenTerms = { backStack.openOnce(LegalDocumentKey(LegalDocument.TERMS)) },
        // 选好账号之前（包括从选账号页去添加账号时）也不显示，两边会抢焦点
        suppressed = promptsSuppressed || backStack.lastOrNull() is LegalDocumentKey ||
            backStack.firstOrNull() is AccountChooserKey,
    )
    CertificatePrompt(
        suppressed = backStack.firstOrNull() is AccountChooserKey,
        onTrusted = {
            navigationViewModel.reloadIfFailed()
            onCertificateTrusted()
        },
    )
}

/** 登录流程的几页。[onSignedIn] 给出登录的账号。 */
private fun EntryProviderScope<NavKey>.loginEntries(
    backStack: MutableList<NavKey>,
    onAddAccount: () -> Unit,
    onSignedIn: (account: String) -> Unit,
) {
    entry<AccountChooserKey> {
        AccountChooserScreen(onAddAccount = onAddAccount)
    }
    entry<ServerSelectKey> {
        ServerSelectScreen(
            onServerConnected = { server -> backStack.openOnce(LoginKey(server)) },
            onPhoneLogin = { address -> backStack.openOnce(PhoneLoginKey(address)) },
            onEditHeaders = { backStack.openOnce(LoginHeadersKey) },
            onEditProxy = { backStack.openOnce(LoginProxyKey) },
        )
    }
    entry<LoginHeadersKey> { LoginHeadersScreen() }
    entry<LoginProxyKey> { LoginProxyScreen() }
    entry<LoginKey> { key ->
        LoginScreen(
            server = key.server,
            onPhoneLogin = { backStack.openOnce(PhoneLoginKey(key.server.baseUrl)) },
            onSignedIn = onSignedIn,
        )
    }
    entry<PhoneLoginKey> { key ->
        PhoneLoginScreen(address = key.address, onSignedIn = onSignedIn)
    }
}

/** 设置里各个分类和下一层的页面。 */
private fun EntryProviderScope<NavKey>.settingsEntries(backStack: MutableList<NavKey>, context: Context) {
    entry<SettingsCategoryKey> { key ->
        SettingsCategoryScreen(
            category = key.category,
            row = key.row,
            onOpen = { backStack.openOnce(it.navKey()) },
        )
    }
    entry<SettingsSearchKey> {
        SettingsSearchScreen(onOpen = { category, row -> backStack.openOnce(SettingsCategoryKey(category, row)) })
    }
    entry<TextSubtitleStyleKey> { TextSubtitleStyleScreen() }
    entry<FontsKey> { FontsScreen() }
    entry<RemoteKeysKey> { RemoteKeysScreen() }
    entry<HomeLayoutKey> { HomeLayoutScreen() }
    entry<ScreensaverSettingsKey> {
        ScreensaverSettingsScreen(onPreview = { context.startActivity(ScreensaverPreviewActivity.intent(context)) })
    }
    entry<ServerAddressesKey> { ServerAddressesScreen() }
    entry<ServerWakeKey> { ServerWakeScreen() }
    entry<DownloadMirrorKey> { MirrorScreen() }
    entry<CustomHeadersKey> { CustomHeadersScreen() }
    entry<AccountNamesKey> { AccountNamesScreen() }
    entry<ServerProxyKey> { ServerProxyScreen() }
    entry<ConnectionKey> { ConnectionScreen() }
    entry<SettingsTransferKey> { SettingsTransferScreen() }
    entry<DeviceCapabilitiesKey> { DeviceCapabilitiesScreen() }
    entry<SoundTestKey> { SoundTestScreen() }
    entry<StorageKey> { StorageScreen() }
    entry<LicensesKey> {
        LicensesScreen(onOpen = { backStack.openOnce(LicenseKey(it)) })
    }
    entry<LicenseKey> { key ->
        LicenseTextScreen(id = key.id)
    }
    entry<LegalDocumentKey> { key ->
        LegalDocumentScreen(document = key.document)
    }
}

private fun pageTransition(animations: Boolean): ContentTransform = if (animations) {
    fadeIn(tween(TRANSITION_MILLIS)) togetherWith fadeOut(tween(TRANSITION_MILLIS))
} else {
    EnterTransition.None togetherWith ExitTransition.None
}

/**
 * 换页时新旧两页同时在屏幕上淡入淡出，旧的那页一开始离开就不给读屏看到。不然新页面的标题出现后旧页面才消失，
 * TalkBack 以为标题没了，改念应用的名字。
 */
private fun leavingPageHiddenFromScreenReader() = NavEntryDecorator<NavKey> { entry ->
    val leaving = LocalNavAnimatedContentScope.current.transition.targetState == EnterExitState.PostExit
    Box(modifier = if (leaving) Modifier.clearAndSetSemantics {} else Modifier, propagateMinConstraints = true) {
        entry.Content()
    }
}
