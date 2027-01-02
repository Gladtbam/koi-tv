package io.github.gladtbam.koi.ui

import android.content.Context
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
import io.github.gladtbam.koi.navigation.AccountNamesKey
import io.github.gladtbam.koi.navigation.ConnectionKey
import io.github.gladtbam.koi.navigation.ControlBarKey
import io.github.gladtbam.koi.navigation.CustomHeadersKey
import io.github.gladtbam.koi.navigation.DeviceCapabilitiesKey
import io.github.gladtbam.koi.navigation.DownloadMirrorKey
import io.github.gladtbam.koi.navigation.EncryptedDnsKey
import io.github.gladtbam.koi.navigation.FontsKey
import io.github.gladtbam.koi.navigation.HomeLayoutKey
import io.github.gladtbam.koi.navigation.LegalDocumentKey
import io.github.gladtbam.koi.navigation.LicenseKey
import io.github.gladtbam.koi.navigation.LicensesKey
import io.github.gladtbam.koi.navigation.LoginHeadersKey
import io.github.gladtbam.koi.navigation.LoginKey
import io.github.gladtbam.koi.navigation.LoginProxyKey
import io.github.gladtbam.koi.navigation.PhoneLoginKey
import io.github.gladtbam.koi.navigation.RemoteKeysKey
import io.github.gladtbam.koi.navigation.ScreenMarginsKey
import io.github.gladtbam.koi.navigation.ScreensaverSettingsKey
import io.github.gladtbam.koi.navigation.ScreenshotsKey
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
            onEditDns = { backStack.openOnce(EncryptedDnsKey) },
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
    entry<TextSubtitleStyleKey> { TextSubtitleStyleScreen() }
    entry<FontsKey> { FontsScreen() }
    entry<RemoteKeysKey> { RemoteKeysScreen() }
    entry<ScreenMarginsKey> { ScreenMarginsScreen() }
    entry<HomeLayoutKey> { HomeLayoutScreen() }
    entry<ControlBarKey> { ControlBarScreen() }
    entry<ScreensaverSettingsKey> {
        ScreensaverSettingsScreen(onPreview = { context.startActivity(ScreensaverPreviewActivity.intent(context)) })
    }
    entry<ServerAddressesKey> { ServerAddressesScreen() }
    entry<ServerWakeKey> { ServerWakeScreen() }
    entry<DownloadMirrorKey> { MirrorScreen() }
    entry<EncryptedDnsKey> { EncryptedDnsScreen() }
    entry<CustomHeadersKey> { CustomHeadersScreen() }
    entry<AccountNamesKey> { AccountNamesScreen() }
    entry<ServerProxyKey> { ServerProxyScreen() }
    entry<ConnectionKey> { ConnectionScreen() }
    entry<SettingsTransferKey> { SettingsTransferScreen() }
    entry<DeviceCapabilitiesKey> { DeviceCapabilitiesScreen() }
    entry<SoundTestKey> { SoundTestScreen() }
    entry<ScreenshotsKey> { ScreenshotsScreen() }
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
