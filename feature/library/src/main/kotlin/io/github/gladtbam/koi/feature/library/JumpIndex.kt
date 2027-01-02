package io.github.gladtbam.koi.feature.library

import io.github.gladtbam.koi.core.data.LibraryView
import io.github.gladtbam.koi.core.data.text.NameInitials
import io.github.gladtbam.koi.core.model.BrowseName
import io.github.gladtbam.koi.core.model.BrowseSort
import io.github.gladtbam.koi.core.model.MediaType
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** 按字母或年份跳到的那一项：条目 ID 和它在服务器列表里的位置。 */
data class JumpTarget(val itemId: String, val serverIndex: Int)

/**
 * 跳转栏的数据，按名称排序时是首字母，按年份排序时是年份。名称按服务器的顺序列出，每个字母跳到它在列表里出现的第一项。
 *
 * 服务器按拼音排序时（比如 Jellyfin 把排序名存成拼音，Emby 按拼音比较中文），同一个字母的条目连在一起；
 * 服务器不按拼音排时，一个字母的条目可能分散在几处，跳到的是第一处。
 */
class JumpIndex internal constructor(
    /** 整个列表的第一项。 */
    val first: JumpTarget?,
    /** 列表里有的字母或年份和各自跳到的项，按跳转栏上的顺序。 */
    val targets: Map<String, JumpTarget>,
    private val labels: Map<String, String>,
) {
    /** 条目属于哪个字母或年份；不在这份名单里、不知道年份时为 null。 */
    fun labelOf(itemId: String?): String? = itemId?.let(labels::get)
}

/**
 * 用全部名称建跳转栏。[view] 是正在用的排序，[foldersFirst] 时文件夹全都排在前面：同一个字母在文件夹和影片里都有时，
 * 跳到多的那一半里的。
 *
 * 按名称时排序名优先：服务器排序用的就是它，比如 Jellyfin 去掉了英文片名开头的 The，或者存成了拼音。
 * Koi 打不开的条目（音乐、图片等）不显示，不参与跳转，但占着服务器列表里的位置。
 */
internal fun buildJumpIndex(
    names: List<BrowseName>,
    initialOf: (String) -> Char,
    view: LibraryView = LibraryView(),
    foldersFirst: Boolean = false,
): JumpIndex {
    val byYear = view.sort == BrowseSort.YEAR
    val firsts = HashMap<String, JumpTarget>()
    val inFewer = HashMap<String, JumpTarget>()
    val labels = HashMap<String, String>(names.size)
    val mostlyFolders = names.count { it.type.isFolder } * 2 > names.size
    names.forEachIndexed { index, entry ->
        if (entry.type == MediaType.OTHER) return@forEachIndexed
        val label = if (byYear) {
            entry.year?.toString()
        } else {
            initialOf(entry.sortName?.takeIf { it.isNotBlank() } ?: entry.name).toString()
        } ?: return@forEachIndexed
        labels[entry.id] = label
        val fewer = foldersFirst && entry.type.isFolder != mostlyFolders
        (if (fewer) inFewer else firsts).getOrPut(label) { JumpTarget(entry.id, index) }
    }
    for ((label, target) in inFewer) firsts.putIfAbsent(label, target)
    // 年份新的在前，字母从 # 和 A 开始；反过来排时跳转栏也反过来
    val order = if (byYear) firsts.keys.sortedByDescending { it.toInt() } else NameInitials.ALL.map { it.toString() }
    val targets = LinkedHashMap<String, JumpTarget>()
    for (label in if (view.reversed) order.reversed() else order) firsts[label]?.let { targets[label] = it }
    val first = names.indexOfFirst { it.type != MediaType.OTHER }.takeIf { it >= 0 }
    return JumpIndex(first?.let { JumpTarget(names[it].id, it) }, targets, labels)
}

/** 服务器当作文件夹的。 */
private val MediaType.isFolder: Boolean
    get() = this == MediaType.FOLDER || this == MediaType.SERIES || this == MediaType.SEASON

/** 建跳转栏。几千个名称要查几千次拼音，放到后台线程做；测试里换成直接算的版本。 */
open class JumpIndexBuilder @Inject constructor() {
    open suspend fun build(names: List<BrowseName>, view: LibraryView, foldersFirst: Boolean): JumpIndex =
        withContext(Dispatchers.Default) { buildJumpIndex(names, NameInitials::of, view, foldersFirst) }
}
