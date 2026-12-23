package io.github.gladtbam.koi.ui

import androidx.compose.animation.EnterExitState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.navigation3.rememberViewModelStoreNavEntryDecorator
import androidx.navigation3.runtime.NavEntryDecorator
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.runtime.rememberNavBackStack
import androidx.navigation3.runtime.rememberSaveableStateHolderNavEntryDecorator
import androidx.navigation3.ui.LocalNavAnimatedContentScope
import androidx.navigation3.ui.NavDisplay
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import io.github.gladtbam.koi.AuthState
import io.github.gladtbam.koi.MainViewModel
import io.github.gladtbam.koi.R
import io.github.gladtbam.koi.core.data.CustomHomeRow
import io.github.gladtbam.koi.core.data.syncplay.SyncPlayState
import io.github.gladtbam.koi.core.model.BrowseKind
import io.github.gladtbam.koi.core.model.MediaItem
import io.github.gladtbam.koi.core.model.MediaLibrary
import io.github.gladtbam.koi.core.model.MediaType
import io.github.gladtbam.koi.core.model.PlaybackRequest
import io.github.gladtbam.koi.core.model.SyncPlayAccess
import io.github.gladtbam.koi.core.model.TitleFacet
import io.github.gladtbam.koi.core.model.browseKind
import io.github.gladtbam.koi.core.ui.LocalTrustedCertificates
import io.github.gladtbam.koi.feature.detail.DetailScreen
import io.github.gladtbam.koi.feature.detail.PersonScreen
import io.github.gladtbam.koi.feature.home.HomeScreen
import io.github.gladtbam.koi.feature.library.LibraryScreen
import io.github.gladtbam.koi.feature.library.UpcomingScreen
import io.github.gladtbam.koi.feature.library.WatchHistoryScreen
import io.github.gladtbam.koi.feature.login.AccountChooserScreen
import io.github.gladtbam.koi.feature.login.LoginScreen
import io.github.gladtbam.koi.feature.login.PhoneLoginScreen
import io.github.gladtbam.koi.feature.login.ServerSelectScreen
import io.github.gladtbam.koi.feature.player.PlayerActivity
import io.github.gladtbam.koi.feature.search.SearchScreen
import io.github.gladtbam.koi.feature.settings.SettingsCategoryScreen
import io.github.gladtbam.koi.feature.settings.SettingsDestination
import io.github.gladtbam.koi.feature.settings.SettingsScreen
import io.github.gladtbam.koi.feature.settings.connection.ConnectionScreen
import io.github.gladtbam.koi.feature.settings.device.DeviceCapabilitiesScreen
import io.github.gladtbam.koi.feature.settings.fonts.FontsScreen
import io.github.gladtbam.koi.feature.settings.home.HomeLayoutScreen
import io.github.gladtbam.koi.feature.settings.keys.RemoteKeysScreen
import io.github.gladtbam.koi.feature.settings.legal.LegalDocument
import io.github.gladtbam.koi.feature.settings.legal.LegalDocumentScreen
import io.github.gladtbam.koi.feature.settings.licenses.LicenseTextScreen
import io.github.gladtbam.koi.feature.settings.licenses.LicensesScreen
import io.github.gladtbam.koi.feature.settings.server.CertificatePrompt
import io.github.gladtbam.koi.feature.settings.server.ServerAddressesScreen
import io.github.gladtbam.koi.feature.settings.startup.StartupPrompt
import io.github.gladtbam.koi.feature.settings.storage.StorageScreen
import io.github.gladtbam.koi.feature.settings.subtitles.TextSubtitleStyleScreen
import io.github.gladtbam.koi.feature.settings.transfer.SettingsTransferScreen
import io.github.gladtbam.koi.navigation.AccountChooserKey
import io.github.gladtbam.koi.navigation.ConnectionKey
import io.github.gladtbam.koi.navigation.DeviceCapabilitiesKey
import io.github.gladtbam.koi.navigation.FontsKey
import io.github.gladtbam.koi.navigation.HomeKey
import io.github.gladtbam.koi.navigation.HomeLayoutKey
import io.github.gladtbam.koi.navigation.ItemDetailKey
import io.github.gladtbam.koi.navigation.LegalDocumentKey
import io.github.gladtbam.koi.navigation.LibraryKey
import io.github.gladtbam.koi.navigation.LicenseKey
import io.github.gladtbam.koi.navigation.LicensesKey
import io.github.gladtbam.koi.navigation.LoginKey
import io.github.gladtbam.koi.navigation.PersonKey
import io.github.gladtbam.koi.navigation.PhoneLoginKey
import io.github.gladtbam.koi.navigation.RemoteKeysKey
import io.github.gladtbam.koi.navigation.SearchKey
import io.github.gladtbam.koi.navigation.ServerAddressesKey
import io.github.gladtbam.koi.navigation.ServerSelectKey
import io.github.gladtbam.koi.navigation.SettingsCategoryKey
import io.github.gladtbam.koi.navigation.SettingsKey
import io.github.gladtbam.koi.navigation.SettingsTransferKey
import io.github.gladtbam.koi.navigation.StorageKey
import io.github.gladtbam.koi.navigation.TextSubtitleStyleKey
import io.github.gladtbam.koi.navigation.UpcomingKey
import io.github.gladtbam.koi.navigation.WatchHistoryKey
import io.github.gladtbam.koi.screensaver.ScreensaverPreviewActivity
import kotlinx.coroutines.delay

