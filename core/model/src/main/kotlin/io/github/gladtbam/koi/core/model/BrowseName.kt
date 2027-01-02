package io.github.gladtbam.koi.core.model

/**
 * 媒体库页里一项的名称，按和 [MediaLibraryService.browse] 一样的排序和筛选列出全部，用来做字母跳转。
 * [sortName] 是服务器排序用的名称，比如 Jellyfin 可能存成拼音；服务器没给时为 null。
 */
data class BrowseName(
    val id: String,
    val type: MediaType,
    val name: String,
    val sortName: String?,
    /** 只在按年份排序时有。 */
    val year: Int? = null,
)
