package io.github.gladtbam.koi.ui

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.navigation3.runtime.EntryProviderScope
import androidx.navigation3.runtime.NavKey
import io.github.gladtbam.koi.feature.login.AccountChooserScreen
import io.github.gladtbam.koi.feature.login.LoginHeadersScreen
import io.github.gladtbam.koi.feature.login.LoginProxyScreen
import io.github.gladtbam.koi.feature.login.LoginScreen
import io.github.gladtbam.koi.feature.login.PhoneLoginScreen
import io.github.gladtbam.koi.feature.login.ServerSelectScreen
import io.github.gladtbam.koi.feature.player.soundtest.SoundTestScreen
import io.github.gladtbam.koi.feature.settings.SettingsCategoryScreen
import io.github.gladtbam.koi.feature.settings.SettingsDestination
import io.github.gladtbam.koi.feature.settings.SettingsScreen
import io.github.gladtbam.koi.feature.settings.account.AccountNamesScreen
import io.github.gladtbam.koi.feature.settings.connection.ConnectionScreen
import io.github.gladtbam.koi.feature.settings.controlbar.ControlBarScreen
import io.github.gladtbam.koi.feature.settings.device.DeviceCapabilitiesScreen
import io.github.gladtbam.koi.feature.settings.fonts.FontsScreen
import io.github.gladtbam.koi.feature.settings.home.HomeLayoutScreen
import io.github.gladtbam.koi.feature.settings.keys.RemoteKeysScreen
import io.github.gladtbam.koi.feature.settings.legal.LegalDocumentScreen
import io.github.gladtbam.koi.feature.settings.licenses.LicenseTextScreen
import io.github.gladtbam.koi.feature.settings.licenses.LicensesScreen
import io.github.gladtbam.koi.feature.settings.margins.ScreenMarginsScreen
import io.github.gladtbam.koi.feature.settings.screensaver.ScreensaverSettingsScreen
import io.github.gladtbam.koi.feature.settings.screenshots.ScreenshotsScreen
import io.github.gladtbam.koi.feature.settings.search.SettingsSearchScreen
import io.github.gladtbam.koi.feature.settings.server.CustomHeadersScreen
import io.github.gladtbam.koi.feature.settings.server.EncryptedDnsScreen
import io.github.gladtbam.koi.feature.settings.server.ServerAddressesScreen
import io.github.gladtbam.koi.feature.settings.server.ServerProxyScreen
import io.github.gladtbam.koi.feature.settings.server.ServerWakeScreen
import io.github.gladtbam.koi.feature.settings.storage.StorageScreen
import io.github.gladtbam.koi.feature.settings.subtitles.TextSubtitleStyleScreen
import io.github.gladtbam.koi.feature.settings.transfer.SettingsTransferScreen
import io.github.gladtbam.koi.feature.settings.update.MirrorScreen
import io.github.gladtbam.koi.navigation.AccountChooserKey
import io.github.gladtbam.koi.navigation.LegalDocumentKey
import io.github.gladtbam.koi.navigation.LicenseKey
import io.github.gladtbam.koi.navigation.LoginHeadersKey
import io.github.gladtbam.koi.navigation.LoginKey
import io.github.gladtbam.koi.navigation.LoginProxyKey
import io.github.gladtbam.koi.navigation.PhoneLoginKey
import io.github.gladtbam.koi.navigation.ServerSelectKey
import io.github.gladtbam.koi.navigation.SettingsCategoryKey
import io.github.gladtbam.koi.navigation.SettingsKey
import io.github.gladtbam.koi.navigation.SettingsPageKey
import io.github.gladtbam.koi.navigation.SettingsSearchKey
import io.github.gladtbam.koi.screensaver.ScreensaverPreviewActivity

/** 登录流程的几页。[onSignedIn] 给出登录的账号。 */
internal fun EntryProviderScope<NavKey>.loginEntries(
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
            onEditDns = { backStack.openOnce(SettingsDestination.ENCRYPTED_DNS.navKey()) },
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

/** 设置首页、各个分类和下一层的页面。 */
internal fun EntryProviderScope<NavKey>.settingsEntries(
    backStack: MutableList<NavKey>,
    side: SideNavigation,
    context: Context,
) {
    entry<SettingsKey> {
        side.Page(TopLevel.Settings) {
            SettingsScreen(
                onOpenCategory = { backStack.openOnce(SettingsCategoryKey(it)) },
                onSearch = { backStack.openOnce(SettingsSearchKey) },
            )
        }
    }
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
    entry<SettingsPageKey> { key ->
        SettingsPage(
            key.page,
            onPreviewScreensaver = { context.startActivity(ScreensaverPreviewActivity.intent(context)) },
            onOpenLicense = { backStack.openOnce(LicenseKey(it)) },
        )
    }
    entry<LicenseKey> { key ->
        LicenseTextScreen(id = key.id)
    }
    entry<LegalDocumentKey> { key ->
        LegalDocumentScreen(document = key.document)
    }
}

@Composable
private fun SettingsPage(
    page: SettingsDestination,
    onPreviewScreensaver: () -> Unit,
    onOpenLicense: (id: String) -> Unit,
) {
    when (page) {
        SettingsDestination.TEXT_SUBTITLE_STYLE -> TextSubtitleStyleScreen()
        SettingsDestination.FONTS -> FontsScreen()
        SettingsDestination.REMOTE_KEYS -> RemoteKeysScreen()
        SettingsDestination.SCREEN_MARGINS -> ScreenMarginsScreen()
        SettingsDestination.HOME_LAYOUT -> HomeLayoutScreen()
        SettingsDestination.CONTROL_BAR -> ControlBarScreen()
        SettingsDestination.SCREENSAVER -> ScreensaverSettingsScreen(onPreview = onPreviewScreensaver)
        SettingsDestination.SERVER_ADDRESSES -> ServerAddressesScreen()
        SettingsDestination.SERVER_WAKE -> ServerWakeScreen()
        SettingsDestination.DOWNLOAD_MIRROR -> MirrorScreen()
        SettingsDestination.ENCRYPTED_DNS -> EncryptedDnsScreen()
        SettingsDestination.CUSTOM_HEADERS -> CustomHeadersScreen()
        SettingsDestination.ACCOUNT_NAMES -> AccountNamesScreen()
        SettingsDestination.SERVER_PROXY -> ServerProxyScreen()
        SettingsDestination.CONNECTION -> ConnectionScreen()
        SettingsDestination.TRANSFER -> SettingsTransferScreen()
        SettingsDestination.DEVICE -> DeviceCapabilitiesScreen()
        SettingsDestination.SOUND_TEST -> SoundTestScreen()
        SettingsDestination.SCREENSHOTS -> ScreenshotsScreen()
        SettingsDestination.STORAGE -> StorageScreen()
        SettingsDestination.LICENSES -> LicensesScreen(onOpen = onOpenLicense)
        // 有另外的键，见 [navKey]
        SettingsDestination.ADD_ACCOUNT, SettingsDestination.PRIVACY_POLICY, SettingsDestination.TERMS -> Unit
    }
}
