package io.github.gladtbam.koi.feature.library

import io.github.gladtbam.koi.core.data.text.NameInitials
import io.github.gladtbam.koi.core.model.BrowseName
import io.github.gladtbam.koi.core.model.MediaType
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** 按字母跳到的那一项：条目 ID 和它在服务器列表里的位置。 */
data class JumpTarget(val itemId: String, val serverIndex: Int)

/**
 * 字母跳转栏的数据。名称按服务器的顺序列出，每个字母跳到这个字母在列表里出现的第一项。
 *
 * 服务器按拼音排序时（比如 Jellyfin 把排序名存成拼音，Emby 按拼音比较中文），同一个字母的条目连在一起；
 * 服务器不按拼音排时，一个字母的条目可能分散在几处，跳到的是第一处。
 */
class JumpIndex internal constructor(
    /** 整个列表的第一项。 */
    val first: JumpTarget?,
    /** 列表里有的字母和各自跳到的项，按跳转栏上的顺序。 */
    val targets: Map<Char, JumpTarget>,
    private val letters: Map<String, Char>,
) {
    /** 条目属于哪个字母；不在这份名单里时为 null。 */
    fun letterOf(itemId: String?): Char? = itemId?.let(letters::get)
}

/**
 * 用全部名称建字母跳转栏。排序名优先：服务器排序用的就是它，比如 Jellyfin 去掉了英文片名开头的 The，
 * 或者存成了拼音。Koi 打不开的条目（音乐、图片等）不显示，不参与跳转，但占着服务器列表里的位置。
 */
internal fun buildJumpIndex(
    names: List<BrowseName>,
    initialOf: (String) -> Char,
    /** 名称从 Z 到 A 排时，跳转栏也从 Z 开始。 */
    reversed: Boolean = false,
    /** 文件夹全都排在前面：同一个字母在文件夹和影片里都有时，跳到多的那一半里的。 */
    foldersFirst: Boolean = false,
): JumpIndex {
    val firsts = HashMap<Char, JumpTarget>()
    val inFewer = HashMap<Char, JumpTarget>()
    val letters = HashMap<String, Char>(names.size)
    val mostlyFolders = names.count { it.type.isFolder } * 2 > names.size
    names.forEachIndexed { index, entry ->
        if (entry.type == MediaType.OTHER) return@forEachIndexed
        val letter = initialOf(entry.sortName?.takeIf { it.isNotBlank() } ?: entry.name)
        letters[entry.id] = letter
        val fewer = foldersFirst && entry.type.isFolder != mostlyFolders
        (if (fewer) inFewer else firsts).getOrPut(letter) { JumpTarget(entry.id, index) }
    }
    for ((letter, target) in inFewer) firsts.putIfAbsent(letter, target)
    val targets = LinkedHashMap<Char, JumpTarget>()
    for (letter in if (reversed) NameInitials.ALL.reversed() else NameInitials.ALL) {
        firsts[letter]?.let {
            targets[letter] = it
        }
    }
    val first = names.indexOfFirst { it.type != MediaType.OTHER }.takeIf { it >= 0 }
    return JumpIndex(first?.let { JumpTarget(names[it].id, it) }, targets, letters)
}

/** 服务器当作文件夹的。 */
private val MediaType.isFolder: Boolean
    get() = this == MediaType.FOLDER || this == MediaType.SERIES || this == MediaType.SEASON

/** 建字母跳转栏。几千个名称要查几千次拼音，放到后台线程做；测试里换成直接算的版本。 */
open class JumpIndexBuilder @Inject constructor() {
    open suspend fun build(
        names: List<BrowseName>,
        reversed: Boolean = false,
        foldersFirst: Boolean = false,
    ): JumpIndex = withContext(Dispatchers.Default) { buildJumpIndex(names, NameInitials::of, reversed, foldersFirst) }
}
