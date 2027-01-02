package io.github.gladtbam.koi.navigation

import androidx.navigation3.runtime.NavKey
import io.github.gladtbam.koi.core.data.HomeRowView
import io.github.gladtbam.koi.core.model.BrowseKind
import io.github.gladtbam.koi.core.model.ServerInfo
import io.github.gladtbam.koi.core.model.TitleFacet
import io.github.gladtbam.koi.feature.settings.SettingsCategory
import io.github.gladtbam.koi.feature.settings.legal.LegalDocument
import kotlinx.serialization.Serializable

/*
 * 页面的导航键。返回栈会随 Activity 状态保存，所以键都要能序列化。
 */

/** 选谁在看：有多个账号或者账号有 PIN 时，打开 Koi 后返回栈的起点。 */
@Serializable
data object AccountChooserKey : NavKey

@Serializable
data object ServerSelectKey : NavKey

/** 添加服务器时填的自定义请求头，从选服务器的页面打开。 */
@Serializable
data object LoginHeadersKey : NavKey

@Serializable
data object LoginProxyKey : NavKey

@Serializable
data class LoginKey(val server: ServerInfo) : NavKey

/** 用手机登录。[address] 是手机表单里先填好的服务器地址，不知道时为空。 */
@Serializable
data class PhoneLoginKey(val address: String) : NavKey

/**
 * 首页，也是登录后返回栈的起点。带上账号（会话的 key）：切换账号后是另一个键，
 * 旧账号的页面和它们的 ViewModel 会全部清掉，不会把上一个账号的内容带过来。
 */
@Serializable
data class HomeKey(val account: String) : NavKey

@Serializable
data object SearchKey : NavKey

/** 只在一个媒体库里搜索，从媒体库页打开。 */
@Serializable
data class LibrarySearchKey(
    val libraryId: String,
    val libraryName: String,
    /** 这个媒体库列的是什么；家庭视频这类库没有类型和制作公司可搜。 */
    val kind: BrowseKind = BrowseKind.FOLDER,
) : NavKey

@Serializable
data object SettingsKey : NavKey

/** 设置里的一个分类。 */
@Serializable
data class SettingsCategoryKey(val category: SettingsCategory, val row: String? = null) : NavKey

/** 搜索设置。 */
@Serializable
data object SettingsSearchKey : NavKey

/** 文字字幕样式：SRT 等字幕的字号、位置、描边和颜色，从设置页打开。 */
@Serializable
data object TextSubtitleStyleKey : NavKey

/** 遥控器按键：播放时各个键做什么，从设置页打开。 */
@Serializable
data object RemoteKeysKey : NavKey

/** 设置里的“界面边距”：对着画面上的边框调。 */
@Serializable
data object ScreenMarginsKey : NavKey

/** 首页和侧栏：首页各行的顺序和显示、侧栏里的媒体库，从设置页打开。 */
@Serializable
data object HomeLayoutKey : NavKey

/** 屏保：预览，选用哪些媒体库的图、多久换一张。 */
@Serializable
data object ScreensaverSettingsKey : NavKey

/** 控制栏：右侧放哪些按钮、按什么顺序，停留多久，从设置页打开。 */
@Serializable
data object ControlBarKey : NavKey

/** 设置里的“账号名称和顺序”。 */
@Serializable
data object AccountNamesKey : NavKey

/** 设置里的“服务器地址”：当前账号所在服务器的局域网、外网地址。 */
@Serializable
data object ServerAddressesKey : NavKey

/** 设置里的“唤醒服务器”：当前账号所在服务器的 MAC 地址。 */
@Serializable
data object ServerWakeKey : NavKey

/** 设置里的“下载镜像”。 */
@Serializable
data object DownloadMirrorKey : NavKey

/** 从设置里和登录页都能打开。 */
@Serializable
data object EncryptedDnsKey : NavKey

/** 设置里的“自定义请求头”：当前账号所在服务器的。 */
@Serializable
data object CustomHeadersKey : NavKey

@Serializable
data object ServerProxyKey : NavKey

/** 连接和测速，从设置页打开。 */
@Serializable
data object ConnectionKey : NavKey

/** 导出和导入设置，从设置页打开。 */
@Serializable
data object SettingsTransferKey : NavKey

/** 字幕字体：导入字体和服务器后备字体，从设置页打开。 */
@Serializable
data object FontsKey : NavKey

/** 设备能力，从设置页打开。 */
@Serializable
data object DeviceCapabilitiesKey : NavKey

/** 声音测试：逐个测试音箱、校准音画同步，从设置页打开。 */
@Serializable
data object SoundTestKey : NavKey

/** 播放时截的图，从设置页打开。 */
@Serializable
data object ScreenshotsKey : NavKey

/** 存储占用，从设置页打开。 */
@Serializable
data object StorageKey : NavKey

/** 开源许可列表，从设置页打开。 */
@Serializable
data object LicensesKey : NavKey

/** 隐私政策或使用条款，从设置页或第一次打开时的询问里打开。 */
@Serializable
data class LegalDocumentKey(val document: LegalDocument) : NavKey

/** 一项开源许可的原文，[id] 是许可证列表里的那一项。 */
@Serializable
data class LicenseKey(val id: String) : NavKey

@Serializable
data class ItemDetailKey(val itemId: String) : NavKey

/** 人物页：一位演职人员的资料和他在媒体库里的作品。 */
@Serializable
data class PersonKey(val personId: String) : NavKey

/** 放完电影或者整部剧 [titleId] 之后的“接着看什么”。 */
@Serializable
data class AfterPlayKey(val titleId: String, val name: String) : NavKey

/**
 * 媒体库页：媒体库、合集或文件夹 [parentId] 里的内容。[landscape] 为 true 时用横版卡片。
 * [topLevel] 为 true 的是媒体库本身，页面左边有导航；合集、文件夹里面的下一层没有。
 * [facet] 不为 null 时只列这一类；[parentId] 为空时列出整个服务器上的。
 */
@Serializable
data class LibraryKey(
    val parentId: String,
    val name: String,
    val kind: BrowseKind,
    val landscape: Boolean = false,
    val topLevel: Boolean = false,
    val facet: TitleFacet? = null,
    /** 从首页的一行打开时，那一行的排序和筛选。 */
    val opened: HomeRowView? = null,
    /** 从首页的一行打开时，没选排序和筛选的那一页的名字。 */
    val listName: String? = null,
    /** 从按文件夹浏览的那一页点进来的，文件夹接着排在前面。 */
    val inFolders: Boolean = false,
) : NavKey

/** 观看历史。 */
@Serializable
data object WatchHistoryKey : NavKey

/** 类型和制作公司总览：媒体库 [libraryId] 里有哪些，各有多少部。 */
@Serializable
data class FacetsKey(val libraryId: String, val libraryName: String, val kind: BrowseKind) : NavKey

/** 播出日历：剧集库 [libraryId] 里接下来播出的单集。 */
@Serializable
data class UpcomingKey(val libraryId: String, val libraryName: String) : NavKey
