package io.github.gladtbam.koi.feature.library

import io.github.gladtbam.koi.core.data.LibraryLayout
import io.github.gladtbam.koi.core.data.LibraryView
import io.github.gladtbam.koi.core.model.BrowseKind
import io.github.gladtbam.koi.core.model.BrowseLibrary
import io.github.gladtbam.koi.core.model.BrowseQuery
import io.github.gladtbam.koi.core.model.Session
import io.github.gladtbam.koi.core.model.TitleFacet

/** 一个媒体库页向服务器要的内容和名单，两边的排序和筛选要一样。[inFolders] 见 [foldersFirst]。 */
internal class LibraryListing(
    private val library: BrowseLibrary,
    private val parentId: String,
    private val kind: BrowseKind,
    private val facet: TitleFacet?,
    private val inFolders: Boolean,
) {
    suspend fun items(session: Session, view: LibraryView, start: Int, limit: Int) =
        library.browse(session, view.query(), start, limit, details = view.layout == LibraryLayout.LIST)

    suspend fun names(session: Session, view: LibraryView) = library.browseNames(session, view.query())

    private fun LibraryView.query() = BrowseQuery(
        parentId,
        kindOf(kind),
        sort,
        facet?.narrow(filter) ?: filter,
        reversed,
        foldersFirst(inFolders),
        grouping(),
    )

    /** 不说的话服务器按它自己的设置合；看同一类的、按文件夹看时列的是里面的每一部，不能合。 */
    private fun LibraryView.grouping(): Boolean? = when {
        facet != null || foldersFirst(inFolders) -> false
        else -> groupCollections.takeIf { it == false || canGroup(kind) }
    }
}