// 低端设备上过渡动画越短越好，只用淡入淡出
/** 换账号最多等这么久。 */
private const val SWITCH_ACCOUNT_TIMEOUT_MS = 10_000L

private const val TRANSITION_MILLIS = 150

@Composable
fun KoiApp(viewModel: MainViewModel = hiltViewModel()) {
    val authState by viewModel.authState.collectAsStateWithLifecycle()
    val root: NavKey? = when (val state = authState) {
        AuthState.Loading -> null
        AuthState.LoggedOut -> ServerSelectKey
        AuthState.ChoosingAccount -> AccountChooserKey
        is AuthState.LoggedIn -> HomeKey(state.account)
    }
    if (root == null) {
        // 读取会话只要几十毫秒，先显示空白背景，避免闪一下登录页；只有一个账号、服务器又有几个地址时要多等一会儿，见下面
        Surface(modifier = Modifier.fillMaxSize()) {}
    } else {
        // 登录前后必须是同一处调用，返回栈才会原地替换；分开调用会整个重建导航，旧页面的状态清理不干净。
        // 换账号也一样：首页的键带着账号，换账号就是换起点，旧账号的页面全部清掉
        var trustedCertificates by remember { mutableIntStateOf(0) }
        CompositionLocalProvider(LocalTrustedCertificates provides trustedCertificates) {
            KoiNavigation(root = root, onCertificateTrusted = { trustedCertificates++ })
        }
    }
    val connecting by viewModel.connecting.collectAsStateWithLifecycle()
    if (connecting) ConnectingOverlay()
}

/** 选好账号、正在找能连的服务器地址时盖住整个页面。焦点还在下面的页面上，再按一次也没有关系。 */
@Composable
private fun ConnectingOverlay() {
    Surface(modifier = Modifier.fillMaxSize()) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text(text = stringResource(R.string.app_connecting), style = MaterialTheme.typography.titleLarge)
        }
    }
}

/**
 * 打开条目详情、人物页或同类列表。这一页已经在返回栈里时退回到那一页，而不是再开一页：
 * 比如剧集 → 单集 → 前往剧集，或者电影 → 演员 → 另一部电影 → 同一个演员，按返回键不会在几页之间来回绕。
 * 同一个页面在返回栈里出现两次也会让页面状态互相覆盖。
 */
private fun MutableList<NavKey>.openItem(itemId: String) = openOnce(ItemDetailKey(itemId))

private fun MutableList<NavKey>.openPerson(personId: String) = openOnce(PersonKey(personId))

private fun MutableList<NavKey>.openFacet(facet: TitleFacet) =
    openOnce(LibraryKey(parentId = "", name = facet.name, kind = BrowseKind.ALL_TITLES, facet = facet))

/** 首页上自己加的行：打开它的完整列表。 */
private fun MutableList<NavKey>.openRow(row: CustomHomeRow) =
    openOnce(LibraryKey(row.parentId, row.name, row.kind, row.landscape, facet = row.facet))

/** 打开 [key]；已经打开过就退回到那一页。连按两次确认键时第二次不会又叠上一层。 */
private fun MutableList<NavKey>.openOnce(key: NavKey) {
    val existing = indexOf(key)
    if (existing < 0) {
        add(key)
    } else {
        while (lastIndex > existing) removeAt(lastIndex)
    }
}

/**
 * 打开媒体库页。搜索、媒体库和设置都是首页上面一层：从哪里打开都先退回首页再打开，
 * 按返回键回到首页，而不是在几个媒体库之间往回翻。
 * Koi 浏览不了的媒体库不会列出来，这里再防一次。
 */
private fun MutableList<NavKey>.openLibrary(library: MediaLibrary) {
    val kind = library.type.browseKind ?: return
    openTopLevel(LibraryKey(library.id, library.name, kind, library.type.prefersLandscapeCards, topLevel = true))
}

