package io.github.gladtbam.koi.feature.library

import io.github.gladtbam.koi.core.data.LibraryLayout
import io.github.gladtbam.koi.core.data.LibraryView
import io.github.gladtbam.koi.core.model.BrowseFilter
import io.github.gladtbam.koi.core.model.BrowseKind
import io.github.gladtbam.koi.core.model.BrowseLibrary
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
    suspend fun items(session: Session, view: LibraryView, start: Int, limit: Int) = library.browse(
        session,
        parentId,
        view.kindOf(kind),
        view.sort,
        view.filter.withFacet(),
        start,
        limit,
        details = view.layout == LibraryLayout.LIST,
        reversed = view.reversed,
        foldersFirst = view.foldersFirst(inFolders),
    )

    suspend fun names(session: Session, view: LibraryView) = library.browseNames(
        session,
        parentId,
        view.kindOf(kind),
        view.sort,
        view.filter.withFacet(),
        view.reversed,
        view.foldersFirst(inFolders),
    )

    private fun BrowseFilter.withFacet(): BrowseFilter = facet?.narrow(this) ?: this
}
