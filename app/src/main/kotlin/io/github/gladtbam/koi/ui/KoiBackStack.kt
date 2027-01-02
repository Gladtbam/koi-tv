package io.github.gladtbam.koi.ui

import androidx.compose.runtime.snapshots.Snapshot
import androidx.navigation3.runtime.NavKey
import io.github.gladtbam.koi.core.data.CustomHomeRow
import io.github.gladtbam.koi.core.data.FinishedTitle
import io.github.gladtbam.koi.core.data.StartLibrary
import io.github.gladtbam.koi.core.model.BrowseKind
import io.github.gladtbam.koi.core.model.MediaItem
import io.github.gladtbam.koi.core.model.MediaLibrary
import io.github.gladtbam.koi.core.model.MediaType
import io.github.gladtbam.koi.core.model.TitleFacet
import io.github.gladtbam.koi.feature.settings.SettingsDestination
import io.github.gladtbam.koi.feature.settings.legal.LegalDocument
import io.github.gladtbam.koi.navigation.AccountNamesKey
import io.github.gladtbam.koi.navigation.AfterPlayKey
import io.github.gladtbam.koi.navigation.ConnectionKey
import io.github.gladtbam.koi.navigation.ControlBarKey
import io.github.gladtbam.koi.navigation.CustomHeadersKey
import io.github.gladtbam.koi.navigation.DeviceCapabilitiesKey
import io.github.gladtbam.koi.navigation.DownloadMirrorKey
import io.github.gladtbam.koi.navigation.EncryptedDnsKey
import io.github.gladtbam.koi.navigation.FontsKey
import io.github.gladtbam.koi.navigation.HomeLayoutKey
import io.github.gladtbam.koi.navigation.ItemDetailKey
import io.github.gladtbam.koi.navigation.LegalDocumentKey
import io.github.gladtbam.koi.navigation.LibraryKey
import io.github.gladtbam.koi.navigation.LicensesKey
import io.github.gladtbam.koi.navigation.LoginHeadersKey
import io.github.gladtbam.koi.navigation.LoginKey
import io.github.gladtbam.koi.navigation.LoginProxyKey
import io.github.gladtbam.koi.navigation.PersonKey
import io.github.gladtbam.koi.navigation.PhoneLoginKey
import io.github.gladtbam.koi.navigation.RemoteKeysKey
import io.github.gladtbam.koi.navigation.ScreenMarginsKey
import io.github.gladtbam.koi.navigation.ScreensaverSettingsKey
import io.github.gladtbam.koi.navigation.ScreenshotsKey
import io.github.gladtbam.koi.navigation.ServerAddressesKey
import io.github.gladtbam.koi.navigation.ServerProxyKey
import io.github.gladtbam.koi.navigation.ServerSelectKey
import io.github.gladtbam.koi.navigation.ServerWakeKey
import io.github.gladtbam.koi.navigation.SettingsTransferKey
import io.github.gladtbam.koi.navigation.SoundTestKey
import io.github.gladtbam.koi.navigation.StorageKey
import io.github.gladtbam.koi.navigation.TextSubtitleStyleKey

/**
 * 打开条目详情、人物页或同类列表。这一页已经在返回栈里时退回到那一页，而不是再开一页：
 * 比如剧集 → 单集 → 前往剧集，或者电影 → 演员 → 另一部电影 → 同一个演员，按返回键不会在几页之间来回绕。
 * 同一个页面在返回栈里出现两次也会让页面状态互相覆盖。
 */
internal fun MutableList<NavKey>.openItem(itemId: String) = openOnce(ItemDetailKey(itemId))

internal fun MutableList<NavKey>.openPerson(personId: String) = openOnce(PersonKey(personId))

internal fun MutableList<NavKey>.openFacet(facet: TitleFacet) =
    openOnce(LibraryKey(parentId = "", name = facet.name, kind = BrowseKind.ALL_TITLES, facet = facet))

/**
 * 从总览或者媒体库自己的搜索里选了一类：只列媒体库 [libraryId] 里的。
 * [title] 要带上媒体库的名字，加到首页后才分得清是哪个库的。
 */
internal fun MutableList<NavKey>.openLibraryFacet(
    libraryId: String,
    kind: BrowseKind,
    facet: TitleFacet,
    title: String,
) = openOnce(LibraryKey(libraryId, title, kind, facet = facet))

/** 首页上自己加的行：打开它的完整列表。没选筛选和排序的，行的名字就是那一页的名字，不用另外写。 */
internal fun MutableList<NavKey>.openRow(row: CustomHomeRow) {
    val listName = if (row.view == null) null else row.listName ?: row.facet?.name
    openOnce(
        LibraryKey(
            row.parentId,
            row.name,
            row.kind,
            row.landscape,
            facet = row.facet,
            opened = row.view,
            listName = listName,
            inFolders = row.inFolders,
        ),
    )
}