/** 退回到起点（首页），再打开 [key]；[key] 为 null 时就停在首页。 */
private fun MutableList<NavKey>.openTopLevel(key: NavKey?) {
    Snapshot.withMutableSnapshot {
        while (size > 1) removeAt(lastIndex)
        if (key != null) add(key)
    }
}

/** 首页或搜索结果里点了一项：合集和文件夹（比如收藏的合集）进媒体库页，其他的打开详情。 */
private fun MutableList<NavKey>.openMediaItem(item: MediaItem) {
    if (item.type == MediaType.FOLDER) {
        openOnce(LibraryKey(item.id, item.name, BrowseKind.FOLDER))
    } else {
        openItem(item.id)
    }
}

/** 媒体库页里点了一项：合集和文件夹进下一层媒体库页，卡片样式跟着上一层；其他的打开详情。 */
private fun MutableList<NavKey>.openLibraryItem(from: LibraryKey, item: MediaItem) {
    if (item.type == MediaType.FOLDER) {
        openOnce(LibraryKey(item.id, item.name, BrowseKind.FOLDER, landscape = from.landscape))
    } else {
        openItem(item.id)
    }
}

@Composable
private fun KoiNavigation(root: NavKey, onCertificateTrusted: () -> Unit) {
    val backStack = rememberNavBackStack(root)
    val context = LocalContext.current
    val currentRoot by rememberUpdatedState(root)
    /** 登录成功。添加账号时登录的就是当前账号：起点不变，页面不会自己切换，退出登录流程回到设置。 */
    fun leaveLogin(account: String) {
        if (currentRoot == HomeKey(account)) {
            backStack.removeAll { it is ServerSelectKey || it is LoginKey || it is PhoneLoginKey }
        }
    }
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
    // 按住确认键打开的卡片菜单，首页、媒体库和搜索共用
    val cardMenuViewModel: CardMenuViewModel = hiltViewModel()
    var cardMenu by remember(root) { mutableStateOf<CardMenuTarget?>(null) }
    fun openCardMenu(item: MediaItem, inResumeRow: Boolean = false, inHistory: Boolean = false) {
        cardMenu = CardMenuTarget(item, inResumeRow, inHistory).takeIf { it.actions().isNotEmpty() }
    }
    // 在一起看的组里时让整个组一起播，组开始播时应用会打开播放页
    fun play(request: PlaybackRequest) {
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
                    TopLevel.Settings -> backStack.openTopLevel(SettingsKey)
                    is TopLevel.Library -> libraries.firstOrNull { it.id == target.id }?.let { backStack.openLibrary(it) }
                }
            },
            onOpen = navigationViewModel::reloadIfFailed,
            content = content,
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
        transitionSpec = { fadeIn(tween(TRANSITION_MILLIS)) togetherWith fadeOut(tween(TRANSITION_MILLIS)) },
        popTransitionSpec = { fadeIn(tween(TRANSITION_MILLIS)) togetherWith fadeOut(tween(TRANSITION_MILLIS)) },
        entryProvider = entryProvider {
            entry<AccountChooserKey> {
                AccountChooserScreen(onAddAccount = { backStack.openOnce(ServerSelectKey) })
            }
            entry<ServerSelectKey> {
                ServerSelectScreen(
                    onServerConnected = { server -> backStack.openOnce(LoginKey(server)) },
                    onPhoneLogin = { address -> backStack.openOnce(PhoneLoginKey(address)) },
                )
            }
            entry<LoginKey> { key ->
                LoginScreen(
                    server = key.server,
                    onPhoneLogin = { backStack.openOnce(PhoneLoginKey(key.server.baseUrl)) },
                    onSignedIn = ::leaveLogin,
                )
            }
            entry<PhoneLoginKey> { key ->
                PhoneLoginScreen(address = key.address, onSignedIn = ::leaveLogin)
            }
            entry<HomeKey> {
                WithDrawer(TopLevel.Home) {
                    HomeScreen(
                        onItemClick = { backStack.openMediaItem(it) },
                        onItemMenu = ::openCardMenu,
                        onOpenRow = { backStack.openRow(it) },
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
                        canAddToHome = !key.topLevel,
                        onItemClick = { backStack.openLibraryItem(key, it) },
                        onItemMenu = { openCardMenu(it) },
                        onOpenUpcoming = { backStack.openOnce(UpcomingKey(key.parentId, key.name)) },
                    )
                }
                if (key.topLevel) WithDrawer(TopLevel.Library(key.parentId), screen) else screen()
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
                    )
                }
            }
            entry<SettingsKey> {
                WithDrawer(TopLevel.Settings) {
                    SettingsScreen(onOpenCategory = { backStack.openOnce(SettingsCategoryKey(it)) })
                }
            }
            entry<SettingsCategoryKey> { key ->
                SettingsCategoryScreen(
                    category = key.category,
                    onOpen = { destination ->
                        when (destination) {
                            SettingsDestination.ADD_ACCOUNT -> backStack.openOnce(ServerSelectKey)
                            SettingsDestination.SERVER_ADDRESSES -> backStack.openOnce(ServerAddressesKey)
                            SettingsDestination.CONNECTION -> backStack.openOnce(ConnectionKey)
                            SettingsDestination.HOME_LAYOUT -> backStack.openOnce(HomeLayoutKey)
                            SettingsDestination.SCREENSAVER_PREVIEW -> context.startActivity(ScreensaverPreviewActivity.intent(context))
                            SettingsDestination.TEXT_SUBTITLE_STYLE -> backStack.openOnce(TextSubtitleStyleKey)
                            SettingsDestination.FONTS -> backStack.openOnce(FontsKey)
                            SettingsDestination.REMOTE_KEYS -> backStack.openOnce(RemoteKeysKey)
                            SettingsDestination.DEVICE -> backStack.openOnce(DeviceCapabilitiesKey)
                            SettingsDestination.STORAGE -> backStack.openOnce(StorageKey)
                            SettingsDestination.TRANSFER -> backStack.openOnce(SettingsTransferKey)
                            SettingsDestination.PRIVACY_POLICY -> backStack.openOnce(LegalDocumentKey(LegalDocument.PRIVACY))
                            SettingsDestination.TERMS -> backStack.openOnce(LegalDocumentKey(LegalDocument.TERMS))
                            SettingsDestination.LICENSES -> backStack.openOnce(LicensesKey)
                        }
                    },
                )
            }
            entry<TextSubtitleStyleKey> {
                TextSubtitleStyleScreen()
            }
            entry<FontsKey> {
                FontsScreen()
            }
            entry<RemoteKeysKey> {
                RemoteKeysScreen()
            }
            entry<HomeLayoutKey> {
                HomeLayoutScreen()
            }
            entry<ServerAddressesKey> {
                ServerAddressesScreen()
            }
            entry<ConnectionKey> {
                ConnectionScreen()
            }
            entry<SettingsTransferKey> {
                SettingsTransferScreen()
            }
            entry<DeviceCapabilitiesKey> {
                DeviceCapabilitiesScreen()
            }
            entry<StorageKey> {
                StorageScreen()
            }
            entry<LicensesKey> {
                LicensesScreen(onOpen = { backStack.openOnce(LicenseKey(it)) })
            }
            entry<LicenseKey> { key ->
                LicenseTextScreen(id = key.id)
            }
            entry<LegalDocumentKey> { key ->
                LegalDocumentScreen(document = key.document)
            }
            entry<ItemDetailKey> { key ->
                DetailScreen(
                    itemId = key.itemId,
                    onPlay = ::play,
                    onOpenItem = { backStack.openItem(it) },
                    onOpenPerson = { backStack.openPerson(it) },
                    onOpenFacet = { backStack.openFacet(it) },
                    onItemMenu = { openCardMenu(it) },
                )
            }
            entry<PersonKey> { key ->
                PersonScreen(personId = key.personId, onOpenItem = { backStack.openItem(it) })
            }
        },
    )

    CardMenuPanel(
        target = cardMenu,
        viewModel = cardMenuViewModel,
        onPlay = { target, fromStart -> play(target.playRequest(fromStart)) },
        onOpenSeries = { backStack.openItem(it) },
        onDismiss = { cardMenu = null },
    )

    if (syncPlayPanelOpen && syncPlayLabel != null) {
        SyncPlayPanel(viewModel = syncPlayViewModel, onDismiss = { syncPlayPanelOpen = false })
    }

    // 第一次打开时的说明页（有错误报告功能时带开关）；没开错误报告时崩溃过，问这一份发不发。从说明页打开隐私政策或使用条款时先不显示
    StartupPrompt(
        onOpenPrivacyPolicy = { backStack.openOnce(LegalDocumentKey(LegalDocument.PRIVACY)) },
        onOpenTerms = { backStack.openOnce(LegalDocumentKey(LegalDocument.TERMS)) },
        // 选好账号之前（包括从选账号页去添加账号时）也不显示，两边会抢焦点
        suppressed = backStack.lastOrNull() is LegalDocumentKey || backStack.firstOrNull() is AccountChooserKey,
    )
    CertificatePrompt(
        suppressed = backStack.firstOrNull() is AccountChooserKey,
        onTrusted = {
            navigationViewModel.reloadIfFailed()
            onCertificateTrusted()
        },
    )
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
