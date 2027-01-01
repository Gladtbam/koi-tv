package io.github.gladtbam.koi.core.data

import io.github.gladtbam.koi.core.model.MediaLibrary
import io.github.gladtbam.koi.core.model.SavedOrder

/** 左侧导航里的各项，存在 [HomeLayout] 里用的键，不能改。设置不在里面：它总在最下面，不能藏起来。 */
object SidebarKeys {
    const val SEARCH = "search"
    const val HOME = "home"
    const val HISTORY = "history"
    const val SYNC_PLAY = "syncplay"
    private const val LIBRARY_PREFIX = "library/"

    fun library(id: String): String = LIBRARY_PREFIX + id

    /** [key] 是哪个媒体库，不是媒体库时为 null。 */
    fun libraryId(key: String): String? = key.takeIf { it.startsWith(LIBRARY_PREFIX) }?.removePrefix(LIBRARY_PREFIX)

    /** 默认的顺序。 */
    fun defaults(libraries: List<MediaLibrary>): List<String> =
        listOf(SEARCH, HOME, HISTORY) + libraries.map { library(it.id) } + SYNC_PLAY
}

/** 把默认顺序的 [defaultKeys] 按这个布局排好，不显示的也在里面。 */
fun HomeLayout.sidebarKeys(defaultKeys: List<String>): List<String> = SavedOrder.arrange(sidebarOrder, defaultKeys)

fun HomeLayout.isSidebarShown(key: String): Boolean =
    SidebarKeys.libraryId(key)?.let(::isLibraryShown) ?: (key !in hiddenSidebar)

fun HomeLayout.withSidebarShown(key: String, shown: Boolean): HomeLayout {
    val library = SidebarKeys.libraryId(key)
    return when {
        library != null -> withLibraryShown(library, shown)
        shown -> copy(hiddenSidebar = hiddenSidebar - key)
        else -> copy(hiddenSidebar = hiddenSidebar + key)
    }
}

/** 把 [key] 移到 [target]：[defaultKeys] 排好以后的位置，超出范围的按两头算。 */
fun HomeLayout.withSidebarMoved(key: String, defaultKeys: List<String>, target: Int): HomeLayout =
    copy(sidebarOrder = SavedOrder.move(sidebarOrder, defaultKeys, key, target))