/** 打开 [key]；已经打开过就退回到那一页。连按两次确认键时第二次不会又叠上一层。 */
internal fun MutableList<NavKey>.openOnce(key: NavKey) {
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
internal fun MutableList<NavKey>.openLibrary(library: MediaLibrary) {
    openTopLevel(StartLibrary.of(library)?.libraryKey() ?: return)
}

/** 从导航里打开、或者一打开 Koi 就进入的媒体库页。 */
internal fun StartLibrary.libraryKey() = LibraryKey(id, name, kind, landscape, topLevel = true)

/** 退回到起点（首页），再打开 [key]；[key] 为 null 时就停在首页。 */
internal fun MutableList<NavKey>.openTopLevel(key: NavKey?) {
    Snapshot.withMutableSnapshot {
        while (size > 1) removeAt(lastIndex)
        if (key != null) add(key)
    }
}

/** 登录流程结束，退回到打开它的那一页。 */
internal fun MutableList<NavKey>.leaveLogin() {
    removeAll {
        it is ServerSelectKey || it is LoginHeadersKey || it is LoginProxyKey || it is LoginKey || it is PhoneLoginKey
    }
}

/** 首页或搜索结果里点了一项：合集和文件夹（比如收藏的合集）进媒体库页，其他的打开详情。 */
internal fun MutableList<NavKey>.openMediaItem(item: MediaItem) {
    if (item.type == MediaType.FOLDER) {
        openOnce(LibraryKey(item.id, item.name, BrowseKind.FOLDER))
    } else {
        openItem(item.id)
    }
}

/** 打开“接着看什么”。上一次的不留着：不然看几部就叠几页，要一页页返回。 */
internal fun MutableList<NavKey>.openAfterPlay(finished: FinishedTitle) {
    removeAll { it is AfterPlayKey }
    openOnce(AfterPlayKey(finished.id, finished.name))
}

/** 媒体库页里点了一项：合集和文件夹进下一层媒体库页，卡片样式、是不是按文件夹浏览（[inFolders]）跟着上一层；其他的打开详情。 */
internal fun MutableList<NavKey>.openLibraryItem(from: LibraryKey, item: MediaItem, inFolders: Boolean) {
    if (item.type == MediaType.FOLDER) {
        openOnce(
            LibraryKey(item.id, item.name, BrowseKind.FOLDER, landscape = from.landscape, inFolders = inFolders),
        )
    } else {
        openItem(item.id)
    }
}

/** 设置里的一项打开哪一页。 */
internal fun SettingsDestination.navKey(): NavKey = when (this) {
    SettingsDestination.ADD_ACCOUNT -> ServerSelectKey
    SettingsDestination.ACCOUNT_NAMES -> AccountNamesKey
    SettingsDestination.SERVER_ADDRESSES -> ServerAddressesKey
    SettingsDestination.SERVER_WAKE -> ServerWakeKey
    SettingsDestination.CUSTOM_HEADERS -> CustomHeadersKey
    SettingsDestination.SERVER_PROXY -> ServerProxyKey
    SettingsDestination.CONNECTION -> ConnectionKey
    SettingsDestination.SCREEN_MARGINS -> ScreenMarginsKey
    SettingsDestination.HOME_LAYOUT -> HomeLayoutKey
    SettingsDestination.SCREENSAVER -> ScreensaverSettingsKey
    SettingsDestination.CONTROL_BAR -> ControlBarKey
    SettingsDestination.SOUND_TEST -> SoundTestKey
    SettingsDestination.TEXT_SUBTITLE_STYLE -> TextSubtitleStyleKey
    SettingsDestination.FONTS -> FontsKey
    SettingsDestination.REMOTE_KEYS -> RemoteKeysKey
    SettingsDestination.DEVICE -> DeviceCapabilitiesKey
    SettingsDestination.DOWNLOAD_MIRROR -> DownloadMirrorKey
    SettingsDestination.ENCRYPTED_DNS -> EncryptedDnsKey
    SettingsDestination.SCREENSHOTS -> ScreenshotsKey
    SettingsDestination.STORAGE -> StorageKey
    SettingsDestination.TRANSFER -> SettingsTransferKey
    SettingsDestination.PRIVACY_POLICY -> LegalDocumentKey(LegalDocument.PRIVACY)
    SettingsDestination.TERMS -> LegalDocumentKey(LegalDocument.TERMS)
    SettingsDestination.LICENSES -> LicensesKey
}
