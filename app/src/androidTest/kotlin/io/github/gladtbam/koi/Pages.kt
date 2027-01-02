package io.github.gladtbam.koi

import androidx.compose.runtime.Composable
import io.github.gladtbam.koi.feature.login.AccountChooserScreen
import io.github.gladtbam.koi.feature.login.LoginHeadersScreen
import io.github.gladtbam.koi.feature.login.LoginProxyScreen
import io.github.gladtbam.koi.feature.login.ServerSelectScreen
import io.github.gladtbam.koi.feature.player.soundtest.SoundTestScreen
import io.github.gladtbam.koi.feature.settings.SettingsScreen
import io.github.gladtbam.koi.feature.settings.account.AccountNamesScreen
import io.github.gladtbam.koi.feature.settings.connection.ConnectionScreen
import io.github.gladtbam.koi.feature.settings.controlbar.ControlBarScreen
import io.github.gladtbam.koi.feature.settings.device.DeviceCapabilitiesScreen
import io.github.gladtbam.koi.feature.settings.fonts.FontsScreen
import io.github.gladtbam.koi.feature.settings.home.HomeLayoutScreen
import io.github.gladtbam.koi.feature.settings.keys.RemoteKeysScreen
import io.github.gladtbam.koi.feature.settings.legal.LegalDocument
import io.github.gladtbam.koi.feature.settings.legal.LegalDocumentScreen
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

/** 能单独显示的每一页：设置里除了各个类别以外的，和登录前的。加了页面就在这里加上，[TextFitsTest] 和 [ReachableTest] 都会查。 */
internal val PAGES: List<Pair<String, @Composable () -> Unit>> = listOf(
    "选择账号" to { AccountChooserScreen(onAddAccount = {}) },
    "选择服务器" to { ServerSelectScreen({}, {}, {}, {}, {}) },
    "登录用的请求头" to { LoginHeadersScreen() },
    "登录用的代理" to { LoginProxyScreen() },
    "设置" to { SettingsScreen(onOpenCategory = {}, onSearch = {}) },
    "文字字幕样式" to { TextSubtitleStyleScreen() },
    "字体" to { FontsScreen() },
    "遥控器按键" to { RemoteKeysScreen() },
    "界面边距" to { ScreenMarginsScreen() },
    "首页和侧栏" to { HomeLayoutScreen() },
    "控制栏" to { ControlBarScreen() },
    "服务器地址" to { ServerAddressesScreen() },
    "唤醒服务器" to { ServerWakeScreen() },
    "下载镜像" to { MirrorScreen() },
    "加密 DNS" to { EncryptedDnsScreen() },
    "自定义请求头" to { CustomHeadersScreen() },
    "账号名称" to { AccountNamesScreen() },
    "代理" to { ServerProxyScreen() },
    "连接和测速" to { ConnectionScreen() },
    "导出和导入" to { SettingsTransferScreen() },
    "设备能力" to { DeviceCapabilitiesScreen() },
    "声音测试" to { SoundTestScreen() },
    "截图" to { ScreenshotsScreen() },
    "存储占用" to { StorageScreen() },
    "屏保" to { ScreensaverSettingsScreen(onPreview = {}) },
    "开源许可" to { LicensesScreen(onOpen = {}) },
    "搜索设置" to { SettingsSearchScreen(onOpen = { _, _ -> }) },
    "隐私政策" to { LegalDocumentScreen(LegalDocument.PRIVACY) },
    "使用条款" to { LegalDocumentScreen(LegalDocument.TERMS) },
)
