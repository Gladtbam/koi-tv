package io.github.gladtbam.koi.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.navigation3.rememberViewModelStoreNavEntryDecorator
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.runtime.rememberNavBackStack
import androidx.navigation3.runtime.rememberSaveableStateHolderNavEntryDecorator
import androidx.navigation3.ui.NavDisplay
import io.github.gladtbam.koi.core.data.StartLibrary
import io.github.gladtbam.koi.core.data.syncplay.SyncPlayState
import io.github.gladtbam.koi.core.model.RemotePage
import io.github.gladtbam.koi.core.ui.LocalInterfaceEffects
import io.github.gladtbam.koi.core.ui.LongBackEffect
import io.github.gladtbam.koi.feature.settings.legal.LegalDocument
import io.github.gladtbam.koi.feature.settings.server.CertificatePrompt
import io.github.gladtbam.koi.feature.settings.server.LanAddressPrompt
import io.github.gladtbam.koi.feature.settings.server.MovedServerPrompt
import io.github.gladtbam.koi.feature.settings.startup.StartupPrompt
import io.github.gladtbam.koi.navigation.AccountChooserKey
import io.github.gladtbam.koi.navigation.HomeKey
import io.github.gladtbam.koi.navigation.LegalDocumentKey
import io.github.gladtbam.koi.navigation.SearchKey
import io.github.gladtbam.koi.navigation.ServerSelectKey
import io.github.gladtbam.koi.navigation.SettingsKey
import io.github.gladtbam.koi.navigation.WatchHistoryKey

