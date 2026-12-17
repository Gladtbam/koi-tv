package io.github.gladtbam.koi.navigation

import androidx.navigation3.runtime.NavKey
import io.github.gladtbam.koi.core.model.BrowseKind
import io.github.gladtbam.koi.core.model.ServerInfo
import kotlinx.serialization.Serializable

/*
 * 页面的导航键。返回栈会随 Activity 状态保存，所以键都要能序列化。
 */

@Serializable
data object ServerSelectKey : NavKey

@Serializable
data class LoginKey(val server: ServerInfo) : NavKey

@Serializable
data object HomeKey : NavKey

@Serializable
data class ItemDetailKey(val itemId: String) : NavKey

/** 媒体库页：媒体库、合集或文件夹 [parentId] 里的内容。[landscape] 为 true 时用横版卡片。 */
@Serializable
data class LibraryKey(
    val parentId: String,
    val name: String,
    val kind: BrowseKind,
    val landscape: Boolean = false,
) : NavKey