@Composable
internal fun KoiNavigation(
    root: NavKey,
    startLibrary: StartLibrary?,
    onReconnected: () -> Unit,
    promptsSuppressed: Boolean,
) {
    val startPage = startLibrary?.libraryKey()
    val backStack = rememberNavBackStack(*listOfNotNull(root, startPage).toTypedArray())
    val context = LocalContext.current
    val effects = LocalInterfaceEffects.current
    val currentRoot by rememberUpdatedState(root)

    /** 登录成功。添加账号时登录的就是当前账号：起点不变，页面不会自己切换，退出登录流程回到设置。 */
    fun leaveLogin(account: String) {
        if (currentRoot == HomeKey(account)) backStack.leaveLogin()
    }
    val settingsGuard = rememberSettingsGuard(root, backStack)
    // 导航里的媒体库整个应用共用一份，不跟着页面走
    val navigationViewModel: NavigationViewModel = hiltViewModel()
    val libraries by navigationViewModel.libraries.collectAsStateWithLifecycle()
    val syncPlayViewModel: SyncPlayViewModel = hiltViewModel()
    val side = rememberSideNavigation(root, navigationViewModel, syncPlayViewModel) { target ->
        when (target) {
            TopLevel.Search -> backStack.openTopLevel(SearchKey)
            TopLevel.Home -> backStack.openTopLevel(null)
            TopLevel.History -> backStack.openTopLevel(WatchHistoryKey)
            TopLevel.Settings -> settingsGuard.open { backStack.openTopLevel(SettingsKey) }
            is TopLevel.Library -> libraries.firstOrNull { it.id == target.id }?.let { backStack.openLibrary(it) }
        }
    }
    val cardMenuViewModel: CardMenuViewModel = hiltViewModel()
    val cardMenu = rememberCardMenu(root, cardMenuViewModel)
    val playback = rememberPlaybackStart(syncPlayViewModel)
    val otherItem = rememberRootPage(root, startPage, backStack)

    ResumeOnOpenEffect(root, page = { backStack.lastOrNull() }) { request ->
        // 在一起看的组里时不自己开始播，不然整个组都跟着换
        if (syncPlayViewModel.state.value !is SyncPlayState.InGroup) {
            backStack.openTopLevel(startPage)
            playback.play(request)
        }
    }
    LibraryGoneEffect(root, backStack, navigationViewModel)
    // 不是用户在这里按出来的换页，开着的面板先收起
    fun closePanels() {
        side.closePanels()
        cardMenu.close()
        settingsGuard.dismiss()
    }
    // 手机上按了首页、搜索或设置。没登录时不会收到
    LaunchedEffect(root) {
        navigationViewModel.openRequests.collect { page ->
            closePanels()
            when (page) {
                RemotePage.HOME -> backStack.openTopLevel(null)
                RemotePage.SEARCH -> backStack.openTopLevel(SearchKey)
                RemotePage.SETTINGS -> settingsGuard.open { backStack.openTopLevel(SettingsKey) }
            }
        }
    }
    // 一部片放完、后面没有要接着放的。简洁界面不列，直接回到原来的页面
    LaunchedEffect(root, effects.simple) {
        navigationViewModel.finishedTitles.collect { finished ->
            if (effects.simple || root != HomeKey(finished.accountKey)) return@collect
            closePanels()
            backStack.openAfterPlay(finished)
        }
    }
    ExitPrompt(atRoot = backStack.size <= 1)
    LongBackEffect(enabled = root is HomeKey && backStack.size > 1) { backStack.openTopLevel(null) }
    NavDisplay(
        backStack = backStack,
        // 卡顿时连按的几次返回会在同一帧里处理，这时页面还没更新，会多弹一次；第一页不能弹掉，NavDisplay 会崩溃
        onBack = { if (backStack.size > 1) backStack.removeLastOrNull() },
        entryDecorators = listOf(
            rememberSaveableStateHolderNavEntryDecorator(),
            rememberViewModelStoreNavEntryDecorator(),
            remember { leavingPageHiddenFromScreenReader() },
            rememberPlayKeyDecorator(
                page = { backStack.lastOrNull() },
                onPlay = playback::play,
                onOpenItem = { backStack.openMediaItem(it) },
            ),
        ),
        transitionSpec = { pageTransition(effects.animations) },
        popTransitionSpec = { pageTransition(effects.animations) },
        entryProvider = entryProvider {
            loginEntries(
                backStack,
                onAddAccount = { settingsGuard.open { backStack.openOnce(ServerSelectKey) } },
                onSignedIn = ::leaveLogin,
            )
            browseEntries(
                backStack,
                side,
                cardMenu,
                libraries = { libraries },
                onPlay = playback::play,
                guardSignOut = settingsGuard::open,
                onOtherItemClick = otherItem::open,
            )
            titleEntries(backStack, cardMenu, onPlay = playback::play)
            settingsEntries(backStack, side, context)
        },
    )

    CardMenuPanel(
        target = cardMenu.target,
        viewModel = cardMenuViewModel,
        onPlay = playback::play,
        onOpenSeries = { backStack.openItem(it) },
        onDismiss = cardMenu::close,
    )
    side.Panels()

    // 第一次打开时的说明页（有错误报告功能时带开关）；没开错误报告时崩溃过，问这一份发不发。从说明页打开隐私政策或使用条款时先不显示
    StartupPrompt(
        onOpenPrivacyPolicy = { backStack.openOnce(LegalDocumentKey(LegalDocument.PRIVACY)) },
        onOpenTerms = { backStack.openOnce(LegalDocumentKey(LegalDocument.TERMS)) },
        // 选好账号之前（包括从选账号页去添加账号时）也不显示，两边会抢焦点
        suppressed = promptsSuppressed || backStack.lastOrNull() is LegalDocumentKey ||
            backStack.firstOrNull() is AccountChooserKey,
    )
    val reconnected = {
        navigationViewModel.reloadIfFailed()
        onReconnected()
    }
    CertificatePrompt(suppressed = backStack.firstOrNull() is AccountChooserKey, onTrusted = reconnected)
    // 添加账号时也不问：这时要连的多半是另一台服务器，问起来会以为说的是它
    val addingAccount = backStack.any { it is AccountChooserKey || it is ServerSelectKey }
    MovedServerPrompt(
        suppressed = addingAccount,
        onFollowed = reconnected,
    )
    // 简洁界面里不问设置上的事
    LanAddressPrompt(suppressed = promptsSuppressed || addingAccount || LocalInterfaceEffects.current.simple)
}
